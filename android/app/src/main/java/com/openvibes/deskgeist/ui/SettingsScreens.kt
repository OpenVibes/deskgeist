package com.openvibes.deskgeist.ui

import android.content.Intent
import android.provider.Settings as AndroidSettings
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.openvibes.deskgeist.ApiException
import com.openvibes.deskgeist.ApiKey
import com.openvibes.deskgeist.AppModel
import com.openvibes.deskgeist.BuildConfig
import com.openvibes.deskgeist.Fmt
import com.openvibes.deskgeist.Levels
import com.openvibes.deskgeist.Notify
import com.openvibes.deskgeist.Preset
import com.openvibes.deskgeist.Screen
import kotlinx.coroutines.launch

@Composable
fun SettingsScreens(app: AppModel, tab: String?, leading: @Composable () -> Unit) {
    when (tab) {
        null -> SettingsList(app, leading)
        "chats" -> EveryChat(app, leading)
        "keys" -> KeysScreen(app, leading)
        "notifications" -> NotificationsScreen(app, leading)
        "account" -> AccountScreen(app, leading)
        else -> AboutScreen(app, leading)
    }
}

@Composable
private fun SettingsList(app: AppModel, leading: @Composable () -> Unit) {
    Page("Settings", leading) {
        listOf(
            Triple(Ic.sliders, "Every chat", "chats"), Triple(Ic.key, "API keys", "keys"), Triple(Ic.bell, "Notifications", "notifications"),
            Triple(Ic.user, "Account", "account"), Triple(Ic.info, "About", "about"),
        ).forEach { (icon, label, tab) ->
            Divider()
            Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).clickable { app.go(Screen.Settings(tab)) }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Icon(icon, null, Modifier.size(20.dp), tint = C.mut)
                Text(label, style = T.body, modifier = Modifier.weight(1f))
                Icon(Ic.right, null, Modifier.size(16.dp), tint = C.faint)
            }
        }
        Divider()
    }
}

@Composable
private fun EveryChat(app: AppModel, leading: @Composable () -> Unit) {
    val page = app.settingsPage
    val levels = remember(page) { Levels(page.spec, page.settings) }
    var delete by remember { mutableStateOf<Preset?>(null) }
    val scope = rememberCoroutineScope()
    val draft = rememberDraft(page.settings, app) { app.requireApi().putSettings(it); app.loadSettings() }
    LaunchedEffect(Unit) { try { app.loadSettings() } catch (e: ApiException) { app.fail(e) } }

    Page("Every chat", leading) {
        Text("What every chat starts from. A model or a single chat can have its own.", style = T.meta, modifier = Modifier.padding(bottom = 8.dp))
        SettingsForm(page.spec, draft, levels::belowDefaults)
        SectionTitle("Presets")
        if (page.presets.isEmpty()) Text("No presets. Save one from a chat's settings.", style = T.meta)
        page.presets.forEach { p ->
            Divider()
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(p.name, style = T.strong)
                    Text(
                        p.settings.entries.joinToString(" · ") { (k, v) ->
                            (page.spec.firstOrNull { it.key == k }?.label ?: k) + ": " + when (v) { is String -> "“" + v.take(40) + if (v.length > 40) "…”" else "”"; true -> "on"; false -> "off"; else -> v.toString() }
                        },
                        style = T.meta,
                    )
                }
                IconBtn(Ic.trash, "Delete ${p.name}") { delete = p }
            }
        }
        if (page.presets.isNotEmpty()) Divider()
    }
    delete?.let { p -> ConfirmDialog("Delete the preset ${p.name}?", "Chats that used it keep their settings.", "Delete", { scope.launch { try { app.requireApi().deletePreset(p.id); app.loadSettings() } catch (e: ApiException) { app.fail(e) } } }, { delete = null }) }
}

