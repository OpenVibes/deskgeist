package com.openvibes.deskgeist.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.openvibes.deskgeist.AppModel
import com.openvibes.deskgeist.ApiException
import com.openvibes.deskgeist.Below
import com.openvibes.deskgeist.Fmt
import com.openvibes.deskgeist.Levels
import com.openvibes.deskgeist.Settings
import com.openvibes.deskgeist.SpecItem
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

val SettingGroups = linkedMapOf("load" to "Loading the model", "sampling" to "How it picks words", "behaviour" to "How it behaves")
private val Windows = listOf(4096, 8192, 16384, 32768, 65536, 131072)

/** The settings of one level, saved a moment after the last change. */
class SettingsDraft(initial: Settings, private val app: AppModel, private val save: suspend (Settings) -> Unit) {
    var values by mutableStateOf(initial)
        private set
    private var job: Job? = null

    fun change(next: Settings) {
        values = next
        job?.cancel()
        job = app.scope.launch {
            delay(450)
            try { save(next) } catch (e: ApiException) { app.fail(e) }
        }
    }

    fun set(key: String, v: Any?) = change(if (v == null || v == "" || (v is List<*> && v.isEmpty())) values - key else values + (key to v))
    fun reset() = change(emptyMap())
    fun apply(preset: Settings) = change(values + preset.filterValues { it != null })
}

@Composable
fun rememberDraft(initial: Settings, app: AppModel, save: suspend (Settings) -> Unit): SettingsDraft = remember { SettingsDraft(initial, app, save) }

