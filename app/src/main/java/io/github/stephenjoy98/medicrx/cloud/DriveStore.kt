package io.github.stephenjoy98.medicrx.cloud

import io.github.stephenjoy98.common.drive.DriveBackup
import io.github.stephenjoy98.common.drive.DriveFile
import io.github.stephenjoy98.common.drive.DriveFiles
import io.github.stephenjoy98.medicrx.store.PackageJson

/**
 * The backup in the app's hidden folder in the person's own Google Drive ([drive]):
 *  - "package-<id>.json": a package with its history ([PackageJson]); properties u = when it last changed, p = its picture ("" for none), g = "1" when it's discarded, else "0";
 *  - "picture-<name>": a picture; property r = the package it belongs to.
 *
 * Somebody's medicines are health information: names, barcodes, notes and counts are only ever inside the files. The ids and picture names outside
 * are random ones. [DriveBackup.MOVED] and files with other names are left alone. Drive can hold two files with one name (two phones writing
 * at the same time): the newest counts, and the others go the next time it's written.
 */
class DriveStore(private val drive: DriveFiles) : BackupStore {
    private class Packed(val file: DriveFile, val updatedAt: Long)

    private val packages = mutableMapOf<String, List<Packed>>() // The newest first.
    private val pictures = mutableMapOf<String, List<DriveFile>>() // By file name.

    override suspend fun held(): Map<String, BackupStore.Held> {
        val files = drive.files()
        pictures.clear(); packages.clear()
        pictures += files.filter { it.name.startsWith(PICTURE) }.groupBy { it.name }
        for ((name, same) in files.filter { it.name.startsWith(PACKAGE) && it.name.endsWith(SUFFIX) }.groupBy { it.name }) {
            packages[name.removePrefix(PACKAGE).removeSuffix(SUFFIX)] = same.map { Packed(it, changed(it)) }.sortedWith(compareByDescending<Packed> { it.updatedAt }.thenByDescending { it.file.modified })
        }
        return packages.mapValues { (_, all) ->
            val f = all.first().file
            // One that Google or another phone has deleted counts as none, so that it's sent again.
            val picture = f.properties["p"]?.ifEmpty { null }?.let { pictures[PICTURE + it]?.firstOrNull() }
            BackupStore.Held(all.first().updatedAt, picture?.name?.removePrefix(PICTURE), picture?.bytes ?: 0, f.bytes, f.properties["g"] == "1")
        }
    }

    /** Without its property, from what's inside; one that can't be read was made by a newer version and is never written over. */
    private suspend fun changed(f: DriveFile): Long =
        f.properties["u"]?.toLongOrNull() ?: PackageJson.read(drive.read(f).decodeToString())?.first?.updatedAt ?: Long.MAX_VALUE

    override suspend fun text(id: String): String = drive.read(packages.getValue(id).first().file).decodeToString()

    override suspend fun picture(id: String, name: String): ByteArray? = pictures[PICTURE + name]?.firstOrNull()?.let { drive.read(it) }

    // Drive works this out from what it has, so the picture needn't come down again.
    override suspend fun hasPicture(id: String, name: String, md5: String): Boolean {
        val f = pictures[PICTURE + name]?.firstOrNull() ?: return false
        return (f.md5 ?: drive.read(f).md5()) == md5
    }

    override suspend fun put(id: String, text: String, updatedAt: Long, picture: String?, pictureBytes: Long, gone: Boolean) {
        val had = packages[id].orEmpty()
        // All of them every time: Drive keeps what a change leaves out.
        val about = mapOf("u" to "$updatedAt", "p" to picture.orEmpty(), "g" to if (gone) "1" else "0")
        val written = drive.write(PACKAGE + id + SUFFIX, text.toByteArray(), had.firstOrNull()?.file, about)
        packages[id] = listOf(Packed(written, updatedAt))
        had.drop(1).forEach { drive.delete(it.file) }
    }

    override suspend fun putPicture(id: String, name: String, bytes: ByteArray) {
        val had = pictures[PICTURE + name].orEmpty()
        pictures[PICTURE + name] = listOf(drive.write(PICTURE + name, bytes, had.firstOrNull(), mapOf("r" to id)))
        had.drop(1).forEach { drive.delete(it) }
    }

    override suspend fun dropPictures(id: String, keep: String?) {
        for ((name, files) in pictures.toMap()) if (name != keep?.let { PICTURE + it } && files.any { it.properties["r"] == id }) {
            files.forEach { drive.delete(it) }
            pictures.remove(name)
        }
    }

    override suspend fun delete(id: String) {
        dropPictures(id, null)
        packages.remove(id)?.forEach { drive.delete(it.file) }
    }

    private companion object {
        const val PACKAGE = "package-"
        const val PICTURE = "picture-"
        const val SUFFIX = ".json"
    }
}
