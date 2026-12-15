package com.openvibes.deskgeist.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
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
import com.openvibes.deskgeist.Haptics
import com.openvibes.deskgeist.Message
import com.openvibes.deskgeist.Part
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

/** The conversation. It follows the newest text only while the user is at the bottom; otherwise a button offers "to the latest". */
@Composable
fun MessageList(app: AppModel, chat: ChatState, modifier: Modifier = Modifier, bottomPadding: androidx.compose.ui.unit.Dp = 16.dp) {
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var stuck by remember { mutableStateOf(true) }
    val atBottom by remember { derivedStateOf { !list.canScrollForward } }
    val last = chat.messages.lastOrNull()
    val signature = Triple(chat.messages.size, last?.parts?.size, last?.parts?.lastOrNull().let { (it as? Part.Text)?.text?.length ?: (it as? Part.Thinking)?.text?.length })

    LaunchedEffect(list) {
        snapshotFlow { list.isScrollInProgress to list.canScrollForward }.collect { (scrolling, forward) -> if (scrolling) stuck = !forward }
    }
    // The keyboard (or a line above) changes the height of the list: stay at the end if that is where the user was.
    LaunchedEffect(list) {
        snapshotFlow { list.layoutInfo.viewportSize.height }.collect { if (stuck && !list.isScrollInProgress && chat.messages.isNotEmpty()) list.scrollBy(10_000_000f) }
    }
    LaunchedEffect(chat.chat?.row?.id, chat.loading) { stuck = true }
    LaunchedEffect(signature, last?.status, chat.loading) {
        if (stuck && chat.messages.isNotEmpty()) {
            list.scrollToItem(chat.messages.lastIndex)
            list.scrollBy(10_000_000f)
        }
    }

    Box(modifier) {
        LazyColumn(
            Modifier.align(Alignment.TopCenter).widthIn(max = 760.dp).fillMaxWidth(), state = list,
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = bottomPadding),
            verticalArrangement = Arrangement.spacedBy(22.dp),
        ) {
            items(chat.messages, key = { it.id }) { m ->
                val running = chat.running && m.id == last?.id
                MessageView(app, chat, m, if (running) chat.runState else null)
            }
        }
        if (!atBottom) JumpButton(Modifier.align(Alignment.BottomCenter).padding(bottom = 8.dp)) {
            stuck = true
            scope.launch { list.scrollToItem(chat.messages.lastIndex); list.scrollBy(10_000_000f) }
        }
    }
}

@Composable
private fun JumpButton(modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier.size(44.dp).clip(CircleShape).background(C.s2).border(1.dp, C.line2, CircleShape).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(Ic.bottom, "To the latest", Modifier.size(20.dp), tint = C.text) }
}

@Composable
private fun MessageView(app: AppModel, chat: ChatState, m: Message, runState: String?) {
    if (m.isUser) UserMessage(app, chat, m) else AssistantMessage(app, chat, m, runState)
}

// ---------------------------------------------------------------- the user's side

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun UserMessage(app: AppModel, chat: ChatState, m: Message) {
    val context = LocalContext.current
    var editing by remember(m.id) { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    val text = m.said
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (m.files.isNotEmpty()) Row(Modifier.padding(bottom = 2.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (f in m.files) {
                if (f.isImage) PictureThumb(f.url, app.runCatching { requireApi() }.getOrNull(), f.name, 96.dp)
                else Row(Modifier.clip(Radius).background(C.s2).padding(horizontal = 10.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Ic.file, null, Modifier.size(15.dp), tint = C.mut)
                    Text(f.name, style = T.small, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 180.dp))
                }
            }
        }
        if (editing) EditBox(text, onCancel = { editing = false }, onSend = { editing = false; chat.edit(m, it) })
        else if (text.isNotEmpty()) Box {
            Text(
                text, style = T.body, modifier = Modifier.widthIn(max = 600.dp).clip(RoundedCornerShape(12.dp, 12.dp, 3.dp, 12.dp)).background(C.s2)
                    .tappable(onClick = {}, onLongClick = { menu = true }).padding(horizontal = 15.dp, vertical = 10.dp),
            )
            DropMenu(menu, { menu = false }, listOf(
                MenuItem("Copy", Ic.copy) { copyText(context, text); app.toast("Copied") },
                MenuItem("Edit and send again", Ic.edit) { startEdit(app, chat) { editing = true } },
            ))
        }
        if (!editing) Row(verticalAlignment = Alignment.CenterVertically) {
            Versions(m, chat)
            IconBtn(Ic.copy, "Copy", size = 17.dp) { copyText(context, text); app.toast("Copied") }
            IconBtn(Ic.edit, "Edit and send again", size = 17.dp) { startEdit(app, chat) { editing = true } }
        }
    }
}

