package com.openvibes.deskgeist.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.openvibes.deskgeist.ApiException
import com.openvibes.deskgeist.AppModel
import com.openvibes.deskgeist.CatalogItem
import com.openvibes.deskgeist.Fmt
import com.openvibes.deskgeist.Ghost
import com.openvibes.deskgeist.GhostState
import com.openvibes.deskgeist.HfFile
import com.openvibes.deskgeist.HfRepo
import com.openvibes.deskgeist.Levels
import com.openvibes.deskgeist.ModelInfo
import com.openvibes.deskgeist.Pull
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private fun fitText(fit: String?) = when (fit) {
    "gpu" -> "fits your GPU"
    "split" -> "partly on the CPU, slower"
    "cpu" -> "too big for the GPU, slow"
    else -> ""
}

/** A scrolling page with the title bar every list screen shares. */
@Composable
fun Page(title: String, leading: @Composable () -> Unit, trailing: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit = {}, content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxSize().background(C.ink)) {
        TopBar(title, leading, trailing = trailing)
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
            Column(Modifier.widthIn(max = 720.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).navigationBarsPadding().padding(bottom = 32.dp), content = content)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ModelsScreen(app: AppModel, leading: @Composable () -> Unit) {
    val scope = rememberCoroutineScope()
    val busy = remember { mutableStateListOf<String>() }
    var catalog by remember { mutableStateOf<List<CatalogItem>>(emptyList()) }
    var about by remember { mutableStateOf<ModelInfo?>(null) }
    var delete by remember { mutableStateOf<ModelInfo?>(null) }
    var query by remember { mutableStateOf("") }
    var repos by remember { mutableStateOf<List<HfRepo>?>(null) }
    var searchError by remember { mutableStateOf<String?>(null) }
    var sizesFor by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(app.models) { try { catalog = app.requireApi().catalog() } catch (_: ApiException) { } }
    LaunchedEffect(Unit) { try { app.loadModels(); app.loadPulls(); app.loadProviders() } catch (e: ApiException) { app.fail(e) } }
    LaunchedEffect(query) {
        repos = null; searchError = null
        if (query.trim().length < 2) return@LaunchedEffect
        delay(350)
        try { repos = app.requireApi().searchHf(query.trim()) } catch (e: ApiException) { searchError = e.message }
    }

    fun pull(name: String) = scope.launch {
        try { app.requireApi().pull(name); app.loadPulls(); app.toast("Downloading $name") } catch (e: ApiException) { app.fail(e) }
    }
    fun act(m: ModelInfo, load: Boolean) = scope.launch {
        busy.add(m.id)
        try { if (load) app.requireApi().loadModel(m.id) else app.requireApi().unloadModel(m.id); app.loadModels() } catch (e: ApiException) { app.fail(e) } finally { busy.remove(m.id) }
    }

    Page("Models", leading) {
        Text("Everything here runs on your own machine, unless it says otherwise.", style = T.meta, modifier = Modifier.padding(bottom = 14.dp))
        GpuBlock(app)
        app.pulls.filter { it.status != "done" && it.status != "cancelled" }.forEach { p -> PullRow(app, p) { pull(p.name) } }

        SectionTitle("On this machine")
        val local = app.models.filter { !it.cloud }
        if (local.isEmpty()) Text(if (app.engine.ok) "No model on this machine yet. Pick one below; the first is a good start." else "Start the engine to see your models.", style = T.meta, modifier = Modifier.padding(vertical = 12.dp))
        local.forEach { m ->
            var menu by remember { mutableStateOf(false) }
            val embed = "embedding" in m.caps
            val wait = m.id in busy
            Divider()
            Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Ghost(if (wait) GhostState.WAKING else if (m.loaded != null) GhostState.AWAKE else GhostState.ASLEEP, tintColor(m.tint), 40.dp, animate = wait)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(m.name, style = T.mono.copy(fontSize = 14.5.sp))
                        if (m.id == app.defaultModel) Tag("new chats")
                    }
                    CapIcons(m)
                    val details = listOf(m.params, m.quant, Fmt.bytes(m.size), if (m.loaded == null) fitText(m.fit) else "", m.maxCtx?.let { "up to ${Fmt.tokens(it)} window" }.orEmpty()).filter { it.isNotEmpty() }.joinToString(" · ")
                    if (m.loaded != null) Text("in memory, ${Fmt.tokens(m.loaded.ctx)} window, ${Fmt.bytes(m.loaded.vram ?: m.loaded.size)}", style = T.meta.copy(color = C.green))
                    Text(details, style = T.meta)
                    if (!embed) Row(Modifier.padding(top = 4.dp)) {
                        if (m.loaded != null) DgButton(if (wait) "Freeing…" else "Put to sleep", { act(m, false) }, enabled = !wait)
                        else DgButton(if (wait) "Waking…" else "Wake", { act(m, true) }, enabled = !wait)
                    }
                }
                Column {
                    if (!embed) IconBtn(Ic.sliders, "${m.name}: settings", tint = if (m.settings.isNotEmpty()) C.green else C.mut) { app.modelSettingsFor = m.id }
                    Box {
                        IconBtn(Ic.more, "${m.name}: more") { menu = true }
                        DropMenu(menu, { menu = false }, listOfNotNull(
                            if (!embed && m.id != app.defaultModel) MenuItem("Use for new chats", Ic.star) { scope.launch { try { app.requireApi().setDefaultModel(m.id); app.loadModels() } catch (e: ApiException) { app.fail(e) } } } else null,
                            MenuItem("About this model", Ic.file) { about = m },
                            null,
                            MenuItem("Delete from disk", Ic.trash, danger = true) { delete = m },
                        ))
                    }
                }
            }
        }
        if (local.isNotEmpty()) Divider()

        SectionTitle("Download more")
        Field(query, { query = it }, placeholder = "Search Hugging Face, or type a name like qwen3.5:4b", keyboard = androidx.compose.ui.text.input.KeyboardType.Uri)
        val direct = query.trim().takeIf { Regex("^[\\w.-]+(/[\\w.-]+)*:[\\w.-]+$").matches(it) }
        Column(Modifier.padding(top = 8.dp)) {
            if (direct != null) SimpleRow(direct, "From the Ollama library") { DgButton("Download", { pull(direct) }, icon = Ic.download) }
            if (query.trim().length >= 2 && repos == null && searchError == null) Text("Looking…", style = T.meta, modifier = Modifier.padding(vertical = 10.dp))
            searchError?.let { Text(it, style = T.small, color = C.red, modifier = Modifier.padding(vertical = 10.dp)) }
            repos?.forEach { r -> SimpleRow(r.repo, "${Fmt.thousands(r.downloads)} downloads · ${Fmt.thousands(r.likes)} likes") { DgButton("Choose a size", { sizesFor = r.repo }) } }
            if (repos?.isEmpty() == true && direct == null) Text("Nothing found on Hugging Face.", style = T.meta, modifier = Modifier.padding(vertical = 10.dp))
        }
        Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            catalog.filter { !it.installed }.forEach { c ->
                Column(Modifier.fillMaxWidth().clip(CardShape).border(1.dp, C.line, CardShape).background(C.s1).padding(15.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Ghost(GhostState.ASLEEP, tintColor(c.tint), 32.dp, animate = false)
                        Text(c.title, style = T.strong, modifier = Modifier.weight(1f))
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            if ("tools" in c.caps) Icon(Ic.tool, "Uses tools", Modifier.size(14.dp), tint = C.faint)
                            if ("vision" in c.caps) Icon(Ic.eye, "Sees pictures", Modifier.size(14.dp), tint = C.faint)
                            if ("thinking" in c.caps) Icon(Ic.brain, "Can think first", Modifier.size(14.dp), tint = C.faint)
                        }
                    }
                    Text(c.blurb, style = T.meta)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("${Fmt.bytes(c.size)} · ${fitText(c.fit).ifEmpty { c.params }}", style = T.monoSmall.copy(color = C.mut), modifier = Modifier.weight(1f))
                        if (app.pulls.any { it.name == c.name && it.active }) Text("on its way", style = T.meta) else DgButton("Download", { pull(c.name) }, icon = Ic.download)
                    }
                }
            }
        }

        CloudSection(app)
    }

    about?.let { AboutModel(app, it) { about = null } }
    delete?.let { m -> ConfirmDialog("Delete ${m.name}?", "This frees ${Fmt.bytes(m.size)}. You can download it again later.", "Delete", { scope.launch { try { app.requireApi().deleteModel(m.id); app.loadModels() } catch (e: ApiException) { app.fail(e) } } }, { delete = null }) }
    sizesFor?.let { repo -> SizesSheet(app, repo, { pull(it) }) { sizesFor = null } }
    app.modelSettingsFor?.let { id -> app.model(id)?.let { ModelSettingsSheet(app, it) { app.modelSettingsFor = null } } }
}

