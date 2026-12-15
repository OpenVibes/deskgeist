package com.openvibes.deskgeist

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject

enum class Phase { SignedOut, SignedIn }

class Toast(val text: String, val bad: Boolean, val action: String?, val run: (() -> Unit)?)

/** What the whole app shares: who is signed in, models, connectors, settings, the chat list, and where the user is. */
class AppModel(app: Application) : AndroidViewModel(app) {
    val store = Store(app)
    val scope: CoroutineScope get() = viewModelScope
    private var api: Api? = null

    var phase by mutableStateOf(Phase.SignedOut)
        private set
    var me by mutableStateOf<User?>(null)
        private set
    var online by mutableStateOf(true)
        private set

    var models by mutableStateOf<List<ModelInfo>>(emptyList())
        private set
    var defaultModel by mutableStateOf<String?>(null)
        private set
    var engine by mutableStateOf(Engine(true, null, null))
        private set
    var gpu by mutableStateOf<Gpu?>(null)
        private set
    var connectors by mutableStateOf<List<Connector>>(emptyList())
        private set
    var catalog by mutableStateOf<List<CatalogApp>>(emptyList())
        private set
    var settingsPage by mutableStateOf(SettingsPage(emptyMap(), emptyList(), emptyList(), null))
        private set
    var chats by mutableStateOf<List<ChatRow>>(emptyList())
        private set
    var moreChats by mutableStateOf(false)
        private set
    var pulls by mutableStateOf<List<Pull>>(emptyList())
        private set
    var providers by mutableStateOf(ProviderList(emptyList(), emptyList()))
        private set

    val chat = ChatState(this)
    val screens = mutableStateListOf<Screen>(Screen.Chat)
    val screen: Screen get() = screens.last()
    var sheet by mutableStateOf<Sheet?>(null)
    var drawerRequest by mutableIntStateOf(0)
    /** Goes up whenever a chat is opened, so the chat list never stays in front of it. */
    var chatOpened by mutableIntStateOf(0)
        private set
    var modelSettingsFor by mutableStateOf<String?>(null)
    var toast by mutableStateOf<Toast?>(null)
        private set
    var askNotifications by mutableStateOf(false)
    var sharedText by mutableStateOf<String?>(null)

    private var toastJob: Job? = null
    private var liveJob: Job? = null
    private var wentBackground = false

    init {
        if (store.signedIn) {
            api = store.api(::expired)
            phase = Phase.SignedIn
            scope.launch { loadAll() }
        }
    }

    fun requireApi(): Api = api ?: throw ApiException(401, "Signed out. Sign in again.")

    fun model(id: String?): ModelInfo? = models.firstOrNull { it.id == id }
    fun tint(id: String?): String = model(id)?.tint ?: "#F1E9D6"
    fun nameOf(id: String?): String = model(id)?.name ?: id.orEmpty().replace(Regex("^@[^/]+/"), "")
    val chatModels get() = models.filter { it.forChat }
    val usableApps get() = connectors.filter { it.enabled }

    // ---------------------------------------------------------------- messages to the user

    fun toast(text: String, bad: Boolean = false, action: String? = null, run: (() -> Unit)? = null) {
        toastJob?.cancel()
        toast = Toast(text, bad, action, run)
        toastJob = scope.launch { delay(if (bad) 7000 else 4500); toast = null }
    }

    fun dismissToast() { toastJob?.cancel(); toast = null }

    fun fail(e: Throwable) { if ((e as? ApiException)?.signedOut != true) toast(e.message ?: "Something went wrong.", bad = true) }

    // ---------------------------------------------------------------- signing in and out

    class Probe(val base: String, val hasOwner: Boolean, val version: String)

    /** Checks that an address is a Deskgeist server, and whether it has an account yet. */
    suspend fun probe(address: String): Probe {
        val base = cleanAddress(address) ?: throw ApiException(0, "That doesn't look like an address. Try something like http://100.64.0.1:8920")
        return try { probeBase(base) } catch (e: ApiException) {
            // Typed without a port: try the one Deskgeist uses before giving up.
            withUsualPort(base)?.let { other -> try { probeBase(other) } catch (_: ApiException) { null } } ?: throw e
        }
    }

    private suspend fun probeBase(base: String): Probe {
        val probe = Api(base, null)
        val health = probe.health()
        if (health.app != "deskgeist") throw ApiException(0, "That address answered, but it isn't a Deskgeist server.")
        return Probe(base, probe.hasOwner(), health.version)
    }

    suspend fun signIn(base: String, email: String, password: String, name: String?) {
        val a = Api(base, null)
        val device = Api.device(Build.MODEL)
        val (token, user) = if (name != null) a.register(email, password, name, device) else a.login(email, password, device)
        store.server = base
        store.token = token
        store.email = email
        store.name = user.name
        api = store.api(::expired)
        me = user
        phase = Phase.SignedIn
        screens.clear(); screens.add(Screen.Chat)
        chat.openNew()
        waitingShare?.let { waitingShare = null; receive(it) }
        loadAll()
        startLive()
    }