private fun startEdit(app: AppModel, chat: ChatState, then: () -> Unit) {
    if (chat.running) app.toast("Wait for the answer, or stop it first.", bad = true) else then()
}

@Composable
private fun EditBox(initial: String, onCancel: () -> Unit, onSend: (String) -> Unit) {
    var v by remember { mutableStateOf(initial) }
    Column(Modifier.fillMaxWidth().clip(CardShape).border(1.dp, C.line2, CardShape).background(C.s1).padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Field(v, { v = it }, singleLine = false, minLines = 2, autoFocus = true)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Your earlier version is kept.", style = T.caption, modifier = Modifier.weight(1f))
            DgButton("Cancel", onCancel, kind = Kind.Quiet)
            DgButton("Send", { if (v.isNotBlank()) onSend(v.trim()) }, kind = Kind.Primary, enabled = v.isNotBlank())
        }
    }
}

/** `‹ 2 / 3 ›` between the versions of a message. */
@Composable
private fun Versions(m: Message, chat: ChatState) {
    if (m.siblings.size < 2) return
    val i = m.siblings.indexOf(m.id)
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconBtn(Ic.left, "Earlier version", size = 17.dp, enabled = i > 0) { chat.branch(m.siblings[i - 1]) }
        Text("${i + 1} / ${m.siblings.size}", style = T.monoSmall.copy(color = C.mut))
        IconBtn(Ic.right, "Later version", size = 17.dp, enabled = i < m.siblings.lastIndex) { chat.branch(m.siblings[i + 1]) }
    }
}

// ---------------------------------------------------------------- the answer

@Composable
private fun AssistantMessage(app: AppModel, chat: ChatState, m: Message, runState: String?) {
    val face = when {
        m.status == "error" -> GhostState.ERROR
        m.running -> GhostState.forRun(runState ?: "reading")
        else -> GhostState.AWAKE
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Ghost(face, tintColor(app.tint(m.model)), 26.dp, animate = m.running)
        SelectionContainer {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                m.parts.forEachIndexed { i, p -> androidx.compose.runtime.key(i, (p as? Part.Tool)?.id) { PartView(app, chat, m, i, p) } }
            }
        }
        Footer(app, chat, m, runState)
    }
}

@Composable
private fun PartView(app: AppModel, chat: ChatState, m: Message, index: Int, p: Part) {
    when (p) {
        is Part.Text -> if (p.text.isNotEmpty()) MarkdownText(p.text)
        is Part.Thinking -> ThinkView(p, "${m.id}:$index")
        is Part.Notice -> Text(p.text, style = T.meta)
        is Part.Tool -> if (p.status == "approval") ApprovalCard(chat, p) else ToolRow(app, p)
        Part.Unknown -> Unit
    }
}

