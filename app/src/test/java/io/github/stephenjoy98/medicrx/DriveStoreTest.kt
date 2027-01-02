package io.github.stephenjoy98.medicrx

import io.github.stephenjoy98.common.drive.DriveFile
import io.github.stephenjoy98.common.drive.DriveFiles
import io.github.stephenjoy98.medicrx.cloud.BackupStore
import io.github.stephenjoy98.medicrx.cloud.BackupSync
import io.github.stephenjoy98.medicrx.cloud.DriveStore
import io.github.stephenjoy98.medicrx.cloud.Mine
import io.github.stephenjoy98.medicrx.cloud.md5
import io.github.stephenjoy98.medicrx.store.Ingredient
import io.github.stephenjoy98.medicrx.store.MedPackage
import io.github.stephenjoy98.medicrx.store.PackageJson
import io.github.stephenjoy98.medicrx.store.Use
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

/** The backup in Google Drive and the move there, with both places made up in memory. */
class DriveStoreTest {
    /** Google Drive's folder. [stopAfter]: so many writes, then no connection. */
    private class Folder : DriveFiles {
        val all = linkedMapOf<String, Pair<DriveFile, ByteArray>>()
        var stopAfter = Int.MAX_VALUE
        var spoil = false
        private var n = 0
        val names get() = all.values.map { it.first.name }.sorted()
        override suspend fun files() = all.values.map { it.first }.sortedByDescending { it.modified }
        override suspend fun read(file: DriveFile) = all.getValue(file.id).second
        override suspend fun delete(file: DriveFile) { all.remove(file.id) }
        override suspend fun write(name: String, bytes: ByteArray, replaces: DriveFile?, properties: Map<String, String>): DriveFile {
            if (stopAfter-- <= 0) throw IOException("offline")
            val kept = if (spoil) bytes.dropLast(1).toByteArray() else bytes
            val f = DriveFile(replaces?.id ?: "f${++n}", name, kept.size.toLong(), kept.md5(), "%09d".format(++n), all[replaces?.id]?.first?.properties.orEmpty() + properties) // As Drive does it.
            all[f.id] = f to kept
            return f
        }
    }

    /** The old place. */
    private class Old : BackupStore {
        class One(val text: String, val at: Long, val picture: String?, val gone: Boolean)
        val packages = linkedMapOf<String, One>()
        val pictures = mutableMapOf<String, ByteArray>()
        override suspend fun held() = packages.mapValues { (_, p) -> BackupStore.Held(p.at, p.picture, 0, p.text.length.toLong(), p.gone) }
        override suspend fun text(id: String) = packages.getValue(id).text
        override suspend fun picture(id: String, name: String) = pictures[name]
        override suspend fun put(id: String, text: String, updatedAt: Long, picture: String?, pictureBytes: Long, gone: Boolean) = fail("the old backup stays as it is")
        override suspend fun putPicture(id: String, name: String, bytes: ByteArray) = fail("the old backup stays as it is")
        override suspend fun dropPictures(id: String, keep: String?) = fail("the old backup stays as it is")
        override suspend fun delete(id: String) = fail("the old backup stays as it is")
        fun add(p: MedPackage, picture: String? = p.image, text: String = PackageJson.write(p, emptyList())) { packages[p.id] = One(text, p.updatedAt, picture, p.gone > 0) }
    }

    private fun pack(id: String, at: Long = 1, image: String? = null, gone: Long = 0) = MedPackage(
        id = id, name = "Pepcid", ingredients = listOf(Ingredient("Famotidine", "20 mg")), din = "02273357", upc = "062600388926", image = image,
        size = 80.0, left = 52.0, unit = "tablets", expiry = "2028-09-30", lot = "K23A17", lowAt = 10.0, notes = "For the evening", createdAt = 1, updatedAt = at, gone = gone,
    )
    private val photo = byteArrayOf(1, 2, 3)
    private fun mine(p: MedPackage, uses: List<Use> = emptyList(), picture: ByteArray? = photo.takeIf { p.image != null }) = Mine(p, { PackageJson.write(p, uses) }, { picture })