    /** Text or a file shared while signed out: it waits here until the user is in. */
    private var waitingShare: Intent? = null

    fun signOut(everywhere: Boolean = false) {
        scope.launch {
            try { if (everywhere) requireApi().signOutEverywhere() else requireApi().logout() } catch (_: ApiException) { }
            clearSession()
        }
    }

    private fun expired() {
        if (phase == Phase.SignedIn) { clearSession(); toast("Signed out. Sign in again.") }
    }

    private fun clearSession() {
        liveJob?.cancel()
        store.signOut()
        api = null
        RunService.stopAll(getApplication())
        phase = Phase.SignedOut
        me = null
        models = emptyList(); connectors = emptyList(); chats = emptyList(); pulls = emptyList()
        chat.openNew()
        screens.clear(); screens.add(Screen.Chat)
    }

    // ---------------------------------------------------------------- loading

    suspend fun loadAll() {
        val a = api ?: return
        try {
            listOf(
                scope.async { loadModels() }, scope.async { loadConnectors() }, scope.async { loadSettings() },
                scope.async { loadChats() }, scope.async { loadPulls() },
                scope.async { me = a.me(); store.name = me?.name.orEmpty() },
            ).awaitAll()
        } catch (e: ApiException) { if (!e.signedOut) fail(e) }
    }

    suspend fun loadModels() { val r = requireApi().models(); models = r.models; defaultModel = r.defaultModel; engine = r.engine; gpu = r.gpu }
    suspend fun loadConnectors() { val r = requireApi().connectors(); connectors = r.connectors; catalog = r.catalog }
    suspend fun loadSettings() { settingsPage = requireApi().settings() }
    suspend fun loadChats() { val r = requireApi().chats(); chats = sorted(r.chats); moreChats = r.more }
    suspend fun loadPulls() { pulls = requireApi().pulls() }
    suspend fun loadProviders() { providers = requireApi().providers() }

    fun refreshModels() { scope.launch { try { loadModels() } catch (_: ApiException) { } } }

    suspend fun moreChatsPage() {
        val last = chats.lastOrNull { !it.pinned } ?: return
        val r = requireApi().chats(before = last.updatedAt)
        moreChats = r.more
        r.chats.forEach(::putChat)
    }

    private fun sorted(list: List<ChatRow>) = list.sortedWith(compareByDescending<ChatRow> { it.pinned }.thenByDescending { it.updatedAt })

    fun putChat(c: ChatRow) {
        chats = sorted(if (c.trashed) chats.filter { it.id != c.id } else if (chats.any { it.id == c.id }) chats.map { if (it.id == c.id) c else it } else chats + c)
        chat.onRow(c)
    }

    private fun dropChat(id: Long) { chats = chats.filter { it.id != id } }

    // ---------------------------------------------------------------- the live stream, while the app is in front

    fun onForeground() {
        Foreground.visible = true
        if (phase != Phase.SignedIn) return
        startLive()
        if (wentBackground) {
            wentBackground = false
            scope.launch { loadAll() }
            chat.reload()
        }
    }

    fun onBackground() {
        Foreground.visible = false
        wentBackground = true
        liveJob?.cancel()
    }

    private fun startLive() {
        if (liveJob?.isActive == true || phase != Phase.SignedIn) return
        liveJob = scope.launch {
            var failures = 0
            var connectedBefore = false
            while (isActive) {
                try {
                    requireApi().liveEvents().collect { e ->
                        failures = 0
                        if (e is LiveEvent.Hello) {
                            online = true
                            if (connectedBefore) { loadAll(); chat.reload() }
                            connectedBefore = true
                        } else onLive(e)
                    }
                } catch (e: ApiException) {
                    if (e.signedOut) return@launch
                }
                online = false
                failures++
                delay(backoffSeconds(failures) * 1000)
            }
        }
    }

    private fun onLive(e: LiveEvent) {
        when (e) {
            is LiveEvent.ChatChanged -> putChat(e.chat)
            is LiveEvent.ChatDeleted -> dropChat(e.id)
            is LiveEvent.PullChanged -> pulls = if (pulls.any { it.id == e.pull.id }) pulls.map { if (it.id == e.pull.id) e.pull else it } else listOf(e.pull) + pulls
            is LiveEvent.GpuChanged -> gpu = e.gpu
            LiveEvent.Models -> scope.launch { runCatching { loadModels() } }
            LiveEvent.Connectors -> scope.launch { runCatching { loadConnectors() } }
            LiveEvent.Providers -> scope.launch { runCatching { loadModels(); loadProviders() } }
            LiveEvent.SettingsChanged -> scope.launch { runCatching { loadSettings() } }
            LiveEvent.Hello -> Unit
        }
    }

    // ---------------------------------------------------------------- going places

