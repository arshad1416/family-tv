package app.familytv.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.tv.material3.LocalContentColor
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import app.familytv.app
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import app.familytv.weather.WeatherParse

/**
 * The TV's "liquid glass" look (parity checklist, "Spec: Liquid glass TV design"): glass panels
 * over a gradient with one soft coloured glow per screen, dark or light ([GlassPalette], chosen by
 * the Appearance switch). Phones and tablets keep the [Tv] look.
 */
object Glass {
    private val p: GlassPalette @Composable @ReadOnlyComposable get() = LocalGlassPalette.current

    /**
     * A panel: white at about 10% over the dark background, or a firm white in the light look, so
     * text always sits on a fixed tint (backlog item 9); there is no blur behind it.
     */
    val Fill: Color @Composable @ReadOnlyComposable get() = p.fill
    /** Buttons, pills and the search box: a little more white. */
    val Raised: Color @Composable @ReadOnlyComposable get() = p.raised
    /** A focused row or pill that isn't selected. */
    val Focus: Color @Composable @ReadOnlyComposable get() = p.focus
    /** Panel edges, 1 px at about 20%. */
    val Line: Color @Composable @ReadOnlyComposable get() = p.line
    val LineSoft: Color @Composable @ReadOnlyComposable get() = p.lineSoft
    /** The tall Live TV columns and lists: a lighter panel. */
    val Panel: Color @Composable @ReadOnlyComposable get() = p.panel
    val PanelLine: Color @Composable @ReadOnlyComposable get() = p.panelLine
    /** The selected tab: a white pill with dark text (dark with white text in the light look). */
    val Selected: Color @Composable @ReadOnlyComposable get() = p.selected
    val OnSelected: Color @Composable @ReadOnlyComposable get() = p.onSelected
    /** The focus ring. */
    val Ring: Color @Composable @ReadOnlyComposable get() = p.ring
    val Text: Color @Composable @ReadOnlyComposable get() = p.text
    /** Row text and headings: a touch softer than [Text]. */
    val Soft: Color @Composable @ReadOnlyComposable get() = p.soft
    val Dim: Color @Composable @ReadOnlyComposable get() = p.dim
    val Faint: Color @Composable @ReadOnlyComposable get() = p.faint
    /** The LIVE red; Lantern's is a warmer coral. */
    val Live: Color get() = if (Tv.lantern) Color(0xFFFF6B5E) else Color(0xFFE0242B)

    /** What [FocusBox] paints on glass pages: the [Tv] panel colours become glass, focus a white wash. */
    @Composable
    @ReadOnlyComposable
    internal fun fill(color: Color, focused: Boolean, selected: Boolean): Color = when {
        color == Selected -> Selected
        focused -> Focus
        selected -> p.selectedSoft
        color == Tv.Panel -> Fill
        color == Tv.Raised -> p.raisedAlt
        else -> color
    }
}