@Composable
private fun SimpleRow(title: String, sub: String, action: @Composable () -> Unit) {
    Divider()
    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f)) {
            Text(title, style = T.strong, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(sub, style = T.meta)
        }
        action()
    }
}

@Composable
private fun GpuBlock(app: AppModel) {
    val g = app.gpu
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (!app.engine.ok) ErrorLine(app.engine.error ?: "The engine isn't running.")
        if (g != null) {
            val inMemory = app.models.filter { it.loaded != null }
            val models = inMemory.sumOf { it.loaded?.vram ?: 0L }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(g.name.removePrefix("NVIDIA "), style = T.strong, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text(
                "${Fmt.bytes(g.used)} of ${Fmt.bytes(g.total)} used" + (g.temp?.let { " · $it °C" } ?: "") + (g.util?.let { " · $it% busy" } ?: ""),
                style = T.monoSmall.copy(color = C.mut),
            )
            Bar(inMemory.map { (it.loaded?.vram ?: 0L).toFloat() / g.total to tintColor(it.tint) } + ((g.used - models).coerceAtLeast(0L).toFloat() / g.total to C.faint))
        }
    }
}

@Composable
private fun PullRow(app: AppModel, p: Pull, retry: () -> Unit) {
    val scope = rememberCoroutineScope()
    Column(Modifier.fillMaxWidth().padding(top = 14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(p.name, style = T.strong)
                Text(
                    when {
                        p.status == "error" -> ""
                        p.status == "queued" -> "waiting"
                        p.total > 0 -> "${Fmt.bytes(p.done)} of ${Fmt.bytes(p.total)}" + if (p.speed > 0) " · ${Fmt.bytes(p.speed)}/s · ${Fmt.secs((p.total - p.done) * 1000 / p.speed)} left" else ""
                        else -> "starting"
                    },
                    style = T.monoSmall.copy(color = C.mut),
                )
            }
            if (p.status == "error") DgButton("Try again", { scope.launch { try { app.requireApi().deletePull(p.id) } catch (_: ApiException) { }; retry() } })
            IconBtn(Ic.x, if (p.status == "error") "Dismiss" else "Cancel") {
                scope.launch { try { if (p.status == "error") app.requireApi().deletePull(p.id) else app.requireApi().cancelPull(p.id); app.loadPulls() } catch (e: ApiException) { app.fail(e) } }
            }
        }
        if (p.status == "error") Text(p.error.orEmpty(), style = T.small, color = C.red) else Bar(listOf((if (p.total > 0) p.done.toFloat() / p.total else 0f) to C.green))
    }
}

