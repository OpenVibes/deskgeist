package com.openvibes.deskgeist.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.unit.dp
import com.openvibes.deskgeist.AppModel
import com.openvibes.deskgeist.Phase
import com.openvibes.deskgeist.Screen
import kotlinx.coroutines.launch

@Composable
fun DeskgeistRoot(app: AppModel) {
    DeskgeistTheme {
        Box(Modifier.fillMaxSize().background(C.ink)) {
            CompositionLocalProvider(LocalProblem provides app.toast?.takeIf { it.bad }?.text) {
                when (app.phase) {
                    Phase.SignedOut -> AuthScreen(app)
                    Phase.SignedIn -> MainLayout(app)
                }
            }
            ToastHost(app, Modifier.align(Alignment.BottomCenter))
        }
    }
}

/** A tablet shows the chat list beside the chat (two panes from 840 dp); a phone opens it as a drawer. */
@Composable
private fun MainLayout(app: AppModel) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        if (maxWidth >= 840.dp) {
            Row(Modifier.fillMaxSize()) {
                Box(Modifier.width(320.dp).fillMaxHeight()) { DrawerContent(app) {} }
                Box(Modifier.width(1.dp).fillMaxHeight().background(C.line))
                Box(Modifier.weight(1f).fillMaxHeight()) { Screens(app, wide = true, onMenu = null) }
            }
        } else {
            val drawer = rememberDrawerState(DrawerValue.Closed)
            val scope = rememberCoroutineScope()
            LaunchedEffect(app.drawerRequest) { if (app.drawerRequest > 0) drawer.open() }
            LaunchedEffect(app.chatOpened) { if (drawer.isOpen) drawer.close() }
            BackHandler(enabled = drawer.isOpen) { scope.launch { drawer.close() } }
            ModalNavigationDrawer(
                drawerState = drawer,
                drawerContent = {
                    ModalDrawerSheet(Modifier.width(320.dp), drawerShape = RectangleShape, drawerContainerColor = C.s1, drawerContentColor = C.text, drawerTonalElevation = 0.dp, windowInsets = WindowInsets(0)) {
                        DrawerContent(app) { scope.launch { drawer.close() } }
                    }
                },
                scrimColor = androidx.compose.ui.graphics.Color(0xB8050706),
            ) { Screens(app, wide = false) { scope.launch { drawer.open() } } }
        }
    }
}

@Composable
private fun Screens(app: AppModel, wide: Boolean, onMenu: (() -> Unit)?) {
    BackHandler(enabled = app.screens.size > 1) { app.back() }
    AnimatedContent(app.screen, transitionSpec = { fadeIn(tween(200)) togetherWith fadeOut(tween(150)) }, label = "screen") { s ->
        val leading: @Composable () -> Unit = { if (wide || app.screens.size <= 1) Box(Modifier.width(12.dp)) else BackButton { app.back() } }
        when (s) {
            Screen.Chat -> ChatScreen(app, onMenu)
            Screen.Models -> ModelsScreen(app, leading)
            Screen.Connectors -> ConnectorsScreen(app, leading)
            is Screen.Connector -> ConnectorScreen(app, s.id, leading)
            Screen.Trash -> TrashScreen(app, leading)
            is Screen.Settings -> SettingsScreens(app, s.tab, leading)
        }
    }
}

@Composable
private fun ToastHost(app: AppModel, modifier: Modifier) {
    val t = app.toast ?: return
    androidx.compose.foundation.layout.Row(
        modifier.imePadding().navigationBarsPadding().padding(start = 16.dp, end = 16.dp, bottom = 92.dp)
            .clip(CardShape).background(C.s2).border(1.dp, if (t.bad) C.red.copy(alpha = 0.6f) else C.line2, CardShape).padding(start = 16.dp, end = if (t.action != null) 6.dp else 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(t.text, style = T.small, color = if (t.bad) C.red else C.text, modifier = Modifier.weight(1f, fill = false).padding(vertical = 12.dp))
        if (t.action != null) DgButton(t.action, { app.dismissToast(); t.run?.invoke() }, kind = Kind.Quiet)
    }
}
