package com.openvibes.deskgeist.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.border
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import kotlinx.coroutines.delay
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.openvibes.deskgeist.AppModel
import com.openvibes.deskgeist.ChatState
import com.openvibes.deskgeist.Fmt
import com.openvibes.deskgeist.Ghost
import com.openvibes.deskgeist.GhostState
import com.openvibes.deskgeist.Screen
import com.openvibes.deskgeist.Sheet
import com.openvibes.deskgeist.Suggestions
import kotlinx.coroutines.launch
import java.util.Calendar

@Composable
fun ChatScreen(app: AppModel, onMenu: (() -> Unit)?) {
    val chat = app.chat
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var rename by remember { mutableStateOf(false) }
    var delete by remember { mutableStateOf(false) }
    var explain by remember { mutableStateOf(false) }
    val row = chat.chat?.row?.let { r -> app.chats.firstOrNull { it.id == r.id } ?: r }
    val empty = chat.chat == null && chat.messages.isEmpty() && !chat.loading

    Column(Modifier.fillMaxSize().background(C.ink)) {
        TopBar(
            title = chat.title, leading = { if (onMenu != null) IconBtn(Ic.menu, "Chats", tint = C.text, onClick = onMenu) else Box(Modifier.width(12.dp)) },
            trailing = {
                chat.chat?.context?.takeIf { it.limit > 0 }?.let { c -> Meter(c.used, c.limit) { explain = true } }
                IconBtn(Ic.sliders, "Settings for this chat", tint = if (app.sheet == Sheet.ChatSettings) C.green else C.mut) { app.sheet = Sheet.ChatSettings }
                if (row != null) {
                    var menu by remember { mutableStateOf(false) }
                    Box {
                        IconBtn(Ic.more, "Chat menu") { menu = true }
                        DropMenu(menu, { menu = false }, listOf(
                            MenuItem(if (row.pinned) "Unpin" else "Pin", Ic.pin) { app.pin(row) },
                            MenuItem("Rename", Ic.edit) { rename = true },
                            MenuItem("Save as Markdown", Ic.download) { scope.launch { try { shareMarkdown(context, row.title, app.exportMarkdown(row)) } catch (e: Exception) { app.fail(e) } } },
                            null,
                            MenuItem("Delete", Ic.trash, danger = true) { delete = true },
                        ))
                    }
                }
            },
        )
        OfflineLine(app)
        if (empty) EmptyScene(app, chat, Modifier.weight(1f))
        else {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
                if (chat.loading) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Spinner(24.dp) }
                else MessageList(app, chat, Modifier.fillMaxSize())
            }
            Box(Modifier.fillMaxWidth().imePadding().navigationBarsPadding().padding(start = 12.dp, end = 12.dp, bottom = 10.dp, top = 4.dp), contentAlignment = Alignment.Center) {
                Composer(app, chat, desk = false, modifier = Modifier.widthIn(max = 760.dp))
            }
        }
    }

    when (app.sheet) {
        Sheet.ModelPicker -> ModelPickerSheet(app, chat) { app.sheet = null }
        Sheet.Apps -> AppsSheet(app, chat) { app.sheet = null }
        Sheet.ChatSettings -> ChatSettingsSheet(app, chat) { app.sheet = null }
        null -> Unit
    }
    if (rename && row != null) PromptDialog("Rename chat", row.title, "Save", { app.rename(row, it) }, { rename = false })
    if (delete && row != null) ConfirmDialog("Delete this chat?", "“${row.title}” moves to the trash for 30 days.", "Delete", { app.trash(row) }, { delete = false })
    if (explain) chat.chat?.context?.let { c ->
        DgDialog("Context window", { explain = false }, actions = {
            DgButton("Change the window", { explain = false; app.sheet = Sheet.ChatSettings }, kind = Kind.Secondary)
            DgButton("Close", { explain = false }, kind = Kind.Quiet)
        }) {
            Text("${Fmt.thousands(c.used.toLong())} of ${Fmt.thousands(c.limit.toLong())} tokens", style = T.strong)
            Text(
                if (c.dropped > 0) "The ${c.dropped} oldest messages no longer fit, so the model doesn't see them. They are still here for you."
                else if (c.used > c.limit * 0.85) "Almost full. Older messages will be left out next." else "The whole chat still fits.",
                style = T.small, color = C.mut,
            )
        }
    }
}