    fun go(s: Screen) {
        if (s == Screen.Chat) { screens.clear(); screens.add(Screen.Chat); return }
        val last = screens.last()
        val replace = (s is Screen.Connector && last is Screen.Connector) || (s is Screen.Settings && s.tab != null && last is Screen.Settings && last.tab != null)
        when {
            replace -> screens[screens.lastIndex] = s
            s is Screen.Connector || (s is Screen.Settings && s.tab != null) -> screens.add(s)
            else -> { screens.clear(); screens.add(Screen.Chat); screens.add(s) }
        }
    }

    fun back(): Boolean {
        if (screens.size <= 1) return false
        screens.removeAt(screens.lastIndex)
        return true
    }

    fun openNewChat() { chat.openNew(); screens.clear(); screens.add(Screen.Chat); sheet = null; chatOpened++ }
    fun openChat(id: Long) { chat.open(id); screens.clear(); screens.add(Screen.Chat); sheet = null; chatOpened++ }

    /** Called before a message goes out: ask for the notification permission once, the first time. */
    fun beforeSend() {
        Haptics.tick(getApplication())
        if (!store.askedNotifications && Build.VERSION.SDK_INT >= 33 && !Notify.allowed(getApplication())) {
            store.askedNotifications = true
            askNotifications = true
        }
    }

    fun keepFollowing(runId: String, title: String, modelName: String, chatId: Long) = RunService.follow(getApplication(), runId, title, modelName, chatId)

    // ---------------------------------------------------------------- chats from the list

    fun pin(c: ChatRow) = scope.launch {
        try { putChat(requireApi().patchChat(c.id, JSONObject().put("pinned", !c.pinned))) } catch (e: ApiException) { fail(e) }
    }

    fun rename(c: ChatRow, title: String) = scope.launch {
        try { putChat(requireApi().patchChat(c.id, JSONObject().put("title", title.trim()))) } catch (e: ApiException) { fail(e) }
    }

    fun trash(c: ChatRow) = scope.launch {
        try {
            requireApi().deleteChat(c.id)
            dropChat(c.id)
            if (chat.chat?.row?.id == c.id) openNewChat()
            toast("Moved to the trash", action = "Undo") {
                scope.launch { try { requireApi().restoreChat(c.id); loadChats() } catch (e: ApiException) { fail(e) } }
            }
        } catch (e: ApiException) { fail(e) }
    }

    fun restore(c: ChatRow) = scope.launch { try { requireApi().restoreChat(c.id); loadChats() } catch (e: ApiException) { fail(e) } }
    fun deleteForever(c: ChatRow) = scope.launch { try { requireApi().deleteChat(c.id, forever = true) } catch (e: ApiException) { fail(e) } }

    suspend fun exportMarkdown(c: ChatRow): String = requireApi().exportChat(c.id)

    // ---------------------------------------------------------------- shared from other apps, and test hooks

    fun receive(intent: Intent) {
        if (phase != Phase.SignedIn) { waitingShare = intent; return }
        val text = intent.getStringExtra(Intent.EXTRA_TEXT)
        @Suppress("DEPRECATION")
        val stream = intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
        openNewChat()
        if (text != null) chat.text = text
        if (stream != null) chat.attach(listOf(stream))
    }

    /** Debug builds only: sign in against a given server and open a screen (see MainActivity). */
    fun runTestHook(server: String?, email: String?, password: String?, open: String?, send: String?) {
        scope.launch {
            try {
                if (server != null && email != null && password != null && phase != Phase.SignedIn) {
                    val p = probe(server)
                    signIn(p.base, email, password, if (p.hasOwner) null else "Test")
                } else if (phase == Phase.SignedIn) loadAll()
                if (phase != Phase.SignedIn) return@launch
                if (send != null) { openNewChat(); chat.text = send; chat.send(); return@launch }
                openTarget(open ?: "new")
            } catch (e: ApiException) { fail(e) }
        }
    }

    private fun openTarget(open: String) {
        when {
            open == "new" -> openNewChat()
            open == "chat:first" -> chats.firstOrNull()?.let { openChat(it.id) }
            open.startsWith("chat:") -> open.removePrefix("chat:").toLongOrNull()?.let(::openChat)
            open == "drawer" -> drawerRequest++
            open == "models" -> go(Screen.Models)
            open.startsWith("model:") -> { go(Screen.Models); modelSettingsFor = open.removePrefix("model:") }
            open == "connectors" -> go(Screen.Connectors)
            open.startsWith("connector:") -> open.removePrefix("connector:").toLongOrNull()?.let { go(Screen.Connectors); go(Screen.Connector(it)) }
            open == "settings" -> go(Screen.Settings(null))
            open == "keys" -> { go(Screen.Settings(null)); go(Screen.Settings("keys")) }
            open == "account" -> { go(Screen.Settings(null)); go(Screen.Settings("account")) }
            open == "chatsettings" -> { chats.firstOrNull()?.let { openChat(it.id) }; sheet = Sheet.ChatSettings }
            open == "models-sheet" -> { openNewChat(); sheet = Sheet.ModelPicker }
            open == "apps-sheet" -> { openNewChat(); sheet = Sheet.Apps }
        }
    }
}
