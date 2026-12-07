package app.familytv.fuzz

import app.familytv.user.SharedStateEntry
import app.familytv.user.SharedStateRules
import app.familytv.user.SharedStateRules.Meta
import app.familytv.user.Viewer
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonNull
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

/** What a profile's TVs share, as pure rules (seeded): three TVs and a portal that converge, deletions, clocks that disagree, hostile documents. */
private const val base = 1_800_000_000_000L

class SharedStateFuzzTest {
    private val keys = listOf("viewers", "reminders", "v/a/favourites", "v/a/channels", "v/b/seen")

    /** The portal as the Worker keeps it: one row a key, a change later than the row's replaces it, any push moves the row's seq. */
    private class Portal {
        class Row(var value: JsonElement?, var updatedAt: Long, var seq: Long)
        val rows = LinkedHashMap<String, Row>()
        var seq = 0L
        fun push(outs: List<SharedStateRules.Out>) {
            for (o in outs) {
                val row = rows[o.key]
                seq++
                if (row == null) rows[o.key] = Row(o.value, o.updatedAt, seq)
                else {
                    if (o.updatedAt > row.updatedAt) { row.value = o.value; row.updatedAt = o.updatedAt }
                    row.seq = seq
                }
            }
        }
        fun pull(since: Long) = rows.filter { it.value.seq > since }.entries.sortedBy { it.value.seq }
            .map { SharedStateEntry(it.key, it.value.value, it.value.value == null, it.value.updatedAt) }
        fun live() = rows.filter { it.value.value != null }.mapValues { it.value.value!! }
    }

    /** One TV: its documents, what it last synced of each, how far it has pulled, and a clock that is [skewSeconds] off. */
    private class Tv(val index: Int, val skewSeconds: Int) {
        val local = LinkedHashMap<String, JsonElement>()
        val meta = HashMap<String, Meta>()
        var seen = 0L

        /** Never the same instant as another TV's (the index sets the second's place among three), and later with each step. */
        fun clock(step: Int) = base + (step * 3L + index + skewSeconds * 3L) * 1000

        fun pull(portal: Portal) {
            val pulled = portal.pull(seen)
            seen = portal.seq
            for (e in SharedStateRules.plan(pulled, SharedStateRules.viewerIds(local["viewers"]))) {
                val m = meta[e.key]
                val gone = e.deleted || e.value == null || e.value.isJsonNull
                if (!SharedStateRules.wins(m, e.updatedAt, gone, e.value?.takeUnless { gone }?.let(SharedStateRules::hash))) continue
                if (gone) { local.remove(e.key); meta[e.key] = Meta(e.updatedAt, 0, deleted = true) }
                else { local[e.key] = e.value!!; meta[e.key] = Meta(e.updatedAt, SharedStateRules.hash(e.value!!)) }
            }
        }

        fun push(portal: Portal, now: Long) {
            val out = SharedStateRules.outgoing(local, meta, now)
            portal.push(out)
            out.forEach { meta[it.key] = Meta(it.updatedAt, it.value?.let(SharedStateRules::hash) ?: 0, deleted = it.value == null) }
        }

        fun sync(portal: Portal, now: Long) { pull(portal); push(portal, now) }
    }

    private fun doc(r: Random, key: String): JsonElement =
        if (key == "viewers") JsonArray().apply { listOf("a", "b").forEach { id -> add(JsonObject().apply { addProperty("id", id); addProperty("name", "n${r.nextInt(9)}") }) } }
        else JsonArray().apply { repeat(r.nextInt(4)) { add(JsonPrimitive(r.nextInt(1000))) } }

