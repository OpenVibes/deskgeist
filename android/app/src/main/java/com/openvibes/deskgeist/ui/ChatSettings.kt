package com.openvibes.deskgeist.ui

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.openvibes.deskgeist.ApiException
import com.openvibes.deskgeist.AppModel
import com.openvibes.deskgeist.ChatState
import com.openvibes.deskgeist.Levels
import com.openvibes.deskgeist.Settings
import kotlinx.coroutines.launch

/** The settings of one chat in a full-height sheet: preset chips on top, then the same form as everywhere. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ChatSettingsSheet(app: AppModel, chat: ChatState, onDismiss: () -> Unit) {
    val model = chat.model
    var own by remember { mutableStateOf<Settings?>(if (model == null || model.cloud) emptyMap() else null) }
    var savePreset by remember { mutableStateOf(false) }
    LaunchedEffect(model?.id) {
        if (model != null && !model.cloud) own = try { app.requireApi().modelDetail(model.id).defaults } catch (_: ApiException) { emptyMap() }
    }
    val page = app.settingsPage
    val levels = remember(page, model, own) { Levels(page.spec, page.settings, model, own.orEmpty()) }
    val draft = rememberDraft(chat.settings, app) { chat.setSettings(it) }

    Sheet(onDismiss, tall = true) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("This chat", style = T.title, modifier = Modifier.weight(1f))
            DgButton("Reset", { draft.reset() }, kind = Kind.Quiet)
            IconBtn(Ic.x, "Close", onClick = onDismiss)
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 32.dp)) {
            Text("Only for this chat. Anything you leave alone follows the model and your defaults.", style = T.meta)
            FlowRow(Modifier.padding(vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                page.presets.forEach { p ->
                    Text(
                        p.name, style = T.small, color = C.text,
                        modifier = Modifier.heightIn(min = Touch).clip(Radius).border(1.dp, C.line2, Radius).clickable { draft.apply(p.settings); app.toast("${p.name} is on for this chat") }.padding(horizontal = 14.dp).wrapContentHeight(Alignment.CenterVertically),
                    )
                }
                IconBtn(Ic.plus, "Save these settings as a preset") {
                    if (draft.values.isEmpty()) app.toast("Change something first, then save it as a preset.") else savePreset = true
                }
            }
            if (own != null) SettingsForm(page.spec, draft, levels::belowChat, cloud = model?.cloud == true, maxCtx = model?.maxCtx, reveal = setOf("load", "behaviour"))
        }
    }
    if (savePreset) PromptDialog("Save as preset", "", "Save", { name ->
        app.scope.launch { try { app.requireApi().createPreset(name, draft.values); app.loadSettings() } catch (e: ApiException) { app.fail(e) } }
    }, { savePreset = false }, placeholder = "Name")
}