/** The glass look's colours; [Dark] is the design as approved, [Light] its daytime version. */
@Immutable
class GlassPalette(
    val fill: Color,
    val raised: Color,
    val raisedAlt: Color,
    val focus: Color,
    val line: Color,
    val lineSoft: Color,
    val panel: Color,
    val panelLine: Color,
    val selected: Color,
    val selectedSoft: Color,
    val onSelected: Color,
    val ring: Color,
    val text: Color,
    val soft: Color,
    val dim: Color,
    val faint: Color,
    /** The background's radial gradient, top left to the far corner. */
    val top: Color,
    val middle: Color,
    val bottom: Color,
    /** How strongly the screen's glow shows. */
    val glow: Float,
) {
    companion object {
        val Dark = GlassPalette(
            fill = Color(0x1AFFFFFF), raised = Color(0x1FFFFFFF), raisedAlt = Color(0x24FFFFFF), focus = Color(0x33FFFFFF),
            line = Color(0x33FFFFFF), lineSoft = Color(0x24FFFFFF), panel = Color(0x17FFFFFF), panelLine = Color(0x2EFFFFFF),
            selected = Color(0xEBFFFFFF), selectedSoft = Color(0x24FFFFFF), onSelected = Color(0xFF0B0F18), ring = Color(0xF2FFFFFF),
            text = Color(0xFFF5F7FA), soft = Color(0xE6F5F7FA), dim = Color(0xC7F5F7FA), faint = Color(0xB3F5F7FA),
            top = Color(0xFF151B28), middle = Color(0xFF10141D), bottom = Color(0xFF07090F), glow = 0.30f,
        )

        /** Lantern: warm near-black, cream text, amber ring. Dark only, so Appearance is ignored while it's on. */
        val Lantern = GlassPalette(
            fill = Color(0xFF1C1916), raised = Color(0xFF27221C), raisedAlt = Color(0xFF2E2820), focus = Color(0xFF33291E),
            line = Color(0xFF3A342C), lineSoft = Color(0xFF2E2923), panel = Color(0xFF1C1916), panelLine = Color(0xFF3A342C),
            selected = Color(0xFFFFB547), selectedSoft = Color(0x33FFB547), onSelected = Color(0xFF12100E), ring = Color(0xFFFFB547),
            text = Color(0xFFF4EFE7), soft = Color(0xE6F4EFE7), dim = Color(0xFFB0A79A), faint = Color(0xFF8E8579),
            top = Color(0xFF1C1916), middle = Color(0xFF12100E), bottom = Color(0xFF0C0B09), glow = 0.12f,
        )

        /** The mockup's "Light mode" board: frosted white panels and dark text on a pale gradient. */
        val Light = GlassPalette(
            fill = Color(0xA6FFFFFF), raised = Color(0xB8FFFFFF), raisedAlt = Color(0xC2FFFFFF), focus = Color(0xF2FFFFFF),
            line = Color(0xE6FFFFFF), lineSoft = Color(0xB3FFFFFF), panel = Color(0xA6FFFFFF), panelLine = Color(0xE6FFFFFF),
            selected = Color(0xFF0B0F18), selectedSoft = Color(0x240B0F18), onSelected = Color(0xFFFFFFFF), ring = Color(0xFF0B0F18),
            text = Color(0xFF0B0F18), soft = Color(0xEB0B0F18), dim = Color(0xC20B0F18), faint = Color(0xAD0B0F18),
            top = Color(0xFFFFFFFF), middle = Color(0xFFE8EDF6), bottom = Color(0xFFCFD8E8), glow = 0.22f,
        )

        /** Between [a] (at 0) and [b] (at 1), for the crossfade when the look changes. */
        fun lerp(a: GlassPalette, b: GlassPalette, t: Float): GlassPalette {
            fun c(x: Color, y: Color) = androidx.compose.ui.graphics.lerp(x, y, t)
            return GlassPalette(
                c(a.fill, b.fill), c(a.raised, b.raised), c(a.raisedAlt, b.raisedAlt), c(a.focus, b.focus), c(a.line, b.line),
                c(a.lineSoft, b.lineSoft), c(a.panel, b.panel), c(a.panelLine, b.panelLine), c(a.selected, b.selected),
                c(a.selectedSoft, b.selectedSoft), c(a.onSelected, b.onSelected), c(a.ring, b.ring), c(a.text, b.text), c(a.soft, b.soft),
                c(a.dim, b.dim), c(a.faint, b.faint), c(a.top, b.top), c(a.middle, b.middle), c(a.bottom, b.bottom), a.glow + (b.glow - a.glow) * t,
            )
        }
    }
}

/** The glass colours in use; the TV home crossfades it between [GlassPalette.Dark] and [GlassPalette.Light]. */
val LocalGlassPalette = compositionLocalOf { GlassPalette.Dark }

/** Artwork with its own dark shading (hero cards, the live preview) keeps light text in either look. */
@Composable
internal fun OnDarkArt(content: @Composable () -> Unit) =
    CompositionLocalProvider(LocalGlassPalette provides GlassPalette.Dark, LocalContentColor provides GlassPalette.Dark.text, content = content)

/** True on the TV's glass pages: [FocusBox] rings focus in white there instead of painting it blue. */
val LocalGlass = staticCompositionLocalOf { false }

/** A kids viewer's pages: bigger posters, fewer across (backlog item 18). */
internal val LocalBigTiles = staticCompositionLocalOf { false }

/** The mockup is drawn at 1280 x 720; this many dp per mockup pixel on this screen (0.75 on a 960 dp TV). */
internal val LocalGlassScale = staticCompositionLocalOf { 0.75f }

/** Mockup pixels as dp on this screen. */
internal val Int.gx: Dp @Composable get() = (this * LocalGlassScale.current).dp

/** Mockup pixels as text size on this screen. */
internal val Int.gsp: TextUnit @Composable get() = (this * LocalGlassScale.current).sp

