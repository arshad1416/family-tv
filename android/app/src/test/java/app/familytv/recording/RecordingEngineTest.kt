package app.familytv.recording

import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

private const val GB = 1024L * 1024 * 1024
private const val CHUNK = 50_000

class RecordingEngineTest {
    private lateinit var server: MockWebServer
    private lateinit var dir: File
    private val hits = AtomicInteger()
    private val statuses = ArrayDeque<Int>()

    @Before
    fun setUp() {
        dir = File.createTempFile("rec", "").also { it.delete(); it.mkdirs() }
        server = MockWebServer().apply {
            dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    hits.incrementAndGet()
                    val code = synchronized(statuses) { statuses.removeFirstOrNull() } ?: 200
                    return if (code != 200) MockResponse().setResponseCode(code)
                    else MockResponse().setBody(Buffer().write(ByteArray(CHUNK) { 7 }))
                }
            }
            start()
        }
    }

    @After
    fun tearDown() {
        server.shutdown()
        dir.deleteRecursively()
    }

    private fun engine(free: () -> Long = { 50 * GB }, report: (Long, String?) -> Unit = { _, _ -> }, maxFailures: Int = 30) =
        RecordingEngine(OkHttpClient(), free, report = report, probeMs = 100_000, retryMs = 5, maxFailures = maxFailures, checkMs = 10)

    private fun url() = server.url("/live/u/p/1.ts").toString()

    @Test
    fun reconnectsAfterTheStreamEndsAndAppends() {
        val file = File(dir, "a.ts")
        val result = engine().run(url(), file, System.currentTimeMillis() + 600)
        assertTrue("it came back for more", hits.get() >= 2)
        assertEquals(file.length(), result.bytes)
        assertEquals(0L, file.length() % CHUNK)
        assertTrue(file.length() >= 2L * CHUNK)
        assertFalse(result.abort)
    }

    @Test
    fun givesUpWhenTheStreamStaysDown() {
        synchronized(statuses) { repeat(10) { statuses.add(404) } }
        val result = engine(maxFailures = 2).run(url(), File(dir, "b.ts"), System.currentTimeMillis() + 5_000)
        assertEquals("Lost the stream.", result.note)
        assertTrue(result.abort)
    }

    @Test
    fun survivesABriefOutage() {
        synchronized(statuses) { repeat(2) { statuses.add(503) } }
        val file = File(dir, "c.ts")
        val result = engine().run(url(), file, System.currentTimeMillis() + 500)
        assertTrue(file.length() > 0)
        assertFalse(result.abort)
        assertEquals(null, result.note)
    }

    @Test
    fun refusesToStartUnderTwoGigabytes() {
        val result = engine(free = { GB }).run(url(), File(dir, "d.ts"), System.currentTimeMillis() + 5_000)
        assertNotNull(result.note)
        assertEquals(0, hits.get())
    }

    @Test
    fun stopsWhenSpaceRunsOutMidway() {
        var free = 50 * GB
        val file = File(dir, "e.ts")
        val result = engine(free = { free }, report = { _, _ -> free = GB }).run(url(), file, System.currentTimeMillis() + 5_000)
        assertEquals("Stopped: less than 2 GB free.", result.note)
        assertTrue("what was written is kept", file.length() > 0)
        assertFalse(result.abort)
    }

    @Test
    fun cancelKeepsWhatWasWritten() {
        val file = File(dir, "f.ts")
        val e = engine()
        val t = Thread { Thread.sleep(150); e.cancel() }.also { it.start() }
        val result = e.run(url(), file, System.currentTimeMillis() + 60_000)
        t.join()
        assertTrue(file.length() > 0)
        assertEquals(file.length(), result.bytes)
    }

    @Test
    fun abortsWhenTheEstimateWillNotFit() {
        // A clock that moves 50 ms a look, so the first chunk's 50 KB counts as a rate: over 100 hours that is far more than 1 GB.
        var ticks = 0L
        val base = System.currentTimeMillis()
        val eng = RecordingEngine(OkHttpClient(), free = { 3 * GB }, clock = { ticks += 50; base + ticks }, probeMs = 0, retryMs = 5, checkMs = 10)
        val result = eng.run(url(), File(dir, "g.ts"), base + 100 * 3_600_000L)
        assertTrue(result.abort)
        assertTrue(result.note!!.startsWith("Not enough space. About"))
    }
}
