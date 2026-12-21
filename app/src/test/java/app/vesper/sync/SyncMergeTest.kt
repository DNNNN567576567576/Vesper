package app.vesper.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** The pure merge rules. Device "a" merges from "b" unless a test swaps them. */
class SyncMergeTest {
    private fun note(uid: String, at: Long, text: String = "t", parent: String? = null, pos: Int = 0) = SyncNote(uid, at, "title", text, at, pos, parent)
    private fun lobe(uid: String, at: Long) = SyncLobe(uid, at, "L", 0, 0)
    private fun idea(uid: String, at: Long, lobe: String = "L", title: String = "i") = SyncIdea(uid, at, lobe, title, "", null, at)
    private fun branch(uid: String, at: Long, lobe: String = "L", name: String = "G") = SyncBranch(uid, at, lobe, name)
    private fun a(notes: List<SyncNote> = emptyList(), lobes: List<SyncLobe> = emptyList(), ideas: List<SyncIdea> = emptyList(), tombs: List<SyncTomb> = emptyList(), branches: List<SyncBranch> = emptyList()) = Snapshot(deviceId = "a", notes = notes, lobes = lobes, branches = branches, ideas = ideas, tombstones = tombs)
    private fun b(notes: List<SyncNote> = emptyList(), lobes: List<SyncLobe> = emptyList(), ideas: List<SyncIdea> = emptyList(), tombs: List<SyncTomb> = emptyList(), branches: List<SyncBranch> = emptyList()) = Snapshot(deviceId = "b", notes = notes, lobes = lobes, branches = branches, ideas = ideas, tombstones = tombs)

    @Test fun newestWins() {
        assertEquals(listOf(note("n", 2, "new")), merge(a(listOf(note("n", 1, "old"))), b(listOf(note("n", 2, "new"))), mapOf("notes:n" to 1)).notes)
        assertEquals(listOf(note("n", 2, "new")), merge(a(listOf(note("n", 2, "new"))), b(listOf(note("n", 1, "old"))), mapOf("notes:n" to 1)).notes)
    }

    @Test fun exactTieGoesToTheLargerDeviceIdOnBothDevices() {
        val x = note("n", 5, "from-a", pos = 1); val y = note("n", 5, "from-b", pos = 2)
        val seen = mapOf("notes:n" to 5L) // not a conflict: only the tie rule is in play
        assertEquals(listOf(y), merge(a(listOf(x)), b(listOf(y)), seen).notes)
        assertEquals(listOf(y), merge(b(listOf(y)), a(listOf(x)), seen).notes)
    }

    @Test fun oneSidedEditIsNoConflict() {
        val merged = merge(a(listOf(note("n", 2, "edited"))), b(listOf(note("n", 1, "base"))), mapOf("notes:n" to 1))
        assertEquals(1, merged.notes.size)
    }

    @Test fun bothEditedKeepsTheLoserAsCopy() {
        val merged = merge(a(listOf(note("n", 10, "mine"))), b(listOf(note("n", 20, "theirs"))), mapOf("notes:n" to 1))
        assertEquals(setOf("theirs", "mine"), merged.notes.map { it.content }.toSet())
        val copy = merged.notes.single { it.content == "mine" }
        assertEquals("title (other copy)", copy.title)
        assertEquals("n~10", copy.uid)
    }

    /** The hole in a wall-clock lastSyncAt rule: B's edit is older than A's last sync, yet A has never seen it. */
    @Test fun offlineEditOlderThanTheLastSyncIsStillAConflict() {
        val seen = mapOf("notes:n" to 50L) // A last saw version 50 from B, at wall-clock 200
        val merged = merge(a(listOf(note("n", 300, "A at 300"))), b(listOf(note("n", 100, "B at 100"))), seen)
        assertEquals(setOf("A at 300", "B at 100"), merged.notes.map { it.content }.toSet())
    }

    @Test fun bothDevicesBuildTheSameCopy() {
        val mine = a(listOf(note("n", 10, "mine"))); val theirs = b(listOf(note("n", 20, "theirs")))
        val seen = mapOf("notes:n" to 1L)
        assertEquals(merge(mine, theirs, seen).notes, merge(theirs.copy(deviceId = "a"), mine.copy(deviceId = "b"), seen).notes)
    }

    @Test fun aCopyDeletedByTheUserStaysDeleted() {
        val merged = merge(a(listOf(note("n", 10, "mine")), tombs = listOf(SyncTomb("notes", "n~10", 15))), b(listOf(note("n", 20, "theirs"))), mapOf("notes:n" to 1))
        assertEquals(listOf("n"), merged.notes.map { it.uid })
        assertEquals(listOf(SyncTomb("notes", "n~10", 15)), merged.tombstones)
    }

