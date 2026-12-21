package app.vesper.ui

import app.vesper.daysSinceLabel
import app.vesper.data.Goal
import app.vesper.data.GoalLog
import app.vesper.forgottenFirst
import app.vesper.isForgotten
import app.vesper.keepOrder
import app.vesper.lastLearned
import app.vesper.learnStep
import app.vesper.learnedPerDay
import java.time.LocalDate
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Goals are just names now: the only rule left is how a goal dims when it is left alone. */
class LearnTest {
    @Test fun dimmingStartsAfterAWeekAndStopsAt45Percent() {
        val now = 100 * DAY_MS
        assertEquals(1f, goalBrightness(now, now))
        assertEquals(1f, goalBrightness(now - 7 * DAY_MS, now))
        assertEquals(1f - 0.55f / 3f, goalBrightness(now - 14 * DAY_MS, now), 1e-4f)
        assertEquals(0.45f, goalBrightness(now - 28 * DAY_MS, now), 1e-4f)
        assertEquals(0.45f, goalBrightness(now - 400 * DAY_MS, now), 1e-4f)
        assertEquals(1f, goalBrightness(now + DAY_MS, now)) // a clock ahead on another device
    }

    @Test fun aGoalNameMayBeAShortSentence() {
        assertTrue("room for 'Learn how my computer works'", GOAL_NAME_MAX >= "Learn how my computer works".length)
    }

    // ---- 3.6.0 the learn tracker ----
    private val today = LocalDate.of(2026, 12, 11)
    private fun goal(uid: String, position: Int, id: Long = position.toLong() + 1) = Goal(id = id, name = uid, position = position, createdAt = 0, updatedAt = 0, uid = uid)
    private fun row(goal: String, date: String, done: Boolean = true) = GoalLog(goalUid = goal, date = date, done = done)

    @Test fun perDayCountsOnlyLearnedRowsOfGoalsThatStillExist() {
        val goals = listOf(goal("a", 0), goal("b", 1))
        val log = listOf(row("a", "2026-12-10"), row("b", "2026-12-10"), row("gone", "2026-12-10"), row("a", "2026-12-11"), row("b", "2026-12-11", done = false))
        assertEquals(mapOf("2026-12-10" to 2, "2026-12-11" to 1), learnedPerDay(goals, log))
        assertEquals(listOf(0, 1, 2, 3, 3), listOf(0, 1, 2, 3, 7).map(::learnStep))
    }

    @Test fun daysSinceAndForgotten() {
        val last = lastLearned(listOf(row("a", "2026-12-01"), row("a", "2026-12-09"), row("a", "2026-12-10", done = false), row("b", "2026-12-11")))
        assertEquals(mapOf("a" to LocalDate.of(2026, 12, 9), "b" to today), last)
        assertEquals("today", daysSinceLabel(today, today))
        assertEquals("1d", daysSinceLabel(today.minusDays(1), today))
        assertEquals("12d", daysSinceLabel(today.minusDays(12), today))
        assertEquals("never", daysSinceLabel(null, today))
        assertEquals("today", daysSinceLabel(today.plusDays(1), today)) // another device's clock ahead
        assertFalse(isForgotten(today.minusDays(7), today))
        assertTrue(isForgotten(today.minusDays(8), today))
        assertTrue(isForgotten(null, today))
    }

    @Test fun neverLearnedFirstThenLongestAloneTiesByPosition() {
        val goals = listOf(goal("fresh", 0), goal("old", 1), goal("never2", 3), goal("never1", 2), goal("mid", 4), goal("old2", 5))
        val last = mapOf("fresh" to today, "old" to today.minusDays(20), "old2" to today.minusDays(20), "mid" to today.minusDays(3))
        assertEquals(listOf("never1", "never2", "old", "old2", "mid", "fresh"), forgottenFirst(goals, last, today).map { it.uid })
    }

    @Test fun aGoalLearnedLatelyStaysBright() {
        val zone = ZoneOffset.UTC
        val g = goal("a", 0).copy(updatedAt = 0)
        val start = today.atStartOfDay(zone).toInstant().toEpochMilli()
        assertEquals(start, goalTouchedAt(g, today, zone))
        assertEquals(0L, goalTouchedAt(g, null, zone))
        val later = g.copy(updatedAt = start + 5)
        assertEquals(start + 5, goalTouchedAt(later, today, zone)) // the later of the two
        val now = start + 30 * DAY_MS
        assertEquals(0.45f, goalBrightness(goalTouchedAt(g, null, zone), now), 1e-4f)
        assertEquals(1f, goalBrightness(goalTouchedAt(g, today.plusDays(25), zone), now))
        // and the main map uses it
        val l = buildLayout(emptyList(), goals = listOf(g), learned = mapOf("a" to LocalDate.now()))
        assertEquals(1f, l.goalB[0])
        assertEquals(0.45f, buildLayout(emptyList(), goals = listOf(g)).goalB[0], 1e-4f)
    }

    /** Lighting a goal while the card is open never moves its row: the order is the one frozen at open, not a fresh sort. */
    @Test fun aRowLitUnderTheFingerStaysPut() {
        val goals = listOf(goal("germany", 0), goal("japanese", 1), goal("spanish", 2))
        val frozen = forgottenFirst(goals, emptyMap(), today).map { it.uid } // all never learned: by position
        val afterTap = mapOf("germany" to today) // a fresh sort would now put germany last
        assertEquals(listOf("japanese", "spanish", "germany"), forgottenFirst(goals, afterTap, today).map { it.uid })
        assertEquals(listOf("germany", "japanese", "spanish"), keepOrder(frozen, goals).map { it.uid })
        // a goal added meanwhile goes last, a deleted one drops out
        assertEquals(listOf("germany", "spanish", "new"), keepOrder(frozen, goals.filter { it.uid != "japanese" } + goal("new", 3)).map { it.uid })
    }
}