    @Test fun threeTvsEditingAndSyncingInAnyOrderEndWithTheSameDocumentsAsThePortal() {
        for (seed in 1..60) {
            val r = Random(seed.toLong())
            val portal = Portal()
            // Clocks apart by up to five minutes, either way.
            val tvs = List(3) { Tv(it, r.nextInt(201) - 100) }
            repeat(80) { step ->
                val tv = tvs[r.nextInt(3)]
                when (r.nextInt(6)) {
                    0, 1 -> {
                        val k = keys[r.nextInt(keys.size)]
                        // A viewer's documents only make sense with the viewers they hang off, as the app makes them.
                        if (k != "viewers" && "viewers" !in tv.local) tv.local["viewers"] = doc(r, "viewers")
                        tv.local[k] = doc(r, k)
                    }
                    2 -> tv.local.remove(keys.drop(1)[r.nextInt(keys.size - 1)])
                    3, 4 -> tv.sync(portal, tv.clock(step))
                    else -> if (r.nextBoolean()) tv.pull(portal) else tv.push(portal, tv.clock(step))
                }
            }
            // Everyone syncs until nothing moves: a few rounds are enough, and none may need more than the number of TVs.
            repeat(4) { round -> tvs.forEachIndexed { i, tv -> tv.sync(portal, tv.clock(1000 + round * 3 + i)) } }
            val expected = portal.live()
            for (tv in tvs) assertEquals("seed $seed: TV ${tv.index} agrees with the portal", expected.mapValues { it.value.toString() }, tv.local.mapValues { it.value.toString() })
            // And a further round changes nothing, anywhere.
            val before = portal.rows.mapValues { it.value.updatedAt to it.value.value?.toString() }
            tvs.forEachIndexed { i, tv -> tv.sync(portal, tv.clock(2000 + i)) }
            assertEquals("seed $seed: settled", before, portal.rows.mapValues { it.value.updatedAt to it.value.value?.toString() })
        }
    }

    @Test fun aTvWhoseClockRunsBehindTakesWhatWonInsteadOfKeepingItsOwnForGood() {
        val portal = Portal()
        val ahead = Tv(0, 0)
        val behind = Tv(1, -600)  // ten minutes slow
        ahead.local["reminders"] = JsonParser.parseString("""["ahead"]""")
        ahead.sync(portal, ahead.clock(10))
        behind.sync(portal, behind.clock(11))
        behind.local["reminders"] = JsonParser.parseString("""["behind"]""")
        // The edit is made after the other TV's, but this TV's clock says it was long before.
        behind.sync(portal, behind.clock(12))
        ahead.sync(portal, ahead.clock(13))
        behind.sync(portal, behind.clock(14))
        assertEquals("""["ahead"]""", behind.local["reminders"].toString())
        assertEquals("""["ahead"]""", ahead.local["reminders"].toString())
    }

    @Test fun twoChangesAtOneInstantEndWithTheFirstOnBothTvs() {
        val portal = Portal()
        val a = Tv(0, 0)
        val b = Tv(1, 0)
        a.pull(portal)
        b.pull(portal)
        a.local["viewers"] = JsonParser.parseString("""[{"id":"a","name":"A"}]""")
        b.local["viewers"] = JsonParser.parseString("""[{"id":"b","name":"B"}]""")
        // Both send before either has heard of the other's change, and with the same time.
        a.push(portal, base)
        b.push(portal, base)
        a.pull(portal)
        b.pull(portal)
        assertEquals(a.local["viewers"].toString(), b.local["viewers"].toString())
        assertEquals(portal.rows["viewers"]!!.value.toString(), b.local["viewers"].toString())
    }

    @Test fun aDeletionBeatsAnOlderEditAndAnEditBeatsAnOlderDeletion() {
        val portal = Portal()
        val a = Tv(0, 0)
        val b = Tv(1, 0)
        a.local["reminders"] = JsonParser.parseString("[1]")
        a.sync(portal, base)
        b.sync(portal, base + 1)
        a.local.remove("reminders")
        a.sync(portal, base + 10)
        b.sync(portal, base + 11)
        assertNull(b.local["reminders"])
        b.local["reminders"] = JsonParser.parseString("[2]")
        b.sync(portal, base + 20)
        a.sync(portal, base + 21)
        assertEquals("[2]", a.local["reminders"].toString())
        // A deletion stamped before the edit it meets loses to it.
        a.local.remove("reminders")
        a.sync(portal, base + 5)
        b.sync(portal, base + 30)
        assertEquals("[2]", b.local["reminders"].toString())
    }