    @Test fun ideasConflictToo() {
        val l = lobe("L", 1)
        val merged = merge(a(lobes = listOf(l), ideas = listOf(idea("i", 10, title = "mine"))), b(lobes = listOf(l), ideas = listOf(idea("i", 20, title = "theirs"))), mapOf("ideas:i" to 1))
        assertEquals(setOf("theirs", "mine (other copy)"), merged.ideas.map { it.title }.toSet())
    }

    @Test fun firstSyncSameUidDifferentTextKeepsBoth() {
        assertEquals(2, merge(a(listOf(note("notes-1", 5, "x"))), b(listOf(note("notes-1", 6, "y"))), emptyMap()).notes.size)
    }

    @Test fun firstSyncSameUidSameTextIsOneRow() {
        val n = note("notes-1", 5)
        assertEquals(listOf(n), merge(a(listOf(n)), b(listOf(n)), emptyMap()).notes)
    }

    @Test fun firstSyncUnion() {
        val merged = merge(a(listOf(note("x", 5))), b(listOf(note("y", 6))), emptyMap())
        assertEquals(listOf("x", "y"), merged.notes.map { it.uid })
    }

    @Test fun oneSideEmpty() {
        assertEquals(listOf(note("y", 6)), merge(a(), b(listOf(note("y", 6))), emptyMap()).notes)
        val mine = a(listOf(note("x", 6)))
        assertEquals(mine, merge(mine, b(), emptyMap()))
    }

    @Test fun editBeatsOlderDelete() {
        val merged = merge(a(tombs = listOf(SyncTomb("notes", "n", 10))), b(listOf(note("n", 11))), emptyMap())
        assertEquals(listOf("n"), merged.notes.map { it.uid })
        assertTrue(merged.tombstones.isEmpty()) // revived rows clear their tombstone
    }

    @Test fun deleteBeatsOlderEditAndATieGoesToTheDelete() {
        for (at in listOf(9L, 10L)) {
            val merged = merge(a(listOf(note("n", at))), b(tombs = listOf(SyncTomb("notes", "n", 10))), emptyMap())
            assertTrue(merged.notes.isEmpty())
            assertEquals(listOf(SyncTomb("notes", "n", 10)), merged.tombstones)
        }
    }

    @Test fun tombstonesKeepTheNewestTime() {
        val merged = merge(a(tombs = listOf(SyncTomb("notes", "n", 3))), b(tombs = listOf(SyncTomb("notes", "n", 7))), emptyMap())
        assertEquals(listOf(SyncTomb("notes", "n", 7)), merged.tombstones)
    }

    @Test fun tombstonesOfDifferentTablesDontMix() {
        val merged = merge(a(listOf(note("n", 1))), b(tombs = listOf(SyncTomb("tasks", "n", 7))), emptyMap())
        assertEquals(1, merged.notes.size)
    }

    @Test fun aPageEditedAfterItsScrollWasDeletedBringsTheScrollBack() {
        val parent = note("p", 5); val page = note("c", 20, parent = "p")
        val tombs = listOf(SyncTomb("notes", "p", 10), SyncTomb("notes", "c", 10))
        val onDeleter = merge(a(tombs = tombs), b(listOf(parent, page)), emptyMap())
        val onEditor = merge(b(listOf(parent, page)).copy(deviceId = "a"), a(tombs = tombs).copy(deviceId = "b"), emptyMap())
        assertEquals(listOf(note("c", 20, parent = "p"), parent.copy(syncAt = 11)), onDeleter.notes)
        assertEquals(onDeleter.notes, onEditor.notes)
        assertTrue(onDeleter.tombstones.isEmpty())
    }

    @Test fun aLiveIdeaBringsItsDeletedLobeBack() {
        val l = lobe("L", 5); val i = idea("i", 20)
        val tombs = listOf(SyncTomb("lobes", "L", 10), SyncTomb("ideas", "i", 10))
        val merged = merge(a(tombs = tombs), b(lobes = listOf(l), ideas = listOf(i)), emptyMap())
        assertEquals(listOf(l.copy(syncAt = 11)), merged.lobes)
        assertEquals(listOf(i), merged.ideas)
    }

    @Test fun anIdeaWhoseLobeExistsNowhereIsRefused() {
        assertThrows(SyncException::class.java) { merge(a(), b(ideas = listOf(idea("i", 20, lobe = "ghost"))), emptyMap()) }
    }

    @Test fun aPageWhoseParentExistsNowhereStaysReachable() {
        assertNull(merge(a(), b(listOf(note("c", 1, parent = "ghost"))), emptyMap()).notes.single().parentUid)
    }

    @Test fun mergingTwiceChangesNothing() {
        val seen = mapOf("notes:n" to 1L)
        val mine = a(listOf(note("n", 10, "mine"), note("other", 3)), tombs = listOf(SyncTomb("notes", "x", 4)))
        val theirs = b(listOf(note("n", 20, "theirs"), note("y", 3)), tombs = listOf(SyncTomb("notes", "z", 4)))
        val once = merge(mine, theirs, seen)
        assertEquals(once, merge(once, theirs, seenAfter(seen, theirs)))
        assertEquals(once, merge(once, theirs, seen)) // even with the cursor lost, the copy already exists
    }

