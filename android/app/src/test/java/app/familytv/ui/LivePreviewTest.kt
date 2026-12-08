package app.familytv.ui

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.familytv.FamilyTvApp
import app.familytv.data.ChannelEntity
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * A preview must never start after the line has been handed to full screen (or the app left), even when its
 * DB lookups were still suspended when OK was pressed: that was the cold-start double-audio bug.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = FamilyTvApp::class, shadows = [GlassHomeTest.LazyWorkManager::class], instrumentedPackages = ["androidx.work"])
class LivePreviewTest {
    private val channel = ChannelEntity("s", "100", "BBC News", 101, null, "1", null, null, 0, 0)

    /** Stands in for the DB lookups: suspends until [lookedUp] completes, and records whether a stream starts. */
    private class TestPreview(context: Context) : LivePreview(context) {
        val entered = CompletableDeferred<Unit>()
        val lookedUp = CompletableDeferred<Unit>()
        var started: String? = null

        override suspend fun resolveUrl(channel: ChannelEntity): String? {
            entered.complete(Unit)
            lookedUp.await()
            return "http://example.test/stream"
        }

        override fun start(url: String) {
            started = url
        }
    }

    private fun preview() = TestPreview(ApplicationProvider.getApplicationContext())

    @Test
    fun aHoldDuringTheLookupStartsNothing() = runBlocking {
        val preview = preview()
        val play = launch(Dispatchers.Default) { preview.play(channel) }
        preview.entered.await()
        preview.stopForFullScreen()
        preview.lookedUp.complete(Unit)
        withTimeout(5_000) { play.join() }
        assertNull(preview.started)
    }

    @Test
    fun aStopDuringTheLookupStartsNothing() = runBlocking {
        val preview = preview()
        val play = launch(Dispatchers.Default) { preview.play(channel) }
        preview.entered.await()
        preview.stop()
        preview.lookedUp.complete(Unit)
        withTimeout(5_000) { play.join() }
        assertNull(preview.started)
    }

    @Test
    fun aReleaseDuringTheLookupStartsNothing() = runBlocking {
        val preview = preview()
        val play = launch(Dispatchers.Default) { preview.play(channel) }
        preview.entered.await()
        preview.release()
        preview.lookedUp.complete(Unit)
        withTimeout(5_000) { play.join() }
        assertNull(preview.started)
    }

    @Test
    fun aHoldBeforeTheFollowDelayRunsStartsNothing() = runBlocking {
        val preview = preview()
        // OK during PreviewFollows' delay: held before play() is even called.
        preview.stopForFullScreen()
        withTimeout(5_000) { preview.play(channel) }
        assertNull(preview.started)
    }

    @Test
    fun aPlayAfterResumeStarts() = runBlocking {
        val preview = preview()
        preview.stopForFullScreen()
        preview.onResume()
        val play = launch(Dispatchers.Default) { preview.play(channel) }
        preview.entered.await()
        preview.lookedUp.complete(Unit)
        withTimeout(5_000) { play.join() }
        assertEquals("http://example.test/stream", preview.started)
    }
}
