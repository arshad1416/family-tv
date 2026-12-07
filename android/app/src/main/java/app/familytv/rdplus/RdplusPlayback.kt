package app.familytv.rdplus

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.tv.material3.Text
import app.familytv.app
import app.familytv.data.MovieEntity
import app.familytv.data.SeriesEntity
import app.familytv.iptv.XtreamParser
import app.familytv.portal.Profile
import app.familytv.ui.FocusBox
import app.familytv.ui.Tv
import app.familytv.ui.TvButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Main-thread bridge to existing suspend playback helpers. It exists only while a page is mounted, and only while
 * [PlusGate] is on: with it off [movie] and [episode] answer false and the caller plays the IPTV stream as always.
 */
internal object RdplusPlayback {
    private var controller: RdplusController? = null

    /** True when the chooser took over this play request; false means play it the normal way. */
    suspend fun movie(ctx: Context, profile: Profile, row: MovieEntity, fromStart: Boolean): Boolean = withContext(Dispatchers.Main) {
        val c = controller
        if (!PlusGate.enabled || c == null) false else { c.movie(profile, row, fromStart); true }
    }
    suspend fun episode(ctx: Context, profile: Profile, row: SeriesEntity, episode: XtreamParser.Episode): Boolean = withContext(Dispatchers.Main) {
        val c = controller
        if (!PlusGate.enabled || c == null) false else { c.episode(profile, row, episode); true }
    }
    fun cancel() { controller?.cancel() }

    @Composable
    fun Host(profile: Profile, content: @Composable () -> Unit) {
        val context = LocalContext.current
        val scope = rememberCoroutineScope()
        val on = PlusGate.enabled
        // No controller exists while Plus is off, so nothing here can reach the portal, the resolver or the native library.
        val c = remember(on, context, scope, profile, context.app.portal.deviceId) { if (on) RdplusController(context, scope) else null }
        val lifecycle = LocalLifecycleOwner.current.lifecycle
        val viewerChanges by context.app.viewers.changes.collectAsState()
        val unlocked by context.app.adultUnlocked.collectAsState()
        DisposableEffect(c, lifecycle) {
            if (c == null) return@DisposableEffect onDispose { }
            controller = c
            val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_STOP) c.cancel() }
            lifecycle.addObserver(observer)
            onDispose { lifecycle.removeObserver(observer); if (controller === c) controller = null; c.close() }
        }
        LaunchedEffect(viewerChanges, unlocked) { c?.cancel() }
        content()
        val state = c?.state ?: return
        Dialog(onDismissRequest = c::cancel) {
            val first = remember(state) { FocusRequester() }
            Column(Modifier.widthIn(min = 280.dp, max = 640.dp).background(Tv.Raised, Tv.Shape).padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Choose stream", fontSize = 22.sp)
                TvButton("IPTV Stream", c::iptv, Modifier.fillMaxWidth().focusRequester(first), enabled = state != ChooserState.Loading)
                when (state) {
                    ChooserState.Source -> TvButton("Torrentio [RD+]", c::list, Modifier.fillMaxWidth())
                    ChooserState.Loading -> Text("Preparing stream…", color = Tv.Muted)
                    is ChooserState.Error -> {
                        Text(state.reason.message, color = Tv.Muted)
                        TvButton("List RD+ releases again", c::list, Modifier.fillMaxWidth())
                    }
                    is ChooserState.Releases -> {
                        Text("Torrentio [RD+] · Choose a release", fontSize = 16.sp)
                        if (state.rows.isEmpty()) Text("No matching releases. IPTV remains available.", color = Tv.Muted)
                        else RdplusReleaseChoices(state.rows, c::resolve)
                    }
                }
                TvButton("Cancel", c::cancel, if (state == ChooserState.Loading) Modifier.fillMaxWidth().focusRequester(first) else Modifier.fillMaxWidth())
                LaunchedEffect(state) { runCatching { first.requestFocus() } }
            }
        }
    }
}

/** Presentation-only chooser, also renderable with synthetic releases without starting a controller. */
@Composable
internal fun ColumnScope.RdplusReleaseChoices(rows: List<Choice>, onSelect: (Choice) -> Unit) {
    var filenameChoice by remember(rows) { mutableStateOf<Choice?>(null) }
    Text("Hold OK or long-press for the full filename; Menu on TV.", color = Tv.Muted, fontSize = 13.sp, lineHeight = 18.sp)
    LazyColumn(Modifier.weight(1f, fill = false).heightIn(max = 420.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items(rows, key = { it.id }) { row ->
            val description = remember(row) { row.description }
            FocusBox(onClick = { onSelect(row) }, onLongClick = { filenameChoice = row }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { focused ->
                val secondaryColor = if (focused) Tv.Text else Tv.Muted
                Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(description.primary, fontSize = 18.sp, lineHeight = 24.sp)
                    if (description.details.isNotBlank()) Text(description.details, color = secondaryColor, fontSize = 14.sp, lineHeight = 20.sp)
                    if (description.discriminator.isNotBlank()) Text(description.discriminator, color = secondaryColor, fontSize = 14.sp, lineHeight = 20.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
    filenameChoice?.let { row ->
        Dialog(onDismissRequest = { filenameChoice = null }) {
            val close = remember { FocusRequester() }
            Column(Modifier.widthIn(min = 240.dp, max = 640.dp).background(Tv.Raised, Tv.Shape).padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Full filename", fontSize = 20.sp, lineHeight = 26.sp)
                Column(Modifier.heightIn(max = 300.dp).verticalScroll(rememberScrollState())) {
                    Text(row.filename, fontSize = 14.sp, lineHeight = 22.sp)
                }
                TvButton("Close", { filenameChoice = null }, Modifier.fillMaxWidth().focusRequester(close))
                LaunchedEffect(row) { runCatching { close.requestFocus() } }
            }
        }
    }
}