    @Test fun outgoingNeverSendsAnOversizeDocumentOrRepeatsWhatIsSynced() {
        val r = Random(11)
        repeat(300) {
            val local = LinkedHashMap<String, JsonElement>()
            val meta = HashMap<String, Meta>()
            repeat(r.nextInt(6)) {
                val k = keys[r.nextInt(keys.size)]
                val size = if (r.nextInt(5) == 0) SharedStateRules.VALUE_MAX + r.nextInt(3) - 1 else r.nextInt(50)
                local[k] = JsonPrimitive("x".repeat(size))
                if (r.nextBoolean()) meta[k] = Meta(base, SharedStateRules.hash(local[k]!!), deleted = r.nextInt(4) == 0)
            }
            repeat(r.nextInt(3)) { meta["v/gone${it}/seen"] = Meta(base, 1, deleted = r.nextBoolean()) }
            val out = SharedStateRules.outgoing(local, meta, base + 5)
            assertTrue("no repeated key", out.map { it.key }.toSet().size == out.size)
            for (o in out) {
                if (o.value != null) assertTrue("room in the portal's 64 KB", o.value.toString().length <= SharedStateRules.VALUE_MAX)
                else assertTrue("a deletion only for a key synced as a document", meta[o.key]?.deleted == false && o.key !in local)
            }
            // What was just sent is not sent again.
            val after = HashMap(meta).also { m -> out.forEach { m[it.key] = Meta(it.updatedAt, it.value?.let(SharedStateRules::hash) ?: 0, it.value == null) } }
            assertTrue(SharedStateRules.outgoing(local, after, base + 6).isEmpty())
        }
    }

    @Test fun planKeepsTheViewersFirstDropsStrangersAndLastWriteOfAKeyWins() {
        val r = Random(12)
        repeat(500) {
            val pulled = List(r.nextInt(12)) { n ->
                val key = (keys + listOf("v/zed/seen", "v/zed/channels", "weird", "")).let { it[r.nextInt(it.size)] }
                val deleted = r.nextInt(4) == 0
                SharedStateEntry(key, if (deleted) null else doc(r, if (key == "viewers") "viewers" else "x"), deleted, base + n)
            }
            val localIds = setOf("a", "b").filter { r.nextBoolean() }.toSet()
            val plan = SharedStateRules.plan(pulled, localIds)
            assertEquals("one entry a key", plan.size, plan.map { it.key }.toSet().size)
            plan.forEachIndexed { i, e -> if (e.key == "viewers") assertEquals("viewers come first", 0, i) }
            for (e in plan) assertEquals("the last of a key wins", pulled.last { it.key == e.key }, e)
            val viewers = pulled.lastOrNull { it.key == "viewers" }
            val ids = if (viewers != null) (if (viewers.deleted) emptySet() else SharedStateRules.viewerIds(viewers.value)) else localIds
            for (e in plan) SharedStateRules.viewerOf(e.key)?.let { assertTrue("a viewer who isn't here has no documents", it in ids) }
        }
    }

    @Test fun hostileViewerDocumentsNeverThrow() {
        val docs = listOf(
            "null", "1", "\"x\"", "[]", "{}", "[null]", "[1,2]", "[[]]", "[{}]", """[{"id":null}]""", """[{"id":{}}]""", """[{"id":[1]}]""", """[{"id":1}]""", """[{"id":true,"name":5}]""",
            """[{"id":"a"},{"id":"a"}]""", """[{"__proto__":{"id":"x"}}]""", """{"id":"a"}""", "[" + "{\"id\":\"q\"},".repeat(500) + "{}]",
        )
        for (d in docs) {
            val v = JsonParser.parseString(d)
            SharedStateRules.viewerIds(v)
            SharedStateRules.plan(listOf(SharedStateEntry("viewers", v, false, 1), SharedStateEntry("v/q/seen", v, false, 2)), emptySet())
            SharedStateRules.firstMerge("viewers", v, v)
            SharedStateRules.firstMerge("viewers", JsonArray(), v)
            SharedStateRules.firstMerge("reminders", v, JsonParser.parseString("""[{"sourceId":"s","streamId":"1","start":5}]"""))
            SharedStateRules.firstMerge("v/a/favourites", JsonParser.parseString("""[{"kind":"live","sourceId":"s","itemId":"1"},null,5,"x"]"""), v)
        }
        assertEquals(setOf("a", "q"), SharedStateRules.viewerIds(JsonParser.parseString("""[{"id":"a"},{"id":"q"},{"id":null},{"id":{}},5]""")))
        assertTrue(SharedStateRules.viewerIds(JsonNull.INSTANCE).isEmpty())
    }

