package com.openvibes.deskgeist.ui

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import java.io.File

/** Hands a chat, as a Markdown file, to the share sheet (which also offers "Save to Files"). */
fun shareMarkdown(context: Context, title: String, markdown: String) {
    val name = title.replace(Regex("[^\\p{L}\\p{N} ._-]+"), "").trim().ifEmpty { "chat" }
    val file = File(File(context.cacheDir, "shared").apply { mkdirs() }, "$name.md").apply { writeText(markdown) }
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
    val send = Intent(Intent.ACTION_SEND).setType("text/markdown").putExtra(Intent.EXTRA_STREAM, uri).putExtra(Intent.EXTRA_SUBJECT, title).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    context.startActivity(Intent.createChooser(send, "Save or share").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}
