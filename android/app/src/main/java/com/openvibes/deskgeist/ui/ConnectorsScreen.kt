package com.openvibes.deskgeist.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.input.KeyboardType
import com.openvibes.deskgeist.ApiException
import com.openvibes.deskgeist.AppModel
import com.openvibes.deskgeist.CatalogApp
import com.openvibes.deskgeist.Connector
import com.openvibes.deskgeist.Fmt
import com.openvibes.deskgeist.Screen
import com.openvibes.deskgeist.ToolInfo
import kotlinx.coroutines.launch
import org.json.JSONObject

@Composable
private fun Initial(name: String, color: String, size: Dp = 36.dp) {
    Box(Modifier.size(size).clip(RoundedCornerShape(8.dp)).background(tintColor(color)), contentAlignment = Alignment.Center) {
        Text(name.take(1).uppercase(), style = T.strong.copy(color = C.ink, fontSize = (size.value * 0.45f).sp, fontWeight = FontWeight.Bold))
    }
}

@Composable
fun ConnectorsScreen(app: AppModel, leading: @Composable () -> Unit) {
    var connect by remember { mutableStateOf<CatalogApp?>(null) }
    var other by remember { mutableStateOf(false) }
    var showMissing by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { try { app.loadConnectors() } catch (e: ApiException) { app.fail(e) } }
    val free = app.catalog.filter { !it.connected }

    Page("Connectors", leading) {
        Text("Let the ghost act in your apps. Looking things up is allowed from the start; anything that changes something asks you first.", style = T.meta, modifier = Modifier.padding(bottom = 6.dp))
        if (app.connectors.isNotEmpty()) {
            SectionTitle("Connected")
            app.connectors.forEach { c ->
                Divider()
                Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).clickable { app.go(Screen.Connector(c.id)) }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Initial(c.name, c.color)
                    Column(Modifier.weight(1f)) {
                        Text(c.name, style = T.strong.copy(color = if (c.enabled) C.text else C.mut))
                        Text(
                            if (c.status == "error") c.error ?: "Not answering"
                            else "${c.tools.count { it.policy != "off" }} tools, ${c.tools.count { it.policy == "ask" }} ask first · ${Fmt.thousands(c.tokens.toLong())} tokens of context",
                            style = T.meta, color = if (c.status == "error") C.red else C.mut,
                        )
                        Text(if (!c.enabled) "switched off" else if (c.defaultOn) "in every new chat" else "when you pick it", style = T.monoSmall.copy(color = if (c.enabled && c.defaultOn) C.green else C.faint))
                    }
                    Icon(Ic.right, null, Modifier.size(16.dp), tint = C.faint)
                }
            }
            Divider()
        }
        if (free.any { it.found }) {
            SectionTitle("Found on your server")
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { free.filter { it.found }.forEach { AppCard(it) { connect = it } } }
        }
        if (free.any { !it.found }) {
            Row(Modifier.fillMaxWidth().heightIn(min = Touch).clickable { showMissing = !showMissing }.padding(top = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Apps that aren't answering right now", style = T.small, color = C.mut, modifier = Modifier.weight(1f))
                Icon(if (showMissing) Ic.down else Ic.right, null, Modifier.size(14.dp), tint = C.faint)
            }
            if (showMissing) Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) { free.filter { !it.found }.forEach { AppCard(it) { connect = it } } }
        }
        SectionTitle("Anything else")
        Text("Every app that speaks MCP, the same way Claude and other agents connect to it.", style = T.meta, modifier = Modifier.padding(bottom = 12.dp))
        DgButton("Connect by address", { other = true }, icon = Ic.plug)
    }
    if (connect != null || other) ConnectDialog(app, connect) { connect = null; other = false }
}

@Composable
private fun AppCard(c: CatalogApp, onConnect: () -> Unit) {
    Column(Modifier.fillMaxWidth().clip(CardShape).border(1.dp, C.line, CardShape).background(C.s1).padding(15.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Initial(c.name, c.color, 30.dp)
            Text(c.name, style = T.strong, modifier = Modifier.weight(1f))
        }
        Text(c.about, style = T.meta)
        Row { Box(Modifier.weight(1f)); DgButton("Connect", onConnect, icon = Ic.plug) }
    }
}

/** Connect an app: from the list of found apps (it asks for the key) or by address. */
@Composable
private fun ConnectDialog(app: AppModel, from: CatalogApp?, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf(from?.name.orEmpty()) }
    var url by remember { mutableStateOf(from?.url.orEmpty()) }
    var key by remember { mutableStateOf("") }
    var auth by remember { mutableStateOf("bearer") }
    var header by remember { mutableStateOf("Authorization") }
    var busy by remember { mutableStateOf(false) }
    DgDialog(if (from != null) "Connect ${from.name}" else "Connect another app", onDismiss, actions = {
        DgButton("Cancel", onDismiss, kind = Kind.Quiet)
        DgButton("Connect", {
            busy = true
            scope.launch {
                try {
                    val c = app.requireApi().addConnector(name.trim().ifEmpty { from?.name.orEmpty() }, url.trim(), key.trim().ifEmpty { null }, auth, if (auth == "header") header.trim() else null, from?.color)
                    key = ""
                    app.loadConnectors()
                    app.toast("${c.name} is connected with ${c.tools.size} tools")
                    onDismiss()
                    app.go(Screen.Connector(c.id))
                } catch (e: ApiException) { app.fail(e) }
                busy = false
            }
        }, kind = Kind.Primary, busy = busy, enabled = url.isNotBlank() && (from != null || name.isNotBlank()))
    }) {
        Text(from?.about ?: "Any app with an MCP address works: on this machine, on your network, or on the web.", style = T.small, color = C.mut)
        if (from == null) Field(name, { name = it }, label = "Name")
        Field(url, { url = it }, label = "Address", placeholder = "http://…/mcp", keyboard = KeyboardType.Uri)
        if (from == null) {
            Text("Sign in with", style = T.label)
            Segmented(listOf(Triple("bearer", "Key", C.text), Triple("header", "Other header", C.text), Triple("none", "No key", C.text)), auth, { auth = it })
        }
        if (auth == "header") Field(header, { header = it }, label = "Header")
        if (auth != "none") Field(
            key, { key = it }, label = "Key", password = true, placeholder = from?.keyPrefix?.takeIf { it.isNotEmpty() }?.let { "$it…" } ?: "",
            help = if (from != null && from.keyWhere.isNotEmpty()) "Make one in ${from.name}: ${from.keyWhere}. It is stored encrypted on your server and never shown again." else "Stored encrypted on your server and never shown again.",
        )
    }
}

