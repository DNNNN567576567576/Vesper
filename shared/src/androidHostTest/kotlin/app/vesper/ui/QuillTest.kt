package app.vesper.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** 3.7.0: quill mode and burn with undo. */
class QuillTest {
    private val deleted = mutableListOf<String>()
    private fun burn(key: String) = Burn(key, key) { deleted += key }

    @Test fun aBurnHidesUntilUndoneAndUndoDeletesNothing() {
        val h = BurnHolder()
        h.burn(burn("idea:a"))
        assertTrue(h.hides("idea:a")); assertFalse(h.hides("idea:b"))
        h.undo()
        assertNull(h.pending); assertFalse(h.hides("idea:a"))
        h.commit() // the card closing after an undo
        assertEquals(emptyList<String>(), deleted)
    }

    @Test fun commitDeletesExactlyOnce() {
        val h = BurnHolder()
        val b = burn("goal:g")
        h.burn(b)
        h.commitIf(b) // the 5 s are up
        h.commit(); h.commitIf(b) // then the card closes and the app stops
        assertEquals(listOf("goal:g"), deleted)
        assertNull(h.pending)
    }

    @Test fun aNewBurnCommitsTheOneBeforeAndAnOldTimerCannotTouchTheNewOne() {
        val h = BurnHolder()
        val a = burn("card:a"); val b = burn("link:b")
        h.burn(a); h.burn(b)
        assertEquals(listOf("card:a"), deleted)
        assertTrue(h.hides("link:b"))
        h.commitIf(a) // a's timer, late
        assertEquals(listOf("card:a"), deleted)
        h.undo()
        h.commitIf(b)
        assertEquals(listOf("card:a"), deleted)
    }

    @Test fun inQuillModeATapOnACandleOrGoalDoesNothing() {
        var toggled = 0
        quillTap(true) { toggled++ }()
        assertEquals(0, toggled)
        quillTap(false) { toggled++ }()
        assertEquals(1, toggled)
    }

    @Test fun theTrembleIsSmallAndEachThingRocksOnItsOwnBeat() {
        for (i in 0 until 200) assertTrue(abs(quillWobble(i * 0.037f, i * 7919)) <= 2.2f)
        assertTrue(quillWobble(1f, 1) != quillWobble(1f, 40000))
    }

    private fun meet(a: FloatArray, b: FloatArray) = a[0] < b[2] && b[0] < a[2] && a[1] < b[3] && b[1] < a[3]

    @Test fun starBadgesSitUnderTheTitleAndNeverTouchANeighbours() {
        // a pen and a flame STAR_BADGE_DX either side, under a one- or two-line title: no two stars' badges meet, nor another star's title
        for (w in listOf(340f, 389f, 700f)) for (h in listOf(0f, 500f, 700f)) {
            val sky = skyLayout(IntArray(40) { it * 104729 + 7 }, w, h)
            val badges = sky.stars.mapIndexed { j, s -> val y = s.y + starBadgeDy(if (j % 2 == 0) 17f else STAR_TITLE_H); listOf(s.x - STAR_BADGE_DX, s.x + STAR_BADGE_DX).map { x -> floatArrayOf(x - BADGE_R, y - BADGE_R, x + BADGE_R, y + BADGE_R) } }
            val titles = sky.stars.map { floatArrayOf(it.x - sky.titleW / 2f, it.y - STAR_REACH, it.x + sky.titleW / 2f, it.y + STAR_TITLE_GAP + STAR_TITLE_H) }
            for (i in badges.indices) {
                for (b in badges[i]) assertTrue("w $w h $h: star $i's badges leave the sky", b[3] <= sky.h)
                for (j in badges.indices) if (i != j) for (a in badges[i]) {
                    for (b in badges[j]) assertFalse("w $w h $h: badges of $i and $j meet", meet(a, b))
                    assertFalse("w $w h $h: a badge of $i on star $j", meet(a, titles[j]))
                }
            }
        }
    }

    @Test fun aShortSkySpreadsOverTheCardWithoutMovingWhenQuillToggles() {
        val seeds = IntArray(9) { it * 31 + 1 }
        val sky = skyLayout(seeds, 389f, 700f)
        assertEquals(700f, sky.h)
        assertTrue("the rows use the height", sky.stars.last().y - sky.stars.first().y > 250f)
    }

    /** The tasks card: lanterns spread like stars; art, titles (1-2 lines) and the pen-and-flame row never meet, and a crowded sky scrolls (its height grows past the view). */
    @Test fun lanternsOnTheCardKeepTheirArtTitlesAndBadgesApart() {
        val artW = LANTERN_W * 2.5f; val artH = LANTERN_H * 2.5f
        for ((w, h) in listOf(370f to 500f, 391f to 560f, 700f to 600f)) for (n in listOf(1, 12, 18, 21, 25)) {
            val sky = skyLayout(IntArray(n) { it * 7919 + 3 }, w, h, LANTERN_TITLE_GAP)
            if (n >= 18 && w < 400f) assertTrue("n $n: a crowded sky scrolls", sky.h > h)
            if (n == 25 && w < 400f) assertEquals("lantern rows sit ${LANTERN_CELL_H}dp apart", LANTERN_CELL_H, sky.stars[4].y - sky.stars[0].y, 10f)
            val things = sky.stars.mapIndexed { j, s ->
                val by = s.y + starBadgeDy(if (j % 2 == 0) 17f else STAR_TITLE_H, LANTERN_TITLE_GAP)
                listOf(
                    floatArrayOf(s.x - artW / 2f, s.y + LANTERN_DY - artH / 2f, s.x + artW / 2f, s.y + LANTERN_DY + artH / 2f),
                    floatArrayOf(s.x - sky.titleW / 2f, s.y + LANTERN_TITLE_GAP, s.x + sky.titleW / 2f, s.y + LANTERN_TITLE_GAP + (if (j % 2 == 0) 17f else STAR_TITLE_H)),
                    floatArrayOf(s.x - STAR_BADGE_DX - BADGE_R, by - BADGE_R, s.x - STAR_BADGE_DX + BADGE_R, by + BADGE_R),
                    floatArrayOf(s.x + STAR_BADGE_DX - BADGE_R, by - BADGE_R, s.x + STAR_BADGE_DX + BADGE_R, by + BADGE_R),
                )
            }
            for (t in things) for (r in t) assertTrue("w $w n $n: ${r.toList()} off the sky", r[0] >= 0f && r[2] <= w && r[1] >= 0f && r[3] <= sky.h)
            for (i in things.indices) for (j in things.indices) if (i != j) for (a in things[i]) for (b in things[j])
                assertFalse("w $w n $n: lantern $i and $j meet", meet(a, b))
        }
    }
}