    @Test fun firstMergeJoinsListsWithoutRepeatsAndTakesThePortalsForAnythingElse() {
        val r = Random(13)
        repeat(500) {
            fun list() = JsonArray().apply { (0..4).shuffled(r).take(r.nextInt(6)).forEach { n -> add(JsonObject().apply { addProperty("kind", "live"); addProperty("sourceId", "s"); addProperty("itemId", "$n") }) } }
            val local = list()
            val remote = list()
            val merged = SharedStateRules.firstMerge("v/a/favourites", local, remote) as JsonArray
            fun id(e: JsonElement) = e.asJsonObject.get("itemId").asString
            val remoteIds = remote.map(::id)
            assertEquals("the portal's come first, as they were", remote.toList(), merged.toList().take(remote.size()))
            val extra = merged.toList().drop(remote.size()).map(::id)
            assertEquals("only what the portal lacks is added, once each", extra.toSet().size, extra.size)
            assertTrue(extra.none { it in remoteIds })
            assertTrue("nothing local is lost", local.all { id(it) in merged.map(::id) })
        }
        val scalar = JsonPrimitive(3)
        assertEquals(scalar, SharedStateRules.firstMerge("v/a/seen", JsonArray(), scalar))
        assertEquals(scalar, SharedStateRules.firstMerge("v/a/seen", scalar, scalar))
    }

    @Test fun joiningViewersKeepsIdsUniqueWithinTheLimitAndMapsEverySameNamedOne() {
        val r = Random(14)
        val names = listOf("Mum", " mum ", "Dad", "Izaan", "IZAAN", "", " ", "é", "É", "A".repeat(30))
        repeat(2000) {
            fun viewers(prefix: String, ids: (Int) -> Int) = List(r.nextInt(10)) { Viewer("$prefix${ids(it)}", names[r.nextInt(names.size)], r.nextBoolean()) }
            val local = viewers("l") { it }
            val remote = viewers("r") { r.nextInt(6) }
            val max = 1 + r.nextInt(8)
            val join = SharedStateRules.joinViewers(local, remote, max)
            assertTrue("within the limit", join.viewers.size <= max)
            assertEquals("ids are unique", join.viewers.size, join.viewers.map { it.id }.toSet().size)
            assertTrue("the profile's own come first, in order", join.viewers.take(remote.distinctBy { it.id }.take(max).size).map { it.id } == remote.distinctBy { it.id }.take(max).map { it.id })
            for ((from, to) in join.remap) {
                assertTrue("remapped to a viewer that is there", join.viewers.any { it.id == to })
                assertFalse("never to itself", from == to)
                val a = local.first { it.id == from }
                val b = join.viewers.first { it.id == to }
                assertTrue("same name and kids flag", a.kids == b.kids && a.name.trim().equals(b.name.trim(), ignoreCase = true))
            }
            // A joined TV that already had the profile's viewers changes nothing.
            assertEquals(join.viewers, SharedStateRules.joinViewers(join.viewers, join.viewers, max).viewers)
        }
    }

    @Test fun viewerKeysOnlyNameAViewerWhenTheyAreWellFormed() {
        for (k in listOf("v/a/seen", "v/A_b-1/favourites", "v/${"a".repeat(40)}/channels")) assertEquals(k, k.split("/")[1], SharedStateRules.viewerOf(k))
        for (k in listOf("viewers", "reminders", "v//seen", "v/a/other", "v/a b/seen", "v/${"a".repeat(41)}/seen", "x/v/a/seen", "v/é/seen", "")) assertNull(k, SharedStateRules.viewerOf(k))
    }
}
