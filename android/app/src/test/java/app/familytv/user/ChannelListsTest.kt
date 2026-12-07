package app.familytv.user

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.familytv.portal.Profile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

private val cbc = ListedChannel("s1", "10", "CBC")
private val ctv = ListedChannel("s1", "11", "CTV")
private val bbc = ListedChannel("s2", "10", "BBC One")

class ChannelSetupRulesTest {
    private val none = ChannelSetup()

    @Test
    fun hidingTakesAChannelOutOfEveryListOnce() {
        val setup = ChannelSetupRules.hide(ChannelSetupRules.hide(none, cbc), cbc)
        assertEquals(listOf(cbc), setup.hidden)
        assertTrue(setup.isHidden("s1", "10"))
        // The same stream id on another line is another channel.
        assertFalse(setup.isHidden("s2", "10"))
        val shown = ChannelSetupRules.visible(setup, listOf(cbc, ctv, bbc), { it.sourceId }, { it.streamId })
        assertEquals(listOf(ctv, bbc), shown)
        assertEquals(listOf(cbc, ctv, bbc), ChannelSetupRules.visible(ChannelSetupRules.unhide(setup, cbc), listOf(cbc, ctv, bbc), { it.sourceId }, { it.streamId }))
    }

    @Test
    fun aChannelAskedForByNameStaysInTheZapList() {
        val setup = ChannelSetupRules.hide(ChannelSetupRules.hide(none, cbc), bbc)
        // Kept by its full key: the same stream id on another line is still hidden.
        assertEquals(listOf(cbc, ctv), ChannelSetupRules.visible(setup, listOf(cbc, ctv, bbc), { it.sourceId }, { it.streamId }, keep = cbc.key))
    }

    @Test
    fun theHiddenKeysAreNotSavedAndAHugeListFiltersAtOnce() {
        val setup = (0 until 2000).fold(none) { s, i -> ChannelSetupRules.hide(s, ListedChannel("s", "$i", "C$i")) }
        val json = com.google.gson.Gson().toJson(setup)
        assertFalse(json.contains("hiddenKeys"))
        val back = com.google.gson.Gson().fromJson(json, ChannelSetup::class.java)
        assertEquals(2000, back.hidden.size)
        assertTrue(back.isHidden("s", "1999"))
        val all = (0 until 20_000).map { ListedChannel("s", "$it", "C$it") }
        assertEquals(18_000, ChannelSetupRules.visible(back, all, { it.sourceId }, { it.streamId }).size)
    }

    @Test
    fun groupsKeepCreationOrderAndRefuseBlankOrRepeatedNames() {
        var s = ChannelSetupRules.createGroup(none, "  Dad's news  ", "a")
        s = ChannelSetupRules.createGroup(s, "Kids", "b")
        assertEquals(listOf("Dad's news", "Kids"), s.groups.map { it.name })
        assertSame(s, ChannelSetupRules.createGroup(s, "   ", "c"))
        assertSame(s, ChannelSetupRules.createGroup(s, "kids", "c"))
        assertEquals("x".repeat(ChannelSetupRules.MAX_NAME), ChannelSetupRules.createGroup(none, "x".repeat(40), "d").groups.single().name)
    }

    @Test
    fun groupsAreCappedAtTwentyWithThreeHundredChannelsEach() {
        var s = none
        repeat(25) { s = ChannelSetupRules.createGroup(s, "G$it", "id$it") }
        assertEquals(ChannelSetupRules.MAX_GROUPS, s.groups.size)
        repeat(310) { s = ChannelSetupRules.addToGroup(s, "id0", ListedChannel("s", "$it", "C$it")) }
        assertEquals(ChannelSetupRules.MAX_CHANNELS, s.group("id0")!!.channels.size)
        assertEquals(0, s.group("id1")!!.channels.size)
    }

    @Test
    fun channelsJoinLeaveAndGroupsRenameAndDelete() {
        var s = ChannelSetupRules.createGroup(ChannelSetupRules.createGroup(none, "News", "n"), "Sport", "p")
        s = ChannelSetupRules.addToGroup(ChannelSetupRules.addToGroup(ChannelSetupRules.addToGroup(s, "n", cbc), "n", cbc), "n", ctv)
        assertEquals(listOf(cbc, ctv), s.group("n")!!.channels)
        s = ChannelSetupRules.removeFromGroup(s, "n", cbc)
        assertEquals(listOf(ctv), s.group("n")!!.channels)
        assertSame(s, ChannelSetupRules.renameGroup(s, "n", "sport"))
        s = ChannelSetupRules.renameGroup(s, "n", "World news")
        assertEquals(listOf("World news", "Sport"), s.groups.map { it.name })
        s = ChannelSetupRules.deleteGroup(s, "n")
        assertEquals(listOf("Sport"), s.groups.map { it.name })
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class ChannelListsTest {
    private val ctx = ApplicationProvider.getApplicationContext<Application>()
    private val withPin = Profile(parentalPin = "1234")

    private fun viewers() = Viewers(ctx.getSharedPreferences("viewers_cl", Context.MODE_PRIVATE))
    private fun lists(v: Viewers) = ChannelLists(ctx.getSharedPreferences("lists_cl", Context.MODE_PRIVATE), v)

    @Test
    fun eachViewerHasTheirOwnAndTheyKeepThemThroughRestarts() {
        val v = viewers()
        val dad = v.add(withPin, "Dad", kids = false)!!
        val kid = v.add(withPin, "Izaan", kids = true)!!
        val l = lists(v)
        // Nobody picked: the TV's own.
        l.hide(cbc)
        l.createGroup("Everyone")
        v.choose(dad)
        assertTrue(l.setup().hidden.isEmpty())
        l.hide(ctv)
        l.createGroup("Dad's news")
        l.addToGroup(l.setup().groups.single().id, ctv)
        v.choose(kid)
        assertTrue(l.setup().hidden.isEmpty() && l.setup().groups.isEmpty())
        v.choose(dad)
        val again = lists(v).setup()
        assertEquals(listOf(ctv), again.hidden)
        assertEquals("Dad's news", again.groups.single().name)
        assertEquals(listOf(ctv), again.groups.single().channels)
    }

    @Test
    fun aKidsViewerCannotHideUnhideOrGroup() {
        val v = viewers()
        val dad = v.add(withPin, "Dad", kids = false)!!
        val kid = v.add(withPin, "Izaan", kids = true)!!
        val l = lists(v)
        v.choose(kid)
        assertFalse(l.canEdit())
        val before = l.changes.value
        l.hide(cbc)
        l.createGroup("Mine")
        assertEquals(ChannelSetup(), l.setup())
        assertEquals(before, l.changes.value)
        v.choose(dad)
        assertTrue(l.canEdit())
    }
}
