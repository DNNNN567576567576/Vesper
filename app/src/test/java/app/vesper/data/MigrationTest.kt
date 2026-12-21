package app.vesper.data

import android.content.Context
import android.database.sqlite.SQLiteConstraintException
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Runs on the JVM (Robolectric), never touches a device. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MigrationTest {
    private val name = "migration-test.db"

    @get:Rule
    val helper = migrationTestHelper()

    private fun SupportSQLiteDatabase.insertNote() {
        execSQL("INSERT INTO notes (id, title, content, updatedAt) VALUES (1, 'Dream log', 'flew over the sea', 1700000000000)")
        execSQL("INSERT INTO tasks (id, text) VALUES (1, 'buy candles')")
    }

    private fun SupportSQLiteDatabase.assertNoteAndTask() {
        query("SELECT title, content, updatedAt FROM notes WHERE id = 1").use {
            assertEquals(1, it.count); it.moveToFirst()
            assertEquals("Dream log", it.getString(0))
            assertEquals("flew over the sea", it.getString(1))
            assertEquals(1700000000000, it.getLong(2))
        }
        query("SELECT text FROM tasks WHERE id = 1").use {
            assertEquals(1, it.count); it.moveToFirst()
            assertEquals("buy candles", it.getString(0))
        }
    }

    private fun SupportSQLiteDatabase.insertBrain() {
        execSQL("INSERT INTO lobes (id, name, colorIndex, slot) VALUES (1, 'Work', 2, 0)")
        execSQL("INSERT INTO ideas (id, lobeId, title, body, noteId, updatedAt) VALUES (1, 1, 'Idea', 'body text', 1, 1700000001000)")
    }

    private fun SupportSQLiteDatabase.assertBrain() {
        query("SELECT name, colorIndex, slot FROM lobes WHERE id = 1").use {
            assertEquals(1, it.count); it.moveToFirst()
            assertEquals("Work", it.getString(0)); assertEquals(2, it.getInt(1)); assertEquals(0, it.getInt(2))
        }
        query("SELECT lobeId, title, body, noteId, updatedAt FROM ideas WHERE id = 1").use {
            assertEquals(1, it.count); it.moveToFirst()
            assertEquals(1, it.getLong(0)); assertEquals("Idea", it.getString(1)); assertEquals("body text", it.getString(2))
            assertEquals(1, it.getLong(3)); assertEquals(1700000001000, it.getLong(4))
        }
    }

    private fun SupportSQLiteDatabase.assertIndexes(vararg names: String) {
        val have = query("SELECT name FROM sqlite_master WHERE type = 'index'").use { c -> generateSequence { if (c.moveToNext()) c.getString(0) else null }.toSet() }
        assertEquals(emptySet<String>(), names.toSet() - have)
    }

    private fun SupportSQLiteDatabase.insertPost() {
        execSQL("INSERT INTO posts (id, text, imagePath, createdAt, editedAt) VALUES (1, 'hello', 'a.jpg', 1700000002000, NULL)")
    }

    private fun SupportSQLiteDatabase.assertPost() {
        query("SELECT text, imagePath, createdAt, editedAt FROM posts WHERE id = 1").use {
            assertEquals(1, it.count); it.moveToFirst()
            assertEquals("hello", it.getString(0)); assertEquals("a.jpg", it.getString(1))
            assertEquals(1700000002000, it.getLong(2)); assertEquals(true, it.isNull(3))
        }
    }

    @Test
    fun migrate1To2() {
        helper.createDatabase(name, 1).apply { insertNote(); close() }
        val db = helper.runMigrationsAndValidate(name, 2, true, MIGRATION_1_2)
        db.assertNoteAndTask()
        db.assertIndexes("index_ideas_lobeId")
        db.insertBrain(); db.assertBrain() // new tables are usable
    }

    @Test
    fun migrate2To3() {
        helper.createDatabase(name, 2).apply { insertNote(); insertBrain(); close() }
        val db = helper.runMigrationsAndValidate(name, 3, true, MIGRATION_2_3)
        db.assertNoteAndTask(); db.assertBrain()
        db.insertPost(); db.assertPost()
    }

    @Test
    fun migrate3To4() {
        helper.createDatabase(name, 3).apply { insertNote(); insertBrain(); insertPost(); close() }
        val db = helper.runMigrationsAndValidate(name, 4, true, MIGRATION_3_4)
        db.assertNoteAndTask(); db.assertBrain(); db.assertPost()
        db.assertIndexes("index_plans_day", "index_day_focus_lobeId")
        db.execSQL("INSERT INTO plans (day, text, done, createdAt) VALUES (20000, 'plan', 0, 1)")
        db.execSQL("INSERT INTO day_focus (day, lobeId) VALUES (20000, 1)")
        db.execSQL("PRAGMA foreign_keys = ON")
        db.execSQL("DELETE FROM lobes WHERE id = 1") // FK cascade still wired
        db.query("SELECT COUNT(*) FROM day_focus").use { it.moveToFirst(); assertEquals(0, it.getInt(0)) }
    }

    @Test
    fun migrate4To5() {
        helper.createDatabase(name, 4).apply { insertNote(); insertBrain(); insertPost(); execSQL("INSERT INTO tasks (id, text) VALUES (2, 'light the lamp')"); close() }
        val db = helper.runMigrationsAndValidate(name, 5, true, MIGRATION_4_5)
        db.assertNoteAndTask(); db.assertBrain(); db.assertPost()
        db.query("SELECT COUNT(*), COUNT(snuffedAt) FROM tasks").use {
            it.moveToFirst(); assertEquals(2, it.getInt(0)); assertEquals(0, it.getInt(1)) // all still lit
        }
        db.execSQL("UPDATE tasks SET snuffedAt = 1700000003000 WHERE id = 2") // column is usable
        db.query("SELECT snuffedAt FROM tasks WHERE id = 2").use { it.moveToFirst(); assertEquals(1700000003000, it.getLong(0)) }
    }

    @Test
    fun migrate5To6() {
        helper.createDatabase(name, 5).apply {
            insertNote() // id 1, updatedAt 1700000000000
            execSQL("INSERT INTO notes (id, title, content, updatedAt) VALUES (2, 'newer', 'x', 1700000009000)")
            execSQL("INSERT INTO notes (id, title, content, updatedAt) VALUES (3, 'oldest', 'x', 1600000000000)")
            close()
        }
        val db = helper.runMigrationsAndValidate(name, 6, true, MIGRATION_5_6)
        db.assertNoteAndTask()
        // positions start out in the old "recently edited" order: newer, Dream log, oldest
        db.query("SELECT id FROM notes ORDER BY position").use {
            val ids = generateSequence { if (it.moveToNext()) it.getLong(0) else null }.toList()
            assertEquals(listOf(2L, 1L, 3L), ids)
        }
    }

    @Test
    fun migrate6To7() {
        helper.createDatabase(name, 6).apply {
            execSQL("INSERT INTO notes (id, title, content, updatedAt, position) VALUES (1, 'Dream log', 'flew over the sea', 1700000000000, 0)")
            execSQL("INSERT INTO tasks (id, text) VALUES (1, 'buy candles')")
            insertPost(); close()
        }
        val db = helper.runMigrationsAndValidate(name, 7, true, MIGRATION_6_7)
        db.assertNoteAndTask(); db.assertPost()
        db.query("SELECT COUNT(*), COUNT(videoPath) FROM posts").use { it.moveToFirst(); assertEquals(1, it.getInt(0)); assertEquals(0, it.getInt(1)) }
        db.execSQL("UPDATE posts SET videoPath = 'v.mp4'") // column is usable
    }

    @Test
    fun migrate7To8() {
        helper.createDatabase(name, 7).apply {
            execSQL("INSERT INTO notes (id, title, content, updatedAt, position) VALUES (1, 'Dream log', 'flew over the sea', 1700000000000, 0)")
            execSQL("INSERT INTO tasks (id, text) VALUES (1, 'buy candles')")
            close()
        }
        val db = helper.runMigrationsAndValidate(name, 8, true, MIGRATION_7_8)
        db.assertNoteAndTask()
        db.query("SELECT COUNT(*), COUNT(parentId) FROM notes").use { it.moveToFirst(); assertEquals(1, it.getInt(0)); assertEquals(0, it.getInt(1)) } // stays top-level
        db.execSQL("INSERT INTO notes (title, content, updatedAt, position, parentId) VALUES ('page', 'x', 1, 0, 1)") // column is usable
    }

    @Test
    fun migrate8To9() {
        helper.createDatabase(name, 8).apply {
            execSQL("INSERT INTO notes (id, title, content, updatedAt, position) VALUES (1, 'Dream log', 'flew over the sea', 1700000000000, 0)")
            execSQL("INSERT INTO tasks (id, text) VALUES (1, 'buy candles')")
            execSQL("INSERT INTO notes (id, title, content, updatedAt, position, parentId) VALUES (2, 'page', 'x', 1700000005000, 0, 1)")
            execSQL("INSERT INTO tasks (id, text, snuffedAt) VALUES (2, 'light the lamp', 1700000003000)")
            insertBrain() // lobe 1, idea 1 (updatedAt 1700000001000)
            execSQL("INSERT INTO plans (id, day, text, done, createdAt) VALUES (1, 20000, 'plan', 0, 1700000004000)")
            execSQL("INSERT INTO day_focus (day, lobeId) VALUES (20000, 1)")
            insertPost(); close()
        }
        val before = System.currentTimeMillis()
        val db = helper.runMigrationsAndValidate(name, 9, true, MIGRATION_8_9)
        val after = System.currentTimeMillis()
        db.assertNoteAndTask(); db.assertBrain(); db.assertPost()
        fun uidAndClock(t: String, id: Long) = db.query("SELECT uid, syncAt FROM $t WHERE id = $id").use { it.moveToFirst(); it.getString(0) to it.getLong(1) }
        assertEquals("notes-1" to 1700000000000, uidAndClock("notes", 1))
        assertEquals("notes-2" to 1700000005000, uidAndClock("notes", 2))
        assertEquals("tasks-2" to 1700000003000, uidAndClock("tasks", 2))
        assertEquals("ideas-1" to 1700000001000, uidAndClock("ideas", 1))
        assertEquals("plans-1" to 1700000004000, uidAndClock("plans", 1))
        for ((t, id) in listOf("tasks" to 1L, "lobes" to 1L)) { // no timestamp of their own: migration time
            val (uid, at) = uidAndClock(t, id)
            assertEquals("$t-$id", uid); assertTrue("$t syncAt $at", at in before - 1..after)
        }
        db.assertIndexes("index_notes_uid", "index_tasks_uid", "index_lobes_uid", "index_ideas_uid", "index_plans_uid")
        db.query("SELECT COUNT(*) FROM sync_tombstones").use { it.moveToFirst(); assertEquals(0, it.getInt(0)) }
        db.query("SELECT COUNT(*) FROM day_focus").use { it.moveToFirst(); assertEquals(1, it.getInt(0)) }
        try { // uid is unique
            db.execSQL("INSERT INTO notes (title, content, updatedAt, position, uid) VALUES ('dup', 'x', 1, 0, 'notes-1')"); fail("duplicate uid accepted")
        } catch (_: SQLiteConstraintException) {}
    }

    /** Real v9 rows plus the triggers a v9 file has. Nothing may move: not a lobe, not an idea, not a sync clock. */
    @Test
    fun migrate9To10() {
        helper.createDatabase(name, 9).apply {
            listOf("notes", "tasks", "lobes", "ideas", "plans").forEach { t -> syncTriggerSql(t).forEach(::execSQL) }
            execSQL("INSERT INTO notes (id, title, content, updatedAt, position, uid, syncAt) VALUES (1, 'Dream log', 'flew over the sea', 1700000000000, 0, 'notes-1', 1700000000000)")
            execSQL("INSERT INTO tasks (id, text, uid, syncAt) VALUES (1, 'buy candles', 'tasks-1', 5)")
            execSQL("INSERT INTO lobes (id, name, colorIndex, slot, uid, syncAt) VALUES (1, 'Work', 2, 0, 'lobes-1', 6)")
            execSQL("INSERT INTO ideas (id, lobeId, title, body, noteId, updatedAt, uid, syncAt) VALUES (1, 1, 'Idea', 'body text', 1, 1700000001000, 'ideas-1', 7)")
            execSQL("INSERT INTO day_focus (day, lobeId) VALUES (20000, 1)")
            insertPost(); close()
        }
        val db = helper.runMigrationsAndValidate(name, 10, true, MIGRATION_9_10)
        db.assertNoteAndTask(); db.assertBrain(); db.assertPost()
        db.assertIndexes("index_branches_lobeId", "index_branches_uid", "index_ideas_branchId")
        db.query("SELECT branchId, link, done, syncAt, uid FROM ideas WHERE id = 1").use {
            it.moveToFirst()
            assertTrue(it.isNull(0)); assertTrue(it.isNull(1))
            assertEquals(0, it.getInt(2)); assertEquals(7, it.getLong(3)); assertEquals("ideas-1", it.getString(4))
        }
        fun count(sql: String) = db.query(sql).use { it.moveToFirst(); it.getInt(0) }
        assertEquals(0, count("SELECT COUNT(*) FROM branches")) // no default group
        assertEquals(0, count("SELECT COUNT(*) FROM sync_tombstones"))
        assertEquals(1, count("SELECT COUNT(*) FROM day_focus"))

        // groups are wired: triggers, the idea's FK, and items surviving their group
        db.execSQL("PRAGMA foreign_keys = ON")
        db.execSQL("INSERT INTO branches (id, lobeId, name) VALUES (1, 1, 'Read')")
        val uid = db.query("SELECT uid FROM branches").use { it.moveToFirst(); it.getString(0) }
        assertTrue(uid.matches(Regex("[0-9a-f]{32}")))
        db.execSQL("UPDATE ideas SET branchId = 1 WHERE id = 1")
        val moved = db.query("SELECT syncAt FROM ideas").use { it.moveToFirst(); it.getLong(0) }
        assertTrue(moved > 7)
        db.execSQL("DELETE FROM branches WHERE id = 1")
        assertEquals(1, count("SELECT COUNT(*) FROM ideas WHERE branchId IS NULL"))
        assertEquals(1, count("SELECT COUNT(*) FROM sync_tombstones WHERE tbl = 'branches' AND uid = '$uid'"))
        db.execSQL("INSERT INTO branches (id, lobeId, name, uid) VALUES (2, 1, 'Watch', 'watch')")
        db.execSQL("DELETE FROM lobes WHERE id = 1")
        assertEquals(1, count("SELECT COUNT(*) FROM sync_tombstones WHERE tbl = 'branches' AND uid = 'watch'"))
    }

    /** Real v10 rows and triggers. Only new tables arrive: nothing existing moves, the new ones are wired for sync. */
    @Test
    fun migrate10To11() {
        helper.createDatabase(name, 10).apply {
            listOf("notes", "tasks", "lobes", "branches", "ideas", "plans").forEach { t -> syncTriggerSql(t).forEach(::execSQL) }
            execSQL("INSERT INTO notes (id, title, content, updatedAt, position, uid, syncAt) VALUES (1, 'Dream log', 'flew over the sea', 1700000000000, 0, 'notes-1', 1700000000000)")
            execSQL("INSERT INTO tasks (id, text, uid, syncAt) VALUES (1, 'buy candles', 'tasks-1', 5)")
            execSQL("INSERT INTO lobes (id, name, colorIndex, slot, uid, syncAt) VALUES (1, 'Work', 2, 0, 'lobes-1', 6)")
            execSQL("INSERT INTO branches (id, lobeId, name, uid, syncAt) VALUES (1, 1, 'Read', 'read', 8)")
            execSQL("INSERT INTO ideas (id, lobeId, title, body, noteId, updatedAt, uid, syncAt, branchId, link, done) VALUES (1, 1, 'Idea', 'body text', 1, 1700000001000, 'ideas-1', 7, 1, 'x.org', 1)")
            execSQL("INSERT INTO plans (id, day, text, done, createdAt, uid, syncAt) VALUES (1, 20000, 'plan', 1, 1700000004000, 'plans-1', 9)")
            execSQL("INSERT INTO day_focus (day, lobeId) VALUES (20000, 1)")
            execSQL("INSERT INTO sync_tombstones (tbl, uid, deletedAt) VALUES ('notes', 'gone', 3)")
            insertPost(); close()
        }
        val db = helper.runMigrationsAndValidate(name, 11, true, MIGRATION_10_11)
        db.assertNoteAndTask(); db.assertBrain(); db.assertPost()
        fun count(sql: String) = db.query(sql).use { it.moveToFirst(); it.getInt(0) }
        fun row(sql: String) = db.query(sql).use { c -> c.moveToFirst(); (0 until c.columnCount).map { c.getString(it) } }
        assertEquals(listOf("1", "x.org", "1", "7", "ideas-1"), row("SELECT branchId, link, done, syncAt, uid FROM ideas WHERE id = 1"))
        assertEquals(listOf("Read", "8"), row("SELECT name, syncAt FROM branches WHERE id = 1"))
        assertEquals(listOf("plan", "1", "9", "plans-1"), row("SELECT text, done, syncAt, uid FROM plans WHERE id = 1"))
        assertEquals(listOf("1700000000000"), row("SELECT syncAt FROM notes WHERE id = 1"))
        assertEquals(1, count("SELECT COUNT(*) FROM day_focus"))
        assertEquals(1, count("SELECT COUNT(*) FROM sync_tombstones"))
        db.assertIndexes("index_goals_uid", "index_steps_goalId", "index_steps_day", "index_steps_uid")

        // goals and steps are wired: uid and clock on insert, the cascade, tombstones for both
        db.execSQL("PRAGMA foreign_keys = ON")
        db.execSQL("INSERT INTO goals (id, name, position, createdAt, updatedAt) VALUES (1, 'Panduri', 0, 1, 1)")
        db.execSQL("INSERT INTO steps (id, goalId, title, note, done, day, position, createdAt, updatedAt) VALUES (1, 1, 'Suliko', '', 0, 20000, 0, 1, 1)")
        assertTrue(row("SELECT uid FROM steps")[0].matches(Regex("[0-9a-f]{32}")))
        assertTrue(row("SELECT syncAt FROM goals")[0].toLong() > 1)
        db.execSQL("DELETE FROM goals WHERE id = 1")
        assertEquals(0, count("SELECT COUNT(*) FROM steps"))
        assertEquals(1, count("SELECT COUNT(*) FROM sync_tombstones WHERE tbl = 'goals'"))
        assertEquals(1, count("SELECT COUNT(*) FROM sync_tombstones WHERE tbl = 'steps'"))

        // alarms: local only, no triggers
        db.execSQL("INSERT INTO alarms (hour, minute, label, repeatDays, enabled, oneTimeDate, firedAt, createdAt) VALUES (7, 30, 'wake', 31, 1, NULL, NULL, 1)")
        db.execSQL("DELETE FROM alarms")
        assertEquals(0, count("SELECT COUNT(*) FROM sync_tombstones WHERE tbl = 'alarms'"))
        assertEquals(0, count("SELECT COUNT(*) FROM sqlite_master WHERE type = 'trigger' AND name LIKE '%alarms%'"))
    }

    /** Real v11 rows and triggers. Only the two Bible tables arrive: nothing existing moves, the new ones are wired for sync. */
    @Test
    fun migrate11To12() {
        helper.createDatabase(name, 11).apply {
            listOf("notes", "tasks", "lobes", "branches", "ideas", "plans", "goals", "steps").forEach { t -> syncTriggerSql(t).forEach(::execSQL) }
            execSQL("INSERT INTO notes (id, title, content, updatedAt, position, uid, syncAt) VALUES (1, 'Dream log', 'flew over the sea', 1700000000000, 0, 'notes-1', 1700000000000)")
            execSQL("INSERT INTO tasks (id, text, uid, syncAt) VALUES (1, 'buy candles', 'tasks-1', 5)")
            execSQL("INSERT INTO lobes (id, name, colorIndex, slot, uid, syncAt) VALUES (1, 'Work', 2, 0, 'lobes-1', 6)")
            execSQL("INSERT INTO ideas (id, lobeId, title, body, noteId, updatedAt, uid, syncAt, branchId, link, done) VALUES (1, 1, 'Idea', 'body text', 1, 1700000001000, 'ideas-1', 7, NULL, 'x.org', 1)")
            execSQL("INSERT INTO goals (id, name, position, createdAt, updatedAt, uid, syncAt) VALUES (1, 'Panduri', 0, 1, 1, 'g1', 8)")
            execSQL("INSERT INTO steps (id, goalId, title, note, done, day, position, createdAt, updatedAt, uid, syncAt) VALUES (1, 1, 'Suliko', '', 0, 20000, 0, 1, 1, 's1', 9)")
            execSQL("INSERT INTO alarms (hour, minute, label, repeatDays, enabled, oneTimeDate, firedAt, createdAt) VALUES (7, 30, 'wake', 31, 1, NULL, NULL, 1)")
            execSQL("INSERT INTO sync_tombstones (tbl, uid, deletedAt) VALUES ('notes', 'gone', 3)")
            insertPost(); close()
        }
        val db = helper.runMigrationsAndValidate(name, 12, true, MIGRATION_11_12)
        db.assertNoteAndTask(); db.assertBrain(); db.assertPost()
        fun count(sql: String) = db.query(sql).use { it.moveToFirst(); it.getInt(0) }
        fun row(sql: String) = db.query(sql).use { c -> c.moveToFirst(); (0 until c.columnCount).map { c.getString(it) } }
        assertEquals(listOf("x.org", "1", "7", "ideas-1"), row("SELECT link, done, syncAt, uid FROM ideas WHERE id = 1"))
        assertEquals(listOf("Panduri", "8"), row("SELECT name, syncAt FROM goals"))
        assertEquals(listOf("Suliko", "9", "20000"), row("SELECT title, syncAt, day FROM steps"))
        assertEquals(listOf("wake"), row("SELECT label FROM alarms"))
        assertEquals(1, count("SELECT COUNT(*) FROM sync_tombstones"))
        db.assertIndexes("index_bible_cards_uid", "index_bible_links_uid")

        // the Bible tables are wired: uid and clock on insert, a bump on update, tombstones on delete
        db.execSQL("INSERT INTO bible_cards (id, name, note, kind, x, y, locked) VALUES (1, 'Abraham', '', 'person', 10.5, -20, 0)")
        db.execSQL("INSERT INTO bible_links (id, fromUid, toUid, label, uid) VALUES (1, 'x', 'y', 'son', 'link-1')")
        val (uid, at) = db.query("SELECT uid, syncAt FROM bible_cards").use { it.moveToFirst(); it.getString(0) to it.getLong(1) }
        assertTrue(uid.matches(Regex("[0-9a-f]{32}"))); assertTrue(at > 1)
        assertEquals(listOf("10.5", "-20.0"), row("SELECT x, y FROM bible_cards"))
        db.execSQL("UPDATE bible_cards SET x = 11 WHERE id = 1")
        assertTrue(row("SELECT syncAt FROM bible_cards")[0].toLong() > at)
        db.execSQL("DELETE FROM bible_links")
        db.execSQL("DELETE FROM bible_cards")
        assertEquals(1, count("SELECT COUNT(*) FROM sync_tombstones WHERE tbl = 'bible_links' AND uid = 'link-1'"))
        assertEquals(1, count("SELECT COUNT(*) FROM sync_tombstones WHERE tbl = 'bible_cards' AND uid = '$uid'"))
    }

    /** 2.8.0: real v12 rows and triggers. Only the daily log arrives: nothing existing moves, the new table is wired for sync. */
    @Test
    fun migrate12To13() {
        helper.createDatabase(name, 12).apply {
            listOf("notes", "tasks", "lobes", "branches", "ideas", "plans", "goals", "steps", "bible_cards", "bible_links").forEach { t -> syncTriggerSql(t).forEach(::execSQL) }
            execSQL("INSERT INTO notes (id, title, content, updatedAt, position, uid, syncAt) VALUES (1, 'Dream log', 'flew over the sea', 1700000000000, 0, 'notes-1', 1700000000000)")
            execSQL("INSERT INTO tasks (id, text, uid, syncAt) VALUES (1, 'buy candles', 'tasks-1', 5)")
            execSQL("INSERT INTO lobes (id, name, colorIndex, slot, uid, syncAt) VALUES (1, 'Daily', 2, 0, 'lobes-1', 6)")
            execSQL("INSERT INTO ideas (id, lobeId, title, body, noteId, updatedAt, uid, syncAt, branchId, link, done) VALUES (1, 1, 'pills', '', 1, 1700000001000, 'ideas-1', 7, NULL, NULL, 1)")
            execSQL("INSERT INTO bible_cards (id, name, note, kind, x, y, locked, uid, syncAt) VALUES (1, 'Abraham', '', 'person', 1, 2, 0, 'c1', 8)")
            execSQL("INSERT INTO sync_tombstones (tbl, uid, deletedAt) VALUES ('notes', 'gone', 3)")
            insertPost(); close()
        }
        val db = helper.runMigrationsAndValidate(name, 13, true, MIGRATION_12_13)
        db.assertNoteAndTask(); db.assertPost()
        fun count(sql: String) = db.query(sql).use { it.moveToFirst(); it.getInt(0) }
        fun row(sql: String) = db.query(sql).use { c -> c.moveToFirst(); (0 until c.columnCount).map { c.getString(it) } }
        assertEquals(listOf("pills", "1", "7"), row("SELECT title, done, syncAt FROM ideas WHERE id = 1"))
        assertEquals(listOf("Abraham", "8"), row("SELECT name, syncAt FROM bible_cards"))
        assertEquals(1, count("SELECT COUNT(*) FROM sync_tombstones"))
        assertEquals(0, count("SELECT COUNT(*) FROM daily_log"))
        db.assertIndexes("index_daily_log_uid", "index_daily_log_date")

        // the log is wired: a clock on insert, a bump on update, a tombstone on delete; its uid is the item's and the day's
        db.execSQL("INSERT INTO daily_log (itemUid, date, done, uid) VALUES ('ideas-1', '2026-11-24', 1, 'ideas-1@2026-11-24')")
        val at = row("SELECT syncAt FROM daily_log")[0].toLong()
        assertTrue(at > 1)
        db.execSQL("UPDATE daily_log SET done = 0")
        assertTrue(row("SELECT syncAt FROM daily_log")[0].toLong() > at)
        db.execSQL("INSERT OR IGNORE INTO daily_log (itemUid, date, done, uid) VALUES ('ideas-1', '2026-11-24', 1, 'ideas-1@2026-11-24')")
        assertEquals("one row per item and day", 1, count("SELECT COUNT(*) FROM daily_log"))
        db.execSQL("DELETE FROM daily_log")
        assertEquals(1, count("SELECT COUNT(*) FROM sync_tombstones WHERE tbl = 'daily_log' AND uid = 'ideas-1@2026-11-24'"))
        assertEquals(3, count("SELECT COUNT(*) FROM sqlite_master WHERE type = 'trigger' AND name LIKE 'sync_daily_log_%'"))
    }

    /** 3.0.x: Bible thoughts and Georgian texts arrive by ALTER. Old rows keep every value and stamp and read '' in the new columns. */
    @Test
    fun migrate13To14() {
        helper.createDatabase(name, 13).apply {
            (SYNCED_TABLES - "goal_log").forEach { t -> syncTriggerSql(t).forEach(::execSQL) }
            execSQL("INSERT INTO bible_cards (id, name, note, kind, x, y, locked, uid, syncAt) VALUES (1, 'Abraham', 'father of many', 'thing', 1.5, -2, 1, 'c1', 8)")
            execSQL("INSERT INTO bible_links (id, fromUid, toUid, label, uid, syncAt) VALUES (1, 'c1', 'c1', 'son', 'l1', 9)")
            execSQL("INSERT INTO sync_tombstones (tbl, uid, deletedAt) VALUES ('bible_cards', 'gone', 3)")
            execSQL("INSERT INTO notes (id, title, content, updatedAt, position, uid, syncAt) VALUES (1, 'Dream log', 'flew over the sea', 1700000000000, 0, 'notes-1', 1700000000000)")
            execSQL("INSERT INTO tasks (id, text, uid, syncAt) VALUES (1, 'buy candles', 'tasks-1', 5)")
            insertPost(); close()
        }
        val db = helper.runMigrationsAndValidate(name, 14, true, MIGRATION_13_14)
        db.assertNoteAndTask(); db.assertPost()
        fun row(sql: String) = db.query(sql).use { c -> c.moveToFirst(); (0 until c.columnCount).map { c.getString(it) } }
        assertEquals(listOf("Abraham", "father of many", "thing", "1.5", "-2.0", "1", "c1", "8", "", "", "", ""),
            row("SELECT name, note, kind, x, y, locked, uid, syncAt, thoughts, nameKa, noteKa, thoughtsKa FROM bible_cards"))
        assertEquals(listOf("son", "l1", "9", ""), row("SELECT label, uid, syncAt, labelKa FROM bible_links"))
        assertEquals(listOf("gone"), row("SELECT uid FROM sync_tombstones"))
        // a new column is an ordinary edit for sync
        db.execSQL("UPDATE bible_cards SET thoughts = 'faith tested'")
        assertTrue(row("SELECT syncAt FROM bible_cards")[0].toLong() > 8)
    }

    /** 3.2.x: a card's big moments arrive by ALTER. Old rows keep every value and stamp and read '' in the new columns. */
    @Test
    fun migrate14To15() {
        helper.createDatabase(name, 14).apply {
            (SYNCED_TABLES - "goal_log").forEach { t -> syncTriggerSql(t).forEach(::execSQL) }
            execSQL("INSERT INTO bible_cards (id, name, note, kind, x, y, locked, uid, syncAt, thoughts, nameKa, noteKa, thoughtsKa) VALUES (1, 'Abraham', 'father of many', 'thing', 1.5, -2, 1, 'c1', 8, 'faith', 'აბრაამი', 'მამა', 'რწმენა')")
            execSQL("INSERT INTO bible_links (id, fromUid, toUid, label, uid, syncAt, labelKa) VALUES (1, 'c1', 'c1', 'son', 'l1', 9, 'ძე')")
            execSQL("INSERT INTO sync_tombstones (tbl, uid, deletedAt) VALUES ('bible_cards', 'gone', 3)")
            execSQL("INSERT INTO notes (id, title, content, updatedAt, position, uid, syncAt) VALUES (1, 'Dream log', 'flew over the sea', 1700000000000, 0, 'notes-1', 1700000000000)")
            execSQL("INSERT INTO tasks (id, text, uid, syncAt) VALUES (1, 'buy candles', 'tasks-1', 5)")
            insertPost(); close()
        }
        val db = helper.runMigrationsAndValidate(name, 15, true, MIGRATION_14_15)
        db.assertNoteAndTask(); db.assertPost()
        fun row(sql: String) = db.query(sql).use { c -> c.moveToFirst(); (0 until c.columnCount).map { c.getString(it) } }
        assertEquals(listOf("Abraham", "father of many", "thing", "1.5", "-2.0", "1", "c1", "8", "faith", "აბრაამი", "მამა", "რწმენა", "", ""),
            row("SELECT name, note, kind, x, y, locked, uid, syncAt, thoughts, nameKa, noteKa, thoughtsKa, moments, momentsKa FROM bible_cards"))
        assertEquals(listOf("son", "l1", "9", "ძე"), row("SELECT label, uid, syncAt, labelKa FROM bible_links"))
        assertEquals(listOf("gone"), row("SELECT uid FROM sync_tombstones"))
        db.execSQL("UPDATE bible_cards SET moments = 'left Ur'")
        assertTrue(row("SELECT syncAt FROM bible_cards")[0].toLong() > 8)
    }

    /** 3.5.8: the Grimoire is removed, so its table is dropped; every other table keeps its rows. */
    @Test
    fun migrate15To16() {
        helper.createDatabase(name, 15).apply {
            (SYNCED_TABLES - "goal_log").forEach { t -> syncTriggerSql(t).forEach(::execSQL) }
            execSQL("INSERT INTO notes (id, title, content, updatedAt, position) VALUES (1, 'Dream log', 'flew over the sea', 1700000000000, 0)")
            execSQL("INSERT INTO tasks (id, text) VALUES (1, 'buy candles')")
            insertBrain(); insertPost()
            execSQL("INSERT INTO bible_cards (id, name, note, kind, x, y, locked, uid, syncAt, thoughts, nameKa, noteKa, thoughtsKa, moments, momentsKa) VALUES (1, 'Abraham', 'father of many', 'thing', 1.5, -2, 1, 'c1', 8, '', '', '', '', '', '')")
            close()
        }
        val db = helper.runMigrationsAndValidate(name, 16, true, MIGRATION_15_16)
        db.query("SELECT name FROM sqlite_master WHERE name = 'posts'").use { assertEquals(0, it.count) }
        db.assertNoteAndTask(); db.assertBrain()
        db.query("SELECT name FROM bible_cards WHERE id = 1").use { assertEquals(1, it.count); it.moveToFirst(); assertEquals("Abraham", it.getString(0)) }
    }

    /** 3.6.0: the learn tracker's log arrives as a new synced table; every other table keeps its rows and stamps. */
    @Test
    fun migrate16To17() {
        helper.createDatabase(name, 16).apply {
            (SYNCED_TABLES - "goal_log").forEach { t -> syncTriggerSql(t).forEach(::execSQL) }
            execSQL("INSERT INTO notes (id, title, content, updatedAt, position, uid, syncAt) VALUES (1, 'Dream log', 'flew over the sea', 1700000000000, 0, 'notes-1', 1700000000000)")
            execSQL("INSERT INTO tasks (id, text, uid, syncAt) VALUES (1, 'buy candles', 'tasks-1', 5)")
            execSQL("INSERT INTO goals (id, name, position, createdAt, updatedAt, uid, syncAt) VALUES (1, 'Panduri', 0, 1, 2, 'g1', 9)")
            execSQL("INSERT INTO daily_log (itemUid, date, done, uid, syncAt) VALUES ('ideas-1', '2026-11-24', 1, 'ideas-1@2026-11-24', 7)")
            execSQL("INSERT INTO sync_tombstones (tbl, uid, deletedAt) VALUES ('notes', 'gone', 3)")
            close()
        }
        val db = helper.runMigrationsAndValidate(name, 17, true, MIGRATION_16_17)
        db.assertNoteAndTask()
        fun count(sql: String) = db.query(sql).use { it.moveToFirst(); it.getInt(0) }
        fun row(sql: String) = db.query(sql).use { c -> c.moveToFirst(); (0 until c.columnCount).map { c.getString(it) } }
        assertEquals(listOf("Panduri", "g1", "9"), row("SELECT name, uid, syncAt FROM goals"))
        assertEquals(listOf("ideas-1@2026-11-24", "7"), row("SELECT uid, syncAt FROM daily_log"))
        assertEquals(listOf("gone"), row("SELECT uid FROM sync_tombstones"))
        assertEquals(0, count("SELECT COUNT(*) FROM goal_log"))
        db.assertIndexes("index_goal_log_uid", "index_goal_log_date")
        assertEquals(3, count("SELECT COUNT(*) FROM sqlite_master WHERE type = 'trigger' AND name LIKE 'sync_goal_log_%'"))

        // wired for sync: a clock on insert, a bump on update, one row per goal and day, a tombstone on delete
        db.execSQL("INSERT INTO goal_log (goalUid, date, done, uid) VALUES ('g1', '2026-12-11', 1, 'g1@2026-12-11')")
        val at = row("SELECT syncAt FROM goal_log")[0].toLong()
        assertTrue(at > 1)
        db.execSQL("UPDATE goal_log SET done = 0")
        assertTrue(row("SELECT syncAt FROM goal_log")[0].toLong() > at)
        db.execSQL("INSERT OR IGNORE INTO goal_log (goalUid, date, done, uid) VALUES ('g1', '2026-12-11', 1, 'g1@2026-12-11')")
        assertEquals(1, count("SELECT COUNT(*) FROM goal_log"))
        db.execSQL("DELETE FROM goal_log")
        assertEquals(1, count("SELECT COUNT(*) FROM sync_tombstones WHERE tbl = 'goal_log' AND uid = 'g1@2026-12-11'"))
    }

    /** 3.8.0: plans, day focus and steps go with their triggers and tombstones; every other table keeps its rows, stamps and triggers. */
    @Test
    fun migrate17To18() {
        helper.createDatabase(name, 17).apply {
            (SYNCED_TABLES + "plans" + "steps").forEach { t -> syncTriggerSql(t).forEach(::execSQL) }
            execSQL("INSERT INTO notes (id, title, content, updatedAt, position, uid, syncAt) VALUES (1, 'Dream log', 'flew over the sea', 1700000000000, 0, 'notes-1', 1700000000000)")
            execSQL("INSERT INTO tasks (id, text, uid, syncAt) VALUES (1, 'buy candles', 'tasks-1', 5)")
            execSQL("INSERT INTO lobes (id, name, colorIndex, slot, uid, syncAt) VALUES (1, 'Work', 2, 0, 'lobes-1', 6)")
            execSQL("INSERT INTO goals (id, name, position, createdAt, updatedAt, uid, syncAt) VALUES (1, 'Panduri', 0, 1, 2, 'g1', 9)")
            execSQL("INSERT INTO goal_log (goalUid, date, done, uid, syncAt) VALUES ('g1', '2026-12-11', 1, 'g1@2026-12-11', 10)")
            execSQL("INSERT INTO plans (id, day, text, done, createdAt, uid, syncAt) VALUES (1, 20000, 'plan', 0, 1, 'plans-1', 3)")
            execSQL("INSERT INTO steps (id, goalId, title, note, done, day, position, createdAt, updatedAt, uid, syncAt) VALUES (1, 1, 'Suliko', '', 0, NULL, 0, 1, 1, 's1', 4)")
            execSQL("INSERT INTO day_focus (day, lobeId) VALUES (20000, 1)")
            execSQL("INSERT INTO sync_tombstones (tbl, uid, deletedAt) VALUES ('notes', 'gone', 3), ('plans', 'p0', 3), ('steps', 's0', 3)")
            close()
        }
        val db = helper.runMigrationsAndValidate(name, 18, true, MIGRATION_17_18)
        db.assertNoteAndTask()
        fun count(sql: String) = db.query(sql).use { it.moveToFirst(); it.getInt(0) }
        fun rows(sql: String) = db.query(sql).use { c -> generateSequence { if (c.moveToNext()) c.getString(0) else null }.toList() }
        assertEquals(listOf("Panduri"), rows("SELECT name FROM goals"))
        assertEquals(listOf("g1@2026-12-11"), rows("SELECT uid FROM goal_log"))
        assertEquals(listOf("Work"), rows("SELECT name FROM lobes"))
        assertEquals(emptyList<String>(), rows("SELECT name FROM sqlite_master WHERE name IN ('plans', 'steps', 'day_focus') OR name LIKE 'sync_plans_%' OR name LIKE 'sync_steps_%' OR name LIKE '%_plans_%' OR name LIKE '%_steps_%'"))
        assertEquals(listOf("notes"), rows("SELECT tbl FROM sync_tombstones"))
        assertEquals(3 * SYNCED_TABLES.size, count("SELECT COUNT(*) FROM sqlite_master WHERE type = 'trigger' AND name LIKE 'sync_%'"))
        // nothing the drop did was stamped as an edit or a delete
        assertEquals(listOf("9"), rows("SELECT syncAt FROM goals"))
        // deleting a goal still cascades cleanly and tombstones only the goal
        db.execSQL("DELETE FROM goals")
        assertEquals(listOf("goals", "notes"), rows("SELECT tbl FROM sync_tombstones ORDER BY tbl"))
    }

    /** A 2.4.1 install (DB v10, the last public release) upgrading in place to this build: every old row survives and still syncs. */
    @Test
    fun migrate10To13LikeA241Install(): Unit = runBlocking {
        helper.createDatabase(name, 10).apply {
            listOf("notes", "tasks", "lobes", "branches", "ideas", "plans").forEach { t -> syncTriggerSql(t).forEach(::execSQL) }
            execSQL("INSERT INTO notes (id, title, content, updatedAt, position, uid, syncAt) VALUES (1, 'Dream log', 'flew over the sea', 1700000000000, 0, 'notes-1', 1700000000000)")
            execSQL("INSERT INTO tasks (id, text, uid, syncAt) VALUES (1, 'buy candles', 'tasks-1', 5)")
            execSQL("INSERT INTO lobes (id, name, colorIndex, slot, uid, syncAt) VALUES (1, 'Work', 2, 0, 'lobes-1', 6)")
            execSQL("INSERT INTO branches (id, lobeId, name, uid, syncAt) VALUES (1, 1, 'Read', 'read', 8)")
            execSQL("INSERT INTO ideas (id, lobeId, title, body, noteId, updatedAt, uid, syncAt, branchId, link, done) VALUES (1, 1, 'Idea', 'body text', 1, 1700000001000, 'ideas-1', 7, 1, 'x.org', 1)")
            execSQL("INSERT INTO plans (id, day, text, done, createdAt, uid, syncAt) VALUES (1, 20000, 'plan', 1, 1700000004000, 'plans-1', 9)")
            execSQL("INSERT INTO day_focus (day, lobeId) VALUES (20000, 1)")
            execSQL("INSERT INTO sync_tombstones (tbl, uid, deletedAt) VALUES ('notes', 'gone', 3)")
            insertPost(); close()
        }
        helper.runMigrationsAndValidate(name, 13, true, MIGRATION_10_11, MIGRATION_11_12, MIGRATION_12_13).apply {
            assertNoteAndTask(); assertBrain(); assertPost(); close()
        }

        // The app's own open: Room with every migration and the trigger callback, read through the DAOs and the sync snapshot.
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.databaseBuilder(ctx, AppDatabase::class.java, name).addMigrations(*ALL_MIGRATIONS).addCallback(SYNC_TRIGGERS_CALLBACK).build()
        try {
            val idea = db.brainDao().observeIdeas().first().single()
            assertEquals(listOf("Idea", "body text", "x.org", "ideas-1", "7"), listOf(idea.title, idea.body, idea.link, idea.uid, idea.syncAt.toString()))
            assertEquals(1L, idea.branchId); assertTrue(idea.done)
            assertEquals("Read", db.brainDao().observeBranches().first().single().name)
            // the Grimoire table is gone, and so are plans and day focus (v18)
            db.openHelper.readableDatabase.query("SELECT name FROM sqlite_master WHERE name IN ('posts', 'plans', 'day_focus')").use { assertEquals(0, it.count) }
            val sync = db.syncDao()
            assertEquals(listOf("notes-1"), sync.notes().map { it.uid })
            assertEquals(listOf("tasks-1"), sync.tasks().map { it.uid })
            assertEquals(listOf("gone"), sync.tombstones().map { it.uid })
            assertTrue(sync.goals().isEmpty() && sync.bibleCards().isEmpty() && sync.dailyLog().isEmpty())
        } finally {
            db.close()
        }
    }

    @Test
    fun migrateAllFrom1() {
        helper.createDatabase(name, 1).apply { insertNote(); close() }
        val db = helper.runMigrationsAndValidate(name, DB_VERSION, true, *ALL_MIGRATIONS)
        db.assertNoteAndTask()
        db.query("SELECT uid, syncAt FROM notes WHERE id = 1").use { it.moveToFirst(); assertEquals("notes-1", it.getString(0)); assertEquals(1700000000000, it.getLong(1)) }
        db.query("SELECT uid FROM tasks WHERE id = 1").use { it.moveToFirst(); assertEquals("tasks-1", it.getString(0)) }
    }

    @Test
    fun realDatabaseOpensUpgradedFile(): Unit = runBlocking {
        helper.createDatabase(name, 1).apply { insertNote(); close() }
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.databaseBuilder(ctx, AppDatabase::class.java, name).addMigrations(*ALL_MIGRATIONS).build()
        try {
            val note = db.note(1)!!
            assertEquals("Dream log", note.title)
            assertEquals("flew over the sea", note.content)
            assertEquals("buy candles", db.litTasks().single().text)
            // every new DAO works on the upgraded file
            db.brainDao().observeLobes().first(); db.learnDao().observeGoals().first()
            db.alarmDao().observeActive().first(); db.alarmDao().observeHistory().first()
            db.bibleDao().observeCards().first(); db.bibleDao().observeLinks().first()
        } finally {
            db.close()
        }
    }

    @Test
    fun migrationsFormContinuousPathToLatestVersion() {
        var v = 1
        for (m in ALL_MIGRATIONS.sortedBy { it.startVersion }) {
            assertEquals("gap before migration to ${m.endVersion}", v, m.startVersion)
            v = m.endVersion
        }
        assertEquals("DB_VERSION and ALL_MIGRATIONS disagree", DB_VERSION, v)
        // Fails if the schema JSON for DB_VERSION was not exported (i.e. @Database version bumped without a build).
        helper.createDatabase(name, DB_VERSION).close()
    }
}
