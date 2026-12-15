package com.openvibes.deskgeist

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.widget.Toast
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The Allow and Don't buttons of the "needs your OK" notification. */
class ActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val run = intent.getStringExtra("run") ?: return
        val call = intent.getStringExtra("call") ?: return
        val decision = intent.getStringExtra("decision") ?: return
        val chatId = intent.getLongExtra(EXTRA_CHAT, 0L)
        val api = Store(context).api() ?: return
        val pending = goAsync()
        if (decision != "deny") Haptics.tick(context)
        CoroutineScope(Dispatchers.IO).launch {
            try {
                api.decide(run, call, decision)
                Notify.cancel(context, Notify.approvalId(chatId))
            } catch (e: ApiException) {
                // Out of reach: the question still stands, so the notification stays. Anything else means it was answered already.
                if (e.code == 0) withContext(Dispatchers.Main) { Toast.makeText(context, e.message, Toast.LENGTH_LONG).show() }
                else Notify.cancel(context, Notify.approvalId(chatId))
            } finally {
                pending.finish()
            }
        }
    }
}