    @Test fun seenRemembersThePeersVersionNotOurs() {
        val seen = seenAfter(mapOf("notes:n" to 1), b(listOf(note("n", 5))))
        assertEquals(5L, seen["notes:n"])
        // our own edit stays "changed" against it, so a later peer edit is still a conflict
        assertEquals(2, merge(a(listOf(note("n", 9, "mine"))), b(listOf(note("n", 12, "theirs"))), seen).notes.size)
    }

    @Test fun lobesOnTheSameSlotSpreadOutTheSameWayOnBothDevices() {
        val mine = a(lobes = listOf(lobe("x", 5), SyncLobe("w", 4, "L", 0, 1))); val theirs = b(lobes = listOf(lobe("y", 6), SyncLobe("z", 7, "L", 0, 1)))
        val merged = merge(mine, theirs, emptyMap())
        assertEquals(4, merged.lobes.map { it.slot }.toSet().size)
        assertEquals(merged.lobes, merge(theirs.copy(deviceId = "a"), mine.copy(deviceId = "b"), emptyMap()).lobes)
        assertEquals(merged, merge(merged, theirs, emptyMap())) // settled: nothing moves again
    }

    @Test fun newestGroupNameWinsAndNeverMakesACopy() {
        val l = lobe("L", 1)
        val merged = merge(a(lobes = listOf(l), branches = listOf(branch("g", 10, name = "mine"))), b(lobes = listOf(l), branches = listOf(branch("g", 20, name = "theirs"))), emptyMap())
        assertEquals(listOf("theirs"), merged.branches.map { it.name })
    }

    @Test fun aDeletedGroupStaysDeletedAndAnOlderCopyDoesNotReviveIt() {
        val l = lobe("L", 1)
        val merged = merge(a(lobes = listOf(l), tombs = listOf(SyncTomb("branches", "g", 10))), b(lobes = listOf(l), branches = listOf(branch("g", 5))), emptyMap())
        assertTrue(merged.branches.isEmpty())
        assertEquals(listOf(SyncTomb("branches", "g", 10)), merged.tombstones)
    }

    @Test fun aGroupRenamedAfterItsDeleteComesBack() {
        val l = lobe("L", 1)
        val merged = merge(a(lobes = listOf(l), tombs = listOf(SyncTomb("branches", "g", 10))), b(lobes = listOf(l), branches = listOf(branch("g", 11))), emptyMap())
        assertEquals(listOf("g"), merged.branches.map { it.uid })
        assertTrue(merged.tombstones.isEmpty())
    }

    @Test fun anIdeaInADeletedGroupLandsOnTheLobeTheSameOnBothDevices() {
        val l = lobe("L", 1); val i = idea("i", 20).copy(branchUid = "g", link = "x", done = true)
        val deleter = a(lobes = listOf(l), tombs = listOf(SyncTomb("branches", "g", 10)))
        val mover = b(lobes = listOf(l), branches = listOf(branch("g", 5)), ideas = listOf(i))
        val here = merge(deleter, mover, emptyMap())
        val there = merge(mover.copy(deviceId = "a"), deleter.copy(deviceId = "b"), emptyMap())
        val landed = i.copy(branchUid = null, syncAt = 21)
        assertEquals(listOf(landed), here.ideas)
        assertEquals(here.ideas, there.ideas)
        assertEquals(here.branches, there.branches)
        assertEquals(here.ideas, merge(here, mover, emptyMap()).ideas) // settled
    }

    @Test fun aLiveGroupBringsItsDeletedLobeBack() {
        val l = lobe("L", 5); val g = branch("g", 20)
        val tombs = listOf(SyncTomb("lobes", "L", 10), SyncTomb("branches", "g", 10))
        val merged = merge(a(tombs = tombs), b(lobes = listOf(l), branches = listOf(g)), emptyMap())
        assertEquals(listOf(l.copy(syncAt = 11)), merged.lobes)
        assertEquals(listOf(g), merged.branches)
    }

    @Test fun aGroupWhoseLobeExistsNowhereIsRefused() {
        assertThrows(SyncException::class.java) { merge(a(), b(branches = listOf(branch("g", 20, lobe = "ghost"))), emptyMap()) }
    }

    @Test fun aConflictCopyKeepsItsGroupAndLink() {
        val l = lobe("L", 1); val g = branch("g", 1)
        val mine = idea("i", 10, title = "mine").copy(branchUid = "g", link = "x", done = true)
        val merged = merge(a(lobes = listOf(l), branches = listOf(g), ideas = listOf(mine)), b(lobes = listOf(l), branches = listOf(g), ideas = listOf(idea("i", 20, title = "theirs"))), mapOf("ideas:i" to 1))
        assertEquals(mine.copy(uid = "i~10", title = "mine (other copy)"), merged.ideas.single { it.uid != "i" })
    }

