package com.openvibes.deskgeist.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.openvibes.deskgeist.ApiException
import com.openvibes.deskgeist.AppModel
import com.openvibes.deskgeist.ChatRow
import kotlinx.coroutines.launch

/** Deleted chats, kept for 30 days: put one back, or delete it for good. */
@Composable
fun TrashScreen(app: AppModel, leading: @Composable () -> Unit) {
    val scope = rememberCoroutineScope()
    var rows by remember { mutableStateOf<List<ChatRow>?>(null) }
    var forever by remember { mutableStateOf<ChatRow?>(null) }
    suspend fun load() { try { rows = app.requireApi().chats(trash = true).chats } catch (e: ApiException) { app.fail(e); rows = emptyList() } }
    LaunchedEffect(Unit) { load() }

    Page("Trash", leading) {
        Text("In the trash for 30 days", style = T.meta, modifier = Modifier.padding(bottom = 8.dp))
        val list = rows
        if (list != null && list.isEmpty()) Text("The trash is empty.", style = T.meta, modifier = Modifier.padding(vertical = 12.dp))
        list?.forEach { c ->
            Divider()
            Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(c.title, style = T.strong, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                DgButton("Put back", { scope.launch { try { app.requireApi().restoreChat(c.id); app.loadChats(); load() } catch (e: ApiException) { app.fail(e) } } })
                IconBtn(Ic.trash, "Delete ${c.title} for good", tint = C.red) { forever = c }
            }
        }
        if (!list.isNullOrEmpty()) Divider()
    }
    forever?.let { c ->
        ConfirmDialog("Delete this chat for good?", "“${c.title}” can't be brought back.", "Delete", { scope.launch { try { app.requireApi().deleteChat(c.id, forever = true); load() } catch (e: ApiException) { app.fail(e) } } }, { forever = null })
    }
}
