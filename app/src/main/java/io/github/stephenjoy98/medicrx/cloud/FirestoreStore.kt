package io.github.stephenjoy98.medicrx.cloud

import com.google.android.gms.tasks.Task
import com.google.firebase.firestore.Blob
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.Source
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeout
import java.io.ByteArrayOutputStream

/**
 * The backup in Firestore, where it was until 0.11.0 and stays for everyone who hasn't moved it, under users/{uid}, which only its owner can read or write (firestore.rules):
 *  - packages/{id}: j = the package with its history (PackageJson), u = when it last changed, p = the picture the backup
 *    has for it (a file name, or null), b = that picture's size, g = true when it's discarded and only its history is kept;
 *  - files/{picture}__{n}: r = package id, f = picture, n = part, of = parts, d = up to [CHUNK] bytes.
 *
 * Pictures are in Firestore too because Cloud Storage for Firebase needs the paid plan. It belongs to whoever is signed in when it's made.
 */
class FirestoreStore : BackupStore {
    private val user = FirebaseGate.store.collection("users").document((FirebaseGate.auth.currentUser ?: error("Not signed in")).uid)
    private val packages = user.collection("packages")
    private val files = user.collection("files")
    private fun filesOf(id: String) = files.whereEqualTo("r", id)
    private var docs = mapOf<String, DocumentSnapshot>()

    /** Waits for [this], but not forever: without a connection Firestore's writes never finish. */
    private suspend fun <T> Task<T>.done(): T = withTimeout(TIMEOUT_MS) { await() }

    // Only ever what the server has: without a connection Firestore would answer from its cache, which may well be empty.
    private suspend fun Query.read(): List<DocumentSnapshot> = get(Source.SERVER).done().documents

    override suspend fun held(): Map<String, BackupStore.Held> {
        docs = packages.read().associateBy { it.id }
        return docs.mapValues { (_, d) -> BackupStore.Held(d.getLong("u") ?: 0L, d.getString("p"), d.getLong("b") ?: 0L, d.getString("j")?.length?.toLong() ?: 0L, d.getBoolean("g") == true) }
    }

    override suspend fun text(id: String): String = docs.getValue(id).getString("j").orEmpty()

    override suspend fun picture(id: String, name: String): ByteArray? {
        val parts = filesOf(id).read().filter { it.getString("f") == name }.sortedBy { it.getLong("n") ?: 0 }
        if (parts.isEmpty() || parts.size.toLong() != parts[0].getLong("of")) return null
        val out = ByteArrayOutputStream()
        parts.forEach { p -> p.getBlob("d")?.let { out.write(it.toBytes()) } }
        return out.toByteArray()
    }

    override suspend fun put(id: String, text: String, updatedAt: Long, picture: String?, pictureBytes: Long, gone: Boolean) {
        packages.document(id).set(mapOf("j" to text, "u" to updatedAt, "p" to picture, "b" to pictureBytes) + (if (gone) mapOf("g" to true) else emptyMap())).done()
    }

    override suspend fun putPicture(id: String, name: String, bytes: ByteArray) {
        val parts = maxOf(1, (bytes.size + CHUNK - 1) / CHUNK)
        for (n in 0 until parts) {
            val part = bytes.copyOfRange(n * CHUNK, minOf(bytes.size, (n + 1) * CHUNK))
            files.document("${name}__$n").set(mapOf("r" to id, "f" to name, "n" to n, "of" to parts, "d" to Blob.fromBytes(part))).done()
        }
    }

    override suspend fun dropPictures(id: String, keep: String?) = filesOf(id).read().filter { it.getString("f") != keep }.forEach { it.reference.delete().done() }

    override suspend fun delete(id: String) {
        dropPictures(id, null)
        packages.document(id).delete().done()
    }

    /** Deletes the backup, and nothing else of this person's: usernames and the shared product list are elsewhere. */
    suspend fun deleteAll() {
        for (d in packages.read()) delete(d.id)
        // Pictures whose package never made it. A few at a time, as they come with their contents.
        while (true) {
            val some = files.limit(20).read().ifEmpty { break }
            some.forEach { it.reference.delete().done() }
        }
    }

    private companion object {
        const val CHUNK = 900_000 // Firestore documents can be at most 1 MiB
        const val TIMEOUT_MS = 60_000L
    }
}
