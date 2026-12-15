package com.openvibes.deskgeist

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Follows the runs the user started, so a notification can arrive when the app is in the background.
 * It lives only while a run does; with nothing running there is no service and no polling.
 */
class RunService : Service() {
    /** One run being followed, and the question it is waiting on (if any). Everything here happens on the main thread. */
    private class Followed(val chatId: Long, val model: String) {
        var job: Job? = null
        var waiting: Part.Tool? = null
        var notified: String? = null
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val runs = HashMap<String, Followed>()
    private val store by lazy { Store(this) }
    private var lastStart = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        Foreground.onChange = { visible -> scope.launch { if (!visible) runs.forEach { (id, f) -> askAway(id, f) } } }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lastStart = startId
        if (intent?.action == STOP) {
            runs.values.forEach { it.job?.cancel(); Notify.cancel(this, Notify.approvalId(it.chatId)) }
            runs.clear()
            stopIfIdle()
            return START_NOT_STICKY
        }
        val run = intent?.getStringExtra("run")
        val chatId = intent?.getLongExtra(EXTRA_CHAT, 0L) ?: 0L
        val model = intent?.getStringExtra("model").orEmpty()
        startForegroundNow("${model.ifBlank { "The model" }} is reading…", chatId)
        if (run != null && run !in runs) {
            val f = Followed(chatId, model)
            runs[run] = f
            f.job = scope.launch { follow(run, f) }
        }
        stopIfIdle()
        return START_NOT_STICKY
    }

    /** Android 15 and later end this kind of service after six hours a day. The run itself goes on, on the server. */
    override fun onTimeout(startId: Int, fgsType: Int) {
        runs.values.forEach { it.job?.cancel() }
        runs.clear()
        stopIfIdle()
    }

    private fun startForegroundNow(text: String, chatId: Long) {
        ServiceCompat.startForeground(this, Notify.ID_WORKING, Notify.working(this, text, chatId), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
    }

    private fun say(model: String, state: String, chatId: Long) {
        val phrase = when (state) {
            "queued" -> "is waiting for its turn…"
            "loading" -> "is waking up…"
            "thinking" -> "is thinking…"
            "writing" -> "is writing…"
            "tool" -> "is using an app…"
            "approval" -> "needs your OK"
            else -> "is reading…"
        }
        if (Notify.allowed(this)) NotificationManagerCompat.from(this).notify(Notify.ID_WORKING, Notify.working(this, "${model.ifBlank { "The model" }} $phrase", chatId))
    }

    /** Turns the question a run is waiting on into a notification, once, and only while the app is not on screen. */
    private suspend fun askAway(run: String, f: Followed) {
        val w = f.waiting ?: return
        if (Foreground.visible || f.notified == w.id || !store.notifyApproval) return
        val api = store.api() ?: return
        f.notified = w.id
        val title = titleOf(api, f.chatId)
        if (f.waiting?.id != w.id || Foreground.visible) { if (f.notified == w.id) f.notified = null; return }
        val peek = Fmt.peek(w.args)
        Notify.needsOk(this, f.chatId, title, "${w.connector?.name ?: "A tool"} wants to run ${w.title}" + if (peek.isEmpty()) "" else ": $peek", run, w.id)
    }

    private suspend fun follow(run: String, f: Followed) {
        var failures = 0
        while (true) {
            val api = store.api() ?: break
            var view: RunView? = null
            var finished = false
            try {
                api.runEvents(run).collect { e ->
                    failures = 0
                    view = Run.reduce(view, e)
                    val v = view ?: return@collect
                    if (e is RunEvent.State || e is RunEvent.Snapshot) say(f.model, v.state, f.chatId)
                    f.waiting = v.message.parts.filterIsInstance<Part.Tool>().firstOrNull { it.status == "approval" }
                    if (f.waiting == null && f.notified != null) { Notify.cancel(this, Notify.approvalId(f.chatId)); f.notified = null }
                    if (f.waiting != null) askAway(run, f)
                    if (e is RunEvent.Done) {
                        finished = true
                        if (!Foreground.visible && store.notifyDone && v.message.status != "stopped") {
                            Notify.finished(this, f.chatId, titleOf(api, f.chatId), if (v.message.status == "error") v.message.error ?: "Something went wrong." else plainLine(v.message.said))
                        }
                    }
                }
            } catch (e: ApiException) {
                if (e.code == 404 || e.signedOut) finished = true
            }
            if (finished || ++failures > 60) break   // about half an hour without a connection
            delay(backoffSeconds(failures) * 1000)
        }
        runs.remove(run)
        stopIfIdle()
    }

    private suspend fun titleOf(api: Api, chatId: Long): String = try { api.chat(chatId).row.title } catch (_: ApiException) { "" }

    /** `stopSelf(id)` keeps the service alive when a newer start is already on its way. */
    private fun stopIfIdle() {
        if (runs.isNotEmpty()) return
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf(lastStart)
    }

    override fun onDestroy() {
        Foreground.onChange = null
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val STOP = "stop"

        fun follow(context: Context, runId: String, title: String, model: String, chatId: Long) {
            val i = Intent(context, RunService::class.java).putExtra("run", runId).putExtra("model", model).putExtra(EXTRA_CHAT, chatId).putExtra("title", title)
            try { ContextCompat.startForegroundService(context, i) } catch (_: Exception) { }
        }

        fun stopAll(context: Context) {
            try { context.startService(Intent(context, RunService::class.java).setAction(STOP)) } catch (_: Exception) { }
        }
    }
}
