package app.vesper.data

import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.vesper.NotebookApp
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import kotlin.random.Random

/** Runs on the JVM (Robolectric), never touches a device. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BackupTest {
    private val app = ApplicationProvider.getApplicationContext<NotebookApp>()
    private val shrine = File(app.filesDir, "shrine")
    private val photo = Random(7).nextBytes(3_000)

    @get:Rule
    val helper = migrationTestHelper()

    private data class Snapshot(
        val notes: List<Note>, val lit: List<Task>, val snuffed: List<Task>, val lobes: List<Lobe>,
        val ideas: List<Idea>,
    )

    private suspend fun AppDatabase.snapshot() = Snapshot(
        syncDao().notes(), litTasks(), snuffedTasks(), brainDao().observeLobes().first(), brainDao().observeIdeas().first(),
    )

    private suspend fun seed() {
        val db = app.db
        db.noteDao().insert(Note(title = "Dream log", content = "flew over the sea", updatedAt = 1700000000000, position = 7))
        db.syncDao().insert(Task(text = "buy candles"))
        db.snuffTask(db.syncDao().insert(Task(text = "light the lamp")), 1700000003000)
        val lobe = db.brainDao().insertLobe(Lobe(name = "Work", colorIndex = 2, slot = 0))
        db.brainDao().insertIdea(Idea(lobeId = lobe, title = "Idea", body = "body text", noteId = 1, updatedAt = 1700000001000))
    }

    private fun reopen() = Room.databaseBuilder(app, AppDatabase::class.java, NotebookApp.DB_NAME).addMigrations(*ALL_MIGRATIONS).build()

    private fun zip(name: String, entries: Map<String, ByteArray>): Uri {
        val f = File(app.cacheDir, name)
        ZipOutputStream(f.outputStream()).use { z -> entries.forEach { (k, v) -> z.putNextEntry(ZipEntry(k)); z.write(v); z.closeEntry() } }
        return Uri.fromFile(f)
    }

    private fun manifest(dbVersion: Int) = """{"app":"vesper","format":1,"dbVersion":$dbVersion,"createdAt":1,"appVersion":"t"}""".toByteArray()

    @Test
    fun roundTripRestoresEverything(): Unit = runBlocking {
        seed()
        val before = app.db.snapshot()
        assertEquals(1, before.snuffed.size)
        val file = File(app.cacheDir, "vesper.zip")
        writeBackup(app, Uri.fromFile(file))
        assertNotNull(app.lastBackupAt.value)
        assertEquals(setOf("manifest.json", "database.db"), ZipFile(file).use { z -> z.entries().toList().map { it.name }.toSet() })

        // change everything after the backup
        app.db.deleteNote(1)
        app.db.noteDao().insert(Note(title = "later", content = "x"))
        app.db.snuffTask(2, null)
        app.db.deleteLobe(1)

        var swaps = 0
        restoreBackup(app, Uri.fromFile(file)) { swaps++; assertTrue(app.db.isOpen) }
        assertEquals(1, swaps)

        val db = reopen()
        try { assertEquals(before, db.snapshot()) } finally { db.close() }
        assertFalse(shrine.exists())
        assertFalse(File(app.noBackupFilesDir, "restore-staging").exists())

        // the safety copy holds the data as it was right before the restore
        val safety = File(app.noBackupFilesDir, "before-restore.zip")
        assertTrue(ZipFile(safety).use { it.getEntry("database.db") != null })
    }

    /** The Bible canvas is in the database file, so a kept copy carries its cards and links and a restore brings them back. */
    @Test
    fun bibleCardsAndLinksSurviveARestore(): Unit = runBlocking {
        val dao = app.db.bibleDao()
        val abraham = BibleCard(name = "Abraham", note = "father of many", x = 10f, y = -4.5f)
        val isaac = BibleCard(name = "Isaac", kind = BIBLE_THING, x = 80f, y = 60f, locked = true)
        dao.insertCard(abraham); dao.insertCard(isaac)
        dao.insertLink(BibleLink(fromUid = isaac.uid, toUid = abraham.uid, label = "son"))
        val cards = dao.observeCards().first(); val links = dao.observeLinks().first()
        val file = File(app.cacheDir, "bible.zip")
        writeBackup(app, Uri.fromFile(file))

        dao.deleteLinksOf(isaac.uid); dao.deleteCardRow(cards.single { it.uid == isaac.uid }.id)
        dao.renameCard(cards.single { it.uid == abraham.uid }.id, "Abram")
        restoreBackup(app, Uri.fromFile(file))

        val db = reopen()
        try {
            assertEquals(cards, db.bibleDao().observeCards().first())
            assertEquals(links, db.bibleDao().observeLinks().first())
        } finally { db.close() }
    }

    /** A copy kept before the Bible (v11) restores, migrates and has empty, working Bible tables. */
    @Test
    fun restoresAndMigratesV11Backup(): Unit = runBlocking {
        helper.createDatabase("old11.db", 11).apply {
            execSQL("INSERT INTO notes (id, title, content, updatedAt, position, uid, syncAt) VALUES (1, 'Dream log', 'x', 1700000000000, 0, 'notes-1', 1)")
            execSQL("INSERT INTO goals (id, name, position, createdAt, updatedAt, uid, syncAt) VALUES (1, 'Panduri', 0, 1, 1, 'g1', 2)")
            close()
        }
        seed()
        restoreBackup(app, zip("old11.zip", mapOf("manifest.json" to manifest(11), "database.db" to app.getDatabasePath("old11.db").readBytes())))
        val db = reopen()
        try {
            assertEquals(listOf("Panduri"), db.learnDao().observeGoals().first().map { it.name })
            assertEquals(emptyList<BibleCard>(), db.bibleDao().observeCards().first())
            db.bibleDao().insertCard(BibleCard(name = "Noah", x = 0f, y = 0f))
            assertEquals(listOf("Noah"), db.bibleDao().observeCards().first().map { it.name })
        } finally { db.close() }
    }

    @Test
    fun restoresAndMigratesV4Backup() = restoresAndMigratesOldVersionBackup(4)

    @Test
    fun restoresAndMigratesV8Backup() = restoresAndMigratesOldVersionBackup(8)

    @Test
    fun restoresAndMigratesV9Backup(): Unit = runBlocking {
        helper.createDatabase("old9.db", 9).apply {
            execSQL("INSERT INTO notes (id, title, content, updatedAt, position, uid, syncAt) VALUES (1, 'Dream log', 'x', 1700000000000, 0, 'notes-1', 1)")
            execSQL("INSERT INTO lobes (id, name, colorIndex, slot, uid, syncAt) VALUES (1, 'Work', 2, 0, 'lobes-1', 2)")
            execSQL("INSERT INTO ideas (id, lobeId, title, body, noteId, updatedAt, uid, syncAt) VALUES (1, 1, 'Idea', 'body', 1, 1700000001000, 'ideas-1', 3)")
            close()
        }
        seed()
        restoreBackup(app, zip("old9.zip", mapOf("manifest.json" to manifest(9), "database.db" to app.getDatabasePath("old9.db").readBytes())))
        val db = reopen()
        try {
            val idea = db.brainDao().observeIdeas().first().single()
            assertEquals(listOf("Idea", "body", "ideas-1"), listOf(idea.title, idea.body, idea.uid))
            assertEquals(1L, idea.noteId)
            assertEquals(null, idea.branchId)
            assertEquals(false, idea.done)
            assertEquals(emptyList<Branch>(), db.brainDao().observeBranches().first())
        } finally { db.close() }
    }

    private fun restoresAndMigratesOldVersionBackup(version: Int): Unit = runBlocking {
        helper.createDatabase("old.db", version).apply {
            if (version < 6) execSQL("INSERT INTO notes (id, title, content, updatedAt) VALUES (1, 'Dream log', 'flew over the sea', 1700000000000)")
            else execSQL("INSERT INTO notes (id, title, content, updatedAt, position) VALUES (1, 'Dream log', 'flew over the sea', 1700000000000, 0)")
            execSQL("INSERT INTO tasks (id, text) VALUES (1, 'buy candles')")
            execSQL("INSERT INTO lobes (id, name, colorIndex, slot) VALUES (1, 'Work', 2, 0)")
            execSQL("INSERT INTO plans (day, text, done, createdAt) VALUES (20000, 'plan', 0, 1)")
            close()
        }
        seed() // live data that the restore replaces
        val uri = zip("old.zip", mapOf("manifest.json" to manifest(version), "database.db" to app.getDatabasePath("old.db").readBytes()))

        restoreBackup(app, uri)

        val db = reopen()
        try {
            val s = db.snapshot()
            assertEquals(listOf("Dream log"), s.notes.map { it.title })
            assertEquals(listOf(Triple(1L, "buy candles", null)), s.lit.map { Triple(it.id, it.text, it.snuffedAt) })
            // deterministic uids, so restoring this backup again can never duplicate rows on sync
            assertEquals(listOf("notes-1"), s.notes.map { it.uid })
            assertEquals(listOf("tasks-1"), s.lit.map { it.uid })
            assertEquals(listOf("lobes-1"), s.lobes.map { it.uid })
            assertEquals(emptyList<Task>(), s.snuffed)
            assertEquals(listOf("Work"), s.lobes.map { it.name })
            // plans and day focus had no screen left: v18 drops them
            db.openHelper.readableDatabase.query("SELECT name FROM sqlite_master WHERE name IN ('plans', 'day_focus', 'steps')").use { assertEquals(0, it.count) }
        } finally { db.close() }
    }

    private suspend fun assertRejected(uri: Uri, message: String) {
        try {
            restoreBackup(app, uri) { fail("a refused backup must never reach the swap") }; fail("restore should have been refused")
        } catch (e: BackupException) {
            assertEquals(message, e.message)
            assertFalse(e.restartNeeded)
        }
        assertEquals("Dream log", app.db.note(1)!!.title) // live DB still open and untouched
        assertEquals(1, app.db.snuffedTasks().size)
        assertFalse(File(app.noBackupFilesDir, "before-restore.zip").exists())
    }

    /** A backup from before 3.5.8 carries shrine/ photos: it restores, the photos are skipped, and its posts table is dropped by the migration. */
    @Test
    fun oldBackupWithGrimoirePhotosRestoresAndWritesNoShrineDir(): Unit = runBlocking {
        helper.createDatabase("old15.db", 15).apply {
            execSQL("INSERT INTO notes (id, title, content, updatedAt, position, uid, syncAt) VALUES (1, 'Dream log', 'x', 1700000000000, 0, 'notes-1', 1)")
            execSQL("INSERT INTO posts (id, text, imagePath, videoPath, createdAt) VALUES (1, 'hello', 'p.jpg', NULL, 1700000002000)")
            close()
        }
        seed()
        restoreBackup(app, zip("old15.zip", mapOf(
            "manifest.json" to manifest(15), "database.db" to app.getDatabasePath("old15.db").readBytes(),
            "shrine/" to ByteArray(0), "shrine/p.jpg" to photo,
        )))
        val db = reopen()
        try {
            assertEquals(listOf("Dream log"), db.syncDao().notes().map { it.title })
            db.openHelper.readableDatabase.query("SELECT name FROM sqlite_master WHERE name = 'posts'").use { assertEquals(0, it.count) }
        } finally { db.close() }
        assertFalse(shrine.exists())
        assertFalse(File(app.noBackupFilesDir, "restore-staging").exists())
    }

    @Test
    fun rejectsBadFilesAndLeavesDataUntouched(): Unit = runBlocking {
        seed()
        val good = File(app.cacheDir, "good.zip")
        writeBackup(app, Uri.fromFile(good))
        val dbBytes = ZipFile(good).use { z -> z.getInputStream(z.getEntry("database.db")).readBytes() }

        val random = File(app.cacheDir, "random.bin").apply { writeBytes(Random(1).nextBytes(5000)) }
        assertRejected(Uri.fromFile(random), "this isn't a vesper backup.")
        assertRejected(zip("nomanifest.zip", mapOf("database.db" to dbBytes)), "this isn't a vesper backup.")
        assertRejected(zip("newer.zip", mapOf("manifest.json" to manifest(DB_VERSION + 1), "database.db" to dbBytes)), "this backup is from a newer vesper.")
        assertRejected(zip("evil.zip", mapOf("manifest.json" to manifest(DB_VERSION), "database.db" to dbBytes, "../evil" to byteArrayOf(1))), "this isn't a vesper backup.")
        assertFalse(File(app.noBackupFilesDir, "evil").exists()) // where ../evil would have landed
        assertRejected(zip("garbage.zip", mapOf("manifest.json" to manifest(DB_VERSION), "database.db" to Random(2).nextBytes(8192))), "this backup is damaged.")
    }
}
