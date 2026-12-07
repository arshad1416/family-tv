package app.familytv.portal

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.familytv.rdplus.PlusGate
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Family TV+ follows the portal's per-profile switch, in its config and its heartbeat, and fails closed. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class PlusGateWiringTest {
    private val server = MockWebServer().apply { start() }
    private val ctx = ApplicationProvider.getApplicationContext<Context>()
    private val prefs = ctx.getSharedPreferences("portal", Context.MODE_PRIVATE)
    private val portal = PortalClient(ctx, server.url("/").toString())

    @Before fun paired() {
        prefs.edit().putString("token", "t").putString("deviceId", "d").commit()
        PlusGate.off()
    }

    @After fun tearDown() {
        server.shutdown()
        prefs.edit().clear().commit()
        PlusGate.off()
    }

    private fun config(body: String) = server.enqueue(MockResponse().setBody(body))

    @Test fun offUntilThePortalSaysPlus() {
        assertFalse(PlusGate.enabled)
        assertEquals(0, server.requestCount)
    }

    @Test fun configTurnsItOnAndOff() = runBlocking {
        config("""{"paired":true,"plus":true}""")
        portal.config()
        assertTrue(PlusGate.enabled)
        config("""{"paired":true,"plus":false}""")
        portal.config()
        assertFalse(PlusGate.enabled)
    }

    @Test fun aConfigWithoutPlusMeansOff() = runBlocking {
        config("""{"paired":true,"plus":true}""")
        portal.config()
        config("""{"paired":true}""")
        portal.config()
        assertFalse(PlusGate.enabled)
    }

    @Test fun heartbeatFollowsTheSwitchToo() = runBlocking {
        server.enqueue(MockResponse().setBody("""{"paired":true,"commands":[],"plus":true}"""))
        portal.heartbeat(emptyMap())
        assertTrue(PlusGate.enabled)
        server.enqueue(MockResponse().setBody("""{"paired":true,"commands":[]}"""))
        portal.heartbeat(emptyMap())
        assertFalse(PlusGate.enabled)
    }

    @Test fun anUnpairedAnswerTurnsItOff() = runBlocking {
        config("""{"paired":true,"plus":true}""")
        portal.config()
        server.enqueue(MockResponse().setBody("""{"paired":false,"commands":null,"plus":true}"""))
        portal.heartbeat(emptyMap())
        assertFalse(PlusGate.enabled)
    }

    @Test fun aRejectedTokenTurnsItOff() = runBlocking {
        config("""{"paired":true,"plus":true}""")
        portal.config()
        server.enqueue(MockResponse().setResponseCode(401))
        runCatching { portal.heartbeat(emptyMap()) }
        assertFalse(PlusGate.enabled)
    }

    @Test fun resettingTheDeviceTurnsItOff() = runBlocking {
        config("""{"paired":true,"plus":true}""")
        portal.config()
        portal.reset()
        assertFalse(PlusGate.enabled)
    }
}