    @Test fun onlyTheLinkDifferingIsAConflictButOnlyDoneOrGroupIsNot() {
        val l = lobe("L", 1); val g = branch("g", 1)
        val seen = mapOf("ideas:i" to 1L)
        fun run(x: SyncIdea, y: SyncIdea) = merge(a(lobes = listOf(l), branches = listOf(g), ideas = listOf(x)), b(lobes = listOf(l), branches = listOf(g), ideas = listOf(y)), seen).ideas.size
        assertEquals(2, run(idea("i", 10).copy(link = "x"), idea("i", 20).copy(link = "y")))
        assertEquals(1, run(idea("i", 10).copy(done = true), idea("i", 20)))
        assertEquals(1, run(idea("i", 10).copy(branchUid = "g"), idea("i", 20)))
    }

    @Test fun damagedSnapshotsAreRefused() {
        assertThrows(SyncException::class.java) { b(listOf(note("n", 0))).validate() }
        assertThrows(SyncException::class.java) { b(listOf(note("", 1))).validate() }
        assertThrows(SyncException::class.java) { b(tombs = listOf(SyncTomb("posts", "n", 1))).validate() }
        assertThrows(SyncException::class.java) { b().copy(v = 99).validate() }
    }

    private fun goal(uid: String, at: Long, name: String = "Panduri") = SyncGoal(uid, at, name, 0, 1, at)
    @Test fun goalsMergeNewestWins() {
        val mine = Snapshot(deviceId = "a", goals = listOf(goal("G", 1)))
        val theirs = Snapshot(deviceId = "b", goals = listOf(goal("G", 2, "Panduri lessons"), goal("H", 4)))
        val m = merge(mine, theirs, emptyMap())
        assertEquals(listOf(goal("G", 2, "Panduri lessons"), goal("H", 4)), m.goals)
    }

    @Test fun aDeletedGoalStaysDeleted() {
        val mine = Snapshot(deviceId = "a", goals = listOf(goal("G", 1)))
        val theirs = Snapshot(deviceId = "b", tombstones = listOf(SyncTomb("goals", "G", 10)))
        val m = merge(mine, theirs, emptyMap())
        assertTrue(m.goals.isEmpty())
        assertEquals(listOf("goals:G"), m.tombstones.map { "${it.tbl}:${it.uid}" })
    }

