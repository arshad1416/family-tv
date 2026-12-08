package app.familytv.ui

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import app.familytv.app
import app.familytv.user.ChannelGroup
import app.familytv.user.ChannelSetupRules

private const val NEW_GROUP = "new group"
private const val NAME_BOX = "name box"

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
    val target = renaming
    val keys = remember { mutableMapOf<String, FocusRequester>() }
    fun key(id: String) = keys.getOrPut(id) { FocusRequester() }
    // What has focus in this panel, and what to put it back on after the form opens or closes. A box that
    // goes away takes focus with it, which otherwise lands on the top bar's Home tab.
    var at by remember { mutableStateOf<String?>(null) }
    var want by remember { mutableStateOf<String?>(null) }
    fun tracked(id: String) = Modifier.focusRequester(key(id)).onFocusChanged { if (it.isFocused) at = id else if (at == id) at = null }
    LaunchedEffect(target != null || creating) {
        if (target == null && !creating) return@LaunchedEffect
        // Land focus, then watch a few frames more: a closing menu puts focus back on its opener after 50 ms.
        var settled = 0
        repeat(60) {
            if (at == NAME_BOX) {
                if (++settled >= 6) return@LaunchedEffect
            } else {
                settled = 0
                runCatching { key(NAME_BOX).requestFocus() }
            }
            withFrameNanos { }
        }
    }
    LaunchedEffect(want) {
        val id = want ?: return@LaunchedEffect
        var settled = 0
        repeat(60) {
            if (at == id) {
                if (++settled >= 6) { want = null; return@LaunchedEffect }
            } else {
                settled = 0
                runCatching { key(id).requestFocus() }
            }
            withFrameNanos { }
        }
        want = null
    }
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
            }, tracked(g.id))
        }
        if (target != null || creating) {
            NameField(
                name,
                Modifier,
                focus = key(NAME_BOX),
                focusChanged = { at = if (it) NAME_BOX else null },
            ) { name = it.take(ChannelSetupRules.MAX_NAME) }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (target == null) {
                    TvButton("Create group", {
                        lists.createGroup(name); name = ""; creating = false
                        val groups = lists.setup().groups
                        want = if (groups.size < ChannelSetupRules.MAX_GROUPS) NEW_GROUP else groups.lastOrNull()?.id
                    }, enabled = name.isNotBlank())
                } else {
                    TvButton("Save name", {
                        lists.renameGroup(target.id, name); renaming = null; name = ""
                        want = target.id
                    }, enabled = name.isNotBlank())
                }
                TvButton("Cancel", {
                    val back = target?.id ?: NEW_GROUP
                    renaming = null; creating = false; name = ""
                    want = back
                })
            }
        }
        // While creating, keep the button that was just pressed until the name box holds focus: removing it
        // while focused lets the page's focus restorer jump to its entry point and scroll Settings to the top.
        if (setup.groups.size < ChannelSetupRules.MAX_GROUPS && ((target == null && !creating) || (creating && at != NAME_BOX))) {
            // The name field only appears on asking, so Settings has one text field to move through, not two.
            TvButton("New group", { creating = true }, tracked(NEW_GROUP))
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
