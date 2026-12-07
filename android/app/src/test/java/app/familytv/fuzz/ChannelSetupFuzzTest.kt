package app.familytv.fuzz

import app.familytv.user.ChannelGroup
import app.familytv.user.ChannelSetup
import app.familytv.user.ChannelSetupRules
import app.familytv.user.ListedChannel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

/** Random hide, unhide and group edits (seeded, so a failure repeats) never break the caps or the uniqueness the lists rely on. */
class ChannelSetupFuzzTest {
    private val names = listOf(
        "", "   ", "News", "news", " NEWS ", "Dad's news", "Kids 👶🎨", "👨‍👩‍👧‍👦 family room",
        "الأخبار", "חדשות וספורט", "a".repeat(24), "a".repeat(25), "b".repeat(300),
        "x".repeat(23) + "😀", "tab\tand\nnewline", "%_'\"\\", "\u0000nul",
    )

    private fun channel(r: Random) = ListedChannel(if (r.nextInt(10) == 0) "" else "s${r.nextInt(4)}", "${r.nextInt(400)}", names[r.nextInt(names.size)])

    private fun step(s: ChannelSetup, r: Random, ids: MutableList<String>): ChannelSetup = when (r.nextInt(8)) {
        0 -> ChannelSetupRules.hide(s, channel(r))
        1 -> ChannelSetupRules.unhide(s, channel(r))
        2 -> ChannelSetupRules.createGroup(s, names[r.nextInt(names.size)], "g${ids.size}").also { if (it != s) ids += "g${ids.size}" }
        3 -> if (ids.isEmpty()) s else ChannelSetupRules.renameGroup(s, ids[r.nextInt(ids.size)], names[r.nextInt(names.size)])
        4 -> if (ids.isEmpty()) s else ChannelSetupRules.deleteGroup(s, ids[r.nextInt(ids.size)])
        5, 6 -> if (ids.isEmpty()) s else ChannelSetupRules.addToGroup(s, ids[r.nextInt(ids.size)], channel(r))
        else -> if (ids.isEmpty()) s else ChannelSetupRules.removeFromGroup(s, ids[r.nextInt(ids.size)], channel(r))
    }

    private fun check(s: ChannelSetup, why: String) {
        assertTrue("$why: too many hidden", s.hidden.size <= 2000)
        assertEquals("$why: hidden keys repeat", s.hidden.size, s.hidden.map { it.key }.toSet().size)
        assertTrue("$why: too many groups", s.groups.size <= ChannelSetupRules.MAX_GROUPS)
        assertEquals("$why: group ids repeat", s.groups.size, s.groups.map { it.id }.toSet().size)
        assertEquals("$why: group names repeat", s.groups.size, s.groups.map { it.name.lowercase() }.toSet().size)
        s.groups.forEach { g ->
            assertTrue("$why: blank group name", g.name.isNotBlank())
            assertTrue("$why: long group name", g.name.length <= ChannelSetupRules.MAX_NAME)
            assertFalse("$why: group name ends mid-character: ${g.name}", g.name.isNotEmpty() && Character.isHighSurrogate(g.name.last()))
            assertTrue("$why: group too big", g.channels.size <= ChannelSetupRules.MAX_CHANNELS)
            assertEquals("$why: group channels repeat", g.channels.size, g.channels.map { it.key }.toSet().size)
        }
    }

    @Test fun randomEditsKeepTheCapsAndTheUniqueness() {
        for (seed in 1L..300L) {
            val r = Random(seed)
            val ids = mutableListOf<String>()
            var s = ChannelSetup()
            repeat(250) { i ->
                s = step(s, r, ids)
                check(s, "seed $seed step $i")
            }
        }
    }

    @Test fun theSameEditsInTheSameOrderGiveTheSameSetup() {
        for (seed in 1L..100L) {
            fun run(): ChannelSetup {
                val r = Random(seed)
                val ids = mutableListOf<String>()
                var s = ChannelSetup()
                repeat(150) { s = step(s, r, ids) }
                return s
            }
            assertEquals("seed $seed", run(), run())
        }
    }

    @Test fun hidingAndAddingTwiceChangesNothing() {
        for (seed in 1L..100L) {
            val r = Random(seed)
            val ids = mutableListOf<String>()
            var s = ChannelSetup()
            repeat(80) { s = step(s, r, ids) }
            val c = ListedChannel("s1", "7", "Seven")
            val hidden = ChannelSetupRules.hide(s, c)
            assertEquals(hidden, ChannelSetupRules.hide(hidden, c))
            ids.firstOrNull { id -> s.group(id) != null }?.let { id ->
                val added = ChannelSetupRules.addToGroup(s, id, c)
                assertEquals(added, ChannelSetupRules.addToGroup(added, id, c))
            }
        }
    }

    @Test fun mergingIsRepeatableAndNeverBreaksTheCaps() {
        for (seed in 1L..150L) {
            val r = Random(seed)
            fun build(): ChannelSetup {
                val ids = mutableListOf<String>()
                var s = ChannelSetup()
                repeat(120) { s = step(s, r, ids) }
                return s
            }
            val mine = build()
            val theirs = build()
            val once = ChannelSetupRules.merge(mine, theirs)
            check(once, "seed $seed merge")
            assertEquals("seed $seed: merging again changed it", once, ChannelSetupRules.merge(once, theirs))
            assertTrue("seed $seed: lost hidden channels", mine.hidden.all { h -> once.hidden.any { it.key == h.key } })
            assertTrue("seed $seed: lost groups", mine.groups.all { g -> once.groups.any { it.id == g.id } })
        }
    }

    @Test fun mergingTheSetupIntoItselfChangesNothing() {
        for (seed in 1L..100L) {
            val r = Random(seed)
            val ids = mutableListOf<String>()
            var s = ChannelSetup()
            repeat(120) { s = step(s, r, ids) }
            assertEquals("seed $seed", s, ChannelSetupRules.merge(s, s))
        }
    }

    @Test fun oddGroupNamesAreKeptWholeOrRefused() {
        names.forEach { name ->
            val s = ChannelSetupRules.createGroup(ChannelSetup(), name, "g")
            if (name.isBlank()) assertTrue("blank name made a group", s.groups.isEmpty())
            else assertEquals(1, s.groups.size)
            s.groups.forEach { check(s, "name '$name'") }
        }
        // A name cut at the limit never leaves half an emoji.
        val cut = ChannelSetupRules.createGroup(ChannelSetup(), "x".repeat(23) + "😀", "g").groups.single().name
        assertEquals("x".repeat(23), cut)
        assertEquals(ChannelGroup("g", "x".repeat(23)), ChannelSetupRules.createGroup(ChannelSetup(), "x".repeat(23) + "😀", "g").groups.single())
    }
}
