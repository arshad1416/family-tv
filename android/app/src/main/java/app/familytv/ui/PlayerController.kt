package app.familytv.ui

import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.text.CueGroup
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.DefaultTimeBar
import androidx.media3.ui.PlayerView
import app.familytv.BuildConfig
import app.familytv.app
import app.familytv.core.Http
import app.familytv.data.ChannelEntity
import app.familytv.data.Kind
import app.familytv.data.NowNext
import app.familytv.data.displayName
import app.familytv.iptv.CatchUp
import app.familytv.iptv.QualityPref
import app.familytv.iptv.ServerSwitch
import app.familytv.iptv.StreamQuality
import app.familytv.iptv.EpisodeGuide
import app.familytv.iptv.Streams
import app.familytv.player.CaptionPrefs
import app.familytv.player.ONLINE_SUFFIX
import app.familytv.player.Aspect
import app.familytv.player.AspectPref
import app.familytv.player.OnlineSubtitles
import app.familytv.player.boxMargins
import app.familytv.player.PlayerTracks
import app.familytv.player.StatsCollector
import app.familytv.player.StreamStats
import app.familytv.player.TrackLabels
import app.familytv.portal.Profile
import app.familytv.portal.Source
import app.familytv.recording.RecordingResume
import app.familytv.subs.MediaRef
import app.familytv.subs.OpenSubtitles
import app.familytv.subs.SubtitleHit
import app.familytv.subs.SubtitleRequest
import app.familytv.subs.SubtitleSearch
import app.familytv.sync.PlaybackStatus
import app.familytv.trakt.PlayItem
import app.familytv.user.ChannelRef
import app.familytv.user.ProgressKey
import app.familytv.trakt.PlaybackTracker
import app.familytv.usage.Usage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale

/**
 * Where a [PlayerController] is shown: [PlayerActivity] on TV (always full screen), or
 * [DockedPlayer] inside the home screen on phones and tablets.
 */
interface PlayerHost {
    fun close()
    /** Phones and tablets in portrait: the video sits above the app instead of filling the screen. */
    val docked: Boolean get() = false
    /** Whether leaving full screen docks the player (true) or closes it. */
    val canDock: Boolean get() = false
    fun enterFullScreen() {}
    fun leaveFullScreen() = close()
}