    private val folder = Folder()
    private suspend fun send(vararg mine: Mine, deleted: Set<String> = emptySet(), pictures: Boolean = true, now: Boolean = true) =
        BackupSync.send(DriveStore(folder), mine.toList(), deleted, pictures, now)
    private suspend fun move(from: Old, vararg mine: Mine, deleted: Set<String> = emptySet(), now: Boolean = true) {
        val copied = BackupSync.copy(from, DriveStore(folder), deleted, now)
        BackupSync.send(DriveStore(folder), mine.toList(), emptySet(), true, now)
        BackupSync.check(from, DriveStore(folder), copied, mine.toList())
    }
    private suspend fun held() = DriveStore(folder).held()
    private suspend fun wrong(block: suspend () -> Unit): String {
        try { block() } catch (e: IOException) { return e.message.orEmpty() }
        throw AssertionError("it went through")
    }

    @Test fun `a package comes back with its history and picture`() = runBlocking {
        val p = pack("a", 5, "a-1.jpg")
        val uses = listOf(Use(packageId = "a", amount = 2.0, at = 3))
        val did = send(mine(p, uses))
        assertEquals(1 to 1, did.packages to did.pictures)
        val store = DriveStore(folder)
        val h = store.held().getValue("a")
        assertEquals(p to uses, PackageJson.read(store.text("a")))
        assertArrayEquals(photo, store.picture("a", h.picture!!))
        assertEquals(0, send(mine(p, uses)).run { packages + pictures + deleted })
    }

    @Test fun `nothing about a medicine is outside the files`() = runBlocking {
        send(mine(pack("a", 5, "a-1.jpg")), mine(pack("b", 6, gone = 7)))
        val outside = folder.all.values.joinToString { (f, _) -> "${f.name} ${f.properties}" }
        for (secret in listOf("Pepcid", "Famotidine", "02273357", "062600388926", "evening", "K23A17", "2028", "tablets", "80", "52")) assertFalse(secret, secret in outside)
        assertEquals(setOf("u", "p", "g", "r"), folder.all.values.flatMap { it.first.properties.keys }.toSet())
    }

    @Test fun `a phone with less takes nothing from the backup`() = runBlocking {
        send(mine(pack("a", 5, "a-1.jpg")), mine(pack("b", 5)))
        val before = folder.all.toMap()
        send()
        // An older one, without its picture.
        send(mine(pack("a", 4)))
        assertEquals(before, folder.all)
    }

    @Test fun `only what was deleted here goes, with its picture`() = runBlocking {
        send(mine(pack("a", 5, "a-1.jpg")), mine(pack("b", 5, "b-1.jpg")))
        assertEquals(1, send(deleted = setOf("a", "never there")).deleted)
        assertEquals(listOf("package-b.json", "picture-b-1.jpg"), folder.names)
    }

    @Test fun `a new picture takes the old one's place, when it may be sent`() = runBlocking {
        send(mine(pack("a", 5, "a-1.jpg")))
        assertTrue(send(mine(pack("a", 6, "a-2.jpg")), now = false).picturesWait)
        assertEquals(listOf("package-a.json", "picture-a-1.jpg"), folder.names)
        send(mine(pack("a", 6, "a-2.jpg")))
        assertEquals(listOf("package-a.json", "picture-a-2.jpg"), folder.names)
        send(mine(pack("a", 7)))
        assertEquals(listOf("package-a.json"), folder.names)
    }

    @Test fun `one that was discarded and is back counts again`() = runBlocking {
        send(mine(pack("a", 5, "a-1.jpg", gone = 4)))
        send(mine(pack("a", 6)))
        assertEquals(false to null, held().getValue("a").run { gone to picture })
    }