    /** A version 2 file has no goals: merging it keeps ours as they are. */
    @Test fun aVersion2SnapshotLeavesGoalsAlone() {
        val mine = Snapshot(deviceId = "a", lobes = listOf(lobe("L", 1)), goals = listOf(goal("G", 1)))
        val v2 = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }.decodeFromString(Snapshot.serializer(), """{"v":2,"deviceId":"b","lobes":[{"uid":"L","syncAt":5,"name":"Work","colorIndex":0,"slot":0}]}""")
        v2.validate()
        val m = merge(mine, v2, emptyMap())
        assertEquals(mine.goals, m.goals)
        assertEquals("Work", m.lobes.single().name)
    }

    @Test fun learnTombstonesAreValid() {
        b(tombs = listOf(SyncTomb("goals", "g", 1), SyncTomb("goal_log", "g@2026-12-11", 1))).validate()
    }

    /** 3.8.0 dropped plans and steps: an older file still holding their rows and tombstones validates, merges, and leaves no trace of them. */
    @Test fun aVersion8FileWithPlansAndStepsMergesWithoutThem() {
        val v8 = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }.decodeFromString(Snapshot.serializer(), """{"v":8,"deviceId":"b",
            "lobes":[{"uid":"L","syncAt":5,"name":"Work","colorIndex":0,"slot":0}],
            "plans":[{"uid":"p1","syncAt":6,"day":20000,"text":"plan","done":false,"createdAt":1}],
            "goals":[{"uid":"G","syncAt":7,"name":"Panduri","position":0,"createdAt":1,"updatedAt":7}],
            "steps":[{"uid":"s1","syncAt":8,"goalUid":"G","title":"Suliko","position":0,"createdAt":1,"updatedAt":8}],
            "tombstones":[{"tbl":"notes","uid":"n0","deletedAt":3},{"tbl":"plans","uid":"p0","deletedAt":3},{"tbl":"steps","uid":"s0","deletedAt":4}]}""")
        v8.validate()
        val mine = Snapshot(v = SNAPSHOT_VERSION, deviceId = "a", notes = listOf(note("n1", 2)))
        val m = merge(mine, v8, emptyMap())
        assertEquals(listOf("n1"), m.notes.map { it.uid })
        assertEquals(listOf("L"), m.lobes.map { it.uid })
        assertEquals(listOf("G"), m.goals.map { it.uid })
        assertEquals(listOf("notes:n0"), m.tombstones.map { "${it.tbl}:${it.uid}" })
        assertEquals(m, merge(m, v8, emptyMap())) // and it settles
    }

    // ---- 2.7.9 the Bible canvas: cards and links ----

    private fun card(uid: String, at: Long, name: String = "Isaac", note: String = "", x: Float = 0f, y: Float = 0f, locked: Boolean = false) = SyncBibleCard(uid, at, name, note, "person", x, y, locked)
    private fun link(uid: String, at: Long, from: String, to: String, label: String = "son") = SyncBibleLink(uid, at, from, to, label)
    private fun bible(id: String, cards: List<SyncBibleCard> = emptyList(), links: List<SyncBibleLink> = emptyList(), tombs: List<SyncTomb> = emptyList()) =
        Snapshot(v = SNAPSHOT_VERSION, deviceId = id, bibleCards = cards, bibleLinks = links, tombstones = tombs)

    @Test fun cardsAndLinksUnionAndNewestWins() {
        val m = merge(bible("a", listOf(card("i", 1)), listOf(link("l", 2, "i", "x"))), bible("b", listOf(card("x", 1, "Abraham"), card("i", 5, "Isaac!"))), mapOf("bible_cards:i" to 1))
        assertEquals(listOf("Isaac!", "Abraham"), m.bibleCards.map { it.name })
        assertEquals(listOf("l"), m.bibleLinks.map { it.uid })
    }

    /** Moving (and locking) is no text conflict: both sides moved, the later one wins and no copy is made. */
    @Test fun bothMovedIsNoConflict() {
        val seen = mapOf("bible_cards:i" to 1L)
        val m = merge(bible("a", listOf(card("i", 10, x = 5f, y = 5f))), bible("b", listOf(card("i", 20, x = 90f, y = -3f, locked = true))), seen)
        assertEquals(listOf(card("i", 20, x = 90f, y = -3f, locked = true)), m.bibleCards)
        val back = merge(bible("b", listOf(card("i", 20, x = 90f, y = -3f, locked = true))), bible("a", listOf(card("i", 10, x = 5f, y = 5f))), seen)
        assertEquals(m.bibleCards, back.bibleCards)
    }

    @Test fun bothRenamedKeepsTheLoserAsACopyBesideIt() {
        val seen = mapOf("bible_cards:i" to 1L)
        val mine = bible("a", listOf(card("i", 10, "Isaac son of Abraham", x = 40f, y = 40f)))
        val theirs = bible("b", listOf(card("i", 20, "Yitzhak", x = 40f, y = 40f)))
        val m = merge(mine, theirs, seen)
        assertEquals(setOf("Yitzhak", "Isaac son of Abraham (other copy)"), m.bibleCards.map { it.name }.toSet())
        val copy = m.bibleCards.single { it.uid == "i~10" }
        assertEquals(64f to 64f, copy.x to copy.y) // beside its card, not under it
        assertEquals(m.bibleCards, merge(theirs.copy(deviceId = "a"), mine.copy(deviceId = "b"), seen).bibleCards) // the same copy on both devices
    }

    @Test fun aNoteEditedOnBothSidesIsAConflictToo() {
        val m = merge(bible("a", listOf(card("i", 10, note = "mine"))), bible("b", listOf(card("i", 20, note = "theirs"))), mapOf("bible_cards:i" to 1L))
        assertEquals(setOf("mine", "theirs"), m.bibleCards.map { it.note }.toSet())
    }

    /** A move on one side, a rename on the other: the later move wins, the rename is kept as a copy rather than lost. */
    @Test fun aRenameNeverGetsLostToAMove() {
        val m = merge(bible("a", listOf(card("i", 10, "Yitzhak"))), bible("b", listOf(card("i", 20, x = 50f))), mapOf("bible_cards:i" to 1L))
        assertTrue(m.bibleCards.any { it.name.startsWith("Yitzhak") })
        assertEquals(50f, m.bibleCards.single { it.uid == "i" }.x)
    }

    @Test fun anEchoOfOurOwnOlderCardIsNoConflict() {
        val sent = mapOf("bible_cards:i" to listOf(10L))
        val m = merge(bible("a", listOf(card("i", 12, "Isaac."))), bible("b", listOf(card("i", 10, "Isaac"))), mapOf("bible_cards:i" to 1L), sent = sent)
        assertEquals(listOf("Isaac."), m.bibleCards.map { it.name })
        assertEquals(listOf(10L), sentAfter(emptyMap(), emptyMap(), bible("a", listOf(card("i", 10))))["bible_cards:i"])
        assertEquals(7L, seenAfter(emptyMap(), bible("b", listOf(card("i", 7))))["bible_cards:i"])
    }

    @Test fun linksAreLastWriterWinsWithNoCopy() {
        val cards = listOf(card("i", 1), card("x", 1))
        val m = merge(bible("a", cards, listOf(link("l", 10, "i", "x", "son"))), bible("b", cards, listOf(link("l", 20, "i", "x", "heir"))), emptyMap())
        assertEquals(listOf(link("l", 20, "i", "x", "heir")), m.bibleLinks)
    }

    /** The other device deleted Abraham (and its links with him); our newer link to him must not dangle: it goes too. */
    @Test fun aLinkToACardDeletedElsewhereIsDropped() {
        val mine = bible("a", listOf(card("i", 1), card("x", 1, "Abraham")), listOf(link("l", 50, "i", "x"), link("keep", 2, "x", "i")))
        val theirs = bible("b", listOf(card("i", 1)), tombs = listOf(SyncTomb("bible_cards", "x", 10)))
        val m = merge(mine, theirs, emptyMap())
        assertEquals(listOf("i"), m.bibleCards.map { it.uid })
        assertTrue(m.bibleLinks.isEmpty())
        assertEquals(m.bibleLinks, merge(theirs.copy(deviceId = "a"), mine.copy(deviceId = "b"), emptyMap()).bibleLinks)
        assertEquals(m, merge(m, theirs, emptyMap())) // and stays settled
    }

    @Test fun aLinkToACardThatExistsNowhereIsDroppedNotRefused() {
        val m = merge(bible("a", listOf(card("i", 1))), bible("b", links = listOf(link("l", 3, "i", "ghost"), link("l2", 3, "ghost", "i"))), emptyMap())
        assertTrue(m.bibleLinks.isEmpty())
        assertEquals(listOf("i"), m.bibleCards.map { it.uid })
    }

    @Test fun aCardEditedAfterItsDeleteComesBackWithoutItsDeletedLinks() {
        val mine = bible("a", listOf(card("x", 30, "Abraham", x = 9f), card("i", 1)), listOf(link("l", 5, "i", "x")))
        val theirs = bible("b", listOf(card("i", 1)), tombs = listOf(SyncTomb("bible_cards", "x", 10), SyncTomb("bible_links", "l", 10)))
        val m = merge(mine, theirs, emptyMap())
        assertEquals(setOf("x", "i"), m.bibleCards.map { it.uid }.toSet())
        assertTrue(m.bibleLinks.isEmpty())
    }

    /** A version 3 file has no Bible: merging it keeps ours as they are. */
    @Test fun aVersion3SnapshotLeavesTheBibleAlone() {
        val mine = bible("a", listOf(card("i", 1), card("x", 1)), listOf(link("l", 2, "i", "x"))).copy(lobes = listOf(lobe("L", 1)))
        val v3 = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }.decodeFromString(Snapshot.serializer(), """{"v":3,"deviceId":"b","lobes":[{"uid":"L","syncAt":5,"name":"Work","colorIndex":0,"slot":0}],"goals":[{"uid":"G","syncAt":3,"name":"Panduri","position":0,"createdAt":1,"updatedAt":1}]}""")
        v3.validate()
        val m = merge(mine, v3, emptyMap())
        assertEquals(mine.bibleCards, m.bibleCards)
        assertEquals(mine.bibleLinks, m.bibleLinks)
        assertEquals("Work", m.lobes.single().name)
        assertEquals("Panduri", m.goals.single().name)
    }

    @Test fun aVersion9FileRoundTripsAndOlderBuildsStopAtItsNumber() {
        val s = bible("a", listOf(card("i", 1, note = "laughter", locked = true).copy(thoughts = "mine", nameKa = "ისააკი", noteKa = "სიცილი", thoughtsKa = "ჩემი", moments = "born\nbound", momentsKa = "დაიბადა")),
            listOf(link("l", 2, "i", "i").copy(labelKa = "ძე"))).copy(dailyLog = listOf(log("p", "2026-11-24", 3)), goalLog = listOf(learned("g", "2026-12-11", 4)))
        val text = kotlinx.serialization.json.Json.encodeToString(Snapshot.serializer(), s)
        assertTrue(text.contains("\"v\":9"))
        assertTrue(text.contains("\"goalLog\""))
        assertEquals(s, kotlinx.serialization.json.Json { ignoreUnknownKeys = true }.decodeFromString(Snapshot.serializer(), text))
        assertEquals(9, SNAPSHOT_VERSION)
        assertThrows(SyncException::class.java) { s.copy(v = SNAPSHOT_VERSION + 1).validate() } // how an 8 build meets our 9
    }

    // ---- 3.0.x character pages and Georgian texts ----

    /** A version 5 file (3.0.7 and before) reads with "" for the new fields, and merging it never blanks ours, even where its card wins. */
    @Test fun aVersion5FileKeepsOurThoughtsAndGeorgian() {
        val mine = bible("a", listOf(card("i", 10, note = "laughter").copy(thoughts = "faith", nameKa = "ისააკი", noteKa = "სიცილი", thoughtsKa = "რწმენა")),
            listOf(link("l", 10, "i", "i").copy(labelKa = "ძე")))
        val v5 = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }.decodeFromString(Snapshot.serializer(),
            """{"v":5,"deviceId":"b","bibleCards":[{"uid":"i","syncAt":20,"name":"Isaac","note":"laughter","x":5.0,"y":6.0},{"uid":"n","syncAt":3,"name":"Noah","x":0.0,"y":0.0}],"bibleLinks":[{"uid":"l","syncAt":20,"fromUid":"i","toUid":"i","label":"son"}]}""")
        v5.validate()
        assertTrue(v5.v >= MERGEABLE_VERSION)
        assertEquals(listOf("", "", "", ""), v5.bibleCards[0].let { listOf(it.thoughts, it.nameKa, it.noteKa, it.thoughtsKa) })
        val m = merge(mine, v5, mapOf("bible_cards:i" to 10L))
        val i = m.bibleCards.single { it.uid == "i" }
        assertEquals(listOf(5f, 20L), listOf(i.x, i.syncAt)) // its move won
        assertEquals(listOf("faith", "ისააკი", "სიცილი", "რწმენა"), listOf(i.thoughts, i.nameKa, i.noteKa, i.thoughtsKa))
        assertEquals("ძე", m.bibleLinks.single().labelKa)
        assertEquals("", m.bibleCards.single { it.uid == "n" }.thoughts)
        assertEquals(2, m.bibleCards.size) // no copy: its text only lacked what it can't know
    }

    @Test fun aThoughtsOrGeorgianEditTravelsAndBothSidesKeepTheirText() {
        val seen = mapOf("bible_cards:i" to 1L)
        val base = card("i", 1, note = "laughter")
        // only one side edited: it wins, no copy
        val one = merge(bible("a", listOf(base)), bible("b", listOf(base.copy(syncAt = 5, thoughts = "faith tested", nameKa = "ისააკი"))), seen)
        assertEquals(listOf(base.copy(syncAt = 5, thoughts = "faith tested", nameKa = "ისააკი")), one.bibleCards)
        // both edited the thoughts: the later wins, the other stays as a copy beside it, marked in both languages
        val m = merge(bible("a", listOf(base.copy(syncAt = 10, thoughts = "mine", nameKa = "ისააკი"))), bible("b", listOf(base.copy(syncAt = 20, thoughts = "theirs", nameKa = "ისააკი"))), seen)
        assertEquals(listOf("theirs", "mine"), m.bibleCards.sortedBy { it.uid }.map { it.thoughts })
        assertEquals("ისააკი (other copy)", m.bibleCards.single { it.thoughts == "mine" }.nameKa)
        assertEquals("Isaac (other copy)", m.bibleCards.single { it.thoughts == "mine" }.name)
    }

    // ---- 3.2.x big moments ----

    /** A v6 (and so a v5) file reads with "" moments, and merging it never blanks ours, even where its card wins. */
    @Test fun aVersion6Or5FileKeepsOurMoments() {
        val mine = bible("a", listOf(card("i", 10, note = "laughter").copy(thoughts = "faith", moments = "born\nbound", momentsKa = "დაიბადა")))
        for (v in listOf(6, 5)) {
            val old = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }.decodeFromString(Snapshot.serializer(),
                """{"v":$v,"deviceId":"b","bibleCards":[{"uid":"i","syncAt":20,"name":"Isaac","note":"laughter","x":5.0,"y":6.0,"thoughts":"faith"}]}""")
            old.validate()
            assertEquals(listOf("", ""), old.bibleCards[0].let { listOf(it.moments, it.momentsKa) })
            val i = merge(mine, old, mapOf("bible_cards:i" to 10L)).bibleCards.single() // no copy
            assertEquals(listOf(5f, 20L), listOf(i.x, i.syncAt)) // its move won
            assertEquals(listOf("faith", "born\nbound", "დაიბადა"), listOf(i.thoughts, i.moments, i.momentsKa))
        }
    }

    @Test fun aMomentsEditOnBothSidesKeepsBoth() {
        val seen = mapOf("bible_cards:i" to 1L)
        val base = card("i", 1)
        val m = merge(bible("a", listOf(base.copy(syncAt = 10, moments = "mine"))), bible("b", listOf(base.copy(syncAt = 20, moments = "theirs"))), seen)
        assertEquals(listOf("theirs", "mine"), m.bibleCards.sortedBy { it.uid }.map { it.moments })
        val ka = merge(bible("a", listOf(base.copy(syncAt = 10, momentsKa = "ჩემი"))), bible("b", listOf(base.copy(syncAt = 20, momentsKa = "მათი"))), seen)
        assertEquals(listOf("მათი", "ჩემი"), ka.bibleCards.sortedBy { it.uid }.map { it.momentsKa })
    }

    // ---- 2.8.0 the daily log ----
    private fun log(item: String, date: String, at: Long, done: Boolean = true) = SyncDailyLog(app.vesper.data.dailyLogUid(item, date), at, item, date, done)

    /** A version 4 file (2.7.9) has no daily log: it still reads and merges, and keeps ours as it is. */
    @Test fun aVersion4SnapshotLeavesTheLogAlone() {
        val mine = Snapshot(v = SNAPSHOT_VERSION, deviceId = "a", lobes = listOf(lobe("L", 1)), dailyLog = listOf(log("p", "2026-11-23", 2), log("p", "2026-11-24", 3, done = false)))
        val v4 = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }.decodeFromString(Snapshot.serializer(), """{"v":4,"deviceId":"b","lobes":[{"uid":"L","syncAt":5,"name":"Daily","colorIndex":0,"slot":0}],"bibleCards":[{"uid":"c","syncAt":4,"name":"Abraham","x":1.0,"y":2.0}]}""")
        v4.validate()
        assertTrue(v4.v >= MERGEABLE_VERSION)
        val m = merge(mine, v4, emptyMap())
        assertEquals(mine.dailyLog, m.dailyLog)
        assertEquals("Daily", m.lobes.single().name)
        assertEquals(listOf("c"), m.bibleCards.map { it.uid })
    }

    /** Both devices log the same item on the same day under one uid: one row, the later tick wins, and nothing is ever copied. */
    @Test fun theSameItemAndDayIsOneRow() {
        val a = Snapshot(v = SNAPSHOT_VERSION, deviceId = "a", dailyLog = listOf(log("p", "2026-11-24", 10)))
        val b = Snapshot(v = SNAPSHOT_VERSION, deviceId = "b", dailyLog = listOf(log("p", "2026-11-24", 12, done = false), log("w", "2026-11-24", 11)))
        val ma = merge(a, b, emptyMap()); val mb = merge(b, a, emptyMap())
        assertEquals(ma.dailyLog, mb.dailyLog)
        assertEquals(listOf(log("p", "2026-11-24", 12, done = false), log("w", "2026-11-24", 11)), ma.dailyLog)
        Snapshot(v = SNAPSHOT_VERSION, deviceId = "x", tombstones = listOf(SyncTomb("daily_log", "p@2026-11-24", 1))).validate() // a known table
    }

    // ---- 3.6.0 the learn log ----
    private fun learned(goal: String, date: String, at: Long, done: Boolean = true) = SyncGoalLog(app.vesper.data.goalLogUid(goal, date), at, goal, date, done)

    /** A version 7 file (3.5.x) has no learn log: it still reads and merges, and keeps ours as it is. */
    @Test fun aVersion7SnapshotLeavesTheLearnLogAlone() {
        val mine = Snapshot(v = SNAPSHOT_VERSION, deviceId = "a", goals = listOf(SyncGoal("G", 1, "Panduri", 0, 1, 1)), goalLog = listOf(learned("G", "2026-12-10", 2), learned("G", "2026-12-11", 3, done = false)))
        val v7 = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }.decodeFromString(Snapshot.serializer(), """{"v":7,"deviceId":"b","goals":[{"uid":"G","syncAt":5,"name":"Panduri!","position":0,"createdAt":1,"updatedAt":5}],"dailyLog":[{"uid":"p@2026-12-11","syncAt":4,"itemUid":"p","date":"2026-12-11","done":true}]}""")
        v7.validate()
        assertTrue(v7.v >= MERGEABLE_VERSION && v7.goalLog.isEmpty())
        val m = merge(mine, v7, emptyMap())
        assertEquals(mine.goalLog, m.goalLog)
        assertEquals("Panduri!", m.goals.single().name)
        assertEquals(1, m.dailyLog.size)
    }

    /** One row per goal and day on every device: the later mark wins, a tombstone deletes, nothing is copied. */
    @Test fun theSameGoalAndDayIsOneRowAndDeletesTravel() {
        val a = Snapshot(v = SNAPSHOT_VERSION, deviceId = "a", goalLog = listOf(learned("G", "2026-12-11", 10), learned("H", "2026-12-01", 2)))
        val b = Snapshot(v = SNAPSHOT_VERSION, deviceId = "b", goalLog = listOf(learned("G", "2026-12-11", 12, done = false), learned("G", "2026-12-09", 11)),
            tombstones = listOf(SyncTomb("goal_log", "H@2026-12-01", 5)))
        val ma = merge(a, b, emptyMap()); val mb = merge(b, a, emptyMap())
        assertEquals(ma.goalLog, mb.goalLog)
        assertEquals(listOf(learned("G", "2026-12-09", 11), learned("G", "2026-12-11", 12, done = false)), ma.goalLog)
        b.validate() // goal_log is a known table
    }

    @Test fun bibleTombstonesAreValidAndDamagedRowsAreNot() {
        b(tombs = listOf(SyncTomb("bible_cards", "c", 1), SyncTomb("bible_links", "l", 1))).validate()
        assertThrows(SyncException::class.java) { bible("b", listOf(card("", 1))).validate() }
        assertThrows(SyncException::class.java) { bible("b", links = listOf(link("l", 0, "a", "b"))).validate() }
    }
}
