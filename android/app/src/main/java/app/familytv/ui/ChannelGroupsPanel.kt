package app.familytv.ui

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import app.familytv.app
import app.familytv.user.ChannelGroup
import app.familytv.user.ChannelSetupRules

/**
 * Settings: the viewer's own channel groups ("Dad's news") and the channels they hid. Channels go into a
 * group, or get hidden, with hold-OK on a channel in Live TV. A kids viewer sees these as read-only.
 */
@Composable
internal fun ChannelGroupsPanel() {
    val app = LocalContext.current.app
    val lists = app.channelLists
    val menus = LocalItemMenus.current
    val setup = rememberChannelSetup()
    val viewerTick by app.viewers.changes.collectAsState()
    val canEdit = remember(viewerTick) { lists.canEdit() }
    var name by remember { mutableStateOf("") }
    var renaming by remember { mutableStateOf<ChannelGroup?>(null) }
    var creating by remember { mutableStateOf(false) }
    Panel {
        Text("Channel groups", fontSize = 20.sp, fontWeight = FontWeight.Bold)
        if (!canEdit) {
            Text("Groups and hidden channels can't be changed while a kids viewer is watching. Switch viewer in the top bar.", fontSize = 14.sp, color = Tv.Muted)
            return@Panel
        }
        Text(
            "Make your own lists of channels, like \"Dad's news\", next to Favourites in Live TV. Hold OK on a channel to add it to a group or hide it. " +
                "Each viewer has their own, shared with the profile's other TVs.",
            fontSize = 14.sp, color = Tv.Muted,
        )
        setup.groups.forEach { g ->
            TvButton("${g.name}  (${g.channels.size})", {
                menus.open = ItemMenu(
                    g.name,
                    buildList {
                        add("Rename" to { renaming = g; name = g.name })
                        g.channels.forEach { ch -> add("Remove ${ch.name}" to { lists.removeFromGroup(g.id, ch) }) }
                        add("Delete group" to {
                            menus.open = ItemMenu("Delete ${g.name}? Its channels stay on the line.", listOf("Delete" to { lists.deleteGroup(g.id) }, "Keep" to {}))
                        })
                    },
                )
            })
        }
        val target = renaming
        if (target != null || creating) {
            NameField(name, Modifier) { name = it.take(ChannelSetupRules.MAX_NAME) }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (target == null) {
                    TvButton("Create group", { lists.createGroup(name); name = ""; creating = false }, enabled = name.isNotBlank())
                } else {
                    TvButton("Save name", { lists.renameGroup(target.id, name); renaming = null; name = "" }, enabled = name.isNotBlank())
                }
                TvButton("Cancel", { renaming = null; creating = false; name = "" })
            }
        } else if (setup.groups.size < ChannelSetupRules.MAX_GROUPS) {
            // The name field only appears on asking, so Settings has one text field to move through, not two.
            TvButton("New group", { creating = true })
        }
        val hidden = setup.hidden
        if (hidden.isNotEmpty()) {
            Text("Hidden channels", fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            TvButton("Hidden channels  (${hidden.size})", {
                menus.open = ItemMenu(
                    "Hidden channels",
                    listOf("Unhide all" to { hidden.forEach(lists::unhide) }) + hidden.map { ch -> "Unhide ${ch.name}" to { lists.unhide(ch) } },
                )
            })
        }
    }
}
