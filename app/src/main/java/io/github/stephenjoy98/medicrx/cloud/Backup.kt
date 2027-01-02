package io.github.stephenjoy98.medicrx.cloud

import android.content.Context
import android.net.ConnectivityManager
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.CommonStatusCodes
import com.google.firebase.firestore.FirebaseFirestoreException
import io.github.stephenjoy98.common.drive.DriveBackup
import io.github.stephenjoy98.common.drive.DriveBackup.Place
import io.github.stephenjoy98.common.drive.DriveFile
import io.github.stephenjoy98.common.drive.DriveFiles
import io.github.stephenjoy98.common.drive.DriveFolder
import io.github.stephenjoy98.medicrx.data.Prefs
import io.github.stephenjoy98.medicrx.store.MedPackage
import io.github.stephenjoy98.medicrx.store.Meds
import io.github.stephenjoy98.medicrx.store.PackageJson
import io.github.stephenjoy98.medicrx.store.Use
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

/**
 * The backup: packages with their history and pictures. Where it goes is app-common's [DriveBackup]'s to say: the person's own Google Drive ([DriveStore]), or
 * Firestore ([FirestoreStore]) for a backup from before 0.11.0 until they move it. Only what changed is sent ([BackupSync]). What the backup has is always read
 * from the backup itself, so another account or a new phone can't leave holes in it.
 */
object Backup {
    private val mutex = Mutex()

    /** Where the backup is, and the move. One for the app; [Account] tells it who's signed in. */
    lateinit var drive: DriveBackup
        private set