/** The mockup is 1280 px wide; a 960 dp TV gets 0.75 (the same until the window is measured). */
@Composable
internal fun rememberGlassScale(): Float {
    val width = LocalWindowInfo.current.containerSize.width
    val density = LocalDensity.current
    return if (width <= 0) 0.75f else with(density) { width.toDp().value } / 1280f
}

/** A glass panel's fill and 1 px edge. */
fun Modifier.glass(shape: Shape, fill: Color, line: Color): Modifier =
    clip(shape).background(fill).border(1.dp, line, shape)

/** A glass panel in the current look. */
@Composable
@ReadOnlyComposable
fun Modifier.glass(shape: Shape): Modifier = glass(shape, Glass.Fill, Glass.Line)

/** The radial gradient with [glow] softly lighting the top right. */
@Composable
internal fun GlassBackground(glow: Color, modifier: Modifier = Modifier, hidden: State<Boolean>? = null, content: @Composable BoxScope.() -> Unit) {
    val p = LocalGlassPalette.current
    val top = lerp(p.top, glow, 0.16f)
    Box(modifier.fillMaxSize()) {
        // Its own cached layer: focus moving or a preview playing above never repaints the two
        // full-screen gradients (on the onn box every frame used to); only a glow or look change does.
        Box(
            // [hidden] (art covering the whole screen) is read here, so it only flips the layer, never recomposes.
            Modifier.fillMaxSize().graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen; alpha = if (hidden?.value == true) 0f else 1f }.drawWithCache {
                val base = Brush.radialGradient(0f to top, 0.45f to p.middle, 1f to p.bottom, center = Offset(size.width * 0.22f, 0f), radius = size.width * 1.1f)
                val light = Brush.radialGradient(listOf(glow.copy(alpha = p.glow), glow.copy(alpha = p.glow / 3), Color.Transparent), center = Offset(size.width * 0.78f, size.height * 0.04f), radius = size.width * 0.42f)
                onDrawBehind { drawRect(base); drawRect(light) }
            },
        )
        content()
    }
}

/** A rounded glass button or tab: a white pill with dark text when [selected]; a ring, a glow and 1.06x when focused. */
@Composable
internal fun GlassPill(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    fill: Color = Color.Transparent,
    border: Boolean = false,
    fontSize: TextUnit = 16.gsp,
    padH: Dp = 18.gx,
    padV: Dp = 8.gx,
    icon: (@Composable (focused: Boolean) -> Unit)? = null,
    onFocus: () -> Unit = {},
    slid: Boolean = false,
    glide: TabGlide? = null,
) {
    // Backlog item 8: the chosen one is the filled pill, without a ring; focus raises the glass bubble.
    // [slid]: the row draws the chosen pill and the focus bubble behind its pills, gliding between them
    // (the tabs, [rememberTabGlide]), so this pill draws neither: no fill, ring or bubble of its own.
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(50)
    FocusBox(
        onClick = onClick, onFocus = onFocus, shape = shape, scale = 1.06f, lift = if (slid) Lift.None else Lift.Glow, contentAlignment = Alignment.Center,
        color = when { selected && slid -> Color.Transparent; selected -> Glass.Selected; else -> fill },
        outline = slid, ring = !slid,
        modifier = modifier.onFocusChanged { focused = it.isFocused }.then(if (border && !selected && !focused) Modifier.border(1.dp, Glass.LineSoft, shape) else Modifier),
    ) { _ ->
        Row(Modifier.padding(horizontal = padH, vertical = padV), verticalAlignment = Alignment.CenterVertically) {
            icon?.let { it(focused); Spacer(Modifier.width(10.gx)) }
            // Labels never wrap: one line, centred in the pill.
            val label = @Composable { color: Color, m: Modifier ->
                Text(
                    text, m, fontSize = fontSize, maxLines = 1, softWrap = false, textAlign = TextAlign.Center,
                    fontWeight = if (selected || focused) FontWeight.SemiBold else FontWeight.Medium, color = color,
                )
            }
            // On a gliding tab row the dark ink follows the pill, not [selected].
            if (glide != null) GlideInk(glide, if (focused) Glass.Text else Glass.Dim, Glass.OnSelected, label)
            else label(when { selected -> Glass.OnSelected; focused -> Glass.Text; else -> Glass.Dim }, Modifier)
        }
    }
}

