package com.openvibes.deskgeist.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.openvibes.deskgeist.ApiException
import com.openvibes.deskgeist.AppModel
import com.openvibes.deskgeist.ChatRow
import com.openvibes.deskgeist.Fmt
import com.openvibes.deskgeist.Screen
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** New chat, search, the chat list by day, and at the bottom Trash, Models, Connectors and Settings. */
@Composable
fun DrawerContent(app: AppModel, onNavigate: () -> Unit) {
    var query by remember { mutableStateOf("") }
    var found by remember { mutableStateOf<List<ChatRow>?>(null) }
    LaunchedEffect(query) {
        if (query.isBlank()) { found = null; return@LaunchedEffect }
        delay(180)
        found = try { app.requireApi().chats(query.trim()).chats } catch (e: ApiException) { app.fail(e); null }
    }
    val rows = found ?: app.chats
    val groups = remember(rows, found) {
        if (found != null) listOf("Found" to rows)
        else rows.groupBy { if (it.pinned) "Pinned" else Fmt.dayGroup(it.updatedAt) }.toList().sortedBy { listOf("Pinned", "Today", "Yesterday", "This week", "Earlier").indexOf(it.first) }
    }
    val top: @Composable () -> Unit = {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            DgButton("New chat", { app.openNewChat(); onNavigate() }, Modifier.fillMaxWidth(), Kind.Primary, Ic.plus)
            Field(query, { query = it }, placeholder = "Search chats")
        }
    }
    val links: @Composable () -> Unit = {
        Divider()
        Column(Modifier.navigationBarsPadding().padding(vertical = 6.dp)) {
            NavRow(Ic.trash, "Trash", app.screen == Screen.Trash) { app.go(Screen.Trash); onNavigate() }
            NavRow(Ic.chip, "Models", app.screen == Screen.Models) { app.go(Screen.Models); onNavigate() }
            NavRow(Ic.plug, "Connectors", app.screen is Screen.Connectors || app.screen is Screen.Connector) { app.go(Screen.Connectors); onNavigate() }
            NavRow(Ic.sliders, "Settings", app.screen is Screen.Settings) { app.go(Screen.Settings(null)); onNavigate() }
        }
    }
    BoxWithConstraints(Modifier.fillMaxHeight().background(C.s1).statusBarsPadding()) {
    // A phone on its side has no height to spare: then the button, the chats and the links scroll as one list.
    val short = maxHeight < 520.dp
    Column(Modifier.fillMaxHeight()) {
        if (!short) top()
        LazyColumn(Modifier.weight(1f), contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 8.dp)) {
            if (short) item(key = "top") { top() }
            groups.forEach { (title, list) ->
                item(key = "h-$title") { Text(title, style = T.caption.copy(color = C.faint), modifier = Modifier.padding(start = 20.dp, top = 14.dp, bottom = 4.dp)) }
                items(list, key = { "c-${it.id}" }) { ChatRowItem(app, it, onNavigate) }
            }
            if (rows.isEmpty()) item { Text(if (query.isNotBlank()) "Nothing found." else "Your chats will be listed here.", style = T.meta, modifier = Modifier.padding(20.dp)) }
            if (found == null && app.moreChats) item {
                val scope = rememberCoroutineScope()
                Text("Older chats", style = T.small, color = C.bone, modifier = Modifier.fillMaxWidth().heightIn(min = Touch).tappable({ scope.launch { try { app.moreChatsPage() } catch (e: ApiException) { app.fail(e) } } }).padding(horizontal = 20.dp, vertical = 12.dp))
            }
            if (short) item(key = "links") { links() }
        }
        if (!short) links()
    }
    }
}

@Composable
private fun NavRow(icon: ImageVector, label: String, current: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp).heightIn(min = Touch).clip(Radius).background(if (current) C.s3 else androidx.compose.ui.graphics.Color.Transparent).tappable(onClick).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Icon(icon, null, Modifier.size(19.dp), tint = if (current) C.text else C.mut)
        Text(label, style = T.small)
    }
}

@Composable
private fun ChatRowItem(app: AppModel, c: ChatRow, onNavigate: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var menu by remember { mutableStateOf(false) }
    var rename by remember { mutableStateOf(false) }
    var delete by remember { mutableStateOf(false) }
    val current = app.chat.chat?.row?.id == c.id && app.screen == Screen.Chat
    Box(Modifier.padding(horizontal = 8.dp)) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = Touch).clip(Radius).background(if (current) C.s3 else androidx.compose.ui.graphics.Color.Transparent)
                .tappable({ app.openChat(c.id); onNavigate() }, { menu = true }).padding(start = 12.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(c.title, style = T.small, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            if (c.needsYou) Text("needs you", style = T.caption.copy(color = C.amber))
            else if (c.running) RoundDot(C.green)
            if (c.pinned) Icon(Ic.pin, "Pinned", Modifier.size(12.dp), tint = C.faint)
            IconBtn(Ic.more, "Chat menu", size = 18.dp) { menu = true }
        }
        DropMenu(menu, { menu = false }, listOf(
            MenuItem(if (c.pinned) "Unpin" else "Pin", Ic.pin) { app.pin(c) },
            MenuItem("Rename", Ic.edit) { rename = true },
            MenuItem("Save as Markdown", Ic.download) { scope.launch { try { shareMarkdown(context, c.title, app.exportMarkdown(c)) } catch (e: Exception) { app.fail(e) } } },
            null,
            MenuItem("Delete", Ic.trash, danger = true) { delete = true },
        ))
    }
    if (rename) PromptDialog("Rename chat", c.title, "Save", { app.rename(c, it) }, { rename = false })
    if (delete) ConfirmDialog("Delete this chat?", "“${c.title}” moves to the trash for 30 days.", "Delete", { app.trash(c) }, { delete = false })
}
