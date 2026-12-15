package com.openvibes.deskgeist.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.height
import com.openvibes.deskgeist.AppModel
import com.openvibes.deskgeist.ChatState
import com.openvibes.deskgeist.Fmt
import com.openvibes.deskgeist.Ghost
import com.openvibes.deskgeist.GhostState
import com.openvibes.deskgeist.ModelInfo
import com.openvibes.deskgeist.Screen

@Composable
fun CapIcons(m: ModelInfo) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (m.canUseTools) Icon(Ic.tool, "Uses tools", Modifier.size(14.dp), tint = C.faint)
        if (m.canSee) Icon(Ic.eye, "Sees pictures", Modifier.size(14.dp), tint = C.faint)
        if (m.canThink) Icon(Ic.brain, "Can think first", Modifier.size(14.dp), tint = C.faint)
    }
}

/** Pick a model: ghosts, what each can do, which is in memory, and which leave your machine. */
@Composable
fun ModelPickerSheet(app: AppModel, chat: ChatState, onDismiss: () -> Unit) {
    var q by remember { mutableStateOf("") }
    val all = app.chatModels.filter { q.isBlank() || (it.name + it.providerName).contains(q.trim(), ignoreCase = true) }
    val local = all.filter { !it.cloud }
    val cloud = all.filter { it.cloud }
    Sheet(onDismiss) {
        Text("Model", style = T.title, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
        if (app.chatModels.size > 7) Field(q, { q = it }, placeholder = "Find a model", modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
        LazyColumn(Modifier.heightIn(max = 520.dp)) {
            items(local, key = { it.id }) { ModelRow(it, it.id == chat.modelId) { chat.setModel(it.id); onDismiss() } }
            if (cloud.isNotEmpty()) item {
                Row(Modifier.padding(start = 20.dp, top = 14.dp, bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Ic.cloud, null, Modifier.size(14.dp), tint = C.faint); Text("Cloud models", style = T.meta)
                }
            }
            items(cloud, key = { it.id }) { ModelRow(it, it.id == chat.modelId) { chat.setModel(it.id); onDismiss() } }
            if (all.isEmpty()) item { Text("No model matches.", style = T.meta, modifier = Modifier.padding(20.dp)) }
            item {
                Text("Get more models", style = T.small, color = C.bone, modifier = Modifier.fillMaxWidth().heightIn(min = Touch).clickable { onDismiss(); app.go(Screen.Models) }.padding(horizontal = 20.dp).wrapContentHeight(Alignment.CenterVertically))
            }
        }
    }
}

@Composable
private fun ModelRow(m: ModelInfo, current: Boolean, onPick: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(onClick = onPick).padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Ghost(if (m.loaded != null || m.cloud) GhostState.AWAKE else GhostState.ASLEEP, tintColor(m.tint), 26.dp, animate = false)
        Column(Modifier.weight(1f)) {
            Text(m.name, style = T.mono.copy(fontSize = 14.5.sp))
            Text(
                if (m.cloud) "${m.providerName} · leaves your machine"
                else listOf(if (m.loaded != null) "in memory" else "", m.params, m.size?.let { Fmt.bytes(it) }.orEmpty(), if (m.fit == "split") "partly on the CPU" else "").filter { it.isNotEmpty() }.joinToString(" · "),
                style = T.caption.copy(color = if (m.loaded != null && !m.cloud) C.green else C.faint),
            )
        }
        CapIcons(m)
        if (current) Icon(Ic.check, "Selected", Modifier.size(18.dp), tint = C.green)
    }
}

/** A switch per connected app: which of them this chat may use. */
@Composable
fun AppsSheet(app: AppModel, chat: ChatState, onDismiss: () -> Unit) {
    val apps = app.usableApps
    val active = chat.activeApps()
    Sheet(onDismiss) {
        Text("Apps", style = T.title, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
        if (chat.model?.canUseTools == false) Text("${chat.model?.name} can't use apps. Pick a model that uses tools.", style = T.meta, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
        if (apps.isEmpty()) {
            Text("Connect your own apps and the ghost can act in them: look things up, write notes, send mail.", style = T.meta, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
            DgButton("Connect an app", { onDismiss(); app.go(Screen.Connectors) }, kind = Kind.Primary, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
        } else {
            apps.forEach { a ->
                Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Dot(tintColor(a.color), 12.dp)
                    Column(Modifier.weight(1f)) {
                        Text(a.name, style = T.strong)
                        if (a.status == "error") Text("not answering", style = T.caption, color = C.red) else Text("${a.tools.count { it.policy != "off" }} tools", style = T.caption)
                    }
                    DgSwitch(a.id in active, { on -> chat.setConnectors(if (on) active + a.id else active - a.id) }, a.name)
                }
            }
            Text("Manage connectors", style = T.small, color = C.bone, modifier = Modifier.fillMaxWidth().heightIn(min = Touch).clickable { onDismiss(); app.go(Screen.Connectors) }.padding(horizontal = 20.dp).wrapContentHeight(Alignment.CenterVertically))
        }
        Box(Modifier.height(8.dp))
    }
}