    @Test fun `of two files with one name the newest counts, and the other goes`() = runBlocking {
        send(mine(pack("a", 9)))
        folder.write("package-a.json", PackageJson.write(pack("a", 5), emptyList()).toByteArray(), null, mapOf("u" to "5"))
        assertEquals(9L, held().getValue("a").updatedAt)
        send(mine(pack("a", 10)))
        assertEquals(listOf("package-a.json"), folder.names)
    }

    @Test fun `files that aren't ours are left alone`() = runBlocking {
        folder.write("moved", byteArrayOf(1)); folder.write("something", byteArrayOf(1)); folder.write("settings.json", byteArrayOf(1))
        assertTrue(held().isEmpty())
        send(mine(pack("a")), deleted = setOf("x"))
        assertEquals(listOf("moved", "package-a.json", "settings.json", "something"), folder.names)
    }

    @Test fun `one from a newer app is never written over`() = runBlocking {
        folder.write("package-a.json", "{\"new\": true}".toByteArray())
        send(mine(pack("a", 99)))
        assertEquals("{\"new\": true}", DriveStore(folder).run { held(); text("a") })
    }

    @Test fun `a picture that's gone from Drive is sent again`() = runBlocking {
        send(mine(pack("a", 5, "a-1.jpg")))
        folder.all.values.removeIf { it.first.name.startsWith("picture-") }
        assertEquals(0 to 1, send(mine(pack("a", 5, "a-1.jpg"))).run { packages to pictures })
    }

    // ---- The move ----

    /** As MedicRx wrote them before database version 4: no codes, other names, discarding or times. */
    private val ancient = """{"id":"old","name":"Tylenol","ingredients":[{"name":"Acetaminophen","strength":"500 mg"}],"din":"","upc":"","size":100,"left":40,
        "unit":"tablets","expiry":"2027-05-31","lot":"","lowAt":10,"notes":"","createdAt":1,"updatedAt":3,"uses":[{"amount":60,"at":2}]}"""

    @Test fun `everything moves, also what this phone doesn't have, and the oldest still restore`() = runBlocking {
        val old = Old()
        old.add(pack("a", 5, "a-1.jpg")); old.pictures["a-1.jpg"] = photo
        old.add(pack("old", 3), text = ancient)
        old.add(pack("g", 4, gone = 9))
        move(old) // A phone with nothing on it.
        assertEquals(setOf("a", "old", "g"), held().keys)
        assertTrue(held().getValue("g").gone)
        val store = DriveStore(folder).also { it.held() }
        assertEquals(ancient, store.text("old"))
        val (p, uses) = PackageJson.read(store.text("old"))!!
        assertEquals("Tylenol" to 60.0, p.name to uses.single().amount)
        assertArrayEquals(photo, store.picture("a", "a-1.jpg"))
    }

    @Test fun `the newer of the phone's and the backup's goes`() = runBlocking {
        val old = Old()
        old.add(pack("a", 5)); old.add(pack("b", 9))
        move(old, mine(pack("a", 7)), mine(pack("b", 2)), mine(pack("c", 1)))
        assertEquals(mapOf("a" to 7L, "b" to 9L, "c" to 1L), held().mapValues { it.value.updatedAt })
    }

    @Test fun `what was deleted here doesn't move`() = runBlocking {
        val old = Old()
        old.add(pack("a")); old.add(pack("b"))
        move(old, deleted = setOf("a"))
        assertEquals(setOf("b"), held().keys)
    }

    @Test fun `a move that was cut off goes on`() = runBlocking {
        val old = Old()
        for (id in listOf("a", "b", "c")) { old.add(pack(id, 5, "$id-1.jpg")); old.pictures["$id-1.jpg"] = photo }
        folder.stopAfter = 3
        assertEquals("offline", wrong { move(old) })
        folder.stopAfter = 4 // The picture and package that are there aren't sent again; b's picture is.
        move(old)
        assertEquals(6, folder.all.size)
    }

