package com.openvibes.deskgeist.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.border
import androidx.compose.ui.draw.clip
import com.openvibes.deskgeist.ApiException
import com.openvibes.deskgeist.AppModel
import com.openvibes.deskgeist.Provider
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

/** Providers with your own API key: their models leave your machine. */
@Composable
fun CloudSection(app: AppModel) {
    val scope = rememberCoroutineScope()
    var add by remember { mutableStateOf(false) }
    var pick by remember { mutableStateOf<Provider?>(null) }
    var remove by remember { mutableStateOf<Provider?>(null) }
    fun reload() = scope.launch { try { app.loadProviders(); app.loadModels() } catch (e: ApiException) { app.fail(e) } }

    SectionTitle("Cloud models")
    Text("Optional, with your own API key. These leave your machine.", style = T.meta, modifier = Modifier.padding(bottom = 8.dp))
    app.providers.providers.forEach { p ->
        Divider()
        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(Ic.cloud, null, Modifier.size(22.dp), tint = C.faint)
            Column(Modifier.weight(1f)) {
                Text(p.name, style = T.strong)
                if (p.error != null) Text(p.error, style = T.meta, color = C.red) else Text("${p.models.count { it.on }} of ${p.models.size} models switched on", style = T.meta)
                Text("Choose models", style = T.small, color = C.bone, modifier = Modifier.heightIn(min = Touch).clickable { pick = p }.wrapContentHeight(Alignment.CenterVertically))
            }
            DgSwitch(p.enabled, { on -> scope.launch { try { app.requireApi().patchProvider(p.id, JSONObject().put("enabled", on)); reload() } catch (e: ApiException) { app.fail(e) } } }, p.name)
            IconBtn(Ic.trash, "Remove ${p.name}") { remove = p }
        }
    }
    if (app.providers.providers.isNotEmpty()) Divider()
    DgButton("Add a cloud provider", { add = true }, Modifier.padding(top = 12.dp), icon = Ic.plus)

    if (add) AddCloudDialog(app, { add = false }) { added -> reload().invokeOnCompletion { pick = app.providers.providers.firstOrNull { it.id == added.id } } }
    pick?.let { p -> PickCloudSheet(app, app.providers.providers.firstOrNull { it.id == p.id } ?: p, { reload() }) { pick = null } }
    remove?.let { p -> ConfirmDialog("Remove ${p.name}?", "Its key is deleted from this server. Your chats stay.", "Remove", { scope.launch { try { app.requireApi().deleteProvider(p.id); reload() } catch (e: ApiException) { app.fail(e) } } }, { remove = null }) }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun AddCloudDialog(app: AppModel, onDismiss: () -> Unit, added: (Provider) -> Unit) {
    val scope = rememberCoroutineScope()
    val templates = app.providers.templates
    var name by remember { mutableStateOf(templates.firstOrNull()?.name.orEmpty()) }
    var url by remember { mutableStateOf(templates.firstOrNull()?.baseUrl.orEmpty()) }
    var where by remember { mutableStateOf(templates.firstOrNull()?.keyWhere.orEmpty()) }
    var key by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    DgDialog("Add a cloud provider", onDismiss, actions = {
        DgButton("Cancel", onDismiss, kind = Kind.Quiet)
        DgButton("Connect", {
            busy = true
            scope.launch {
                try { val p = app.requireApi().addProvider(name.trim(), url.trim(), key.trim()); key = ""; onDismiss(); added(p) } catch (e: ApiException) { app.fail(e) }
                busy = false
            }
        }, kind = Kind.Primary, busy = busy, enabled = name.isNotBlank() && url.isNotBlank())
    }) {
        Text("Chats with these models are sent to the provider and billed to your key. The key stays encrypted on your server.", style = T.small, color = C.mut)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Provider", style = T.label)
            androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                templates.forEach { t ->
                    val on = t.name == name
                    Text(
                        t.name, style = T.small.copy(color = if (on) C.green else C.mut),
                        modifier = Modifier.heightIn(min = Touch).clip(Radius).border(1.dp, if (on) C.green else C.line2, Radius).clickable { name = t.name; url = t.baseUrl; where = t.keyWhere }.padding(horizontal = 12.dp).wrapContentHeight(Alignment.CenterVertically),
                    )
                }
            }
        }
        Field(name, { name = it }, label = "Name")
        Field(url, { url = it }, label = "Address", help = "Any service that speaks the OpenAI format works.", keyboard = androidx.compose.ui.text.input.KeyboardType.Uri)
        Field(key, { key = it }, label = "API key", password = true, help = if (where.isNotEmpty()) "You get the key at $where." else null)
    }
}

@Composable
private fun PickCloudSheet(app: AppModel, p: Provider, changed: () -> Unit, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    val on = remember { mutableStateListOf<String>().also { l -> l.addAll(p.models.filter { it.on }.map { it.id }) } }
    var filter by remember { mutableStateOf("") }
    val shown = p.models.filter { it.id.contains(filter, ignoreCase = true) }.take(200)
    Sheet(onDismiss, tall = true) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("${p.name}: models", style = T.title, modifier = Modifier.weight(1f))
            IconBtn(Ic.x, "Close", onClick = onDismiss)
        }
        Text("Switched-on models appear in the model picker.", style = T.meta, modifier = Modifier.padding(horizontal = 20.dp))
        Field(filter, { filter = it }, placeholder = "Filter", modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
        LazyColumn(Modifier.weight(1f)) {
            items(shown, key = { it.id }) { m ->
                Row(Modifier.fillMaxWidth().heightIn(min = Touch).clickable { if (m.id in on) on.remove(m.id) else on.add(m.id) }.padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(m.id, style = T.mono.copy(fontSize = 13.sp), modifier = Modifier.weight(1f))
                    DgSwitch(m.id in on, { v -> if (v) on.add(m.id) else on.remove(m.id) }, m.id)
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
            DgButton("Refresh the list", { scope.launch { try { app.requireApi().refreshProvider(p.id); changed() } catch (e: ApiException) { app.fail(e) } } }, kind = Kind.Quiet)
            DgButton("Save", {
                scope.launch { try { app.requireApi().patchProvider(p.id, JSONObject().put("models", JSONArray(on.toList()))); changed(); onDismiss() } catch (e: ApiException) { app.fail(e) } }
            }, kind = Kind.Primary)
        }
    }
}