@Composable
private fun AboutModel(app: AppModel, m: ModelInfo, onDismiss: () -> Unit) {
    var detail by remember { mutableStateOf<com.openvibes.deskgeist.ModelDetail?>(null) }
    LaunchedEffect(m.id) { try { detail = app.requireApi().modelDetail(m.id) } catch (e: ApiException) { app.fail(e); onDismiss() } }
    val d = detail ?: return
    DgDialog(m.name, onDismiss, actions = { DgButton("Close", onDismiss, kind = Kind.Quiet) }) {
        Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Fact("Family", m.family)
            Fact("Size", "${m.params.ifEmpty { "?" }} parameters, ${m.quant.ifEmpty { "?" }}, ${Fmt.bytes(m.size)}")
            Fact("Biggest window", m.maxCtx?.let { "${Fmt.thousands(it.toLong())} tokens" } ?: "unknown")
            d.defaults.forEach { (k, v) -> Fact((app.settingsPage.spec.firstOrNull { it.key == k }?.label ?: k) + " (its own)", if (v is List<*>) v.joinToString(", ") else v.toString()) }
            if (d.license.isNotEmpty()) {
                var open by remember { mutableStateOf(false) }
                Text("Licence", style = T.label, modifier = Modifier.heightIn(min = Touch).tappable({ open = !open }).wrapContentHeight(Alignment.CenterVertically))
                if (open) Text(d.license, style = T.mono.copy(fontSize = 12.sp, color = C.mut))
            }
        }
    }
}

