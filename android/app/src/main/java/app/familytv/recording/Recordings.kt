package app.familytv.recording

import android.content.Context
import android.content.SharedPreferences
import android.os.StatFs
import com.google.gson.Gson
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File

/** What is saved: Gson reads and writes this. */
data class RecordingList(val items: List<Recording> = emptyList())

/**
 * The recordings on this TV: scheduled, running and finished, kept through restarts. Files live in
 * `filesDir/recordings` only (internal storage, never visible to other apps).
 */
class Recordings(private val prefs: SharedPreferences, val dir: File, private val clock: () -> Long = System::currentTimeMillis) {
    constructor(context: Context) : this(
        context.getSharedPreferences("recordings", Context.MODE_PRIVATE),
        File(context.filesDir, "recordings"),
    )

    private val gson = Gson()
    private val _changes = MutableStateFlow(0)

    /** Bumps whenever a recording is added, changed or removed. */
    val changes: StateFlow<Int> = _changes

    /** Everything, soonest first. */
    fun all(): List<Recording> = read().sortedBy { it.start }

    fun get(id: String) = read().firstOrNull { it.id == id }

    /** The recording that is running now, if any: the line is busy for as long as it is. */
    fun active(): Recording? = read().firstOrNull { it.state == RecordingRules.RECORDING }

    /** Finished recordings with a file, newest first: the shelf. */
    fun finished(): List<Recording> = read().filter { it.state == RecordingRules.DONE && it.file != null }.sortedByDescending { it.start }

    fun scheduled(): List<Recording> = read().filter { it.state == RecordingRules.SCHEDULED }.sortedBy { it.start }

    /** Null when [r] was added, else why not (shown to the viewer). */
    @Synchronized
    fun add(r: Recording): String? {
        val items = read()
        RecordingRules.conflict(items, r.start, r.stop)?.let {
            return "That clashes with ${it.title.ifBlank { it.channel }}. The line allows one stream, so two recordings can't overlap."
        }
        if (items.size >= RecordingRules.MAX_ITEMS) return "There are too many recordings. Delete some first."
        write(items + r)
        return null
    }

    @Synchronized
    fun update(id: String, change: (Recording) -> Recording) {
        val items = read()
        if (items.none { it.id == id }) return
        write(items.map { if (it.id == id) change(it) else it })
    }

    /** Removes [id] and its file. */
    @Synchronized
    fun remove(id: String) {
        val items = read()
        items.firstOrNull { it.id == id }?.file?.let { File(dir, it).delete() }
        write(items.filterNot { it.id == id })
    }

    /** Removes every finished or failed recording and its file; scheduled and running ones stay. */
    @Synchronized
    fun deleteAll() {
        val items = read()
        items.forEach { r -> r.file?.takeIf { r.state != RecordingRules.RECORDING }?.let { File(dir, it).delete() } }
        write(items.filter { it.state == RecordingRules.SCHEDULED || it.state == RecordingRules.RECORDING })
    }

    /** A scheduled recording whose time passed while the TV was off will never run: say so. */
    @Synchronized
    fun expireMissed() {
        val now = clock()
        val items = read()
        if (items.none { it.state == RecordingRules.SCHEDULED && it.stop <= now }) return
        write(items.map {
            if (it.state == RecordingRules.SCHEDULED && it.stop <= now) it.copy(state = RecordingRules.FAILED, note = "The TV was off when it was due.") else it
        })
    }

    /** A recording left "recording" by a crash or a restart is over: keep what was written. */
    @Synchronized
    fun settleInterrupted() {
        val items = read()
        if (items.none { it.state == RecordingRules.RECORDING }) return
        write(items.map {
            if (it.state != RecordingRules.RECORDING) it else {
                val size = it.file?.let { f -> File(dir, f).length() } ?: 0
                it.copy(state = if (size > 0) RecordingRules.DONE else RecordingRules.FAILED, bytes = size, note = "Stopped when the app closed.")
            }
        })
    }

    fun file(r: Recording): File? = r.file?.let { File(dir, it) }

    /** Names already used in the folder, so a new file never overwrites one. */
    fun takenNames(): Set<String> = (dir.list()?.toSet().orEmpty()) + read().mapNotNull { it.file }

    /** Bytes the recordings take on disk. */
    fun totalBytes(): Long = dir.listFiles()?.sumOf { it.length() } ?: 0

    /** Bytes free where the recordings go. */
    fun freeBytes(): Long {
        dir.mkdirs()
        return runCatching { StatFs(dir.path).availableBytes }.getOrDefault(0)
    }

    private fun read(): List<Recording> =
        prefs.getString(LIST, null)?.let { runCatching { gson.fromJson(it, RecordingList::class.java)?.items }.getOrNull() }.orEmpty()

    private fun write(items: List<Recording>) {
        prefs.edit().putString(LIST, gson.toJson(RecordingList(items))).apply()
        _changes.value++
    }

    companion object {
        private const val LIST = "list"
    }
}
