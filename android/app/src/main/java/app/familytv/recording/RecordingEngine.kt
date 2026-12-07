package app.familytv.recording

import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

/**
 * Copies a live stream into a file until [run]'s stop time, reconnecting and appending after a drop. It knows
 * nothing about Android, so it is tested with a local server. Free space is checked as it goes, and the size is
 * estimated from the first stretch ([probeMs]) so a recording that will not fit stops before it fills the disk.
 */
class RecordingEngine(
    private val client: OkHttpClient,
    private val free: () -> Long,
    private val clock: () -> Long = System::currentTimeMillis,
    private val report: (bytes: Long, note: String?) -> Unit = { _, _ -> },
    private val probeMs: Long = RecordingRules.PROBE_MS,
    private val retryMs: Long = 2_000,
    private val maxFailures: Int = 30,
    private val checkMs: Long = 2_000,
) {
    /** [abort] means the file is not worth keeping (it never fit, or never started). */
    data class Result(val bytes: Long, val note: String?, val abort: Boolean = false)

    @Volatile private var cancelled = false
    @Volatile private var call: Call? = null

    /** Ends the recording now, keeping what was written. */
    fun cancel() {
        cancelled = true
        call?.cancel()
    }

    fun run(url: String, file: File, stop: Long): Result {
        file.parentFile?.mkdirs()
        var bytes = file.length()
        val begin = clock()
        var probed = false
        var failures = 0
        val buf = ByteArray(64 * 1024)
        while (!cancelled && clock() < stop) {
            if (!RecordingRules.mayContinue(free())) return Result(bytes, "Stopped: less than 2 GB free.")
            val req = Request.Builder().url(url).build()
            val c = client.newCall(req).also { call = it }
            try {
                c.execute().use { resp ->
                    if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
                    val body = resp.body ?: throw IOException("No body")
                    val input = body.byteStream()
                    var lastCheck = clock()
                    var got = 0L
                    FileOutputStream(file, true).use { out ->
                        while (!cancelled) {
                            val n = input.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            bytes += n
                            got += n
                            failures = 0
                            val now = clock()
                            if (now >= stop) break
                            if (now - lastCheck >= checkMs) {
                                lastCheck = now
                                if (!RecordingRules.mayContinue(free())) return Result(bytes, "Stopped: less than 2 GB free.")
                                report(bytes, null)
                            }
                            if (!probed && now - begin >= probeMs) {
                                probed = true
                                val estimate = RecordingRules.estimateBytes(got, now - begin, stop - begin)
                                val text = RecordingRules.estimateText(estimate, free())
                                if (!RecordingRules.fits(estimate, free())) return Result(bytes, "Not enough space. $text", abort = true)
                                report(bytes, text)
                            }
                        }
                    }
                }
            } catch (e: IOException) {
                if (cancelled) break
            } finally {
                call = null
            }
            if (cancelled || clock() >= stop) break
            // The stream ended or dropped: wait a moment (so a dead line is not hammered) and join it again.
            if (++failures > maxFailures) return Result(bytes, "Lost the stream.", abort = bytes == 0L)
            val until = clock() + minOf(retryMs * failures, 10_000)
            while (!cancelled && clock() < until && clock() < stop) Thread.sleep(minOf(50, retryMs.coerceAtLeast(1)))
        }
        return Result(bytes, null, abort = bytes == 0L)
    }
}