@Composable
fun Fact(label: String, value: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Text(label, style = T.small.copy(color = C.mut), modifier = Modifier.widthIn(min = 100.dp, max = 140.dp))
        Text(value, style = T.small, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun SizesSheet(app: AppModel, repo: String, pull: (String) -> Unit, onDismiss: () -> Unit) {
    var files by remember { mutableStateOf<List<HfFile>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(repo) { try { files = app.requireApi().hfFiles(repo) } catch (e: ApiException) { error = e.message } }
    Sheet(onDismiss) {
        Text(repo, style = T.title, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
        Text("Same model, different sizes. Q4_K_M is the usual balance; bigger is a little better and slower.", style = T.meta, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
        error?.let { Text(it, style = T.small, color = C.red, modifier = Modifier.padding(20.dp)) }
        if (files == null && error == null) Text("Reading the files…", style = T.meta, modifier = Modifier.padding(20.dp))
        Column(Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState())) {
            files?.forEach { f ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text(f.quant, style = T.mono)
                        Text(listOf(Fmt.bytes(f.size), fitText(f.fit)).filter { it.isNotEmpty() }.joinToString(" · "), style = T.meta)
                    }
                    DgButton("Download", { onDismiss(); pull(f.pull) }, kind = if (f.quant == "Q4_K_M") Kind.Primary else Kind.Secondary)
                }
            }
            if (files?.isEmpty() == true) Text("This repository has no files the engine can run.", style = T.meta, modifier = Modifier.padding(20.dp))
        }
    }
}

@Composable
private fun ModelSettingsSheet(app: AppModel, m: ModelInfo, onDismiss: () -> Unit) {
    var own by remember { mutableStateOf<com.openvibes.deskgeist.Settings?>(null) }
    LaunchedEffect(m.id) { own = try { app.requireApi().modelDetail(m.id).defaults } catch (_: ApiException) { emptyMap() } }
    val page = app.settingsPage
    val levels = remember(page, own) { Levels(page.spec, page.settings, null, own.orEmpty()) }
    val draft = rememberDraft(m.settings, app) { app.requireApi().putModelSettings(m.id, it); app.loadModels() }
    Sheet(onDismiss, tall = true) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("${m.name}: settings", style = T.title, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            DgButton("Reset all", { draft.reset() }, kind = Kind.Quiet)
            IconBtn(Ic.x, "Close", onClick = onDismiss)
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 32.dp)) {
            Text("For every chat with this model. A loaded model takes a new window or GPU setting the next time it answers.", style = T.meta, modifier = Modifier.padding(bottom = 8.dp))
            if (own != null) SettingsForm(page.spec, draft, levels::belowModel, cloud = m.cloud, maxCtx = m.maxCtx, reveal = setOf("load", "sampling"))
        }
    }
}
