package app.familytv.recording

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

private const val MIN = 60_000L
private const val NOW = 1_800_000_000_000L

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class RecordingsTest {
    private val ctx = ApplicationProvider.getApplicationContext<Context>()
    private var clock = NOW
    private val dir = File.createTempFile("recs", "").also { it.delete(); it.mkdirs() }

    private fun store(name: String) = Recordings(ctx.getSharedPreferences(name, Context.MODE_PRIVATE), dir) { clock }

    private fun rec(id: String, startMin: Long, stopMin: Long, state: String = RecordingRules.SCHEDULED, file: String? = null) =
        Recording(id = id, title = id, channel = "CBC", start = NOW + startMin * MIN, stop = NOW + stopMin * MIN, state = state, file = file)

    @Test
    fun overlappingRecordingsAreRefused() {
        val s = store("t1")
        assertNull(s.add(rec("a", 10, 40)))
        assertNotNull(s.add(rec("b", 30, 60)))
        assertNull(s.add(rec("c", 40, 60)))
        assertEquals(listOf("a", "c"), s.all().map { it.id })
    }

    @Test
    fun survivesARestart() {
        store("t2").add(rec("a", 10, 40))
        assertEquals("a", store("t2").get("a")?.id)
    }

    @Test
    fun aMissedRecordingIsMarkedFailed() {
        val s = store("t3")
        s.add(rec("a", 10, 40))
        clock = NOW + 50 * MIN
        s.expireMissed()
        assertEquals(RecordingRules.FAILED, s.get("a")?.state)
        assertTrue(s.scheduled().isEmpty())
    }

    @Test
    fun removingDeletesTheFile() {
        val s = store("t4")
        File(dir, "a.ts").writeBytes(ByteArray(10))
        s.add(rec("a", -60, -30, RecordingRules.DONE, "a.ts"))
        assertEquals(10, s.totalBytes())
        s.remove("a")
        assertFalse(File(dir, "a.ts").exists())
        assertNull(s.get("a"))
    }

    @Test
    fun deleteAllKeepsRunningAndScheduled() {
        val s = store("t5")
        File(dir, "d.ts").writeBytes(ByteArray(5))
        s.add(rec("done", -90, -60, RecordingRules.DONE, "d.ts"))
        s.add(rec("next", 100, 130))
        s.deleteAll()
        assertEquals(listOf("next"), s.all().map { it.id })
        assertFalse(File(dir, "d.ts").exists())
    }

    @Test
    fun aRecordingInterruptedByACrashKeepsWhatWasWritten() {
        val s = store("t6")
        File(dir, "r.ts").writeBytes(ByteArray(7))
        s.add(rec("run", -5, 20, RecordingRules.RECORDING, "r.ts"))
        s.settleInterrupted()
        val r = s.get("run")!!
        assertEquals(RecordingRules.DONE, r.state)
        assertEquals(7, r.bytes)
        assertNull(s.active())
    }

    @Test
    fun finishedListsNewestFirstAndSkipsOthers() {
        val s = store("t7")
        s.add(rec("old", -300, -270, RecordingRules.DONE, "o.ts"))
        s.add(rec("new", -100, -70, RecordingRules.DONE, "n.ts"))
        s.add(rec("fail", -200, -170, RecordingRules.FAILED))
        assertEquals(listOf("new", "old"), s.finished().map { it.id })
    }

    @Test
    fun takenNamesIncludeFilesAndRecords() {
        val s = store("t8")
        File(dir, "x.ts").writeBytes(ByteArray(1))
        s.add(rec("a", -60, -30, RecordingRules.DONE, "a.ts"))
        assertTrue(s.takenNames().containsAll(setOf("x.ts", "a.ts")))
    }
}