    fun init(context: Context) {
        if (::drive.isInitialized) return
        val app = context.applicationContext
        val folder = DriveFolder { refused -> DriveAccess.token(app, refused) }
        FirebaseGate.testDrive?.let { folder.address = it }
        drive = DriveBackup(app, folder) { words { FirestoreStore().held().values.sumOf { it.bytes } } }
        scope.launch { drive.moved.collect { went -> if (went) done(movedNow) } }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** What the last move left in Drive. It only counts as a backup once [DriveBackup] says the move is through. */
    @Volatile private var movedNow: Collection<BackupStore.Held> = emptyList()

    private fun done(left: Collection<BackupStore.Held>) = Prefs.setBackupDone(System.currentTimeMillis(), left.count { !it.gone }, left.sumOf { it.bytes })

    /**
     * The folder, for writing only as long as the person who's signed in now stays: its token is asked for at every step, and one person's medicines
     * must never end up in the Drive of somebody who signs in halfway.
     */
    private class OnePerson(private val folder: DriveFiles) : DriveFiles by folder {
        private val who = FirebaseGate.auth.currentUser?.uid
        private fun same() = check(who != null && FirebaseGate.auth.currentUser?.uid == who) { "Somebody else signed in meanwhile" }
        override suspend fun write(name: String, bytes: ByteArray, replaces: DriveFile?, properties: Map<String, String>): DriveFile { same(); return folder.write(name, bytes, replaces, properties) }
        override suspend fun delete(file: DriveFile) { same(); folder.delete(file) }
    }

    /** What a backup did. [needsDrive]: nothing, as Google Drive has to be allowed first. */
    class Summary(val packages: Int, val pictures: Int, val deleted: Int, val picturesWait: Boolean, val needsDrive: Boolean = false) {
        val nothing get() = packages == 0 && pictures == 0 && deleted == 0
    }

    /** Whether pictures may be sent now (the "Only on Wi-Fi" setting). */
    private fun picturesNow(context: Context): Boolean =
        !(Prefs.backupPictures.value && Prefs.backupWifiOnly.value && context.getSystemService(ConnectivityManager::class.java).isActiveNetworkMetered)

    private suspend fun mine(): List<Mine> = Meds.dao.listAll().map { p ->
        Mine(p, { PackageJson.write(p, Meds.dao.usesOf(p.id)) }) { Meds.picture(p)?.takeIf { it.exists() }?.readBytes() }
    }

    private suspend fun send(context: Context, to: BackupStore, deleted: Set<String>) =
        BackupSync.send(to, mine(), deleted, Prefs.backupPictures.value, picturesNow(context))

    /** Sends what changed since the last time, and removes what was deleted here. */
    suspend fun backUp(context: Context): Summary {
        val did = send(context)
        // Google may let the app into Drive already: a yes on another phone, or a move that was cut off. Then it moves by itself.
        if (!did.needsDrive && picturesNow(context) && drive.mayMoveQuietly()) move(context)
        return did
    }

    /** Right after Google's yes: an old backup moves, and somebody new backs up to Drive from now on. Pictures that wait for Wi-Fi hold the move back until a later backup. */
    suspend fun afterAllowed(context: Context) {
        drive.afterAllowed { if (picturesNow(context)) move(context) }
        SyncWorker.runNow(context, changed = true)
    }

    private suspend fun send(context: Context): Summary = run {
        val gone = Prefs.pendingDeletes
        val did = when (drive.find()) {
            Place.OLD -> send(context, FirestoreStore(), gone)
            Place.DRIVE -> drive.use(writing = true) { folder ->
                val to = DriveStore(OnePerson(folder))
                // Google may delete the folder when access is taken away. If this phone backed up before and finds nothing at all there now, what's still in the old
                // place goes back first: this phone may have less than the backup had. (After "Delete the backup…" there's no last backup, and it stays deleted.)
                if (Prefs.lastBackup.value > 0 && drive.state.value.oldBytes > 0 && folder.files().isEmpty()) BackupSync.copy(FirestoreStore(), to, gone, picturesNow(context))
                send(context, to, gone)
            }
            Place.NOWHERE -> return@run Summary(0, 0, 0, false, needsDrive = true)
            // Somebody else signed in, or out, meanwhile.
            Place.UNKNOWN -> return@run Summary(0, 0, 0, false)
        }
        Prefs.clearDeleted(gone)
        done(did.left)
        Summary(did.packages, did.pictures, did.deleted, did.picturesWait)
    }

    /** A package in the backup: [picture] is the one the backup has for it. */
    class Kept(val pack: MedPackage, val uses: List<Use>, val picture: String?)

    /** What a restore would bring back: [toRestore] aren't on this phone, or are newer in the backup. [total] leaves out the discarded ones, which are only history. */
    class Preview(val total: Int, val toRestore: List<Kept>)

    /** Runs [block] on wherever the backup is, or gives [none] when there isn't one yet. */
    private suspend fun <T> read(none: T, block: suspend (BackupStore) -> T): T = when (drive.find()) {
        Place.OLD -> block(FirestoreStore())
        Place.DRIVE -> drive.use { block(DriveStore(it)) }
        Place.NOWHERE, Place.UNKNOWN -> none
    }

    suspend fun preview(): Preview = run {
        read(Preview(0, emptyList())) { store ->
            val gone = Prefs.pendingDeletes
            val held = store.held().filterKeys { it !in gone }
            val local = Meds.dao.listAll().associateBy { it.id }
            Preview(held.values.count { !it.gone }, held.filter { (id, h) -> (local[id]?.updatedAt ?: -1L) < h.updatedAt }.map { (id, h) ->
                val (p, uses) = checkNotNull(PackageJson.read(store.text(id))) { "It was made by a newer version of MedicRx. Update the app first." }
                Kept(p, uses, h.picture)
            })
        }
    }

    /** Brings [preview]'s packages back with their history and pictures; returns how many. */
    suspend fun restore(preview: Preview, onProgress: (Int) -> Unit = {}): Int = run {
        read(0) { store ->
            store.held()
            preview.toRestore.forEachIndexed { i, k ->
                Meds.restored(k.pack, k.uses, k.picture?.takeIf { k.pack.image != null }?.let { fetch(store, k.pack.id, it) })
                onProgress(i + 1)
            }
            preview.toRestore.count { it.pack.gone == 0L }
        }
    }

    /** The picture [name] from the backup as a file in [Meds.pictures], or null when not all of it is there. */
    private suspend fun fetch(store: BackupStore, id: String, name: String): String? {
        val file = File(Meds.pictures, File(name).name)
        if (!file.exists()) file.writeBytes(store.picture(id, name) ?: return null)
        return file.name
    }

    /**
     * Moves the backup to Drive, once the person has allowed it: what Firestore has, then what's newer on this phone, then all of it read back and compared. Firestore
     * isn't touched. What was deleted here stays noted for the next backup, as the move may yet fail. [DriveBackup.move] holds the backup's lock all the time.
     */
    fun move(context: Context) {
        val app = context.applicationContext
        var copied: BackupSync.Copied? = null
        var old: FirestoreStore? = null
        var mine = emptyList<Mine>()
        drive.move(
            lock = mutex,
            copy = { progress ->
                moving {
                    val from = FirestoreStore().also { old = it }
                    drive.use(writing = true) { folder ->
                        val to = DriveStore(OnePerson(folder))
                        // Another phone of theirs may have finished a move meanwhile: then it's a backup, not leftovers.
                        val leftovers = folder.files().none { it.name == DriveBackup.MOVED }
                        copied = BackupSync.copy(from, to, Prefs.pendingDeletes, picturesNow(app), leftovers) { progress(it * 0.9f) }
                        // Their text as it is now: somebody may take a tablet while this goes on, and the check compares.
                        mine = mine().map { m -> m.text().let { text -> Mine(m.pack, { text }, m.picture) } }
                        BackupSync.send(to, mine, emptySet(), Prefs.backupPictures.value, picturesNow(app))
                        progress(1f)
                    }
                }
            },
            check = {
                moving {
                    drive.use { BackupSync.check(checkNotNull(old), DriveStore(it), checkNotNull(copied), mine) }
                    movedNow = drive.use { DriveStore(it).held() }.values
                }
            },
        )
    }

    /** [words] for the card that says "It wasn't moved: …. Your backup is where it was." */
    private suspend fun moving(block: suspend () -> Unit) = try {
        words(block)
    } catch (e: IllegalStateException) {
        if (e is CancellationException) throw e
        throw IOException(if (e.message.orEmpty().endsWith("?")) "there was no answer, so check that you're online" else e.message.orEmpty().trimEnd('.'), e)
    }

    /** Deletes the whole backup in Firestore, for somebody who hasn't moved it, and turns automatic backup off, or it would be back within the day. */
    suspend fun deleteAll() = run {
        Prefs.setAutoBackup(false)
        FirestoreStore().deleteAll()
        forgotten()
    }

    /** Deletes what the move left in Firestore. */
    suspend fun deleteOld() = run { FirestoreStore().deleteAll() }

    /** There is no backup any more. */
    fun forgotten() = Prefs.setBackupDone(0, 0, 0)

    /** One at a time, off the main thread, with errors in words. */
    private suspend fun <T> run(block: suspend () -> T): T = mutex.withLock { words(block) }

    private suspend fun <T> words(block: suspend () -> T): T = withContext(Dispatchers.IO) {
        try {
            block()
        } catch (e: TimeoutCancellationException) {
            throw IllegalStateException("No answer. Are you online?", e)
        } catch (e: UnknownHostException) {
            throw IllegalStateException("Couldn't reach Google Drive. Are you online?", e)
        } catch (e: ConnectException) {
            throw IllegalStateException("Couldn't reach Google Drive. Are you online?", e)
        } catch (e: SocketTimeoutException) {
            throw IllegalStateException("No answer from Google Drive. Are you online?", e)
        } catch (e: ApiException) {
            // Google's own part on the phone, asked for the token.
            throw IllegalStateException(if (e.statusCode == CommonStatusCodes.NETWORK_ERROR || e.statusCode == CommonStatusCodes.TIMEOUT) "Couldn't reach Google. Are you online?" else "Google said no (${e.statusCode}).", e)
        } catch (e: FirebaseFirestoreException) {
            throw IllegalStateException(
                when (e.code) {
                    FirebaseFirestoreException.Code.PERMISSION_DENIED -> "The Firebase project doesn't allow it yet. Its rules (firestore.rules) have to be published."
                    FirebaseFirestoreException.Code.UNAVAILABLE -> "Couldn't reach the backup. Are you online?"
                    FirebaseFirestoreException.Code.NOT_FOUND -> "The Firebase project has no Firestore database yet."
                    else -> e.message ?: e.code.name
                },
                e,
            )
        }
    }
}
