package app.familytv.user

import app.familytv.user.SharedStateRules.Meta
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SharedStateRulesTest {
    private fun json(text: String): JsonElement = JsonParser.parseString(text)
    private fun entry(key: String, value: String?, at: Long, deleted: Boolean = false) = SharedStateEntry(key, value?.let(::json), deleted, at)

    @Test
    fun aTieTakesThePortalsCopyWhenItDiffersSoTwoTvsDoNotStayApart() {
        val meta = Meta(updatedAt = 5, hash = 7)
        assertFalse(SharedStateRules.wins(meta, 5, remoteDeleted = false, remoteHash = 7))
        assertTrue(SharedStateRules.wins(meta, 5, remoteDeleted = false, remoteHash = 8))
        assertTrue(SharedStateRules.wins(meta, 5, remoteDeleted = true))
        assertFalse(SharedStateRules.wins(Meta(updatedAt = 5, deleted = true), 5, remoteDeleted = true))
        assertFalse(SharedStateRules.wins(meta, 4, remoteDeleted = false, remoteHash = 8))
    }

    @Test
    fun theLaterChangeWinsAndATieKeepsThisTv() {
        assertTrue(SharedStateRules.wins(null, 1))
        assertTrue(SharedStateRules.wins(Meta(updatedAt = 5), 6))
        assertFalse(SharedStateRules.wins(Meta(updatedAt = 5), 5))
        assertFalse(SharedStateRules.wins(Meta(updatedAt = 5), 4))
    }

    @Test
    fun aSkewedClockOnlyDecidesBetweenTheTwoStampsItMade() {
        // A TV whose clock is an hour slow saves after another saved: its older stamp loses, as the portal also decides.
        val meta = Meta(updatedAt = 10_000_000)
        assertFalse(SharedStateRules.wins(meta, 10_000_000 - 3_600_000))
    }

    @Test
    fun onlyNewOrChangedDocumentsAreSentAndRemovedOnesBecomeDeletions() {
        val a = json("[1]")
        val b = json("[2]")
        val meta = mapOf(
            "viewers" to Meta(1, SharedStateRules.hash(a)),
            "reminders" to Meta(1, SharedStateRules.hash(json("[0]"))),
            "v/gone/seen" to Meta(1, 7),
            "v/dead/seen" to Meta(1, 0, deleted = true),
        )
        val out = SharedStateRules.outgoing(mapOf("viewers" to a, "reminders" to b, "v/new/favourites" to a), meta, 99)
        assertEquals(setOf("reminders", "v/new/favourites", "v/gone/seen"), out.map { it.key }.toSet())
        assertNull(out.first { it.key == "v/gone/seen" }.value)
        assertTrue(out.all { it.updatedAt == 99L })
    }

    @Test
    fun aDocumentThatWasDeletedAndComesBackIsSentAgain() {
        val a = json("[1]")
        val out = SharedStateRules.outgoing(mapOf("v/k/seen" to a), mapOf("v/k/seen" to Meta(1, SharedStateRules.hash(a), deleted = true)), 5)
        assertEquals(listOf("v/k/seen"), out.map { it.key })
    }

    @Test
    fun anOversizeValueStaysOnThisTv() {
        val big = JsonArray().apply { repeat(8_000) { add("channel-number-$it") } }
        assertTrue(big.toString().length > SharedStateRules.VALUE_MAX)
        assertTrue(SharedStateRules.outgoing(mapOf("v/k/channels" to big), emptyMap(), 1).isEmpty())
    }

    @Test
    fun keysBelongToAViewerOnlyInTheKnownShapes() {
        assertEquals("kid-1", SharedStateRules.viewerOf("v/kid-1/seen"))
        assertNull(SharedStateRules.viewerOf("viewers"))
        assertNull(SharedStateRules.viewerOf("v/a/b/seen"))
        assertNull(SharedStateRules.viewerOf("v//seen"))
        assertNull(SharedStateRules.viewerOf("v/x/other"))
    }

    @Test
    fun theViewersDocumentComesFirstAndAMissingViewersDocumentsAreDropped() {
        val pulled = listOf(
            entry("v/dad/favourites", "[]", 2),
            entry("reminders", "[]", 2),
            entry("v/gone/seen", "[]", 2),
            entry("viewers", """[{"id":"dad","name":"Dad"}]""", 3),
        )
        val plan = SharedStateRules.plan(pulled, setOf("old"))
        assertEquals(listOf("viewers", "v/dad/favourites", "reminders"), plan.map { it.key })
    }

    @Test
    fun withoutAViewersDocumentTheLocalViewersDecide() {
        val plan = SharedStateRules.plan(listOf(entry("v/dad/seen", "[]", 1), entry("v/kid/seen", "[]", 1)), setOf("dad"))
        assertEquals(listOf("v/dad/seen"), plan.map { it.key })
    }

    @Test
    fun aDeletedViewersDocumentTakesTheirDocumentsWithIt() {
        val plan = SharedStateRules.plan(listOf(entry("viewers", null, 3, deleted = true), entry("v/dad/seen", "[]", 3), entry("reminders", "[]", 3)), setOf("dad"))
        assertEquals(listOf("viewers", "reminders"), plan.map { it.key })
    }

    @Test
    fun theLastEntryForAKeyIsTheOneApplied() {
        val plan = SharedStateRules.plan(listOf(entry("reminders", "[1]", 1), entry("reminders", "[2]", 2)), emptySet())
        assertEquals(listOf("[2]"), plan.map { it.value.toString() })
    }

    @Test
    fun theFirstMeetingJoinsListsInsteadOfReplacingThem() {
        val joined = SharedStateRules.firstMerge(
            SharedStateRules.VIEWERS,
            json("""[{"id":"dad","name":"Dad"},{"id":"kid","name":"Kid"}]"""),
            json("""[{"id":"dad","name":"Father"},{"id":"mum","name":"Mum"}]"""),
        )
        assertEquals(listOf("dad", "mum", "kid"), (joined as JsonArray).map { it.asJsonObject.get("id").asString })
        assertEquals("Father", joined[0].asJsonObject.get("name").asString)

        val favs = SharedStateRules.firstMerge("v/dad/favourites", json("""[{"kind":"movie","sourceId":"s","itemId":"1"}]"""), json("""[{"kind":"movie","sourceId":"s","itemId":"1"},{"kind":"live","sourceId":"s","itemId":"2"}]"""))
        assertEquals(2, (favs as JsonArray).size())
        assertEquals(json("""["a","b","c"]"""), SharedStateRules.firstMerge("v/dad/seen", json("""["c","a"]"""), json("""["a","b"]""")))
    }

    @Test
    fun aChannelSetupTakesTheProfilesCopy() {
        val remote = json("""{"hidden":[],"groups":[]}""")
        assertEquals(remote, SharedStateRules.firstMerge("v/dad/channels", json("""{"hidden":[{"sourceId":"s","streamId":"1","name":"x"}],"groups":[]}"""), remote))
    }

    @Test
    fun sameNamedViewersBecomeTheProfilesAndOthersAreAddedWithinTheCap() {
        val remote = listOf(Viewer("r1", "Dad"), Viewer("r2", "Kid", kids = true))
        val local = listOf(Viewer("l1", "  dad "), Viewer("l2", "Kid"), Viewer("l3", "Kid", kids = true), Viewer("l4", "Gran"), Viewer("r2", "Kid", kids = true))
        val join = SharedStateRules.joinViewers(local, remote, 8)
        // "dad" is Dad; "Kid" without the kids flag is someone else; the kids "Kid" is the profile's; r2 is already there.
        assertEquals(mapOf("l1" to "r1", "l3" to "r2"), join.remap)
        assertEquals(listOf("r1", "r2", "l2", "l4"), join.viewers.map { it.id })
        assertEquals(3, SharedStateRules.joinViewers(local, remote, 3).viewers.size)
        assertEquals(listOf("r1"), SharedStateRules.joinViewers(emptyList(), remote, 1).viewers.map { it.id })
    }
}