@Composable
private fun ThinkView(p: Part.Thinking, key: String) {
    var open by remember(key) { mutableStateOf(false) }
    val live = p.ms == null
    val tail = if (live) p.text.trim().lines().lastOrNull().orEmpty().takeLast(110) else ""
    Column {
        Row(Modifier.fillMaxWidth().heightIn(min = 36.dp).clickable { open = !open }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Ic.brain, null, Modifier.size(14.dp), tint = if (live) C.green else C.mut)
            Text(if (live) "Thinking" else "Thought for ${Fmt.secs(p.ms ?: 0)}", style = T.small.copy(color = C.mut))
            Text(tail, style = T.caption, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            if (tail.isEmpty()) Box(Modifier.weight(1f))
            Chevron(open)
        }
        if (open) Text(p.text.trim(), style = T.small.copy(color = C.mut), modifier = Modifier.padding(start = 22.dp, top = 4.dp, bottom = 4.dp))
    }
}

@Composable
private fun Chevron(open: Boolean) {
    val angle by animateFloatAsState(if (open) 90f else 0f, tween(180), label = "chevron")
    Icon(Ic.right, null, Modifier.size(14.dp).rotate(angle), tint = C.faint)
}

private fun pretty(s: String): String = try {
    val t = s.trim()
    if (t.startsWith("{")) JSONObject(t).toString(2) else if (t.startsWith("[")) JSONArray(t).toString(2) else s
} catch (_: Exception) { s }

@Composable
private fun ToolRow(app: AppModel, p: Part.Tool) {
    var open by remember(p.id) { mutableStateOf(false) }
    val who = p.connector
    val color = tintColor(who?.color ?: "#9AA39C")
    val status = when (p.status) { "done" -> p.ms?.let { Fmt.secs(it) }.orEmpty(); "error" -> "didn't work"; "denied" -> "not allowed"; else -> "" }
    Column {
        Row(Modifier.fillMaxWidth().heightIn(min = 40.dp).clickable { open = !open }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Dot(color, 10.dp)
            Text(
                buildAnnotatedString {
                    if (who != null && p.name != "open_app") withStyle(SpanStyle(fontWeight = FontWeight.Medium, color = C.text)) { append(who.name) }
                    append(" ")
                    append(p.title)
                },
                style = T.small.copy(color = C.mut), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
            )
            Text(Fmt.peek(p.args), style = T.caption, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            if (p.status == "running") Spinner(14.dp) else Text(status, style = T.monoSmall.copy(color = when (p.status) { "error" -> C.red; "denied" -> C.amber; else -> C.faint }), maxLines = 1)
            Chevron(open)
        }
        if (open) Column(Modifier.padding(start = 18.dp, top = 4.dp, bottom = 8.dp).fillMaxWidth().clip(RoundedCornerShape(8.dp)).border(1.dp, C.line, RoundedCornerShape(8.dp)).padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            ArgRows(p.args)
            when {
                !p.result.isNullOrEmpty() -> Text(pretty(p.result), style = T.mono.copy(fontSize = 12.5.sp, color = C.mut, lineHeight = 19.sp), modifier = Modifier.heightIn(max = 300.dp).verticalScroll(rememberScrollState()))
                p.status == "running" -> Text("Waiting for the answer…", style = T.meta)
            }
        }
        if (p.images.isNotEmpty()) Row(Modifier.padding(start = 18.dp, top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val api = remember { app.runCatching { requireApi() }.getOrNull() }
            for (u in p.images) PictureThumb(u, api, "Picture from ${who?.name ?: "the tool"}", 120.dp)
        }
    }
}

private fun show(v: Any?): String = when (v) {
    null, JSONObject.NULL -> "—"
    is String -> v
    is JSONObject, is JSONArray -> v.toString()
    else -> v.toString()
}

/** Arguments in plain sight: what you are asked to allow. */
@Composable
fun ArgRows(args: JSONObject) {
    val keys = args.keys().asSequence().toList()
    if (keys.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (k in keys) {
            val v = args.opt(k)
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Text(Fmt.words(k), style = T.small.copy(color = C.mut), modifier = Modifier.width(92.dp))
                val subs = (v as? JSONArray)?.takeIf { it.length() > 0 && it.opt(0) is JSONObject }
                if (subs != null) Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (i in 0 until subs.length()) {
                        val o = subs.getJSONObject(i)
                        Text(buildAnnotatedString {
                            o.keys().asSequence().forEachIndexed { n, key ->
                                if (n > 0) append("   ")
                                withStyle(SpanStyle(color = C.faint)) { append(Fmt.words(key)) }
                                append(" ")
                                append(show(o.opt(key)))
                            }
                        }, style = T.small)
                    }
                } else Text(show(v), style = T.small, modifier = Modifier.weight(1f).heightIn(max = 220.dp).verticalScroll(rememberScrollState()))
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ApprovalCard(chat: ChatState, p: Part.Tool) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember(p.id, p.status) { mutableStateOf(false) }
    val who = p.connector
    fun decide(d: String) {
        busy = true
        if (d != "deny") Haptics.tick(context)
        scope.launch { if (!chat.decide(p.id, d)) busy = false }
    }
    Column(Modifier.fillMaxWidth().clip(CardShape).border(1.dp, C.amber, CardShape).background(C.s1).padding(horizontal = 16.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            Box(Modifier.padding(top = 7.dp)) { Dot(tintColor(who?.color ?: "#9AA39C"), 10.dp) }
            Text(buildAnnotatedString {
                withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(who?.name ?: "A tool") }
                append(" wants to run ")
                withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(p.title) }
            }, style = T.body.copy(fontSize = 15.5.sp))
        }
        ArgRows(p.args)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            DgButton("Allow", { decide("once") }, kind = Kind.Primary, enabled = !busy)
            DgButton("Allow in this chat", { decide("chat") }, enabled = !busy)
            DgButton("Always allow", { decide("always") }, enabled = !busy)
            DgButton("Don't", { decide("deny") }, kind = Kind.Quiet, enabled = !busy)
        }
    }
}

