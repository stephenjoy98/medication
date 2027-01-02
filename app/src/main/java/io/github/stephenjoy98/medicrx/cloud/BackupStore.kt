package io.github.stephenjoy98.medicrx.cloud

import io.github.stephenjoy98.medicrx.store.MedPackage
import io.github.stephenjoy98.medicrx.store.PackageJson
import java.io.IOException
import java.security.MessageDigest

/**
 * A place that holds the backup: [FirestoreStore], where it was until 0.11.0, or [DriveStore], the person's own Google Drive. Packages are
 * text made by PackageJson; to a store it's only text, so what an older or a newer version of the app wrote is passed on as it is.
 */
interface BackupStore {
    /** What it has of one package: when that last changed, its [picture] (a file name, or null), and whether it's discarded and only kept for My stats. */
    class Held(val updatedAt: Long, val picture: String?, val pictureBytes: Long, private val textBytes: Long, val gone: Boolean) {
        /** About what it takes. */
        val bytes get() = textBytes + 100 + pictureBytes
    }

    /** What there is, by package id. Asked of the place itself every time: throws without a connection, as an empty answer would look like an empty backup. */
    suspend fun held(): Map<String, Held>

    /** The package [id] as text. */
    suspend fun text(id: String): String

    /** The picture [name] of package [id], or null when not all of it is there. */
    suspend fun picture(id: String, name: String): ByteArray?

    /** Whether the picture [name] there is the one with [md5]. */
    suspend fun hasPicture(id: String, name: String, md5: String): Boolean = picture(id, name)?.md5() == md5

    /** Writes the package [id], over what there is. Its picture has to be there first, so that a package never points at one that isn't. */
    suspend fun put(id: String, text: String, updatedAt: Long, picture: String?, pictureBytes: Long, gone: Boolean)
    suspend fun putPicture(id: String, name: String, bytes: ByteArray)

    /** Deletes the pictures of [id] but [keep]. */
    suspend fun dropPictures(id: String, keep: String?)

    /** Deletes the package with its pictures. Those first: stopped halfway, the package is still there to be deleted next time. */
    suspend fun delete(id: String)
}

internal fun ByteArray.md5(): String = MessageDigest.getInstance("MD5").digest(this).joinToString("") { "%02x".format(it) }

/** A package on this phone. [text] and [picture] are only read when they're sent; [picture] gives null when the file isn't there. */
class Mine(val pack: MedPackage, val text: suspend () -> String, val picture: () -> ByteArray?)

/**
 * Sending to a [BackupStore] and moving from one to another. Nothing in a backup is ever removed or replaced because this phone has less: only
 * something newer takes the place of a package, and only what the person deleted here is deleted there.
 */
object BackupSync {
    /** What [send] did, and what the backup has after it ([left]). [picturesWait]: some weren't sent, as they wait for Wi-Fi. */
    class Sent(val packages: Int, val pictures: Int, val deleted: Int, val picturesWait: Boolean, val left: Collection<BackupStore.Held>)

    /** Sends what of [mine] is newer than what [to] has, and deletes the packages in [deleted] there. Pictures go along if [pictures], and only now if [picturesNow]. */
    suspend fun send(to: BackupStore, mine: List<Mine>, deleted: Set<String>, pictures: Boolean, picturesNow: Boolean): Sent {
        val there = to.held().toMutableMap()
        var packages = 0
        var sent = 0
        var wait = false
        for (m in mine) {
            val p = m.pack
            val had = there[p.id]
            // Newer from another phone: restoring brings that here, this mustn't undo it.
            if (had != null && had.updatedAt > p.updatedAt) continue
            val changed = had == null || had.updatedAt < p.updatedAt
            val name = p.image
            val bytes = if (pictures && name != null && had?.picture != name) m.picture() else null
            if (bytes != null && !picturesNow) wait = true
            val send = bytes != null && picturesNow
            if (!changed && !send) continue
            if (send) { to.putPicture(p.id, name!!, bytes!!); sent++ }
            // Until the new picture can go, the backup keeps the one it has.
            val picture = if (send) name else had?.picture.takeIf { name != null }
            val size = if (send) bytes!!.size.toLong() else if (picture != null) had?.pictureBytes ?: 0L else 0L
            val text = m.text()
            to.put(p.id, text, p.updatedAt, picture, size, p.gone > 0)
            if (had?.picture != null && had.picture != picture) to.dropPictures(p.id, picture)
            there[p.id] = BackupStore.Held(p.updatedAt, picture, size, text.length.toLong(), p.gone > 0)
            if (changed) packages++
        }
        var removed = 0
        for (id in deleted) if (there.remove(id) != null) { to.delete(id); removed++ }
        return Sent(packages, sent, removed, wait, there.values)
    }