@Composable
private fun KeysScreen(app: AppModel, leading: @Composable () -> Unit) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var keys by remember { mutableStateOf<List<ApiKey>?>(null) }
    var create by remember { mutableStateOf(false) }
    var shown by remember { mutableStateOf<String?>(null) }
    var delete by remember { mutableStateOf<ApiKey?>(null) }
    suspend fun load() { try { keys = app.requireApi().keys() } catch (e: ApiException) { app.fail(e); keys = emptyList() } }
    LaunchedEffect(Unit) { load() }
    val base = app.store.server

    Page("API keys", leading) {
        Text("Let editors, scripts and other agents use the models on this machine.", style = T.meta, modifier = Modifier.padding(bottom = 8.dp))
        if (keys?.isEmpty() == true) Text("No keys yet.", style = T.meta)
        keys?.forEach { k ->
            Divider()
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(Ic.key, null, Modifier.size(18.dp), tint = C.faint)
                Column(Modifier.weight(1f)) {
                    Text(k.name, style = T.strong)
                    Text("${k.prefix}… · ${if (k.scope == "full") "everything" else "models only"} · ${if (k.lastUsedAt != null) "used " + Fmt.ago(k.lastUsedAt) else "never used"}", style = T.meta)
                }
                IconBtn(Ic.trash, "Delete ${k.name}") { delete = k }
            }
        }
        if (!keys.isNullOrEmpty()) Divider()
        DgButton("New key", { create = true }, Modifier.padding(top = 12.dp), Kind.Primary, Ic.plus)
        SectionTitle("How to use one")
        Snippet("Any OpenAI-style program", "Set this as the base URL and the key as the API key. Every program shares the model that is already loaded.", "$base/v1", context)
        Snippet("From a terminal", "The model name is optional; without it you get the one for new chats.",
            "curl $base/v1/chat/completions \\\n  -H \"Authorization: Bearer \$DESKGEIST_KEY\" -H \"Content-Type: application/json\" \\\n  -d '{\"model\": \"${app.defaultModel ?: "qwen3.5:9b"}\", \"messages\": [{\"role\": \"user\", \"content\": \"Hello\"}]}'", context)
        Snippet("From another agent, over MCP", "Needs a key with access to everything. The agent can ask your models and read your chats.", "claude mcp add --transport http deskgeist $base/mcp --header \"Authorization: Bearer \$DESKGEIST_KEY\"", context)
    }
    if (create) NewKeyDialog(app, { create = false }) { token -> shown = token; scope.launch { load() } }
    shown?.let { t ->
        DgDialog("Copy your key now", { shown = null }, actions = {
            DgButton("Copy", { copyText(context, t); app.toast("Copied") }, kind = Kind.Primary)
            DgButton("Done", { shown = null }, kind = Kind.Quiet)
        }) {
            Text("It is shown only this once.", style = T.small, color = C.mut)
            Text(t, style = T.mono.copy(fontSize = 12.5.sp), modifier = Modifier.horizontalScroll(rememberScrollState()))
        }
    }
    delete?.let { k -> ConfirmDialog("Delete the key ${k.name}?", "Programs that use it stop working at once.", "Delete", { scope.launch { try { app.requireApi().deleteKey(k.id); load() } catch (e: ApiException) { app.fail(e) } } }, { delete = null }) }
}

@Composable
private fun Snippet(title: String, help: String, text: String, context: android.content.Context) {
    Column(Modifier.padding(bottom = 18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = T.strong, modifier = Modifier.weight(1f))
            DgButton("Copy", { copyText(context, text) }, icon = Ic.copy)
        }
        Text(help, style = T.meta)
        Text(text, style = T.mono.copy(fontSize = 12.sp, color = C.mut), modifier = Modifier.horizontalScroll(rememberScrollState()))
    }
}

@Composable
private fun NewKeyDialog(app: AppModel, onDismiss: () -> Unit, created: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf("") }
    var scopeValue by remember { mutableStateOf("models") }
    DgDialog("New API key", onDismiss, actions = {
        DgButton("Cancel", onDismiss, kind = Kind.Quiet)
        DgButton("Create", {
            scope.launch { try { val k = app.requireApi().createKey(name.trim(), scopeValue); onDismiss(); created(k.token) } catch (e: ApiException) { app.fail(e) } }
        }, kind = Kind.Primary, enabled = name.isNotBlank())
    }) {
        Field(name, { name = it }, label = "Name", placeholder = "For example: VS Code", autoFocus = true)
        Text("It can use", style = T.label)
        Segmented(listOf(Triple("models", "Models only", C.text), Triple("full", "Everything", C.text)), scopeValue, { scopeValue = it })
        Text(if (scopeValue == "models") "The OpenAI-style API." else "Chats, connectors and MCP too.", style = T.caption)
    }
}