/** Said only after two seconds without the server, so a short hiccup doesn't flash it. */
@Composable
private fun OfflineLine(app: AppModel) {
    var show by remember { mutableStateOf(false) }
    LaunchedEffect(app.online) { if (app.online) show = false else { delay(2000); show = true } }
    if (show) Text("Can't reach your server. Trying again…", style = T.small, color = C.red, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp))
}

/** "5.8k / 16k": how full the context window is. */
@Composable
private fun Meter(used: Int, limit: Int, onClick: () -> Unit) {
    val p = (used.toFloat() / limit).coerceIn(0f, 1f)
    Box(Modifier.heightIn(min = Touch).clip(RoundedCornerShape(7.dp)).clickable(onClick = onClick).padding(horizontal = 6.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("${Fmt.tokens(used)} / ${Fmt.tokens(limit)}", style = T.monoSmall.copy(color = if (p > 0.85f) C.amber else C.mut))
            Bar(listOf(p to if (p > 0.85f) C.amber else C.green), Modifier.width(52.dp), height = 3.dp)
        }
    }
}

private fun sayAbout(app: AppModel, chat: ChatState): androidx.compose.ui.text.AnnotatedString {
    val m = chat.model
    return buildAnnotatedString {
        fun bold(s: String) = withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(s) }
        when {
            !app.engine.ok -> { bold("The engine isn't running."); append(" ${app.engine.error.orEmpty()}") }
            m == null -> { bold("No model yet."); append(" Download one to wake the ghost.") }
            m.cloud -> { bold(m.name); append(" runs at ${m.providerName}. What you write leaves your machine.") }
            m.loaded != null -> { bold(m.name); append(" is awake, with room for ${Fmt.tokens(m.loaded.ctx)} tokens.") }
            else -> { bold(m.name); append(" is asleep. Your first message wakes it.") }
        }
    }
}

/** A new chat: the composer is the desk, and the ghost lives under it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EmptyScene(app: AppModel, chat: ChatState, modifier: Modifier) {
    val m = chat.model
    val awake = m != null && (m.cloud || m.loaded != null)
    val face = if (chat.text.isNotEmpty()) GhostState.READING else if (awake) GhostState.AWAKE else GhostState.ASLEEP
    val greeting = remember { Fmt.greeting(Calendar.getInstance().get(Calendar.HOUR_OF_DAY)) }
    BoxWithConstraints(modifier.fillMaxWidth().imePadding().navigationBarsPadding(), contentAlignment = Alignment.Center) {
        val short = maxHeight < 420.dp
        Column(
            Modifier.widthIn(max = 720.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp, if (short) Alignment.Top else Alignment.CenterVertically),
        ) {
            Text(greeting, style = T.h1, modifier = Modifier.padding(horizontal = 6.dp))
            Column {
                Composer(app, chat, desk = true)
                Row(Modifier.fillMaxWidth().padding(horizontal = 22.dp).height(IntrinsicSize.Min), horizontalArrangement = Arrangement.SpaceBetween) {
                    Leg()
                    Row(Modifier.weight(1f).padding(start = 14.dp, end = 14.dp, top = 18.dp, bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.Bottom) {
                        Ghost(face, tintColor(m?.tint ?: app.tint(chat.modelId)), if (short) 64.dp else 84.dp)
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text(sayAbout(app, chat), style = T.small.copy(color = C.mut, lineHeight = 21.sp))
                            if (m == null && app.engine.ok) Text("Get a model", style = T.small, color = C.bone, modifier = Modifier.heightIn(min = Touch).clickable { app.go(Screen.Models) }.wrapContentHeight(Alignment.CenterVertically))
                            if (m != null) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Suggestions.ideas(app.usableApps.map { it.name }).forEach { idea ->
                                    Text(
                                        idea, style = T.small.copy(color = C.mut),
                                        modifier = Modifier.heightIn(min = Touch).clip(Radius).border(1.dp, C.line2, Radius).clickable { chat.text = idea }.padding(horizontal = 12.dp, vertical = 9.dp).wrapContentHeight(Alignment.CenterVertically),
                                    )
                                }
                            }
                        }
                    }
                    Leg()
                }
            }
        }
    }
}

@Composable
private fun Leg() = Box(Modifier.width(8.dp).fillMaxHeight().clip(RoundedCornerShape(bottomStart = 4.dp, bottomEnd = 4.dp)).background(C.green))
