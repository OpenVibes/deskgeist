package com.openvibes.deskgeist

import android.Manifest
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import com.openvibes.deskgeist.ui.DeskgeistRoot

class MainActivity : ComponentActivity() {
    private val app: AppModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        val ink = getColor(R.color.ink)
        enableEdgeToEdge(SystemBarStyle.dark(ink), SystemBarStyle.dark(ink))
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) handle(intent)
        setContent {
            val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
            LaunchedEffect(app.askNotifications) {
                if (app.askNotifications) { app.askNotifications = false; ask.launch(Manifest.permission.POST_NOTIFICATIONS) }
            }
            DeskgeistRoot(app)
        }
    }

    override fun onStart() { super.onStart(); app.onForeground() }
    override fun onStop() { app.onBackground(); super.onStop() }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    private fun handle(intent: Intent?) {
        intent ?: return
        if (BuildConfig.DEBUG && listOf("test_server", "test_open", "test_send").any(intent::hasExtra)) {
            app.runTestHook(
                intent.getStringExtra("test_server"), intent.getStringExtra("test_email"), intent.getStringExtra("test_password"),
                intent.getStringExtra("test_open"), intent.getStringExtra("test_send"),
            )
            return
        }
        val chat = intent.getLongExtra(EXTRA_CHAT, 0L)
        when {
            chat > 0L -> if (app.phase == Phase.SignedIn) app.openChat(chat)
            intent.action == Intent.ACTION_SEND -> app.receive(intent)
        }
    }
}