    @Test fun `what was deleted or changed after a move that failed doesn't come back with the next`() = runBlocking {
        val old = Old()
        old.add(pack("a", 5, "a-1.jpg")); old.pictures["a-1.jpg"] = photo
        old.add(pack("b", 5)); old.add(pack("c", 5))
        folder.stopAfter = 3 // c isn't there yet.
        wrong { move(old) }
        // Backups went on in the old place meanwhile.
        old.packages.remove("a"); old.add(pack("b", 8))
        folder.stopAfter = Int.MAX_VALUE
        val copied = BackupSync.copy(old, DriveStore(folder), emptySet(), true, leftovers = true)
        BackupSync.check(old, DriveStore(folder), copied, emptyList())
        assertEquals(mapOf("b" to 8L, "c" to 5L), held().mapValues { it.value.updatedAt })
        assertEquals(listOf("package-b.json", "package-c.json"), folder.names)
    }

    @Test fun `what another phone has moved meanwhile stays`() = runBlocking {
        send(mine(pack("theirs", 5)))
        val old = Old()
        old.add(pack("a", 5))
        move(old)
        assertEquals(setOf("a", "theirs"), held().keys)
    }

    @Test fun `in an empty folder everything is written again`() = runBlocking {
        val all = arrayOf(mine(pack("a", 5, "a-1.jpg")), mine(pack("b", 5)))
        send(*all)
        folder.all.clear() // Deleted, by them or by Google, or somebody else's Drive.
        assertEquals(2 to 1, send(*all).run { packages to pictures })
    }

    @Test fun `it never takes away a picture that's in Drive already`() = runBlocking {
        send(mine(pack("a", 5, "a-1.jpg")))
        val old = Old()
        old.add(pack("a", 5, "a-1.jpg"), picture = null)
        move(old)
        assertEquals("a-1.jpg", held().getValue("a").picture)
    }

    @Test fun `written again by this version, an old package still counts as the same`() = runBlocking {
        val old = Old()
        old.add(pack("old", 3), picture = null, text = ancient)
        val p = PackageJson.read(ancient)!!.let { (p, u) -> p.copy(image = "old-1.jpg") to u }
        // The phone adds the picture the backup lacked, so the package is written again.
        val was = ancient.replace("\"lot\"", "\"image\":\"old-1.jpg\",\"lot\"")
        old.add(pack("old", 3), picture = null, text = was)
        move(old, mine(p.first, p.second))
        assertEquals("old-1.jpg", held().getValue("old").picture)
    }

    @Test fun `a picture the old backup has only half of doesn't stop it`() = runBlocking {
        val old = Old()
        old.add(pack("a", 5, "a-1.jpg"))
        move(old)
        assertNull(held().getValue("a").picture)
    }

    @Test fun `pictures that wait for Wi-Fi stop it, as it wouldn't be whole`() = runBlocking {
        val old = Old()
        old.add(pack("a", 5, "a-1.jpg")); old.pictures["a-1.jpg"] = photo
        assertTrue("Wi-Fi" in wrong { move(old, now = false) })
        old.add(pack("a", 5))
        move(old, now = false)
    }

    @Test fun `a copy that isn't the same fails the check`() = runBlocking {
        val old = Old()
        old.add(pack("a", 5, "a-1.jpg")); old.pictures["a-1.jpg"] = photo
        folder.spoil = true
        assertEquals("the copy in Google Drive isn't complete", wrong { move(old) })
        val whole = Folder()
        val copied = BackupSync.copy(old, DriveStore(whole), emptySet(), true)
        whole.all.values.removeIf { it.first.name.startsWith("picture-") }
        assertEquals("the copy in Google Drive isn't complete", wrong { BackupSync.check(old, DriveStore(whole), copied, emptyList()) })
    }
}