@Composable
private fun NotificationsScreen(app: AppModel, leading: @Composable () -> Unit) {
    val context = LocalContext.current
    var done by remember { mutableStateOf(app.store.notifyDone) }
    var approval by remember { mutableStateOf(app.store.notifyApproval) }
    Page("Notifications", leading) {
        Text("A run keeps going on your server when you leave the app. These tell you when it needs you.", style = T.meta, modifier = Modifier.padding(bottom = 8.dp))
        Divider()
        NotifyRow("Answers", "When an answer finishes while you are away.", done) { done = it; app.store.notifyDone = it }
        Divider()
        NotifyRow("Needs your OK", "When the ghost waits for you to allow a change. You can answer from the notification.", approval) { approval = it; app.store.notifyApproval = it }
        Divider()
        Text(if (Notify.allowed(context)) "Notifications are allowed for Deskgeist." else "Notifications are off for Deskgeist in Android's settings.", style = T.meta, modifier = Modifier.padding(top = 14.dp, bottom = 10.dp))
        DgButton("Open Android's notification settings", {
            context.startActivity(Intent(AndroidSettings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(AndroidSettings.EXTRA_APP_PACKAGE, context.packageName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        })
    }
}

@Composable
private fun NotifyRow(title: String, sub: String, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { Text(title, style = T.strong); Text(sub, style = T.meta) }
        DgSwitch(on, onChange, title)
    }
}

@Composable
private fun AccountScreen(app: AppModel, leading: @Composable () -> Unit) {
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf(app.me?.name ?: app.store.name) }
    var current by remember { mutableStateOf("") }
    var next by remember { mutableStateOf("") }
    var everywhere by remember { mutableStateOf(false) }
    Page("Account", leading) {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Field(name, { name = it }, label = "Your name", help = app.me?.email ?: app.store.email)
            DgButton("Save", { scope.launch { try { app.requireApi().rename(name.trim()); app.toast("Saved"); app.loadAll() } catch (e: ApiException) { app.fail(e) } } }, enabled = name.isNotBlank())
        }
        SectionTitle("Password")
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Field(current, { current = it }, label = "Current password", password = true)
            Field(next, { next = it }, label = "New password", password = true, help = "At least 10 characters.")
            DgButton("Change password", {
                scope.launch {
                    try { app.requireApi().changePassword(current, next); current = ""; next = ""; app.toast("Password changed. Other devices are signed out.") } catch (e: ApiException) { app.fail(e) }
                }
            }, enabled = current.isNotEmpty() && next.length >= 8)
        }
        SectionTitle("Signed in")
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            DgButton("Sign out", { app.signOut() }, icon = Ic.out)
            DgButton("Sign out everywhere", { everywhere = true })
        }
    }
    if (everywhere) ConfirmDialog("Sign out everywhere?", "Every browser and app has to sign in again. API keys keep working.", "Sign out", { app.signOut(everywhere = true) }, { everywhere = false })
}

@Composable
private fun AboutScreen(app: AppModel, leading: @Composable () -> Unit) {
    var server by remember { mutableStateOf("") }
    LaunchedEffect(Unit) { server = try { com.openvibes.deskgeist.Api(app.store.server, null).health().version } catch (_: ApiException) { "" } }
    Page("About", leading) {
        Text("Deskgeist", style = T.h1)
        Text("The mind under your desk.", style = T.body, color = C.mut, modifier = Modifier.padding(top = 4.dp, bottom = 16.dp))
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Fact("This app", BuildConfig.VERSION_NAME)
            Fact("Server", app.store.server)
            if (server.isNotEmpty()) Fact("Server version", server)
        }
        Text("Deskgeist runs the models on your own PC, lets them act in your own apps through connectors, and asks before anything is changed.", style = T.meta, modifier = Modifier.padding(top = 20.dp))
    }
}
