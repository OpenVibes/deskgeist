package com.openvibes.deskgeist.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.runtime.LaunchedEffect
import androidx.core.view.WindowCompat
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.foundation.Canvas

/** Every touch target is at least 44 dp. */
val Touch = 44.dp

@Composable
fun IconBtn(icon: ImageVector, description: String, modifier: Modifier = Modifier, tint: Color = C.mut, size: Dp = 20.dp, enabled: Boolean = true, onClick: () -> Unit) {
    Box(
        modifier.size(Touch).clip(CircleShape).clickable(enabled = enabled, role = Role.Button, onClick = onClick).semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) { Icon(icon, null, Modifier.size(size), tint = if (enabled) tint else C.faint.copy(alpha = 0.5f)) }
}

enum class Kind { Primary, Secondary, Quiet, Danger }

@Composable
fun DgButton(label: String, onClick: () -> Unit, modifier: Modifier = Modifier, kind: Kind = Kind.Secondary, icon: ImageVector? = null, enabled: Boolean = true, busy: Boolean = false) {
    val bg = when (kind) { Kind.Primary -> C.bone; else -> Color.Transparent }
    val fg = when (kind) { Kind.Primary -> C.ink; Kind.Danger -> C.red; Kind.Quiet -> C.mut; else -> C.text }
    val border = when (kind) { Kind.Secondary -> BorderStroke(1.dp, C.line2); Kind.Danger -> BorderStroke(1.dp, C.line2); else -> null }
    Row(
        modifier.heightIn(min = Touch).clip(Radius).background(if (enabled) bg else bg.copy(alpha = 0.4f))
            .then(if (border != null) Modifier.border(border, Radius) else Modifier)
            .clickable(enabled = enabled && !busy, role = Role.Button, onClick = onClick).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
    ) {
        if (busy) Spinner(16.dp, fg) else if (icon != null) Icon(icon, null, Modifier.size(18.dp), tint = fg)
        Text(label, style = T.label, color = if (enabled) fg else fg.copy(alpha = 0.5f), maxLines = 1)
    }
}

@Composable
fun Spinner(size: Dp = 16.dp, color: Color = C.mut) {
    val angle by rememberInfiniteTransition(label = "spin").animateFloat(0f, 360f, infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Restart), label = "a")
    Canvas(Modifier.size(size).rotate(angle)) {
        drawArc(color, 0f, 270f, false, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round))
    }
}

@Composable
fun DgSwitch(checked: Boolean, onChange: (Boolean) -> Unit, description: String, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val track by animateColorAsState(if (checked) C.green else C.s3, tween(150), label = "track")
    val x by animateDpAsState(if (checked) 18.dp else 2.dp, tween(150), label = "knob")
    Box(
        modifier.size(width = 56.dp, height = Touch).clickable(enabled = enabled, role = Role.Switch, onClick = { onChange(!checked) }).semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(width = 40.dp, height = 24.dp).clip(CircleShape).background(track).border(1.dp, if (checked) C.green else C.line2, CircleShape)) {
            Box(Modifier.offset(x = x, y = 2.dp).size(18.dp).clip(CircleShape).background(if (checked) C.ink else C.mut))
        }
    }
}

@Composable
fun Segmented(options: List<Triple<String, String, Color>>, value: String?, onChange: (String) -> Unit, modifier: Modifier = Modifier) {
    Row(modifier.clip(Radius).border(1.dp, C.line2, Radius)) {
        options.forEachIndexed { i, (v, label, color) ->
            val on = v == value
            Box(
                Modifier.weight(1f).heightIn(min = Touch).background(if (on) C.s3 else Color.Transparent).clickable(role = Role.RadioButton) { if (!on) onChange(v) },
                contentAlignment = Alignment.Center,
            ) { Text(label, style = T.small, color = if (on) color else C.mut) }
            if (i < options.lastIndex) Box(Modifier.width(1.dp).height(Touch).background(C.line2))
        }
    }
}