private val policies = listOf(Triple("allow", "Allow", C.green), Triple("ask", "Ask", C.amber), Triple("off", "Off", C.faint))

@Composable
fun ConnectorScreen(app: AppModel, id: Long, leading: @Composable () -> Unit) {
    val scope = rememberCoroutineScope()
    val c = app.connectors.firstOrNull { it.id == id }
    var edit by remember { mutableStateOf(false) }
    var disconnect by remember { mutableStateOf(false) }
    if (c == null) { Page("Connector", leading) { Text("This connector isn't there any more.", style = T.meta) }; return }

    fun run(block: suspend () -> Unit) = scope.launch { try { block(); app.loadConnectors() } catch (e: ApiException) { app.fail(e) } }
    fun set(names: List<String>, policy: String) = run { app.requireApi().setPolicies(c.id, names.associateWith { policy }) }

    Page(c.name, leading, trailing = {
        IconBtn(Ic.redo, "Read its tools again") { run { app.requireApi().refreshConnector(c.id); app.toast("Up to date") } }
        IconBtn(Ic.edit, "Edit") { edit = true }
        IconBtn(Ic.trash, "Disconnect") { disconnect = true }
    }) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(bottom = 10.dp)) {
            Initial(c.name, c.color, 40.dp)
            Text(c.url, style = T.monoSmall.copy(color = C.mut), maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        if (c.status == "error") ErrorLine(c.error ?: "It isn't answering.") else Text(c.about.lines().take(2).joinToString(" ").take(320), style = T.meta)
        Column(Modifier.padding(top = 12.dp)) {
            Divider()
            ToggleRow("Switched on", "Off keeps the key and settings, but no chat can use it.", c.enabled) { v -> run { app.requireApi().patchConnector(c.id, JSONObject().put("enabled", v)) } }
            Divider()
            ToggleRow("In every new chat", "Its tool list takes about ${Fmt.thousands(c.tokens.toLong())} tokens of context.", c.defaultOn) { v -> run { app.requireApi().patchConnector(c.id, JSONObject().put("default_on", v)) } }
            Divider()
        }
        ToolGroup("Look things up", "These only read.", c.tools.filter { !it.writes }, ::set)
        ToolGroup("Change things", "Ask shows you exactly what it wants to do and waits.", c.tools.filter { it.writes }, ::set)
        Text("Last checked ${Fmt.ago(c.checkedAt)}.", style = T.meta, modifier = Modifier.padding(top = 20.dp))
    }
    if (edit) EditConnector(app, c) { edit = false }
    if (disconnect) ConfirmDialog("Disconnect ${c.name}?", "Its key is deleted from this server. Chats keep what they already found.", "Disconnect", {
        scope.launch { try { app.requireApi().deleteConnector(c.id); app.loadConnectors(); app.back() } catch (e: ApiException) { app.fail(e) } }
    }, { disconnect = false })
}

@Composable
private fun ToggleRow(title: String, sub: String, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { Text(title, style = T.strong); Text(sub, style = T.meta) }
        DgSwitch(on, onChange, title)
    }
}

@Composable
private fun ToolGroup(title: String, help: String, tools: List<ToolInfo>, set: (List<String>, String) -> Unit) {
    if (tools.isEmpty()) return
    Column(Modifier.padding(top = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(title, style = T.h2)
        Text(help, style = T.meta)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("All:", style = T.small, color = C.mut)
            Segmented(policies, tools.map { it.policy }.toSet().singleOrNull(), { set(tools.map { it.name }, it) }, Modifier.weight(1f))
        }
        tools.forEach { t ->
            Divider()
            Column(Modifier.padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(t.title, style = T.strong)
                Text(t.description.lines().firstOrNull().orEmpty(), style = T.meta, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Segmented(policies, t.policy, { set(listOf(t.name), it) })
            }
        }
    }
}

@Composable
private fun EditConnector(app: AppModel, c: Connector, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf(c.name) }
    var url by remember { mutableStateOf(c.url) }
    var key by remember { mutableStateOf("") }
    DgDialog("Edit ${c.name}", onDismiss, actions = {
        DgButton("Cancel", onDismiss, kind = Kind.Quiet)
        DgButton("Save", {
            val patch = JSONObject().put("name", name.trim()).put("url", url.trim())
            if (key.isNotBlank()) patch.put("key", key.trim())
            key = ""
            onDismiss()
            scope.launch { try { app.requireApi().patchConnector(c.id, patch); app.loadConnectors() } catch (e: ApiException) { app.fail(e) } }
        }, kind = Kind.Primary)
    }) {
        Field(name, { name = it }, label = "Name")
        Field(url, { url = it }, label = "Address", keyboard = KeyboardType.Uri)
        Field(key, { key = it }, label = "New key", password = true, placeholder = if (c.hasKey) "Leave empty to keep the current key" else "")
    }
}