/** A round glass icon button (Settings, Back). */
@Composable
internal fun GlassIconButton(icon: ImageVector, label: String, onClick: () -> Unit, modifier: Modifier = Modifier, selected: Boolean = false) {
    FocusBox(
        onClick = onClick, color = if (selected) Glass.Selected else Glass.Raised, shape = CircleShape, scale = 1.06f, lift = Lift.Glow, contentAlignment = Alignment.Center,
        modifier = modifier.size(48.gx).border(1.dp, Glass.LineSoft, CircleShape),
    ) {
        Icon(icon, contentDescription = label, tint = if (selected) Glass.OnSelected else Glass.Text, modifier = Modifier.size(22.gx))
    }
}

@Composable
internal fun GlassBackButton(onClick: () -> Unit, modifier: Modifier = Modifier) =
    GlassIconButton(Icons.AutoMirrored.Filled.ArrowBack, "Back", onClick, modifier)

/** The weather and clock at the top right. */
@Composable
internal fun GlassClock() {
    val now by produceState(System.currentTimeMillis()) { while (true) { delay(15_000); value = System.currentTimeMillis() } }
    val forecast = LocalGlassShell.current?.weather?.forecast
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.gx)) {
        forecast?.let { Text(WeatherParse.short(it), fontSize = 20.gsp, color = Glass.Soft, maxLines = 1) }
        Text(time(now), fontSize = 20.gsp, color = Glass.Soft, maxLines = 1)
    }
}

/** A small section heading ("Providers"). */
@Composable
internal fun GlassHeading(text: String, modifier: Modifier = Modifier) {
    if (Tv.lantern) return LanternHeading(text, modifier)
    Text(text, fontSize = 17.gsp, fontWeight = FontWeight.SemiBold, color = Glass.Soft, modifier = modifier)
}

/** A column heading inside a panel ("CATEGORY"). */
@Composable
internal fun GlassLabel(text: String, modifier: Modifier = Modifier) {
    Text(text.uppercase(), fontSize = 14.gsp, fontWeight = FontWeight.SemiBold, color = Glass.Faint, letterSpacing = 1.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = modifier.padding(start = 10.gx, top = 4.gx, bottom = 6.gx))
}

/**
 * The search box: a glass pill that searches only the page it's on. The D-pad stops on the pill
 * like on any button; OK starts typing and opens the keyboard. While typing, Search goes to the
 * results, an arrow leaves for that side, and Back (once the keyboard is closed) returns to the pill.
 * Holding OK (or a remote's Search key) asks the TV's speech recogniser instead, and what was said
 * becomes this page's search (backlog item 20); the focused pill says so when the TV has one.
 */
