package com.openvibes.deskgeist

import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

/** A file on its way to the server, shown as a chip under the text field. */
class Attachment(val name: String, val uri: Uri, val isImage: Boolean) {
    var progress by mutableFloatStateOf(0f)
    var file by mutableStateOf<FileRef?>(null)
    var failed by mutableStateOf(false)
    val uploading get() = file == null && !failed
}

/**
 * The chat on screen: its messages, the run being followed, and the draft in the composer.
 * A chat that doesn't exist yet (`chat == null`) keeps its model, settings and apps as a draft until the first message.
 */
class ChatState(private val m: AppModel) {
    var chat by mutableStateOf<Chat?>(null)
        private set
    var messages by mutableStateOf<List<Message>>(emptyList())
        private set
    var loading by mutableStateOf(false)
        private set
    var runId by mutableStateOf<String?>(null)
        private set
    var runState by mutableStateOf<String?>(null)
        private set

    var text by mutableStateOf("")
    var attachments by mutableStateOf<List<Attachment>>(emptyList())
        private set
    private var draftModel by mutableStateOf<String?>(null)
    private var draftSettings by mutableStateOf<Settings>(emptyMap())
    private var draftConnectors by mutableStateOf<List<Long>?>(null)

    private var job: Job? = null
    private var generation = 0
    private var pending: RunView? = null
    private var flushing = false

    val running get() = runId != null
    val uploading get() = attachments.any { it.uploading }
    val modelId: String? get() = chat?.row?.model?.ifBlank { null } ?: draftModel ?: m.defaultModel
    val settings: Settings get() = chat?.settings ?: draftSettings
    val connectors: List<Long>? get() = if (chat != null) chat?.connectors else draftConnectors
    val model: ModelInfo? get() = modelId?.let(m::model)
    val title: String get() = chat?.row?.title.orEmpty()

    val think: Boolean
        get() = (settings["think"] ?: model?.settings?.get("think") ?: m.settingsPage.settings["think"]) == true

    // ---------------------------------------------------------------- opening

    fun openNew() {
        stopFollowing()
        generation++
        chat = null
        messages = emptyList()
        runId = null
        runState = null
        text = ""
        attachments = emptyList()
        draftModel = null
        draftSettings = emptyMap()
        draftConnectors = null
        loading = false
    }

    fun open(id: Long) {
        if (chat?.row?.id == id && !loading) { reload(); return }
        stopFollowing()
        val g = ++generation
        chat = null
        messages = emptyList()
        runId = null
        runState = null
        loading = true
        m.scope.launch { fetch(id, g) }
    }

    /** Load the chat again (coming back to the app, or the connection returning) and follow its run. */
    fun reload() {
        val id = chat?.row?.id ?: return
        val g = ++generation
        m.scope.launch { fetch(id, g) }
    }

    private suspend fun fetch(id: Long, g: Int) {
        try {
            val c = m.requireApi().chat(id)
            if (g != generation) return
            chat = c
            messages = c.messages
            loading = false
            val run = c.run
            if (run != null) follow(run.id, run.messageId) else { runId = null; runState = null; stopFollowing() }
        } catch (e: ApiException) {
            if (g != generation) return
            loading = false
            if (e.code == 404) { m.toast("That chat is gone."); m.openNewChat() } else m.fail(e)
        }
    }

    fun onRow(row: ChatRow) {
        val c = chat ?: return
        if (c.row.id == row.id) chat = c.copy(row = row)
    }

    // ---------------------------------------------------------------- the draft

