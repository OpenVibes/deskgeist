package com.openvibes.deskgeist

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat

/** True while the app is on screen: then the screen says what is happening and notifications stay quiet. */
object Foreground {
    @Volatile var visible = false
        set(v) { field = v; onChange?.invoke(v) }

    /** The service listens, so a question that was on screen becomes a notification when the user leaves the app. */
    @Volatile var onChange: ((Boolean) -> Unit)? = null
}

const val EXTRA_CHAT = "chat_id"
private const val GREEN = 0xFF7CE38B.toInt()

object Notify {
    const val CH_ANSWERS = "answers"
    const val CH_APPROVAL = "approval"
    const val CH_WORKING = "working"
    const val ID_WORKING = 1

    fun channels(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH_ANSWERS, "Answers", NotificationManager.IMPORTANCE_DEFAULT).apply {
            description = "An answer finished while you were away"
        })
        nm.createNotificationChannel(NotificationChannel(CH_APPROVAL, "Needs your OK", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "The ghost wants to change something in one of your apps and is waiting for you"
        })
        nm.createNotificationChannel(NotificationChannel(CH_WORKING, "Working", NotificationManager.IMPORTANCE_LOW).apply {
            description = "Shown while a model is answering"
            setShowBadge(false)
            setSound(null, null)
        })
    }

    fun allowed(context: Context): Boolean =
        NotificationManagerCompat.from(context).areNotificationsEnabled() &&
            (Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED)

    private fun openChat(context: Context, chatId: Long): PendingIntent {
        val i = Intent(context, MainActivity::class.java).setFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP).putExtra(EXTRA_CHAT, chatId)
        return PendingIntent.getActivity(context, chatId.toInt(), i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    private fun post(context: Context, id: Int, n: Notification) {
        if (allowed(context)) NotificationManagerCompat.from(context).notify(id, n)
    }

    /** The quiet ongoing notification of the service that follows runs. */
    fun working(context: Context, text: String, chatId: Long): Notification =
        NotificationCompat.Builder(context, CH_WORKING)
            .setSmallIcon(R.drawable.ic_stat).setColor(GREEN)
            .setContentTitle("Deskgeist").setContentText(text)
            .setOngoing(true).setOnlyAlertOnce(true).setSilent(true).setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(openChat(context, chatId))
            .build()

    fun finished(context: Context, chatId: Long, title: String, firstLine: String) {
        val n = NotificationCompat.Builder(context, CH_ANSWERS)
            .setSmallIcon(R.drawable.ic_stat).setColor(GREEN)
            .setContentTitle(title.ifBlank { "Deskgeist" }).setContentText(firstLine.ifBlank { "The answer is ready." })
            .setAutoCancel(true).setContentIntent(openChat(context, chatId))
            .build()
        post(context, 1000 + chatId.toInt(), n)
    }

    fun approvalId(chatId: Long) = 5000 + chatId.toInt()

    fun needsOk(context: Context, chatId: Long, title: String, text: String, runId: String, callId: String) {
        fun action(label: String, decision: String, code: Int): NotificationCompat.Action {
            val i = Intent(context, ActionReceiver::class.java).setAction("decide")
                .putExtra("run", runId).putExtra("call", callId).putExtra("decision", decision).putExtra(EXTRA_CHAT, chatId)
            val pi = PendingIntent.getBroadcast(context, chatId.toInt() * 10 + code, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            return NotificationCompat.Action.Builder(0, label, pi).build()
        }
        val n = NotificationCompat.Builder(context, CH_APPROVAL)
            .setSmallIcon(R.drawable.ic_stat).setColor(GREEN)
            .setContentTitle(title.ifBlank { "Deskgeist" }).setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_HIGH).setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setAutoCancel(true).setContentIntent(openChat(context, chatId))
            .addAction(action("Allow", "once", 1)).addAction(action("Don't", "deny", 2))
            .build()
        post(context, approvalId(chatId), n)
    }

    fun cancel(context: Context, id: Int) = NotificationManagerCompat.from(context).cancel(id)
}
