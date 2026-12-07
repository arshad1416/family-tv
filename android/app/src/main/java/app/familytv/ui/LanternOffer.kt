package app.familytv.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.background
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.tv.material3.Text
import app.familytv.app
import app.familytv.user.Design
import app.familytv.user.LanternOffer

/**
 * The one-time "Try the new Lantern look?" card, the first time Home shows after the update. Try it switches now (Settings >
 * Design switches back); Not now just closes it. Either answer is remembered and it never asks again.
 */
@Composable
internal fun LanternOfferCard() {
    val prefs = LocalContext.current.app.glassPrefs
    val asked by prefs.lanternAsked.collectAsState()
    val design by prefs.design.collectAsState()
    if (!LanternOffer.due(asked, design)) return
    Dialog(onDismissRequest = { prefs.declineLantern() }) {
        Column(Modifier.widthIn(max = 560.dp).background(Tv.Raised, Tv.Shape).padding(32.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text("Try the new Lantern look?", fontSize = 24.sp, fontWeight = FontWeight.Bold, fontFamily = HeadingFont)
            Text("A warmer, darker design with amber highlights. Everything works the same, and you can switch back any time in Settings, under Design.", fontSize = 16.sp, color = Tv.Muted)
            val first = remember { FocusRequester() }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                TvButton("Try it", { prefs.setDesign(Design.LANTERN) }, Modifier.focusRequester(first))
                TvButton("Not now", { prefs.declineLantern() })
            }
            LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
        }
    }
}