@Composable
internal fun GlassSearchBox(query: String, onQuery: (String) -> Unit, hint: String, modifier: Modifier = Modifier, result: PageEntry? = null) {
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    var focused by remember { mutableStateOf(false) }
    // Only OK puts focus in the text field: a focused field takes the arrows and opens the keyboard by itself.
    var typing by remember { mutableStateOf(false) }
    val pill = remember { FocusRequester() }
    val field = remember { FocusRequester() }
    LaunchedEffect(typing) { if (typing) { runCatching { field.requestFocus() }; keyboard?.show() } }
    val stopTyping = { keyboard?.hide(); runCatching { pill.requestFocus() }; typing = false }
    // Search/Next lands on the page's first result when the caller marks one (the results may still be
    // loading); with none, the neighbour below is the best there is.
    var asked by remember { mutableStateOf(0) }
    LaunchedEffect(asked) {
        if (asked == 0) return@LaunchedEffect
        val spot = result
        if (spot != null) {
            repeat(40) {
                delay(50)
                if (spot.attached > 0) return@LaunchedEffect spot.focus()
            }
        }
        focusManager.moveFocus(FocusDirection.Down)
    }
    val ctx = LocalContext.current
    // On Google TV the remote's mic button opens the Assistant, not this app, so the pill offers held OK.
    val speech = remember { voiceSearch().takeIf { it.resolveActivity(ctx.packageManager) != null } }
    val spoken = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        r.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.takeIf { it.isNotBlank() }?.let(onQuery)
    }
    val ok = remember { OkHold() }
    val shape = RoundedCornerShape(50)
    Box(
        modifier.width(260.gx).height(42.gx)
            .focusRequester(pill)
            .onFocusChanged { focused = it.hasFocus }
            .onPreviewKeyEvent { e ->
                val k = e.nativeKeyEvent
                when {
                    speech == null || typing -> false
                    k.keyCode == android.view.KeyEvent.KEYCODE_SEARCH -> { if (e.type == KeyEventType.KeyUp) runCatching { spoken.launch(speech) }; true }
                    k.keyCode != android.view.KeyEvent.KEYCODE_DPAD_CENTER && k.keyCode != android.view.KeyEvent.KEYCODE_ENTER -> false
                    e.type == KeyEventType.KeyDown -> {
                        if (k.repeatCount == 0) { ok.down = true; ok.held = false }
                        else if (ok.down && !ok.held) { ok.held = true; runCatching { spoken.launch(speech) } }
                        true
                    }
                    e.type == KeyEventType.KeyUp -> {
                        if (ok.down && !ok.held) typing = true
                        ok.down = false; ok.held = false
                        true
                    }
                    else -> false
                }
            }
            .clickable(interactionSource = null, indication = null) { typing = true },
    ) {
        BasicTextField(
            value = query,
            onValueChange = onQuery,
            singleLine = true,
            textStyle = TextStyle(color = Glass.Text, fontSize = 15.gsp),
            cursorBrush = SolidColor(Glass.Text),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { stopTyping(); asked++ }),
            modifier = Modifier.fillMaxSize()
                .focusRequester(field)
                .focusProperties { canFocus = typing }
                .onFocusChanged { if (!it.isFocused) typing = false }
                .onPreviewKeyEvent { e ->
                    val dir = when (e.key) {
                        Key.DirectionUp -> FocusDirection.Up
                        Key.DirectionDown -> FocusDirection.Down
                        Key.DirectionLeft -> FocusDirection.Left
                        Key.DirectionRight -> FocusDirection.Right
                        else -> null
                    }
                    when {
                        e.key == Key.Back -> { if (e.type == KeyEventType.KeyUp) stopTyping(); true }
                        dir != null -> { if (e.type == KeyEventType.KeyDown) { stopTyping(); focusManager.moveFocus(dir) }; true }
                        else -> false
                    }
                },
            decorationBox = { inner ->
                Row(
                    Modifier.fillMaxSize().clip(shape).background(if (focused) Glass.Focus else Glass.Raised)
                        .border(if (focused) 2.dp else 1.dp, if (focused) Glass.Ring else Glass.LineSoft, shape)
                        .padding(horizontal = 16.gx),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Filled.Search, contentDescription = null, tint = Glass.Dim, modifier = Modifier.size(18.gx))
                    Spacer(Modifier.width(10.gx))
                    Box(Modifier.weight(1f)) {
                        if (query.isEmpty()) Text(if (focused && !typing && speech != null) "Hold OK to speak" else hint, fontSize = 15.gsp, color = Glass.Dim, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        inner()
                    }
                }
            },
        )
    }
}

/** Where an OK press on the search pill is: [down] seen here, [held] long enough to speak. */
private class OkHold {
    var down = false
    var held = false
}

/** The system speech recogniser, free-form, asking for one answer. */
private fun voiceSearch() = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
    .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
    .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)

/** The YouTube and JustWatch buttons on Movies and TV Shows. */
@Composable
internal fun AppButtons() {
    val ctx = LocalContext.current
    Row(horizontalArrangement = Arrangement.spacedBy(12.gx), verticalAlignment = Alignment.CenterVertically) {
        GlassPill(
            "YouTube", { openApp(ctx, "YouTube", YOUTUBE, "https://www.youtube.com") },
            fill = Glass.Raised, border = true, fontSize = 15.gsp, padH = 16.gx, padV = 13.gx,
            icon = { PlayMark(Color(0xFFFF0033), Color.White) },
        )
        // Fire OS has no JustWatch app, and its Silk browser lands on an Appstore page instead of the site.
        val justWatch = remember { !isFireTv(ctx) || installed(ctx, JUSTWATCH) }
        if (justWatch) {
            GlassPill(
                "JustWatch", { openApp(ctx, "JustWatch", JUSTWATCH, "https://www.justwatch.com") },
                fill = Glass.Raised, border = true, fontSize = 15.gsp, padH = 16.gx, padV = 13.gx,
                icon = { PlayMark(Color(0xFFFBC500), Color(0xFF0B0F18)) },
            )
        }
    }
}