@Composable
fun Field(
    value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier, label: String? = null, help: String? = null, placeholder: String = "",
    password: Boolean = false, keyboard: KeyboardType = KeyboardType.Text, singleLine: Boolean = true, minLines: Int = 1, maxLines: Int = if (singleLine) 1 else 8,
    mono: Boolean = false, ime: ImeAction = ImeAction.Default, onGo: (() -> Unit)? = null, enabled: Boolean = true, autoFocus: Boolean = false,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (label != null) Text(label, style = T.label)
        val focus = remember { androidx.compose.ui.focus.FocusRequester() }
        var focused by remember { mutableStateOf(false) }
        androidx.compose.runtime.LaunchedEffect(autoFocus) { if (autoFocus) runCatching { focus.requestFocus() } }
        BasicTextField(
            value = value, onValueChange = onChange, enabled = enabled, singleLine = singleLine, minLines = minLines, maxLines = maxLines,
            textStyle = (if (mono) T.mono else T.body).copy(color = C.text),
            cursorBrush = SolidColor(C.green),
            visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None,
            keyboardOptions = KeyboardOptions(keyboardType = if (password) KeyboardType.Password else keyboard, imeAction = ime, autoCorrectEnabled = !password && keyboard == KeyboardType.Text),
            keyboardActions = KeyboardActions(onGo = { onGo?.invoke() }, onDone = { onGo?.invoke() }, onSend = { onGo?.invoke() }),
            modifier = Modifier.fillMaxWidth().focusRequester(focus).onFocusChanged { focused = it.isFocused },
            decorationBox = { inner ->
                Box(
                    Modifier.fillMaxWidth().heightIn(min = Touch).clip(Radius).background(C.ink).border(1.dp, if (focused) C.green else C.line2, Radius).padding(horizontal = 12.dp, vertical = 10.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (value.isEmpty() && placeholder.isNotEmpty()) Text(placeholder, style = (if (mono) T.mono else T.body), color = C.faint, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    inner()
                }
            },
        )
        if (help != null) Text(help, style = T.caption)
    }
}

/** The problem to tell the user about right now. Dialogs and sheets cover the app's own message line, so they show it themselves. */
val LocalProblem = compositionLocalOf<String?> { null }

@Composable
private fun ProblemLine(modifier: Modifier = Modifier) {
    LocalProblem.current?.let { Text(it, style = T.small, color = C.red, modifier = modifier) }
}

/** A sheet has a window of its own, with dark system icons unless told otherwise; this app is always dark. */
@Composable
private fun LightBarIcons() {
    val view = LocalView.current
    LaunchedEffect(view) {
        val window = (view.parent as? DialogWindowProvider)?.window ?: return@LaunchedEffect
        WindowCompat.getInsetsController(window, view).apply { isAppearanceLightStatusBars = false; isAppearanceLightNavigationBars = false }
    }
}

/** A bottom sheet in the app's flat look. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun Sheet(onDismiss: () -> Unit, tall: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = tall)
    ModalBottomSheet(
        onDismissRequest = onDismiss, sheetState = state, containerColor = C.s1, contentColor = C.text, tonalElevation = 0.dp,
        shape = RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp), scrimColor = Color(0xB8050706),
        dragHandle = { Box(Modifier.padding(top = 10.dp, bottom = 6.dp).size(width = 36.dp, height = 4.dp).clip(CircleShape).background(C.line2)) },
        modifier = if (tall) Modifier.statusBarsPadding() else Modifier,
    ) {
        LightBarIcons()
        ProblemLine(Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
        Column(Modifier.then(if (tall) Modifier.fillMaxHeight() else Modifier).windowInsetsPadding(WindowInsets.navigationBars), content = content)
    }
}

@Composable
fun DgDialog(title: String, onDismiss: () -> Unit, actions: @Composable RowScope.() -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier.padding(16.dp).widthIn(max = 460.dp).fillMaxWidth().clip(CardShape).background(C.s1).border(1.dp, C.line2, CardShape),
        ) {
            Text(title, style = T.title, modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 6.dp))
            Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(14.dp), content = content)
            ProblemLine(Modifier.padding(start = 20.dp, end = 20.dp, top = 6.dp))
            Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End), content = actions)
        }
    }
}

@Composable
fun ConfirmDialog(title: String, text: String, ok: String, onOk: () -> Unit, onDismiss: () -> Unit, danger: Boolean = true) {
    DgDialog(title, onDismiss, actions = {
        DgButton("Cancel", onDismiss, kind = Kind.Quiet)
        DgButton(ok, { onDismiss(); onOk() }, kind = if (danger) Kind.Danger else Kind.Primary)
    }) { Text(text, style = T.small, color = C.mut) }
}

@Composable
fun PromptDialog(title: String, initial: String, ok: String, onOk: (String) -> Unit, onDismiss: () -> Unit, placeholder: String = "") {
    var v by remember { mutableStateOf(initial) }
    DgDialog(title, onDismiss, actions = {
        DgButton("Cancel", onDismiss, kind = Kind.Quiet)
        DgButton(ok, { onDismiss(); onOk(v.trim()) }, kind = Kind.Primary, enabled = v.isNotBlank())
    }) { Field(v, { v = it }, placeholder = placeholder, autoFocus = true, ime = ImeAction.Done, onGo = { if (v.isNotBlank()) { onDismiss(); onOk(v.trim()) } }) }
}

class MenuItem(val label: String, val icon: ImageVector? = null, val danger: Boolean = false, val onClick: () -> Unit)

@Composable
fun DropMenu(expanded: Boolean, onDismiss: () -> Unit, items: List<MenuItem?>) {
    DropdownMenu(expanded, onDismiss, containerColor = C.s2, tonalElevation = 0.dp, shadowElevation = 0.dp, border = BorderStroke(1.dp, C.line2), shape = RoundedCornerShape(10.dp)) {
        for (it in items) {
            if (it == null) { Box(Modifier.fillMaxWidth().height(1.dp).background(C.line)); continue }
            DropdownMenuItem(
                text = { Text(it.label, style = T.small, color = if (it.danger) C.red else C.text) },
                leadingIcon = it.icon?.let { ic -> { Icon(ic, null, Modifier.size(18.dp), tint = if (it.danger) C.red else C.mut) } },
                onClick = { onDismiss(); it.onClick() },
                modifier = Modifier.heightIn(min = Touch),
            )
        }
    }
}

/** The bar across the top of a screen: a button on the left, a title, buttons on the right. */
@Composable
fun TopBar(title: String, leading: @Composable () -> Unit, modifier: Modifier = Modifier, trailing: @Composable RowScope.() -> Unit = {}) {
    Row(modifier.fillMaxWidth().statusBarsPadding().height(56.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        leading()
        Text(title, style = T.title, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(horizontal = 4.dp))
        trailing()
    }
}

@Composable
fun BackButton(onClick: () -> Unit) = IconBtn(Ic.left, "Back", tint = C.text, onClick = onClick)

@Composable
fun Divider(modifier: Modifier = Modifier) = Box(modifier.fillMaxWidth().height(1.dp).background(C.line))

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) = Text(text, style = T.h2, modifier = modifier.padding(top = 26.dp, bottom = 8.dp))

@Composable
fun Dot(color: Color, size: Dp = 10.dp) = Box(Modifier.size(size).clip(RoundedCornerShape(2.dp)).background(color))

@Composable
fun RoundDot(color: Color, size: Dp = 8.dp) = Box(Modifier.size(size).clip(CircleShape).background(color))

/** A small flat tag such as "new chats". */
@Composable
fun Tag(text: String, color: Color = C.mut) {
    Text(text, style = T.monoSmall, color = color, modifier = Modifier.clip(RoundedCornerShape(4.dp)).border(1.dp, C.line2, RoundedCornerShape(4.dp)).padding(horizontal = 6.dp, vertical = 2.dp))
}

@Composable
fun ErrorLine(text: String, modifier: Modifier = Modifier, action: (@Composable () -> Unit)? = null) {
    Row(modifier.fillMaxWidth().clip(Radius).border(1.dp, C.red.copy(alpha = 0.5f), Radius).padding(12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Ic.warn, null, Modifier.size(18.dp), tint = C.red)
        Text(text, style = T.small, color = C.red, modifier = Modifier.weight(1f))
        action?.invoke()
    }
}

/** A thin bar: how much of something is used. */
@Composable
fun Bar(parts: List<Pair<Float, Color>>, modifier: Modifier = Modifier, height: Dp = 8.dp) {
    Canvas(modifier.fillMaxWidth().height(height).clip(RoundedCornerShape(4.dp)).background(C.s3)) {
        var x = 0f
        for ((share, color) in parts) {
            val w = size.width * share.coerceIn(0f, 1f)
            drawRect(color, androidx.compose.ui.geometry.Offset(x, 0f), androidx.compose.ui.geometry.Size(w.coerceAtMost(size.width - x), size.height))
            x += w
        }
    }
}

/** A row in a list: tap it, or hold it. */
@OptIn(ExperimentalFoundationApi::class)
fun Modifier.tappable(onClick: () -> Unit, onLongClick: (() -> Unit)? = null): Modifier = combinedClickable(onClick = onClick, onLongClick = onLongClick)
