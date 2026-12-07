package app.familytv.user

import androidx.test.core.app.ApplicationProvider
import app.familytv.FamilyTvApp
import app.familytv.portal.PortalClient
import app.familytv.portal.Profile
import app.familytv.ui.GlassHomeTest
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.QueueDispatcher
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** One TV against a portal that answers as scripted: what it takes in, and what it sends back. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = FamilyTvApp::class, shadows = [GlassHomeTest.LazyWorkManager::class], instrumentedPackages = ["androidx.work"])
class SharedStateSyncTest {
    private val app get() = ApplicationProvider.getApplicationContext<FamilyTvApp>()
    private val server = MockWebServer().apply { (dispatcher as QueueDispatcher).setFailFast(true); start() }

    @After fun tearDown() = server.shutdown()

    private fun shared(): SharedState = runBlocking {
        val portal = PortalClient(app, server.url("/").toString().trimEnd('/'))
        server.enqueue(MockResponse().setBody("""{"deviceId":"d1","deviceToken":"t"}"""))
        portal.ensureRegistered()
        server.takeRequest()
        SharedState(app, portal)
    }

    private fun pull(entries: String, seq: Int) = server.enqueue(MockResponse().setBody("""{"profile":"p1","entries":[$entries],"seq":$seq,"more":false}"""))
    private fun pushed(n: Int = 1) = repeat(n) { server.enqueue(MockResponse().setBody("""{"ok":true}""")) }

    @Test
    fun viewersAndTheirListsArriveFromAnotherTvAndAreNotSentBack() = runBlocking {
        val state = shared()
        val viewers = """{"key":"viewers","value":[{"id":"dad","name":"Dad"},{"id":"kid","name":"Kid","kids":true}],"updatedAt":1000}"""
        val favs = """{"key":"v/dad/favourites","value":[{"kind":"live","sourceId":"s","itemId":"1","name":"CBC","addedAt":5}],"updatedAt":1000}"""
        val setup = """{"key":"v/dad/channels","value":{"hidden":[{"sourceId":"s","streamId":"9","name":"Shop"}],"groups":[]},"updatedAt":1000}"""
        pull("$viewers,$favs,$setup", 3)
        state.sync()
        assertEquals(listOf("Dad", "Kid"), app.viewers.all().map { it.name })
        assertTrue(app.viewers.all()[1].kids)
        assertEquals(listOf("CBC"), app.viewers.favouritesOf("dad").map { it.name })
        assertEquals(listOf("9"), app.channelLists.setupOf("dad").hidden.map { it.streamId })
        // Nothing of this TV's own to send: the pull was the only request.
        assertEquals(2, server.requestCount)
    }

    @Test
    fun aViewerRemovedElsewhereIsRemovedHereWithTheirLists() = runBlocking {
        val state = shared()
        val dad = app.viewers.add(Profile(), "Dad", false)!!
        val kid = app.viewers.add(Profile(), "Mum", false)!!
        app.viewers.setFavourites(kid.id, listOf(FavouriteEntity("live", "s", "1", "CBC", 1)))
        // The first meeting joins the lists (this TV's Mum is kept and shared); only after that can the profile remove her.
        pull("", 0)
        pushed()
        state.sync()
        assertEquals(setOf(dad.id, kid.id), app.viewers.all().map { it.id }.toSet())
        requests()
        pull("""{"key":"viewers","value":[{"id":"${dad.id}","name":"Dad"}],"updatedAt":${System.currentTimeMillis() + 10_000}}""", 1)
        pushed()
        state.sync()
        assertEquals(listOf(dad.id), app.viewers.all().map { it.id })
        assertTrue(app.viewers.favouritesOf(kid.id).isEmpty())
    }

    /** Every request made since the last call: its method and path, and its body. */
    private fun requests(): List<Pair<String, String>> = generateSequence { server.takeRequest(10, java.util.concurrent.TimeUnit.MILLISECONDS) }
        .map { "${it.method} ${it.path}" to it.body.readUtf8() }.toList()

    @Test
    fun anEditHereIsSentOnceAndAViewerRemovedHereIsSentAsADeletion() = runBlocking {
        val state = shared()
        val dad = app.viewers.add(Profile(), "Dad", false)!!
        app.viewers.setFavourites(dad.id, listOf(FavouriteEntity("live", "s", "1", "CBC", 1)))
        pull("", 0)
        pushed()
        state.sync()
        val first = requests()
        assertEquals(listOf("GET /api/device/state?since=0", "POST /api/device/state"), first.map { it.first })
        assertTrue(first[1].second.contains(dad.id))

        pull("", 0)
        state.sync()
        assertEquals("nothing changed, nothing sent", listOf("GET /api/device/state?since=0"), requests().map { it.first })

        app.viewers.remove(dad)
        pull("", 0)
        pushed()
        state.sync()
        val body = requests()[1].second
        assertTrue(body, body.contains("\"deleted\":true"))
    }

    @Test
    fun aSecondTvsSameNamedViewerBecomesTheProfilesWithBothFavourites() = runBlocking {
        val state = shared()
        val mine = app.viewers.add(Profile(), " dad", false)!!
        val other = app.viewers.add(Profile(), "Mum", false)!!
        app.viewers.setFavourites(mine.id, listOf(FavouriteEntity("live", "s", "1", "CBC", 5)))
        pull(
            """{"key":"viewers","value":[{"id":"prof-dad","name":"Dad"}],"updatedAt":1000},""" +
                """{"key":"v/prof-dad/favourites","value":[{"kind":"live","sourceId":"s","itemId":"2","name":"CTV","addedAt":6}],"updatedAt":1000}""",
            2,
        )
        pushed(3)
        state.sync()
        assertEquals(listOf("prof-dad", other.id), app.viewers.all().map { it.id })
        assertEquals(setOf("CTV", "CBC"), app.viewers.favouritesOf("prof-dad").map { it.name }.toSet())
        assertTrue(app.viewers.favouritesOf(mine.id).isEmpty())
        // The join goes out: the viewers list and Dad's favourites.
        val sent = requests().filter { it.first.startsWith("POST") }.joinToString { it.second }
        assertTrue(sent, sent.contains("Mum") && sent.contains("CBC"))
    }
}
