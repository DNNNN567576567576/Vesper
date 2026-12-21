package app.vesper

import androidx.room.immediateTransaction
import androidx.room.useWriterConnection
import app.vesper.data.AppDatabase
import app.vesper.data.Goal
import app.vesper.data.GoalLog
import app.vesper.data.goalLogUid
import java.time.LocalDate
import java.time.temporal.ChronoUnit

// The learn tracker (3.6.0): which goals were learned on which local day, kept in the synced goal_log like the Daily brain's log, so
// the learn card can show a month of it and put the goals left longest first. A deleted goal's rows go with it (see LearnDao.deleteLogOf);
// a row whose goal is gone anyway (deleted on another device meanwhile) is simply skipped here.

/** Marks [goal] learned or not on [day]; a day still to come is refused (false). One row per goal and day, its final state. */
suspend fun setGoalLearnedOn(db: AppDatabase, goal: Goal, done: Boolean, day: LocalDate, today: LocalDate): Boolean {
    if (day.isAfter(today)) return false
    db.useWriterConnection { c ->
        c.immediateTransaction {
            val dao = db.learnDao()
            val uid = goalLogUid(goal.uid, day.toString())
            dao.insertLogIfMissing(uid, goal.uid, day.toString(), done)
            dao.setLogDone(uid, done)
        }
    }
    return true
}

/** How many of the current [goals] were learned on each date (yyyy-MM-dd) in [log]; deleted goals don't count. */
fun learnedPerDay(goals: List<Goal>, log: List<GoalLog>): Map<String, Int> {
    val live = goals.mapTo(HashSet()) { it.uid }
    return log.filter { it.done && it.goalUid in live }.groupingBy { it.date }.eachCount()
}

/** The last day each goal (by uid) was learned. */
fun lastLearned(log: List<GoalLog>): Map<String, LocalDate> =
    log.filter { it.done }.groupBy { it.goalUid }.mapValues { (_, rows) -> LocalDate.parse(rows.maxOf { it.date }) }

/** Whole days from [last] to [today], never below 0 (another device's clock may be a day ahead); null = never learned. */
fun daysSince(last: LocalDate?, today: LocalDate): Long? = last?.let { ChronoUnit.DAYS.between(it, today).coerceAtLeast(0) }

/** "today", "1d", "12d" or "never". */
fun daysSinceLabel(last: LocalDate?, today: LocalDate): String = when (val d = daysSince(last, today)) {
    null -> "never"
    0L -> "today"
    else -> "${d}d"
}

/** Left alone over a week, or never learned: its label calls for it. */
fun isForgotten(last: LocalDate?, today: LocalDate): Boolean = (daysSince(last, today) ?: Long.MAX_VALUE) > 7

/** Never learned first, then the longest left alone; ties keep the goals' own order (position, then id). */
fun forgottenFirst(goals: List<Goal>, last: Map<String, LocalDate>, today: LocalDate): List<Goal> =
    goals.sortedWith(compareByDescending<Goal> { daysSince(last[it.uid], today) ?: Long.MAX_VALUE }.thenBy { it.position }.thenBy { it.id })

/** [goals] in a [frozen] order of uids; a goal not in it (added meanwhile) goes last, a gone one drops out. */
fun keepOrder(frozen: List<String>, goals: List<Goal>): List<Goal> {
    val rank = frozen.withIndex().associate { (i, u) -> u to i }
    return goals.sortedWith(compareBy<Goal> { rank[it.uid] ?: Int.MAX_VALUE }.thenBy { it.position }.thenBy { it.id })
}

/** A calendar cell's shade for [count] goals learned that day: 0, 1, 2, 3 or more. */
fun learnStep(count: Int): Int = count.coerceIn(0, 3)