@Composable
private fun Footer(app: AppModel, chat: ChatState, m: Message, state: String?) {
    val context = LocalContext.current
    if (m.running) {
        val label = when (state) {
            "queued" -> "Waiting for its turn"
            "loading" -> "Waking ${app.nameOf(m.model)}"
            "reading" -> "Reading"
            "thinking" -> "Thinking"
            "approval" -> "Waiting for your OK"
            "writing", "tool" -> ""
            else -> "Reading"
        }
        val hide = state == "thinking" && m.parts.any { it is Part.Thinking }
        if (label.isNotEmpty() && !hide) Text(label, style = T.meta.copy(color = if (state == "approval") C.amber else C.mut))
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (m.status == "error") ErrorLine(m.error ?: "Something went wrong.", action = { DgButton("Try again", { chat.regenerate(m.id) }, kind = Kind.Secondary) })
        if (m.status == "stopped") Text("You stopped this answer.", style = T.meta)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Versions(m, chat)
            if (m.said.isNotEmpty()) IconBtn(Ic.copy, "Copy", size = 17.dp) { copyText(context, m.said); app.toast("Copied") }
            var menu by remember { mutableStateOf(false) }
            Box {
                IconBtn(Ic.redo, "Answer again", size = 17.dp) { menu = true }
                DropMenu(menu, { menu = false }, buildList {
                    add(MenuItem("Answer again", Ic.redo) { chat.regenerate(m.id) })
                    add(null)
                    for (x in app.chatModels.filter { it.id != m.model }.take(12)) add(MenuItem("With ${x.name}" + if (x.cloud) " (leaves your machine)" else "", null) { chat.regenerate(m.id, x.id) })
                })
            }
            val s = m.stats
            val line = listOfNotNull(
                s?.tps?.let { String.format(java.util.Locale.US, if (it < 10) "%.1f tok/s" else "%.0f tok/s", it) },
                s?.tokens?.takeIf { it > 0 }?.let { "${Fmt.thousands(it.toLong())} tokens" },
                m.model.takeIf { it.isNotBlank() }?.let { app.nameOf(it) },
            ).joinToString(" · ")
            Text(line, style = T.monoSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(start = 6.dp))
        }
    }
}