    fun attach(uris: List<Uri>) {
        val resolver = m.getApplication<android.app.Application>().contentResolver
        for (uri in uris) {
            if (uri.scheme != "content") continue
            val mime = resolver.getType(uri).orEmpty()
            val name = resolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } ?: "file"
            val a = Attachment(name, uri, mime.startsWith("image/"))
            attachments = attachments + a
            m.scope.launch {
                try {
                    a.file = m.requireApi().upload(resolver, uri) { a.progress = it }
                    if (a.file?.isImage == true && model?.canSee == false) m.toast("${model?.name} can't see pictures. Pick a model with an eye.", bad = true)
                } catch (e: ApiException) {
                    a.failed = true
                    attachments = attachments - a
                    m.fail(e)
                } catch (_: SecurityException) {
                    attachments = attachments - a
                    m.toast("Android didn't let Deskgeist read that file.", bad = true)
                }
            }
        }
    }

    fun removeAttachment(a: Attachment) { attachments = attachments - a }

    private fun jsonOf(vararg pairs: Pair<String, Any?>) = JSONObject().also { o -> pairs.forEach { (k, v) -> o.put(k, v ?: JSONObject.NULL) } }

    private fun patchChat(patch: JSONObject, apply: (Chat) -> Chat) {
        val c = chat ?: return
        m.scope.launch {
            try {
                val row = m.requireApi().patchChat(c.row.id, patch)
                chat?.takeIf { it.row.id == row.id }?.let { chat = apply(it).copy(row = row) }
                m.putChat(row)
            } catch (e: ApiException) { m.fail(e) }
        }
    }

    fun setModel(id: String) {
        val c = chat
        if (c == null) draftModel = id else patchChat(jsonOf("model" to id)) { it }
    }

    fun setSettings(s: Settings) {
        val c = chat
        if (c == null) draftSettings = s else patchChat(jsonOf("settings" to s.toJson())) { it.copy(settings = s) }
    }

    fun setThink(on: Boolean) = setSettings(settings + ("think" to on))

    fun setConnectors(ids: List<Long>) {
        val c = chat
        if (c == null) draftConnectors = ids else patchChat(jsonOf("connectors" to JSONArray(ids))) { it.copy(connectors = ids) }
    }

    /** The apps that are on for this chat: what was picked, or those switched on for every new chat. */
    fun activeApps(): List<Long> = connectors ?: m.connectors.filter { it.enabled && it.defaultOn }.map { it.id }

    // ---------------------------------------------------------------- sending

    fun send() {
        val t = text.trim()
        if (running || uploading || (t.isEmpty() && attachments.isEmpty())) return
        if (modelId == null) { m.toast("Download a model first.", action = "Models") { m.go(Screen.Models) }; return }
        val files = attachments
        val was = text
        text = ""
        attachments = emptyList()
        m.beforeSend()
        val c = chat
        val g = generation
        m.scope.launch {
            try {
                val r = m.requireApi().send(
                    t, files.mapNotNull { it.file?.id }, chatId = c?.row?.id,
                    model = if (c == null) draftModel else null,
                    settings = if (c == null && draftSettings.isNotEmpty()) draftSettings else null,
                    connectors = if (c == null) draftConnectors else null,
                )
                m.putChat(r.chat)
                if (elsewhere(c, g)) { m.keepFollowing(r.runId, r.chat.title, m.nameOf(r.chat.model), r.chat.id); return@launch }
                if (c == null) {
                    chat = Chat(r.chat, draftSettings, draftConnectors, emptyList(), null, null)
                    generation++
                }
                messages = messages + listOfNotNull(r.user, r.message)
                follow(r.runId, r.message.id)
            } catch (e: ApiException) {
                if (text.isEmpty() && !elsewhere(c, g)) { text = was; attachments = files }
                m.fail(e)
            }
        }
    }

    /** True when the user opened another chat while a request was on its way, so its answer must not replace what is on screen. */
    private fun elsewhere(from: Chat?, g: Int) = if (from == null) g != generation else chat?.row?.id != from.row.id

    fun stop() { runId?.let { id -> m.scope.launch { try { m.requireApi().stopRun(id) } catch (e: ApiException) { m.fail(e) } } } }

    /** Answers a question the model is waiting on. Returns whether the server took it. */
    suspend fun decide(callId: String, decision: String): Boolean {
        val id = runId ?: return false
        return try { m.requireApi().decide(id, callId, decision); true } catch (e: ApiException) { m.fail(e); false }
    }

    fun regenerate(messageId: Long, model: String? = null) {
        val c = chat ?: return
        if (running) { m.toast("Wait for the answer, or stop it first.", bad = true); return }
        m.beforeSend()
        m.scope.launch {
            try {
                val r = m.requireApi().regenerate(c.row.id, messageId, model)
                if (elsewhere(c, 0)) return@launch
                messages = cutFrom(messageId) + r.message
                follow(r.runId, r.message.id)
            } catch (e: ApiException) { m.fail(e) }
        }
    }

    fun edit(message: Message, newText: String) {
        val c = chat ?: return
        if (running) { m.toast("Wait for the answer, or stop it first.", bad = true); return }
        m.beforeSend()
        m.scope.launch {
            try {
                val r = m.requireApi().send(newText, message.files.map { it.id }, chatId = c.row.id, editOf = message.id)
                if (elsewhere(c, 0)) return@launch
                messages = cutFrom(message.id) + listOfNotNull(r.user, r.message)
                m.putChat(r.chat)
                follow(r.runId, r.message.id)
            } catch (e: ApiException) { m.fail(e) }
        }
    }

    fun branch(messageId: Long) {
        val c = chat ?: return
        if (running) { m.toast("Wait for the answer, or stop it first.", bad = true); return }
        m.scope.launch {
            try {
                val next = m.requireApi().branch(c.row.id, messageId)
                if (elsewhere(c, 0)) return@launch
                chat = next
                messages = next.messages
            } catch (e: ApiException) { m.fail(e) }
        }
    }

    private fun cutFrom(id: Long): List<Message> {
        val i = messages.indexOfFirst { it.id == id }
        return if (i < 0) messages else messages.subList(0, i)
    }

    // ---------------------------------------------------------------- following a run

    private fun stopFollowing() {
        job?.cancel()
        job = null
        pending = null
    }

    /** Follow a run on the server: apply its events, redraw about 30 times a second, and reconnect when the connection drops. */
    private fun follow(id: String, messageId: Long) {
        stopFollowing()
        runId = id
        runState = runState ?: "reading"
        val api = m.requireApi()
        m.keepFollowing(id, chat?.row?.title.orEmpty(), model?.name.orEmpty(), chat?.row?.id ?: 0L)
        job = m.scope.launch {
            var failures = 0
            var finished = false
            while (isActive && !finished) {
                var view: RunView? = null
                try {
                    api.runEvents(id).collect { e ->
                        failures = 0
                        view = Run.reduce(view, e)
                        val v = view ?: return@collect
                        if (e is RunEvent.Done) {
                            finished = true
                            finish(v, e.context)
                        } else publish(v, immediate = e !is RunEvent.Delta)
                    }
                } catch (e: ApiException) {
                    if (e.code == 404 || e.signedOut) { finished = true; endRun(); reload() }
                }
                if (finished) break
                if (!isActive) break
                failures++
                delay(backoffSeconds(failures) * 1000)
            }
        }
    }

    private fun publish(v: RunView, immediate: Boolean) {
        pending = v
        if (immediate) { flush(); return }
        if (flushing) return
        flushing = true
        m.scope.launch { delay(33); flushing = false; flush() }
    }

    private fun flush() {
        val v = pending ?: return
        pending = null
        val list = messages
        messages = if (list.any { it.id == v.message.id }) list.map { if (it.id == v.message.id) v.message else it } else list + v.message
        runState = v.state
    }

    private fun finish(v: RunView, context: ChatContext?) {
        pending = v
        flush()
        chat = chat?.copy(context = context ?: chat?.context)
        endRun()
        m.refreshModels()
    }

    private fun endRun() {
        runId = null
        runState = null
        pending = null
    }
}
