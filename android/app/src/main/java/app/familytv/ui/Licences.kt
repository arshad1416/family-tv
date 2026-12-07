package app.familytv.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text

/** Where the whole app's source is, as the GPL asks to be offered. */
internal const val SOURCE_URL = "https://github.com/arshad1416/family-tv"

/** The licence texts the app carries in assets/licences, named for the viewer and put in a fixed order. */
internal object LicenceDocs {
    const val DIR = "licences"

    /** The app's own licence first, then the notice of everything bundled, then the rest (the fonts) by name. */
    fun order(files: List<String>): List<String> =
        files.filter { it.endsWith(".txt") }.sortedWith(compareBy({ rank(it) }, { it.lowercase() }))

    private fun rank(file: String) = when (file) { "GPL-3.0.txt" -> 0; "NOTICE.txt" -> 1; else -> 2 }

    fun title(file: String): String = when (file) {
        "GPL-3.0.txt" -> "Family TV: GNU GPL v3"
        "NOTICE.txt" -> "Bundled software"
        else -> {
            val name = file.removeSuffix(".txt")
            val licence = name.substringAfterLast('-', "")
            val font = name.substringBeforeLast('-', name).replace(Regex("(?<=[a-z])(?=[A-Z])"), " ")
            if (licence.isEmpty()) font else "$font ($licence)"
        }
    }

    /** A licence as paragraphs (blank-line separated), so a long text scrolls a paragraph at a time with the D-pad. */
    fun paragraphs(text: String): List<String> =
        text.replace("\r\n", "\n").split(Regex("\n\\s*\n")).map { it.trim('\n') }.filter { it.isNotBlank() }
}

/** Settings > This TV > Licences and source: the licence texts at the right, the source address on top. Back returns to Settings. */
@Composable
internal fun LicencesScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    BackHandler(onBack = onBack)
    val files = remember { LicenceDocs.order(ctx.assets.list(LicenceDocs.DIR)?.toList().orEmpty()) }
    var open by remember { mutableStateOf(files.firstOrNull()) }
    val text = remember(open) { open?.let { runCatching { ctx.assets.open("${LicenceDocs.DIR}/$it").bufferedReader().use { r -> r.readText() } }.getOrNull() }.orEmpty() }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        PageTitle("Licences and source", bottom = 4.dp)
        Text("Family TV is free software under the GNU GPL v3. Source: $SOURCE_URL", fontSize = 15.sp, color = Tv.Muted)
        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            Column(Modifier.width(300.dp).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                files.forEach { f -> TvButton(LicenceDocs.title(f), { open = f }, Modifier.fillMaxWidth()) }
                TvButton("Back", onBack, Modifier.fillMaxWidth())
            }
            LazyColumn(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(LicenceDocs.paragraphs(text)) { p ->
                    Text(p, Modifier.focusable(), fontSize = 13.sp, fontWeight = FontWeight.Normal, fontFamily = FontFamily.Monospace, color = Tv.Muted)
                }
            }
        }
    }
}