/** Fields built from the server's `spec`, so a new setting on the server appears here by itself. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsForm(spec: List<SpecItem>, draft: SettingsDraft, below: (String) -> Below, cloud: Boolean = false, maxCtx: Int? = null, reveal: Set<String>? = null, modifier: Modifier = Modifier) {
    Column(modifier) {
        for ((group, title) in SettingGroups) {
            val items = spec.filter { it.group == group && !(cloud && it.localOnly) }
            if (items.isEmpty()) continue
            var open by remember(group) { mutableStateOf(reveal == null || group in reveal) }
            Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable { open = !open }, verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = T.strong, modifier = Modifier.weight(1f))
                Icon(Ic.right, null, Modifier.size(14.dp).rotate(if (open) 90f else 0f), tint = C.faint)
            }
            AnimatedVisibility(open) {
                Column {
                    for (s in items) SettingRow(s, draft, below(s.key), maxCtx)
                }
            }
            Divider()
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SettingRow(s: SpecItem, draft: SettingsDraft, base: Below, maxCtx: Int?) {
    val mine = draft.values[s.key]
    val eff = mine ?: base.value
    Column(Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.weight(1f), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(s.label, style = T.label, modifier = Modifier.weight(1f, fill = false))
                if (!s.unit.isNullOrEmpty() && s.key != "ctx") Text(s.unit, style = T.caption)
            }
            when {
                mine != null -> Row(
                    Modifier.heightIn(min = Touch).clip(Radius).clickable { draft.set(s.key, null) }.padding(horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) { Icon(Ic.undo, null, Modifier.size(13.dp), tint = C.green); Text("reset", style = T.caption, color = C.green) }
                s.type != "text" && s.type != "list" -> Text(base.from, style = T.caption)
            }
            if (s.type == "bool") DgSwitch(eff == true, { draft.set(s.key, it) }, s.label)
        }
        when (s.type) {
            "enum" -> EnumPicker(s, eff as? String, onPick = { draft.set(s.key, it) })
            "text" -> Field(
                (mine as? String).orEmpty(), { draft.set(s.key, it) }, singleLine = false, minLines = 3, maxLines = 10,
                placeholder = if (base.value != null) "Also sent, ${base.from}: ${base.value}" else "For example: I'm a developer in India. Keep answers short.",
            )
            "list" -> Field(((mine as? List<*>)?.joinToString("\n")).orEmpty(), { t -> draft.set(s.key, t.split("\n").filter { it.isNotEmpty() }) }, singleLine = false, minLines = 2, maxLines = 8, placeholder = "One per line")
            "int", "float" -> NumberRow(s, mine, base, draft, maxCtx)
        }
        if (s.help.isNotEmpty()) Text(s.help, style = T.caption, modifier = Modifier.padding(end = if (s.type == "bool") 56.dp else 0.dp))
    }
}

@Composable
private fun EnumPicker(s: SpecItem, current: String?, onPick: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        Row(
            Modifier.fillMaxWidth().heightIn(min = Touch).clip(Radius).background(C.ink).border(1.dp, C.line2, Radius).clickable { open = true }.padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(s.options.firstOrNull { it.value == current }?.label ?: current.orEmpty(), style = T.body, modifier = Modifier.weight(1f))
            Icon(Ic.down, null, Modifier.size(14.dp), tint = C.mut)
        }
        DropMenu(open, { open = false }, s.options.map { o -> MenuItem(o.label, if (o.value == current) Ic.check else null) { onPick(o.value) } })
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NumberRow(s: SpecItem, mine: Any?, base: Below, draft: SettingsDraft, maxCtx: Int?) {
    val min = s.min ?: 0.0
    val max = if (s.key == "ctx" && maxCtx != null) minOf(s.max ?: Double.MAX_VALUE, maxCtx.toDouble()) else s.max ?: Double.MAX_VALUE
    val eff = ((mine ?: base.value) as? Number)?.toDouble()
    fun commit(v: Double?) {
        if (v == null) { draft.set(s.key, null); return }
        val c = v.coerceIn(min, max)
        draft.set(s.key, if (s.type == "int") Math.round(c).toInt() else c)
    }
    if (s.key == "ctx") FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (w in Windows.filter { it <= max }) {
            val on = eff?.toInt() == w
            Text(
                Fmt.tokens(w), style = T.mono.copy(color = if (on) C.green else C.mut),
                modifier = Modifier.heightIn(min = Touch).clip(Radius).border(1.dp, if (on) C.green else C.line2, Radius).clickable { commit(w.toDouble()) }.padding(horizontal = 14.dp).wrapContentHeight(Alignment.CenterVertically),
            )
        }
    }
    NumberField(s, mine, Levels.show(s, base.value), ::commit)
    if (s.key != "ctx" && (max - min) <= 5000 && s.max != null) {
        val set = mine != null
        Slider(
            value = (eff ?: min).coerceIn(min, max).toFloat(), onValueChange = { commit(if (s.type == "int") Math.round(it.toDouble()).toDouble() else it.toDouble()) },
            valueRange = min.toFloat()..max.toFloat(), modifier = Modifier.alpha(if (set) 1f else 0.5f),
            colors = SliderDefaults.colors(thumbColor = C.bone, activeTrackColor = C.green, inactiveTrackColor = C.s3, activeTickColor = Color.Transparent, inactiveTickColor = Color.Transparent),
        )
    }
}

/** A number typed in; it is applied when the field loses focus, so half-typed numbers aren't clamped on the way. */
@Composable
private fun NumberField(s: SpecItem, mine: Any?, placeholder: String, commit: (Double?) -> Unit) {
    fun text(v: Any?) = (v as? Number)?.let { if (s.type == "int") it.toLong().toString() else it.toString().removeSuffix(".0") }.orEmpty()
    var t by remember(mine) { mutableStateOf(text(mine)) }
    Field(
        t, { t = it }, placeholder = placeholder, keyboard = if (s.type == "int") KeyboardType.Number else KeyboardType.Decimal, mono = true,
        modifier = Modifier.width(180.dp).onFocusChanged { if (!it.isFocused && t != text(mine)) commit(t.toDoubleOrNull()) },
        onGo = { if (t != text(mine)) commit(t.toDoubleOrNull()) },
    )
}
