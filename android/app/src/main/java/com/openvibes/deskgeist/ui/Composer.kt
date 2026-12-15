package com.openvibes.deskgeist.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.clickable
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.openvibes.deskgeist.AppModel
import com.openvibes.deskgeist.Attachment
import com.openvibes.deskgeist.ChatState
import com.openvibes.deskgeist.Sheet
import java.io.File

/** The box you write in. In a new chat it is the desk the ghost lives under (green border). */
@Composable
fun Composer(app: AppModel, chat: ChatState, desk: Boolean, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var attachMenu by remember { mutableStateOf(false) }
    var cameraUri by remember { mutableStateOf<Uri?>(null) }
    val photos = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) { chat.attach(it) }
    val files = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { chat.attach(it) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok -> if (ok) cameraUri?.let { chat.attach(listOf(it)) } }

    val model = chat.model
    val apps = app.usableApps
    val active = chat.activeApps()
    val tools = model == null || model.canUseTools
    val n = apps.count { it.id in active }
    val canSend = !chat.uploading && (chat.text.isNotBlank() || chat.attachments.isNotEmpty())

    Column(
        modifier.fillMaxWidth().clip(CardShape).background(C.s1).border(if (desk) 2.dp else 1.dp, if (desk) C.green else C.line2, CardShape).padding(horizontal = 10.dp, vertical = 8.dp),
    ) {
        if (chat.attachments.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()).padding(bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            chat.attachments.forEach { AttachmentChip(it) { chat.removeAttachment(it) } }
        }
        BasicTextField(
            value = chat.text, onValueChange = { chat.text = it }, minLines = 1, maxLines = 8,
            textStyle = T.body.copy(color = C.text), cursorBrush = SolidColor(C.green),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 6.dp).semantics { contentDescription = "Message" },
            decorationBox = { inner ->
                Box { if (chat.text.isEmpty()) Text("Write to the ghost…", style = T.body, color = C.faint); inner() }
            },
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box {
                IconBtn(Ic.clip, "Add files or pictures") { attachMenu = true }
                DropMenu(attachMenu, { attachMenu = false }, listOf(
                    MenuItem("Photo", Ic.image) { photos.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                    MenuItem("Camera", Ic.camera) {
                        val f = File(File(context.cacheDir, "shared").apply { mkdirs() }, "camera-${System.currentTimeMillis()}.jpg")
                        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", f)
                        cameraUri = uri
                        camera.launch(uri)
                    },
                    MenuItem("Files", Ic.file) { files.launch(arrayOf("*/*")) },
                ))
            }
            Chip(
                Ic.plug, if (apps.isEmpty()) "Apps" else if (!tools) "No tools" else if (n == 1) apps.first { it.id in active }.name else if (n == 0) "No apps" else "$n apps",
                on = n > 0 && tools, description = if (tools) "Apps it may use" else "This model can't use apps",
            ) { app.sheet = Sheet.Apps }
            if (model?.canThink == true) IconBtn(Ic.brain, "Think before answering: slower, better at hard questions", tint = if (chat.think) C.green else C.mut) { chat.setThink(!chat.think) }
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                Row(
                    Modifier.heightIn(min = Touch).clip(Radius).clickable { app.sheet = Sheet.ModelPicker }.padding(horizontal = 8.dp).semantics { contentDescription = "Model" },
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    RoundDot(tintColor(model?.tint ?: app.tint(chat.modelId)), 9.dp)
                    Text(model?.name ?: chat.modelId?.let(app::nameOf) ?: "Pick a model", style = T.mono.copy(fontSize = 13.sp), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 150.dp))
                    if (model?.cloud == true) Icon(Ic.cloud, "Leaves your machine", Modifier.size(14.dp), tint = C.mut)
                    Icon(Ic.down, null, Modifier.size(12.dp), tint = C.faint)
                }
            }
            if (chat.running) SendButton(Ic.stop, "Stop", true) { chat.stop() }
            else SendButton(Ic.send, "Send", canSend) { chat.send() }
        }
    }
}

@Composable
private fun Chip(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, on: Boolean, description: String, onClick: () -> Unit) {
    Row(
        Modifier.heightIn(min = Touch).clip(Radius).clickable(onClick = onClick).padding(horizontal = 8.dp).semantics { contentDescription = description },
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(icon, null, Modifier.size(16.dp), tint = if (on) C.green else C.mut)
        Text(label, style = T.small, color = if (on) C.green else C.mut, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 90.dp))
    }
}

@Composable
private fun SendButton(icon: androidx.compose.ui.graphics.vector.ImageVector, description: String, enabled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.size(Touch).padding(2.dp).clip(CircleShape).background(if (enabled) C.bone else C.s3).clickable(enabled = enabled, onClick = onClick).semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) { Icon(icon, null, Modifier.size(20.dp), tint = if (enabled) C.ink else C.faint) }
}

@Composable
private fun AttachmentChip(a: Attachment, onRemove: () -> Unit) {
    Row(
        Modifier.height(40.dp).clip(Radius).background(C.s2).padding(start = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (a.isImage) LocalPicture(a.uri, side = 32.dp) else Box(Modifier.size(32.dp), contentAlignment = Alignment.Center) { Icon(Ic.file, null, Modifier.size(16.dp), tint = C.mut) }
        Column(Modifier.widthIn(max = 150.dp)) {
            Text(a.name, style = T.small.copy(fontSize = 13.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (a.uploading) Box(Modifier.fillMaxWidth().height(2.dp).background(C.s3)) { Box(Modifier.fillMaxWidth(a.progress.coerceIn(0.02f, 1f)).height(2.dp).background(C.green)) }
        }
        IconBtn(Ic.x, "Remove ${a.name}", size = 14.dp, onClick = onRemove)
    }
}