/** A small rounded square with a play triangle, standing in for an app's icon. */
@Composable
private fun PlayMark(back: Color, mark: Color) {
    Canvas(Modifier.size(width = 24.gx, height = 18.gx)) {
        drawRoundRect(back, cornerRadius = androidx.compose.ui.geometry.CornerRadius(size.height * 0.28f))
        val p = Path().apply {
            moveTo(size.width * 0.40f, size.height * 0.28f)
            lineTo(size.width * 0.68f, size.height * 0.50f)
            lineTo(size.width * 0.40f, size.height * 0.72f)
            close()
        }
        drawPath(p, mark)
    }
}

/** The TV, phone and Fire TV YouTube apps. */
internal val YOUTUBE = listOf("com.google.android.youtube.tv", "com.amazon.firetv.youtube", "com.google.android.youtube")
internal val JUSTWATCH = listOf("com.justwatch.justwatch")

internal fun isFireTv(ctx: Context): Boolean = ctx.packageManager.hasSystemFeature("amazon.hardware.fire_tv")

/** True when one of [packages] can be launched here. */
internal fun installed(ctx: Context, packages: List<String>): Boolean = packages.any { launchIntent(ctx, it) != null }

private fun launchIntent(ctx: Context, pkg: String): Intent? =
    runCatching { ctx.packageManager.getLeanbackLaunchIntentForPackage(pkg) ?: ctx.packageManager.getLaunchIntentForPackage(pkg) }.getOrNull()

/** Opens the first of [packages] installed, else [web] in the browser; says so when the TV can do neither. */
internal fun openApp(ctx: Context, name: String, packages: List<String>, web: String) {
    val app = packages.firstNotNullOfOrNull { launchIntent(ctx, it) }
    val intent = (app ?: Intent(Intent.ACTION_VIEW, Uri.parse(web))).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    try {
        ctx.startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        ctx.app.scope.launch { toast(ctx, "$name isn't on this TV") }
    }
}

/** The page's settings button. */
@Composable
internal fun SettingsButton(selected: Boolean, requester: FocusRequester, onClick: () -> Unit, modifier: Modifier = Modifier) {
    GlassIconButton(Icons.Outlined.Settings, "Settings", onClick, modifier.focusRequester(requester), selected = selected)
}

/** Selects [value] once focus has rested on it (as the old rail did), so passing over an item doesn't load it. */
@Composable
internal fun <T> FollowFocus(state: MutableState<T?>, onRest: (T) -> Unit) {
    val rest by rememberUpdatedState(onRest)
    LaunchedEffect(state.value) { state.value?.let { delay(300); rest(it) } }
}

/** A tall glass column ("Category", "Country") of selectable rows. */
@Composable
internal fun GlassColumnPanel(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.glass(RoundedCornerShape(24.gx), Glass.Panel, Glass.PanelLine).padding(12.gx), verticalArrangement = Arrangement.spacedBy(6.gx)) { content() }
}

/** One selectable row in a [GlassColumnPanel]: a quiet glass fill and glow when chosen; focus raises the glass bubble. */
@Composable
internal fun GlassRowItem(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    count: Int? = null,
    onFocus: () -> Unit = {},
) {
    FocusBox(
        onClick = onClick, onFocus = onFocus, shape = RoundedCornerShape(14.gx), lift = Lift.Glow, scale = BUBBLE_SCALE,
        color = Color.Transparent, selected = selected, modifier = modifier.fillMaxWidth(),
    ) { focused ->
        Row(Modifier.padding(horizontal = 14.gx, vertical = 11.gx), verticalAlignment = Alignment.CenterVertically) {
            Text(
                text, fontSize = 16.gsp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                fontWeight = if (selected || focused) FontWeight.SemiBold else FontWeight.Normal,
                color = if (selected || focused) Glass.Text else Glass.Soft,
            )
            // A gap before the count, so a long label ellipsizes short of it.
            count?.let { Spacer(Modifier.width(10.gx)); Text("$it", fontSize = 16.gsp, maxLines = 1, color = Glass.Text.copy(alpha = 0.6f)) }
        }
    }
}

/** Lights the page with [color] while this is composed (a provider's page takes the provider's colour). */
@Composable
internal fun GlassGlow(color: Color) {
    val shell = LocalGlassShell.current ?: return
    DisposableEffect(color) {
        val before = shell.glow.value
        shell.glow.value = color
        onDispose { shell.glow.value = before }
    }
}