    /** What a [copy] put in the new place, for [check]: the pictures' MD5 by package id. */
    class Copied(val updatedAt: Map<String, Long>, val pictures: Map<String, Pair<String, String>>)

    /**
     * Copies everything [from] the old backup that [to] doesn't have as new, leaving out [deleted]; [from] isn't touched. What an earlier copy that was cut off
     * has done isn't done again. [leftovers]: what [to] holds is only from such a copy, as no move was ever finished. The old backup went on since, so what was deleted from it goes
     * from [to] too, or it would come back. [picturesNow] false (the phone isn't on Wi-Fi, and pictures wait for that) makes it fail if there are any to copy: without them the move wouldn't be whole.
     */
    suspend fun copy(from: BackupStore, to: BackupStore, deleted: Set<String>, picturesNow: Boolean, leftovers: Boolean = false, progress: (Float) -> Unit = {}): Copied {
        val all = from.held().filterKeys { it !in deleted }
        val there = to.held()
        if (leftovers) for (id in there.keys - all.keys) to.delete(id)
        val pictures = mutableMapOf<String, Pair<String, String>>()
        all.entries.forEachIndexed { i, (id, h) ->
            val has = there[id]
            // As new there, and with a picture if this one has any: then there's nothing this copy could add, only a picture it could lose.
            val whole = has != null && (has.updatedAt > h.updatedAt || (has.updatedAt == h.updatedAt && (has.picture != null || h.picture == null)))
            if (!whole) {
                val name = h.picture
                if (name != null && !picturesNow) throw IOException("your pictures wait for Wi-Fi. Connect to it, or turn off “Only on Wi-Fi”")
                val bytes = name?.let { from.picture(id, it) }
                if (bytes != null) { to.putPicture(id, name, bytes); pictures[id] = name to bytes.md5() }
                // A picture the old backup only has a part of is as good as none.
                to.put(id, from.text(id), h.updatedAt, name.takeIf { bytes != null }, bytes?.size?.toLong() ?: 0, h.gone)
                if (has?.picture != null && has.picture != name.takeIf { bytes != null }) to.dropPictures(id, name.takeIf { bytes != null })
            }
            progress((i + 1f) / all.size)
        }
        return Copied(all.mapValues { it.value.updatedAt }, pictures)
    }

    /**
     * Reads the new place back after [copy] and [send] and throws unless everything that was in the old backup, and all of [mine], is there: the same text, or something newer.
     */
    suspend fun check(from: BackupStore, to: BackupStore, copied: Copied, mine: List<Mine>) {
        fun wrong(): Nothing = throw IOException("the copy in Google Drive isn't complete")
        // Two versions of the app may write the same package a little differently.
        fun same(a: String, b: String) = a == b || PackageJson.read(a).let { it != null && it == PackageJson.read(b) }
        val there = to.held()
        for ((id, at) in copied.updatedAt) {
            val h = there[id] ?: wrong()
            if (h.updatedAt < at) wrong()
            if (h.updatedAt > at) continue
            if (!same(to.text(id), from.text(id))) wrong()
            val (name, md5) = copied.pictures[id] ?: continue
            if (h.picture == null || (h.picture == name && !to.hasPicture(id, name, md5))) wrong()
        }
        for (m in mine) {
            val h = there[m.pack.id] ?: wrong()
            if (h.updatedAt < m.pack.updatedAt) wrong()
            if (h.updatedAt == m.pack.updatedAt && m.pack.id !in copied.updatedAt && !same(to.text(m.pack.id), m.text())) wrong()
        }
    }
}