/**
 * The player: video, overlays and keys, shown by a [PlayerHost]. Live TV: D-pad up/down (or
 * channel keys) zaps through the category, each tune shows an info banner, OK opens a mini guide
 * on the left (Back closes it) and right opens the options panel (captions, audio & video,
 * stream info).
 * When a stream fails it falls back from .ts to .m3u8 once, then runs a network check and
 * shows the person a plain-language reason instead of a spinner.
 *
 * Live keys are handled in onKeyDown/onKeyUp. That only works if no view consumes the D-pad
 * first, so in live mode PlayerView and the overlay are kept out of focus unless the mini guide
 * or a panel is open. Movies and episodes use PlayerView's own controls, with our captions,
 * tracks and info buttons above them (D-pad up from the controls reaches them on TV).
 * The remote's Info, Captions and Menu keys work in both modes.
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class PlayerController(
    private val activity: ComponentActivity,
    private val intent: Intent,
    private val host: PlayerHost,
) {
    private val app get() = activity.app
    /** Cancelled by [release]; the host may be MainActivity, which outlives the player. */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    /** The video and its overlays, for the host to show full screen or docked. */
    val root: FrameLayout
    private lateinit var player: ExoPlayer
    private lateinit var view: PlayerView
    private lateinit var overlay: TextView
    private lateinit var tracks: PlayerTracks
    private lateinit var captionPrefs: CaptionPrefs
    private lateinit var aspect: AspectPref
    private val stats = StatsCollector()
    private var hideOverlay: Job? = null

    private var channels by mutableStateOf<List<ChannelEntity>>(emptyList())
    /** Which list [channels] is: the category it was opened from, one picked in the big guide, or [PICKED_LIST]. */
    private var playingList by mutableStateOf<ListKey>("" to "")
    private var index = 0
    /** The channel actually playing: [channels]`[index]`, or the version of it Settings' Stream quality prefers. */
    private var tuned: ChannelEntity? = null
    private var triedHls = false
    private var profile: Profile? = null
    private var title = ""
    private var tunedAt = 0L
    /** The channel [playChannel] last asked for, saved as the latest one once its picture starts. */
    private var tuning: ChannelRef? = null
    private var retries = 0
    /** Movies and episodes: resume point and Trakt scrobbles. */
    private var tracker: PlaybackTracker? = null
    private var resume: RecordingResume? = null
    private var live = false
    private var url: String? = null
    private var openedAt = 0L
    /** Looking for a backup server after repeated failures ([ServerSwitch]). */
    private var switching = false

    // Pause and rewind live TV: a replay ([CatchUp]) where the channel has catch-up, else the player's back buffer.
    /** When the first frame of the replay playing was aired; null while on the live stream. */
    private var contentStart: Long? = null
    /** A replay asked for before the channel was tuned: its start, its end and the title to show. */
    private var pendingReplay: Triple<Long, Long, String>? = null
    private var behindMs by mutableLongStateOf(0L)
    /** Where the rewind keys are heading while the stream reopens; null when none is. */
    private var seekingBehind: Long? = null
    private var seekJob: Job? = null
    private var pausedAt = 0L
    /** [onStop] pauses too; that is not the person pausing, and coming back should not reopen a replay. */
    private var systemPause = false
    /** The offset from the live edge when this stream became ready, so a stream's own delay doesn't show as "behind". */
    private var liveBase: Long? = null

    // Overlay state, drawn by LiveOverlay / PlayerButtons / PlayerPanels in a ComposeView.
    private var overlayView: ComposeView? = null
    private var playing by mutableIntStateOf(0)
    private var banner by mutableStateOf<Int?>(null)
    private var guideOpen by mutableStateOf(false)
    /** TV: the full guide that Back opens over live TV (see [PlayerGuide]). */
    private var bigGuide by mutableStateOf(GuideMode.Off)
    private var guideCategories by mutableStateOf(false)
    private var guideWindow: android.graphics.Rect? = null
    private var programmes by mutableStateOf<Map<String, List<NowNext>>>(emptyMap())
    private var programmesAt = 0L
    /** The live score line for a channel (its stream id to the line), when its programme is a game ([refreshScore]). */
    private var score by mutableStateOf<Pair<String, String>?>(null)
    private var scoreJob: Job? = null
    /** The sport of the list playing, from its category name, worked out once per list. */
    private var listSport: Pair<ListKey, Sport?>? = null
    private var bannerJob: Job? = null
    private var guideJob: Job? = null
    private var okPending = false

    // Captions / tracks / info.
    private var panel by mutableStateOf<PlayerPanel?>(null)
    private var vodControls by mutableStateOf(false)
    private var buttonsActive by mutableStateOf(false)
    private val buttonsFocus = FocusRequester()
    private var playItem: PlayItem? = null
    /** The next episode's card, once an episode has ended ([offerNext]). */
    private var upNext by mutableStateOf<UpNext?>(null)
    private var upNextJob: Job? = null
    private var startNext: (() -> Unit)? = null

    private var media: MediaRef? = null
    private var online: OnlineSubtitles? = null

    // Phones and tablets: tap the video for on-screen controls, since there's no remote.
    private var touch = false
    private var controls by mutableStateOf(false)
    private var controlsJob: Job? = null
    /**
     * TV live: Back opens the guide over the video, then leaves for the home's Live TV page, which
     * focuses the channel playing and previews it there (it took the small-picture guide's place).
     */
    private val guideBack = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() = when {
            bigGuide == GuideMode.Off -> openBigGuide()
            bigGuide == GuideMode.Over -> host.close()
            !guideCategories -> guideCategories = true
            else -> host.close()
        }
    }
    private val closeGuideOnBack = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() = closeGuide()
    }
    private val panelBack = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() = if (panel != null) closePanel() else leaveButtons()
    }
    private val upNextBack = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() = cancelNext()
    }
    /** For the TV host to register in this order (the last one added runs first). */
    val backCallbacks: List<OnBackPressedCallback> get() = listOf(guideBack, closeGuideOnBack, panelBack, upNextBack)
    /** Docked controls' play/pause button. */
    private var paused by mutableStateOf(false)
    /** The sleep timer, when one is set ([setSleep]). */
    private var sleep by mutableStateOf<SleepTimer?>(null)
    private var sleepJob: Job? = null

    // For the instrumented tests (main thread only).
    internal val playbackPosition: Long get() = player.currentPosition
    internal val isPlaying: Boolean get() = player.isPlaying
    /** What Back would close or step through next. */
    internal val backState: String get() = when {
        panel != null -> "panel"
        guideOpen -> "mini_guide"
        bigGuide == GuideMode.Over -> "guide_over"
        bigGuide == GuideMode.Picture -> if (guideCategories) "guide_categories" else "guide_picture"
        else -> "none"
    }

    init {
        openedAt = SystemClock.elapsedRealtime()
        Usage.opened(Usage.Screen.PLAYER)
        profile = app.portal.cachedConfig?.profile?.let(app.viewers::apply)
        val form = activity.formFactor()
        touch = form.touch

        // Bigger buffer than the default for live IPTV: survives short Wi-Fi dips on sticks. Capped
        // at 48 MB, so a 4K stream holds about 20 s instead of the default 130 MB on 2-3 GB boxes.
        // Live also keeps five minutes of what it played (from the last keyframe), so a channel with no
        // catch-up can still be rewound a little; the byte cap grows to hold it, except on low-RAM boxes.
        val lowRam = (activity.getSystemService(android.content.Context.ACTIVITY_SERVICE) as? android.app.ActivityManager)?.isLowRamDevice == true
        val isLive = intent.getStringExtra(EXTRA_URL) == null
        val loadControl = DefaultLoadControl.Builder().setBufferDurationsMs(15_000, 50_000, 2_000, 4_000)
            .setTargetBufferBytes(if (isLive && !lowRam) LIVE_BUFFER_BYTES else 48 * 1024 * 1024)
            .also { if (isLive && !lowRam) it.setBackBuffer(CatchUp.BACK_BUFFER_MS.toInt(), true) }
            .build()
        val http = OkHttpDataSource.Factory(Http.client).setUserAgent(Http.USER_AGENT).setTransferListener(stats)
        // DefaultDataSource adds file:// for downloaded subtitles; network still goes through OkHttp.
        val dataSource = DefaultDataSource.Factory(activity, http)
        // Live .ts streams rarely declare their captions, so always look for CEA-608 in the video (HLS does this by default).
        val extractors = DefaultExtractorsFactory()
            .setTsSubtitleFormats(listOf(Format.Builder().setSampleMimeType(MimeTypes.APPLICATION_CEA608).build()))
        player = ExoPlayer.Builder(activity)
            .setLoadControl(loadControl)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSource, extractors))
            .build()
        captionPrefs = CaptionPrefs(activity)
        tracks = PlayerTracks(player, captionPrefs)
        player.addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) = onError(error)
            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_BUFFERING) PlaybackStatus.bufferingEvents++
                // Seeking back from the end takes the offer away with it.
                if (state == Player.STATE_ENDED) offerNext() else cancelNext()
                if (state == Player.STATE_READY) {
                    if (liveBase == null) liveBase = player.currentLiveOffset.takeIf { it != C.TIME_UNSET }
                    overlay.takeIf { it.tag == "error" }?.let { it.visibility = TextView.GONE; it.tag = null }
                    playingSource()?.let { ServerSwitch.played(it.id) }
                    val p = profile
                    tuning?.let { if (p != null) app.lastChannels.played(p, it) }
                    tuning = null
                }
            }
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                paused = !playWhenReady
                if (live && !systemPause) onPauseChanged(playWhenReady)
            }
            override fun onTracksChanged(t: Tracks) = tracks.update(t)
            override fun onCues(cueGroup: CueGroup) {
                if (cueGroup.cues.isNotEmpty() && !tracks.cuesSeen) tracks.cuesSeen = true
            }
        })
        player.addAnalyticsListener(stats)

        view = PlayerView(activity).apply {
            player = this@PlayerController.player
            keepScreenOn = true
            setShowBuffering(PlayerView.SHOW_BUFFERING_ALWAYS)
        }
        aspect = AspectPref(activity)
        // A forced 16:9 or 4:3 box depends on the view's size, which changes with rotation.
        view.addOnLayoutChangeListener { _, l, t, r, b, ol, ot, or, ob ->
            if (r - l != or - ol || b - t != ob - ot) view.post { applyAspect() }
        }
        applyAspect()
        overlay = TextView(activity).apply {
            setTextColor(Color.WHITE)
            textSize = 22f
            setBackgroundColor(0xCC000000.toInt())
            setPadding(32, 20, 32, 20)
            visibility = TextView.GONE
        }
        root = FrameLayout(activity)
        root.setBackgroundColor(Color.BLACK)
        root.addView(view, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        val overlayParams = FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.TOP or Gravity.START)
        overlayParams.setMargins(48, 48, 48, 48)
        root.addView(overlay, overlayParams)

        val vodUrl = intent.getStringExtra(EXTRA_URL)
        live = vodUrl == null
        overlayView = ComposeView(activity).apply {
            descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
            setContent {
                FamilyTvTheme {
                    // The guide's hold-OK menus (reminders) need somewhere to open over the video.
                    val menus = remember { ItemMenus() }
                    CompositionLocalProvider(LocalFormFactor provides form, LocalItemMenus provides menus) {
                        Overlay()
                        menus.Host()
                    }
                }
            }
        }
        root.addView(overlayView, 1, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT)) // under the error text
        if (vodUrl != null) {
            title = intent.getStringExtra(EXTRA_TITLE).orEmpty()
            playItem = PlayItem.from(intent)
            online = onlineSubtitles()
            view.useController = true
            stepSeeking()
            view.setControllerVisibilityListener(PlayerView.ControllerVisibilityListener { vodControls = it == View.VISIBLE })
            start(vodUrl, title)
            Usage.log(Usage.Action.PLAY_START, if (playItem?.kind == ProgressKey.MOVIE) Usage.Word.MOVIE else Usage.Word.EPISODE)
            tracker = PlaybackTracker.attach(activity, intent, player)
            intent.getStringExtra(EXTRA_RECORDING)?.let { resume = RecordingResume(player, app.recordings, it, scope) }
        } else {
            view.useController = false
            scope.launch { while (true) { delay(1_000); if (seekingBehind == null) behindMs = currentBehind() } }
            view.isFocusable = false
            view.descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
            scope.launch {
                val src = intent.getStringExtra(EXTRA_SOURCE) ?: return@launch host.close()
                val cat = intent.getStringExtra(EXTRA_CATEGORY) ?: return@launch host.close()
                val stream = intent.getStringExtra(EXTRA_STREAM)
                // Hidden channels leave the Up/Down list, but one asked for by name still plays.
                // Picked from a list on screen (Favourites, a group, Networks first, a sport, search): Up and Down zap through that list.
                val picked = ZapList.take(src, stream)
                channels = app.channelLists.visible(picked ?: app.db.catalog().channels(src, cat).first(), { it.sourceId }, { it.streamId }, keep = stream?.let { "$src/$it" })
                playingList = if (picked != null) PICKED_LIST else src to cat
                guideBack.isEnabled = !touch && channels.isNotEmpty()
                index = channels.indexOfFirst { it.sourceId == src && it.streamId == stream }.takeIf { it >= 0 }
                    ?: intent.getIntExtra(EXTRA_INDEX, 0).coerceIn(0, (channels.size - 1).coerceAtLeast(0))
                intent.getLongExtra(EXTRA_REPLAY_START, 0L).takeIf { it > 0 }?.let { s ->
                    pendingReplay = Triple(s, intent.getLongExtra(EXTRA_REPLAY_STOP, s), intent.getStringExtra(EXTRA_REPLAY_TITLE).orEmpty())
                }
                playChannel()
            }
        }
    }

    @androidx.compose.runtime.Composable
    private fun Overlay() {
        Box(Modifier.fillMaxSize()) {
            if (host.docked) {
                DockedControls(
                    live = live,
                    visible = if (live) controls else vodControls,
                    paused = paused,
                    onTap = { if (overlay.tag == "error") playChannel() else if (controls) hideControls() else showControls() },
                    onPlayPause = { player.playWhenReady = !player.playWhenReady; showControls() },
                    onClose = host::close,
                    onFullScreen = host::enterFullScreen,
                )
            } else if (live) {
                val touchUi = if (!touch) null else TouchControls(
                    visible = controls,
                    onTap = ::onTap,
                    onZap = { zap(it); showControls() },
                    onGuide = { hideControls(); openGuide() },
                    onClose = { if (host.docked || !host.canDock) host.close() else host.leaveFullScreen() },
                    captionsOn = tracks.captionsOn,
                    onCaptions = { openPanel(PlayerPanel.Captions) },
                    onTracks = { openPanel(PlayerPanel.Tracks) },
                    onInfo = { openPanel(PlayerPanel.Info) },
                )
                // The guide fades in over the video and out again; the last mode stays drawn while it fades.
                val shownMode = remember { mutableStateOf(GuideMode.Over) }
                if (bigGuide != GuideMode.Off) shownMode.value = bigGuide
                AnimatedVisibility(bigGuide != GuideMode.Off, enter = fadeIn(tween(VIDEO_MOVE_MS.toInt())), exit = fadeOut(tween(VIDEO_MOVE_MS.toInt()))) {
                    LiveGuide(
                        shownMode.value, profile, playingList, channels, playing,
                        categoriesOpen = guideCategories, onCategoriesOpen = { guideCategories = it },
                        onPick = ::pickFromBigGuide, onWindow = ::onGuideWindow,
                    )
                }
                if (bigGuide == GuideMode.Off) LiveOverlay(channels, playing, banner, guideOpen, programmes, onTune = ::tuneFromGuide, onFocusChannel = { if (guideOpen) banner = it }, touch = touchUi, sleep = sleep, score = score)
            } else if ((vodControls || buttonsActive) && panel == null) {
                if (touch && host.canDock) RoundIcon(ExitFullScreenIcon, "Leave full screen", Modifier.align(Alignment.TopStart).safeDrawingPadding().padding(24.dp), host::leaveFullScreen)
                PlayerButtons(
                    tracks, buttonsFocus,
                    onCaptions = { openPanel(PlayerPanel.Captions) },
                    onTracks = { openPanel(PlayerPanel.Tracks) },
                    onInfo = { openPanel(PlayerPanel.Info) },
                    onSkip = ::skip,
                    onLeave = ::leaveButtons,
                    modifier = Modifier.align(Alignment.TopEnd).safeDrawingPadding().padding(24.dp),
                )
                if (buttonsActive) LaunchedEffect(Unit) {
                    repeat(5) { withFrameNanos { }; if (runCatching { buttonsFocus.requestFocus() }.isSuccess) return@LaunchedEffect }
                }
            }
            upNext?.let { UpNextCard(it, onPlay = { startNext?.invoke() }, onCancel = ::cancelNext, modifier = Modifier.align(Alignment.BottomEnd).safeDrawingPadding().padding(32.dp)) }
            if (live && behindMs >= CatchUp.STEP_MS && bigGuide == GuideMode.Off && panel == null) {
                Row(Modifier.align(Alignment.BottomCenter).safeDrawingPadding().padding(bottom = 36.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(CatchUp.behindText(behindMs), fontSize = 18.sp, color = Tv.Text, modifier = Modifier.background(androidx.compose.ui.graphics.Color(0xCC000000), RoundedCornerShape(20.dp)).padding(horizontal = 18.dp, vertical = 8.dp))
                    Spacer(Modifier.width(12.dp))
                    TvButton("Go live", ::goLive)
                }
            }
            if (!host.docked) PlayerPanels(panel, tracks, online, live, touch, aspect.value, onAspect = ::pickAspect, stats = ::snapshot, onOpen = ::openPanel, onClose = ::closePanel, sleep = sleep, onSleep = ::setSleep, onRecord = if (live) ::recordHere else null)
        }
    }

    /**
     * The seek bar (backlog item 24): Left and Right move 10 s a press, and further the longer one
     * is held (30 s, then a minute a step). The bar itself is drawn larger on TVs (values-television).
     */
    private fun stepSeeking() {
        val bar = view.findViewById<DefaultTimeBar>(androidx.media3.ui.R.id.exo_progress) ?: return
        bar.setKeyTimeIncrement(SeekSteps.stepMs(0))
        bar.setOnKeyListener { _, keyCode, e ->
            if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT || keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
                bar.setKeyTimeIncrement(SeekSteps.stepMs(if (e.action == KeyEvent.ACTION_DOWN) e.repeatCount else 0))
            }
            false
        }
    }

    /**
     * Movies and episodes on TV: Left and Right seek straight away, by [SeekSteps], whether or not
     * the controls are showing. PlayerView would spend the first press showing its controls and the
     * next moving focus to its skip buttons. They pass through only where they move focus: in the
     * controls with something other than play/pause focused (the seek bar steps itself), our buttons
     * or a panel. While the next episode's card shows, OK goes to it first ([upNextKey]).
     */
    fun seekKey(e: KeyEvent): Boolean {
        if (upNextKey(e)) return true
        if (live || touch || panel != null || buttonsActive) return false
        val right = e.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT
        if (!right && e.keyCode != KeyEvent.KEYCODE_DPAD_LEFT) return false
        if (view.isControllerFullyVisible && activity.currentFocus?.id != androidx.media3.ui.R.id.exo_play_pause) return false
        if (e.action == KeyEvent.ACTION_DOWN) {
            val step = SeekSteps.stepMs(e.repeatCount)
            val end = player.duration.takeIf { it != C.TIME_UNSET } ?: Long.MAX_VALUE
            player.seekTo((player.currentPosition + if (right) step else -step).coerceIn(0, end))
            view.showController()
        }
        return true
    }

    /** The skip buttons: [ms] ahead, at most to the end. */
    private fun skip(ms: Long) {
        val end = player.duration.takeIf { it != C.TIME_UNSET } ?: Long.MAX_VALUE
        player.seekTo((player.currentPosition + ms).coerceIn(0, end))
        view.showController()
    }

    /**
     * An episode ended: offers the one after it ([EpisodeGuide.following]) on a card, and starts it
     * when the countdown runs out ([AutoNext]). Nothing shows for a movie, a show's last episode, or
     * with Settings' Next episode off.
     */
    private fun offerNext() {
        val item = playItem?.takeIf { it.kind != ProgressKey.MOVIE } ?: return
        val p = profile ?: return
        if (upNextJob?.isActive == true || !app.glassPrefs.autoNext.value) return
        val autoPlayed = intent.getIntExtra(EXTRA_AUTO_PLAYED, 0)
        upNextJob = scope.launch {
            val src = p.sources.firstOrNull { it.id == item.sourceId && it.type == "xtream" } ?: return@launch
            val episodes = runCatching { app.catalog.seriesInfo(item.sourceId, item.itemId, src).episodes }.getOrNull() ?: return@launch
            val e = EpisodeGuide.following(episodes, item.season, item.episode) ?: return@launch
            val url = Streams(app.db, p).episode(item.sourceId, e) ?: return@launch
            val title = "S${e.season} E${e.episode} ${EpisodeGuide.title(e)}"
            val next = PlayItem.episode(item.sourceId, item.itemId, item.name, e.season, e.episode)
            fun start(count: Int) {
                cancelNext()
                play(activity, url, title, next, count)
                // A docked player swaps the video itself; the TV's player activity makes way for the new one.
                if (!host.docked && !host.canDock) host.close()
            }
            // Pressing OK shows somebody is there, so the count starts again.
            startNext = { start(0) }
            upNextBack.isEnabled = true
            if (!AutoNext.countsDown(autoPlayed)) {
                upNext = UpNext(title, null)
                return@launch
            }
            for (left in AutoNext.COUNTDOWN_S downTo 1) {
                upNext = UpNext(title, left)
                delay(1_000)
            }
            start(autoPlayed + 1)
        }
    }

    /** Takes the next episode's card away and stops its countdown. */
    private fun cancelNext() {
        upNextJob?.cancel()
        upNextJob = null
        startNext = null
        upNext = null
        upNextBack.isEnabled = false
    }

    /** While the next episode's card shows on a TV, OK (or Play) starts it now; other keys are left alone. */
    private fun upNextKey(e: KeyEvent): Boolean {
        val start = startNext ?: return false
        if (e.keyCode !in OK_KEYS && e.keyCode != KeyEvent.KEYCODE_MEDIA_PLAY && e.keyCode != KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) return false
        if (e.action == KeyEvent.ACTION_UP) start()
        return true
    }

    /**
     * Starts the sleep timer from now ([c] null turns it off). When it runs out, playback stops and
     * the player closes; a minute before, it says so. End of programme follows a paused video.
     */
    private fun setSleep(c: SleepTimer.Choice?) {
        sleepJob?.cancel()
        Usage.log(Usage.Action.SETTING_CHANGE, Usage.Word.SLEEP_TIMER)
        if (c == null) {
            sleep = null
            return show("Sleep timer off", 2_000)
        }
        val now = System.currentTimeMillis()
        val at = SleepTimer.at(c, now, programmeEnd(now)) ?: return show("This programme has no end time in the guide.", 3_000)
        sleep = SleepTimer(c, at)
        show("Sleep timer: ${sleepSummary(sleep).replaceFirstChar { it.lowercase() }}", 2_500)
        sleepJob = scope.launch {
            var warned = false
            while (true) {
                delay(5_000)
                val t = System.currentTimeMillis()
                var s = sleep ?: return@launch
                if (s.choice == SleepTimer.Choice.END && !live) {
                    SleepTimer.videoEnd(t, player.currentPosition, player.duration.takeIf { it != C.TIME_UNSET } ?: 0)?.let { s = s.copy(at = it); sleep = s }
                }
                val left = s.at - t
                if (left <= 0) {
                    sleep = null
                    player.pause()
                    return@launch host.close()
                }
                if (left <= SleepTimer.WARN_MS && !warned) { warned = true; show("Sleep timer: stopping in a minute", 5_000) }
            }
        }
    }

    /** When what's playing ends: the playing channel's programme on now, or the video. */
    private fun programmeEnd(now: Long): Long? =
        if (live) channels.getOrNull(index)?.epgId?.let { programmes[it] }.nowAndNext(now).first?.stop
        else SleepTimer.videoEnd(now, player.currentPosition, player.duration.takeIf { it != C.TIME_UNSET } ?: 0)

    private fun pickAspect(a: Aspect) {
        Usage.log(Usage.Action.SETTING_CHANGE, Usage.Word.PICTURE_SIZE)
        aspect.set(a)
        applyAspect()
    }

    /**
     * Original, zoom and stretch are PlayerView's resize modes. 16:9 and 4:3 stretch the video into
     * the largest box of that shape, by margins on the video frame (the controls keep the full screen).
     */
    private fun applyAspect() {
        val a = aspect.value
        view.resizeMode = when (a) {
            Aspect.Fit -> AspectRatioFrameLayout.RESIZE_MODE_FIT
            Aspect.Fill -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
            else -> AspectRatioFrameLayout.RESIZE_MODE_FILL
        }
        val frame = view.findViewById<View>(androidx.media3.ui.R.id.exo_content_frame) ?: return
        val lp = frame.layoutParams as? FrameLayout.LayoutParams ?: return
        val (x, y) = a.ratio?.let { boxMargins(view.width, view.height, it) } ?: (0 to 0)
        if (lp.leftMargin == x && lp.rightMargin == x && lp.topMargin == y && lp.bottomMargin == y) return
        lp.setMargins(x, y, x, y)
        frame.layoutParams = lp
    }

    private fun snapshot(): StreamStats = stats.snapshot(player, url, tracks.captionSummary())

    // ---------- captions, tracks, info ----------

    private fun onlineSubtitles(): OnlineSubtitles? {
        val key = app.portal.cachedConfig?.subtitlesApiKey?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        if (playItem == null) return null
        val client = OpenSubtitles(key, "FamilyTV v${BuildConfig.VERSION_NAME}", Http.client)
        return OnlineSubtitles(client, scope, File(activity.cacheDir, "subtitles"), ::subtitleRequest, ::sideLoad)
    }

    private suspend fun subtitleRequest(): SubtitleRequest {
        val ref = media ?: resolveMedia(playItem!!).also { media = it }
        val langs = listOfNotNull(
            captionPrefs.language?.let { SubtitleSearch.languageCode(Locale.forLanguageTag(it)) },
            SubtitleSearch.languageCode(Locale.getDefault()),
            "en",
        ).distinct()
        return ref.request(langs)
    }

    /**
     * What subtitle matching needs, from the catalog row behind the [PlayItem] (the tmdb/year the
     * provider's list carries), falling back to get_vod_info / get_series_info for missing ids.
     * Runs only when the viewer searches online.
     */
    private suspend fun resolveMedia(item: PlayItem): MediaRef {
        val dao = app.db.catalog()
        val episode = item.kind != ProgressKey.MOVIE
        val (tmdb, year) = runCatching {
            if (episode) dao.seriesItem(item.sourceId, item.itemId)?.let { it.tmdb to it.year }
            else dao.movie(item.sourceId, item.itemId)?.let { it.tmdb to it.year }
        }.getOrNull() ?: (null to null)
        var ref = MediaRef(
            episode = episode, title = item.name, year = year, tmdbId = tmdb,
            season = item.season.takeIf { episode }, episodeNumber = item.episode.takeIf { episode },
        )
        val src = profile?.sources?.firstOrNull { it.id == item.sourceId && it.type == "xtream" }
        if (!ref.hasIds && src != null) {
            runCatching { app.catalog.infoIds(src.id, item.itemId, src, series = episode) }.getOrNull()?.let { ids ->
                ref = ref.copy(tmdbId = ids.tmdb, imdbId = ids.imdb, year = ref.year ?: ids.year)
            }
        }
        return ref
    }

    /** Adds the downloaded .srt to the playing item (keeping the position) and selects it. */
    private fun sideLoad(file: File, hit: SubtitleHit) {
        val item = player.currentMediaItem ?: return
        val id = "online-${hit.fileId}"
        val lang = TrackLabels.language(hit.language) ?: hit.language
        val sub = MediaItem.SubtitleConfiguration.Builder(Uri.fromFile(file))
            .setMimeType(MimeTypes.APPLICATION_SUBRIP)
            .setLanguage(hit.language)
            .setLabel("$lang $ONLINE_SUFFIX")
            .setId(id)
            .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
            .build()
        val position = player.currentPosition
        player.setMediaItem(item.buildUpon().setSubtitleConfigurations(listOf(sub)).build(), position)
        player.prepare()
        tracks.expectText(id)
        closePanel()
        show("Subtitles: $lang", 2_500)
    }

    private fun togglePanel(p: PlayerPanel) = if (panel == p) closePanel() else openPanel(p)

    /** Options > Record: asks, then lets the player go (the line allows one stream) and records the channel on air. */
    private fun recordHere() {
        val ch = tuned ?: channels.getOrNull(index) ?: return
        val now = System.currentTimeMillis()
        val current = ch.epgId?.let { programmes[it] }.nowAndNext(now).first
        closePanel()
        askRecord(activity, ch, current?.title.orEmpty(), null, current?.stop, beforeStart = { player.stop() }, started = { host.close() })
    }

    private fun openPanel(p: PlayerPanel) {
        if (guideOpen && p != PlayerPanel.Info) closeGuide()
        // End of programme needs the guide's times for the playing channel.
        if (p == PlayerPanel.Sleep && live) refreshProgrammes()
        hideControls()
        buttonsActive = false
        panel = p
        Usage.log(Usage.Screen.PLAYER_MENU, Usage.Action.OPEN, panelWord(p))
        panelBack.isEnabled = true
        syncOverlayFocus()
    }

    private fun closePanel() {
        panel = null
        panelBack.isEnabled = buttonsActive
        syncOverlayFocus()
        if (!live && !touch) view.showController()
    }

    private fun focusButtons() {
        buttonsActive = true
        panelBack.isEnabled = true
        syncOverlayFocus()
    }

    private fun leaveButtons() {
        buttonsActive = false
        panelBack.isEnabled = panel != null
        syncOverlayFocus()
        view.showController()
    }

    /**
     * The overlay takes D-pad focus only while something in it needs the keys (the guide, a list
     * panel, the movie buttons). Info stays passive so zapping and seeking keep working.
     */
    private fun syncOverlayFocus() {
        val v = overlayView ?: return
        val want = guideOpen || bigGuide != GuideMode.Off || buttonsActive || (panel != null && panel != PlayerPanel.Info)
        if (want) {
            v.descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
            v.requestFocus()
        } else {
            // Block first: clearing focus otherwise hands it straight back to the first focusable view.
            v.descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
            v.clearFocus()
            if (!live) view.requestFocus()
        }
    }

    private fun toggleCaptions() {
        tracks.toggleCaptions()
        show(if (tracks.captionsOn) "Captions on" else "Captions off", 2_000)
    }

    /** Info, Captions, Menu and Audio-track keys; neither PlayerView nor the panels use them, so they arrive here. */
    private fun panelKey(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode !in PANEL_KEYS) return false
        if (event.repeatCount == 0) when (keyCode) {
            KeyEvent.KEYCODE_INFO -> togglePanel(PlayerPanel.Info)
            KeyEvent.KEYCODE_CAPTIONS -> toggleCaptions()
            KeyEvent.KEYCODE_MENU -> togglePanel(PlayerPanel.Menu)
            KeyEvent.KEYCODE_MEDIA_AUDIO_TRACK -> togglePanel(PlayerPanel.Tracks)
        }
        return true
    }

    /**
     * Movies on TV: an up press the player controls didn't use (nothing above the focused control)
     * reaches the activity before focus search would; it moves to our buttons instead.
     */
    private fun upFromControls(keyCode: Int): Boolean {
        if (live || touch || keyCode != KeyEvent.KEYCODE_DPAD_UP || panel != null || buttonsActive || !view.isControllerFullyVisible) return false
        val f = activity.currentFocus ?: return false
        if (!f.isInside(view)) return false
        val next = f.focusSearch(View.FOCUS_UP)
        if (next != null && next.isInside(view)) return false
        focusButtons()
        return true
    }

    private fun View.isInside(parent: View): Boolean {
        var v: View? = this
        while (v != null) { if (v === parent) return true; v = v.parent as? View }
        return false
    }

    // ---------- live TV ----------

    private var tune: Job? = null

    /**
     * Shows the channel name at once, stops the old stream so its connection is closed (many lines
     * allow only one), and waits briefly so holding the button flips through channels without
     * opening a stream for each one.
     */
    private fun playChannel(delayMs: Long = 0) {
        val ch = channels.getOrNull(index) ?: return
        val p = profile ?: return
        tuned = null
        contentStart = null
        liveBase = null
        seekingBehind = null
        behindMs = 0
        triedHls = false
        retries = 0
        tunedAt = System.currentTimeMillis()
        title = "${ch.num}  ${ch.displayName}"
        tuning = ChannelRef(ch.sourceId, ch.categoryId, ch.streamId)
        playing = index
        overlay.visibility = TextView.GONE
        overlay.tag = null
        showBanner(index)
        player.stop()
        tune?.cancel()
        tune = scope.launch {
            delay(delayMs)
            val play = preferredVersion(ch, p)
            tuned = play
            if (play !== ch) title = "${ch.num}  ${play.displayName}"
            val streams = Streams(app.db, p)
            val replay = pendingReplay
            pendingReplay = null
            if (replay != null) {
                val (from, to, what) = replay
                val replayUrl = streams.replay(play, from, to, app.catalog)
                if (replayUrl != null) {
                    contentStart = from
                    start(replayUrl, title)
                    show("↺  $what", 4000)
                    return@launch
                }
                show("No replay for $what on this channel. Playing live.", 4000)
            }
            val url = streams.live(play) ?: return@launch show("$title\nThis channel has no stream address.", 4000, isError = true)
            start(url, title)
            Usage.log(Usage.Action.PLAY_START, Usage.Word.LIVE)
        }
    }

    /**
     * [ch], or the version of it Settings' Stream quality prefers: the same channel under another
     * quality tag ("CA: CTV 4K" for "CA: CTV HD"), in a category the family can see.
     */
    private suspend fun preferredVersion(ch: ChannelEntity, p: Profile): ChannelEntity {
        val pref = app.quality[Kind.LIVE]
        val key = StreamQuality.channelKey(ch.name)
        if (pref == QualityPref.AUTO || key.isEmpty()) return ch
        val dao = app.db.catalog()
        val visible = visibleCategories(dao.categoryList(Kind.LIVE), p, adultLive = adultOpen(p, app.adultUnlocked.value))
            .mapTo(HashSet()) { it.sourceId to it.categoryId }
        val others = dao.channelsLike("% ${key.split(' ').maxBy { it.length }}%")
            .filter { StreamQuality.channelKey(it.name) == key && (it.sourceId to it.categoryId) in visible }
        val versions = (listOf(ch) + others).distinctBy { it.sourceId to it.streamId }
        return versions[StreamQuality.pick(versions.map { StreamQuality.of(it.name) }, pref)]
    }

    private fun start(url: String, t: String, at: Long? = null) {
        PlaybackStatus.started(t)
        this.url = url
        stats.reset()
        tracks.preferredVideo = if (live) app.quality[Kind.LIVE] else QualityPref.AUTO
        tracks.onNewItem()
        if (at != null) player.setMediaItem(MediaItem.fromUri(url), at) else player.setMediaItem(MediaItem.fromUri(url))
        player.prepare()
        player.playWhenReady = true
    }

    private fun onError(error: PlaybackException) {
        PlaybackStatus.error("${error.errorCodeName} on $title")
        if (!switching && trySwitch(error)) return
        recover(error)
    }

    /** The Xtream line of what's playing (live channel, movie or episode). */
    private fun playingSource(): Source? {
        val id = if (live) (tuned ?: channels.getOrNull(index))?.sourceId else playItem?.sourceId
        return profile?.sources?.firstOrNull { it.id == id && it.type == "xtream" }
    }

    /**
     * Counts a server-side failure; on the third in a row, looks for one of the line's other
     * servers that plays the same stream and carries on there. False when there's nothing to do.
     */
    private fun trySwitch(error: PlaybackException): Boolean {
        val s = playingSource()?.takeIf { (it.serverUrls?.size ?: 0) > 1 } ?: return false
        val failedUrl = url ?: return false
        val from = ServerSwitch.serverOf(s, failedUrl) ?: return false
        val status = (error.cause as? HttpDataSource.InvalidResponseCodeException)?.responseCode
        val reason = ServerSwitch.classify(error.errorCode, status, error.cause) ?: return false
        if (!ServerSwitch.failed(s.id, from)) return false
        switching = true
        scope.launch {
            val to = ServerSwitch.switch(s, failedUrl, from, reason, app.portal)
            switching = false
            if (url != failedUrl) return@launch // Zapped away meanwhile.
            if (to == null) return@launch recover(error)
            Usage.log(Usage.Action.ERROR, Usage.Word.SERVER_SWITCH)
            retries = 0
            tunedAt = System.currentTimeMillis()
            start(ServerSwitch.swap(failedUrl, from, to), title, if (live) null else player.currentPosition)
            show(ServerSwitch.NOTICE, 5000)
        }
        return true
    }

    /** Retries, then HLS, then the network check that tells the person why it won't play. */
    private fun recover(error: PlaybackException) {
        if (contentStart != null) {
            show("This replay won't play. Going back to live…", 3000)
            scope.launch { delay(3_000); goLive() }
            return
        }
        val ch = tuned ?: channels.getOrNull(index)
        val p = profile
        // One-connection lines can refuse a new stream for a moment after the old one closes:
        // straight after a tune, try the same channel again (twice, backing off) before anything else.
        if (ch != null && p != null && retries < 2 && System.currentTimeMillis() - tunedAt < 15_000) {
            retries++
            val attempt = index
            scope.launch {
                delay(1_500L * retries)
                if (attempt == index) Streams(app.db, p).live(ch, if (triedHls) "m3u8" else "ts")?.let { start(it, title) }
            }
            return
        }
        // Some panels only serve HLS for live; retry once before telling anyone.
        if (ch != null && ch.url == null && !triedHls && p != null) {
            triedHls = true
            scope.launch { Streams(app.db, p).live(ch, "m3u8")?.let { start(it, title) } }
            return
        }
        Usage.log(Usage.Action.PLAY_FAIL, failWord(error))
        show("Can't play this right now. Checking why…", 0, isError = true)
        if (p == null) return
        scope.launch {
            val r = app.diagnoser.runAndReport(p, playingHere = false)
            show(r.verdict.tvMessage + if (touch) "\n(Tap to retry)" else "\n(Press OK to retry)", 0, isError = true)
        }
    }

    private fun show(text: String, ms: Long, isError: Boolean = false) {
        overlay.text = text
        overlay.tag = if (isError) "error" else null
        overlay.visibility = TextView.VISIBLE
        hideOverlay?.cancel()
        if (ms > 0) hideOverlay = scope.launch { delay(ms); overlay.visibility = TextView.GONE }
    }

    /** The host's onKeyDown; false leaves the key to the activity. */
    fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (panelKey(keyCode, event) || upFromControls(keyCode)) return true
        if (channels.isEmpty() || keyCode == KeyEvent.KEYCODE_BACK) return false
        if (timeshiftKey(keyCode)) return true
        // With the mini guide or a list panel open, Compose moves focus through the list; whatever
        // reaches here fell off its edge and must not zap.
        if (guideOpen || bigGuide != GuideMode.Off || (panel != null && panel != PlayerPanel.Info)) return keyCode in LIVE_KEYS
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_CHANNEL_UP -> zap(-1)
            KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_CHANNEL_DOWN -> zap(1)
            KeyEvent.KEYCODE_DPAD_RIGHT -> if (event.repeatCount == 0) openPanel(PlayerPanel.Menu)
            // Like a remote's Last button. Left used to do nothing here; the Info panel keeps it.
            KeyEvent.KEYCODE_DPAD_LEFT -> {
                if (touch || host.docked || panel != null) return false
                if (event.repeatCount == 0) previousChannel()
            }
            in OK_KEYS -> if (event.repeatCount == 0) {
                if (overlay.tag == "error") playChannel() else okPending = true
            }
            else -> return false
        }
        return true
    }

    // The guide opens on key-up, so the release of the same OK press can't also click a row in it.
    fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode in PANEL_KEYS) return true
        if (channels.isNotEmpty() && keyCode in OK_KEYS) {
            if (okPending && !guideOpen) openGuide()
            okPending = false
            return true
        }
        return false
    }

    fun onUserInteraction() {
        if (guideOpen) closeGuideLater()
        if (bigGuide == GuideMode.Over) closeBigGuideLater()
    }

    /**
     * Phones and tablets, full screen: Back does what the remote's Back does on TV (closes what's
     * open, then live TV's guide steps), and its last step docks the player.
     */
    fun touchBack() {
        when {
            panel != null -> closePanel()
            buttonsActive -> leaveButtons()
            guideOpen -> closeGuide()
            live && channels.isNotEmpty() && bigGuide == GuideMode.Off -> openBigGuide()
            bigGuide == GuideMode.Over -> showGuideCategories()
            bigGuide == GuideMode.Picture && !guideCategories -> guideCategories = true
            else -> {
                if (bigGuide != GuideMode.Off) closeBigGuide()
                host.leaveFullScreen()
            }
        }
    }

    /** The host docked the video: the full-screen overlays have no room there. */
    fun onDocked() {
        if (panel != null) closePanel()
        if (guideOpen) closeGuide()
        if (bigGuide != GuideMode.Off) closeBigGuide()
        hideControls()
        banner = null
    }

    private fun onTap() {
        when {
            panel != null -> closePanel()
            guideOpen -> closeGuide()
            overlay.tag == "error" -> playChannel()
            controls -> { hideControls(); banner = null }
            else -> { showControls(); showBanner(index) }
        }
    }

    private fun showControls() {
        controls = true
        controlsJob?.cancel()
        controlsJob = scope.launch { delay(4_000); controls = false }
    }

    private fun hideControls() {
        controlsJob?.cancel()
        controls = false
    }

    private fun showBanner(i: Int) {
        banner = i
        refreshProgrammes()
        channels.getOrNull(i)?.let(::refreshScore)
        bannerJob?.cancel()
        if (!guideOpen) bannerJob = scope.launch { delay(4_000); banner = null }
    }

    private fun openGuide() {
        if (panel != null && panel != PlayerPanel.Info) closePanel()
        guideOpen = true
        closeGuideOnBack.isEnabled = true
        syncOverlayFocus()
        showBanner(index)
        closeGuideLater()
    }

    private fun closeGuide() {
        guideOpen = false
        closeGuideOnBack.isEnabled = false
        guideJob?.cancel()
        syncOverlayFocus()
        showBanner(index)
    }

    private fun closeGuideLater() {
        guideJob?.cancel()
        guideJob = scope.launch { delay(20_000); closeGuide() }
    }

    private var bigGuideJob: Job? = null

    private fun openBigGuide() {
        if (panel != null) closePanel()
        if (guideOpen) closeGuide()
        banner = null
        showBigGuide(GuideMode.Over)
        syncOverlayFocus()
    }

    /** Over the video it closes itself when left alone; with the small picture it stays until Back or OK. */
    private fun showBigGuide(mode: GuideMode) {
        bigGuide = mode
        if (mode != GuideMode.Picture) guideCategories = false
        bigGuideJob?.cancel()
        if (mode == GuideMode.Over) closeBigGuideLater()
        layoutVideo()
    }

    /** Back from the guide over the video: the small picture with the categories already open. */
    private fun showGuideCategories() {
        showBigGuide(GuideMode.Picture)
        guideCategories = true
    }

    private fun closeBigGuide() {
        showBigGuide(GuideMode.Off)
        syncOverlayFocus()
        showBanner(index)
    }

    private fun closeBigGuideLater() {
        bigGuideJob?.cancel()
        bigGuideJob = scope.launch { delay(30_000); closeBigGuide() }
    }

    /**
     * OK in the big guide: another channel plays in the small picture; the one already playing
     * goes full screen. A channel from another category makes that category the one Up/Down zaps through.
     */
    private fun pickFromBigGuide(list: ListKey, listChannels: List<ChannelEntity>, i: Int) {
        if (list == playingList && i == index) return closeBigGuide()
        if (list != playingList) {
            channels = listChannels
            playingList = list
            programmesAt = 0
        }
        index = i
        playChannel()
        banner = null
        showBigGuide(GuideMode.Picture)
    }

    private fun onGuideWindow(r: androidx.compose.ui.geometry.Rect) {
        guideWindow = android.graphics.Rect(r.left.toInt(), r.top.toInt(), r.right.toInt(), r.bottom.toInt())
        layoutVideo()
    }

    /**
     * Full screen, or shrunk into the big guide's window. Android 7+ moves and scales the video
     * surface in step with the view, so it glides there; Android 6 (oldest Fire TV sticks) can't
     * scale a SurfaceView, so the view is resized in one step instead.
     */
    private fun layoutVideo() {
        val w = guideWindow.takeIf { bigGuide == GuideMode.Picture }
        if (Build.VERSION.SDK_INT >= 24) {
            val full = w == null || view.width == 0 || view.height == 0
            view.pivotX = 0f
            view.pivotY = 0f
            view.animate()
                .scaleX(if (full) 1f else w!!.width().toFloat() / view.width)
                .scaleY(if (full) 1f else w!!.height().toFloat() / view.height)
                .translationX(if (full) 0f else w!!.left.toFloat())
                .translationY(if (full) 0f else w!!.top.toFloat())
                .setDuration(VIDEO_MOVE_MS)
                .setInterpolator(DecelerateInterpolator())
                .start()
            return
        }
        val lp = view.layoutParams as? FrameLayout.LayoutParams ?: return
        val want = if (w == null) FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT)
        else FrameLayout.LayoutParams(w.width(), w.height()).apply { leftMargin = w.left; topMargin = w.top }
        if (lp.width == want.width && lp.height == want.height && lp.leftMargin == want.leftMargin && lp.topMargin == want.topMargin) return
        view.layoutParams = want
    }

    private fun tuneFromGuide(i: Int) {
        val change = i != index
        index = i
        closeGuide()
        if (change) playChannel()
    }

    /** Now/next for the whole category, reused by the banner and the mini guide for a few minutes. */
    private fun refreshProgrammes() {
        val now = System.currentTimeMillis()
        if (now - programmesAt < 5 * 60_000) return
        programmesAt = now
        val ids = channels.mapNotNull { it.epgId }.distinct()
        scope.launch {
            runCatching { ids.chunked(500).flatMap { app.db.catalog().programmes(it, now, now + 3 * 3_600_000L) }.groupBy { it.epgId } }
                .onSuccess { programmes = it }
                .onFailure { programmesAt = 0 }
        }
    }

    /**
     * The score line for [ch] (backlog item 4) when it's a sports channel showing a game today that
     * the portal's scoreboard knows; other channels never ask. Asked again each time the bar shows.
     */
    private fun refreshScore(ch: ChannelEntity) {
        val epg = ch.epgId ?: return
        scoreJob?.cancel()
        scoreJob = scope.launch {
            val now = System.currentTimeMillis()
            val dao = app.db.catalog()
            val title = runCatching { dao.programmes(listOf(epg), now, now + 1) }.getOrNull()?.firstOrNull { it.start <= now }?.title ?: return@launch
            val list: ListKey = ch.sourceId to ch.categoryId
            val listed = listSport?.takeIf { it.first == list }
                ?: (list to dao.categoryList(Kind.LIVE).firstOrNull { it.sourceId == ch.sourceId && it.categoryId == ch.categoryId }?.let { Sport.of(ch.name, it.name) }).also { listSport = it }
            val sport = Sport.match(title) ?: listed.second
            score = app.liveScores.lineFor(title, sport)?.let { ch.streamId to it }
        }
    }

    /**
     * Left: back to the channel that played before this one, in its own category, which Up and
     * Down then zap through (or in the list picked on screen, while that holds it). With none (or it's gone, hidden or locked), just the info bar.
     */
    private fun previousChannel() {
        val p = profile ?: return
        val hidden = app.channelLists.setup()
        val prev = app.lastChannels.previous(p) { hidden.isHidden(it.sourceId, it.streamId) } ?: return showBanner(index)
        scope.launch {
            val dao = app.db.catalog()
            // A list picked on screen keeps being the Up/Down list while the last channel is in it.
            val here = playingList == PICKED_LIST && channels.any { it.sourceId == prev.sourceId && it.streamId == prev.streamId }
            val list: ListKey = if (here) PICKED_LIST else prev.sourceId to prev.categoryId
            val list0 = when {
                list == playingList -> channels
                visibleCategories(dao.categoryList(Kind.LIVE), p, adultLive = adultOpen(p, app.adultUnlocked.value))
                    .any { it.sourceId == prev.sourceId && it.categoryId == prev.categoryId } -> app.channelLists.visible(dao.channels(prev.sourceId, prev.categoryId).first(), { it.sourceId }, { it.streamId })
                else -> emptyList()
            }
            val i = list0.indexOfFirst { it.sourceId == prev.sourceId && it.streamId == prev.streamId }
            if (i < 0) return@launch showBanner(index)
            if (list != playingList) {
                channels = list0
                playingList = list
                programmesAt = 0
            }
            index = i
            playChannel()
        }
    }

    private fun zap(delta: Int) {
        if (channels.isEmpty()) return
        Usage.log(if (delta < 0) Usage.Action.ZAP_UP else Usage.Action.ZAP_DOWN)
        // With a Stream quality set, versions of one channel ("CTV HD", "CTV 4K") play the same one: step past them.
        val key = channels.getOrNull(index)?.takeIf { app.quality[Kind.LIVE] != QualityPref.AUTO }?.let { StreamQuality.channelKey(it.name) }.orEmpty()
        var steps = 0
        do {
            index = (index + delta + channels.size) % channels.size
            steps++
        } while (key.isNotEmpty() && steps < channels.size && StreamQuality.channelKey(channels[index].name) == key)
        playChannel(delayMs = 600)
    }

    /** Seconds the picture is behind live: a replay's own clock, else how far the back buffer was wound. */
    private fun currentBehind(): Long {
        contentStart?.let { return CatchUp.behind(System.currentTimeMillis(), it, player.currentPosition) }
        val offset = player.currentLiveOffset.takeIf { it != C.TIME_UNSET } ?: return 0
        return (offset - (liveBase ?: offset)).coerceAtLeast(0)
    }

    /** The channel's replay days; 0 where it keeps none. */
    private fun replayDays(): Int = (tuned ?: channels.getOrNull(index))?.catchupDays ?: 0

    /** Pause holds the picture: coming back after a pause longer than a moment reopens the stream where it stopped, behind live. */
    private fun onPauseChanged(playing: Boolean) {
        if (!playing) { pausedAt = System.currentTimeMillis(); return }
        val at = pausedAt
        pausedAt = 0
        val away = System.currentTimeMillis() - at
        if (at > 0 && contentStart == null && away > CatchUp.RESUME_REOPEN_MS && replayDays() > 0) reopenBehind(currentBehind() + away)
    }

    /** Reopens the channel as a replay from [behind] ms ago, or live when that is less than a step. */
    private fun reopenBehind(behind: Long) {
        val ch = tuned ?: channels.getOrNull(index) ?: return
        val p = profile ?: return
        val days = ch.catchupDays
        if (days <= 0) return
        val want = CatchUp.clampBehind(behind, days)
        if (want < CatchUp.STEP_MS) return goLive()
        val now = System.currentTimeMillis()
        tune?.cancel()
        tune = scope.launch {
            val url = Streams(app.db, p).replay(ch, now - want, now, app.catalog, now)
            seekingBehind = null
            if (url == null) return@launch show("Rewind isn't available on this channel.", 3000)
            contentStart = now - want
            liveBase = null
            start(url, title)
        }
    }

    /** Back to the live stream of the channel playing. */
    private fun goLive() {
        seekJob?.cancel()
        seekingBehind = null
        playChannel()
    }

    /** Rewind and fast-forward by [CatchUp.STEP_MS] a press; false leaves the key alone. */
    private fun timeshiftKey(keyCode: Int): Boolean {
        if (!live || panel != null || guideOpen || bigGuide != GuideMode.Off) return false
        val behind = seekingBehind ?: behindMs
        return when (keyCode) {
            KeyEvent.KEYCODE_MEDIA_REWIND -> { step(-1); true }
            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> { step(+1); true }
            // Once behind live, Left and Right wind the picture; on live, Left is still the last channel and Right the options.
            KeyEvent.KEYCODE_DPAD_LEFT -> (behind >= CatchUp.STEP_MS && !touch).also { if (it) step(-1) }
            KeyEvent.KEYCODE_DPAD_RIGHT -> (behind >= CatchUp.STEP_MS && !touch).also { if (it) step(+1) }
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> { player.playWhenReady = !player.playWhenReady; true }
            KeyEvent.KEYCODE_MEDIA_PAUSE -> { player.playWhenReady = false; true }
            KeyEvent.KEYCODE_MEDIA_PLAY -> { player.playWhenReady = true; true }
            else -> false
        }
    }

    /** [dir] -1 winds back, +1 forward; a run of presses is gathered into one reopen. */
    private fun step(dir: Int) {
        val days = replayDays()
        val now = behindMs
        if (days > 0) {
            val cur = seekingBehind ?: now
            if (dir > 0 && cur < CatchUp.STEP_MS * 2) return goLive()
            val next = CatchUp.clampBehind(cur - dir * CatchUp.STEP_MS, days)
            if (dir < 0 && next == cur) return show("That's as far back as this channel goes.", 2500)
            seekingBehind = next
            behindMs = next
            seekJob?.cancel()
            seekJob = scope.launch { delay(450); reopenBehind(next) }
            return
        }
        // No catch-up: only what the player kept, five minutes, and only on streams it can seek in.
        if (!player.isCurrentMediaItemSeekable || player.currentLiveOffset == C.TIME_UNSET) return show("Rewind isn't available on this channel.", 3000)
        if (dir < 0 && now + CatchUp.STEP_MS > CatchUp.BACK_BUFFER_MS) return show("Rewind up to 5 min on this channel.", 2500)
        if (dir > 0 && now < CatchUp.STEP_MS * 2) player.seekToDefaultPosition()
        else player.seekTo(player.currentPosition + dir * CatchUp.STEP_MS)
        behindMs = currentBehind()
    }

    fun onStart() {
        systemPause = false
        pausedAt = 0
        if (player.mediaItemCount > 0) player.play()
    }

    fun onStop() {
        systemPause = true
        player.pause()
    }

    /** Stops playback for good; the host drops [root] afterwards. */
    fun release() {
        Usage.left(Usage.Screen.PLAYER, (SystemClock.elapsedRealtime() - openedAt) / 1000)
        PlaybackStatus.stopped()
        tracker?.finish()
        resume?.close()
        scope.cancel()
        player.release()
    }

    private fun failWord(e: PlaybackException) = when (e.errorCode) {
        PlaybackException.ERROR_CODE_TIMEOUT, PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT -> Usage.Word.TIMEOUT
        in 2000..2999 -> Usage.Word.NETWORK
        in 3000..3999 -> Usage.Word.SOURCE
        in 4000..4999 -> Usage.Word.DECODER
        else -> Usage.Word.OTHER
    }

    private fun panelWord(p: PlayerPanel) = when (p) {
        PlayerPanel.Menu -> Usage.Word.MENU
        PlayerPanel.Captions -> Usage.Word.SUBTITLES
        PlayerPanel.Tracks -> Usage.Word.AUDIO_TRACK
        PlayerPanel.Info -> Usage.Word.INFO
        PlayerPanel.Sleep -> Usage.Word.SLEEP_TIMER
    }

    companion object {
        /** [playingList] while [channels] is a list picked on screen ([ZapList]) rather than one category. */
        private val PICKED_LIST: ListKey = "" to "picked"
        const val EXTRA_URL = "url"
        /** Optional: the recording being played, so it resumes and remembers where the viewer stopped. */
        const val EXTRA_RECORDING = "recording"
        const val EXTRA_TITLE = "title"
        const val EXTRA_SOURCE = "source"
        const val EXTRA_CATEGORY = "category"
        const val EXTRA_INDEX = "index"
        /** Optional: the channel to start on, when the caller doesn't know its index in the category. */
        const val EXTRA_STREAM = "stream"
        /** How many episodes in a row started by themselves before this one ([AutoNext]). */
        const val EXTRA_AUTO_PLAYED = "autoPlayed"
        /** Optional: start playing the channel's replay of the programme that aired from this time (epoch ms) to the stop one. */
        const val EXTRA_REPLAY_START = "replay_start"
        const val EXTRA_REPLAY_STOP = "replay_stop"
        const val EXTRA_REPLAY_TITLE = "replay_title"

        /** Live keeps five minutes of back buffer, which takes room; ~150 MB holds it for most streams. */
        private const val LIVE_BUFFER_BYTES = 150 * 1024 * 1024

        /** How long the video takes to move into the guide's window and back; the guide's fades match it. */
        const val VIDEO_MOVE_MS = 300L

        private val OK_KEYS = setOf(KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER)
        private val LIVE_KEYS = OK_KEYS + setOf(
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
            KeyEvent.KEYCODE_CHANNEL_UP, KeyEvent.KEYCODE_CHANNEL_DOWN,
        )
        private val PANEL_KEYS = setOf(KeyEvent.KEYCODE_INFO, KeyEvent.KEYCODE_CAPTIONS, KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_MEDIA_AUDIO_TRACK)
    }
}
