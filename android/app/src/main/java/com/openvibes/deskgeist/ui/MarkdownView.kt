package com.openvibes.deskgeist.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.openvibes.deskgeist.Align
import com.openvibes.deskgeist.Block
import com.openvibes.deskgeist.CodeBlock
import com.openvibes.deskgeist.Heading
import com.openvibes.deskgeist.Highlight
import com.openvibes.deskgeist.Inline
import com.openvibes.deskgeist.Markdown
import com.openvibes.deskgeist.MathBlock
import com.openvibes.deskgeist.MdList
import com.openvibes.deskgeist.MdTable
import com.openvibes.deskgeist.Para
import com.openvibes.deskgeist.Quote
import com.openvibes.deskgeist.Rule
import com.openvibes.deskgeist.Tok
import kotlinx.coroutines.delay

fun copyText(context: Context, text: String) {
    context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Deskgeist", text))
}

fun openLink(context: Context, url: String) {
    if (!Regex("^(https?|mailto):", RegexOption.IGNORE_CASE).containsMatchIn(url)) return
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: Exception) { }
}

private val strongColor = Color(0xFFF6F8F3)

private fun inlineText(inl: List<Inline>, open: (String) -> Unit): AnnotatedString = buildAnnotatedString { addInline(inl, open) }

private fun AnnotatedString.Builder.addInline(inl: List<Inline>, open: (String) -> Unit) {
    for (n in inl) when (n) {
        is Inline.Text -> append(n.s)
        is Inline.Break -> append("\n")
        is Inline.Math -> append(n.s)
        is Inline.Bold -> withStyle(SpanStyle(fontWeight = FontWeight.SemiBold, color = strongColor)) { addInline(n.c, open) }
        is Inline.Italic -> withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { addInline(n.c, open) }
        is Inline.Strike -> withStyle(SpanStyle(textDecoration = TextDecoration.LineThrough)) { addInline(n.c, open) }
        is Inline.Code -> withStyle(SpanStyle(fontFamily = Mono, fontSize = 14.4.sp, background = C.s2)) { append(n.s) }
        is Inline.Link -> withLink(
            LinkAnnotation.Clickable(n.url, TextLinkStyles(SpanStyle(color = C.bone, textDecoration = TextDecoration.Underline))) { open(n.url) },
        ) { addInline(n.c, open) }
    }
}

/** Markdown text of an answer. When the text grows, only the block that changed is parsed and drawn again. */
@Composable
fun MarkdownText(text: String, modifier: Modifier = Modifier) {
    val holder = remember { arrayOfNulls<List<Block>>(1) }
    val blocks = remember(text) { Markdown.update(holder[0].orEmpty(), text).also { holder[0] = it } }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        blocks.forEachIndexed { i, b -> androidx.compose.runtime.key(i) { BlockView(b) } }
    }
}

@Composable
private fun BlockView(b: Block) {
    val context = LocalContext.current
    val open = remember { { url: String -> openLink(context, url) } }
    when (b) {
        is Para -> Text(remember(b) { inlineText(b.inl, open) }, style = T.body.copy(lineHeight = 26.sp))
        is Heading -> {
            val size = when (b.level) { 1 -> 22.sp; 2 -> 18.sp; else -> 16.sp }
            Text(remember(b) { inlineText(b.inl, open) }, style = T.title.copy(fontSize = size, lineHeight = size * 1.3f), modifier = Modifier.padding(top = 6.dp))
        }
        is CodeBlock -> CodeView(b)
        is Quote -> Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
            Box(Modifier.width(2.dp).fillMaxHeight().background(C.line2))
            Column(Modifier.padding(start = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                b.blocks.forEachIndexed { i, x -> androidx.compose.runtime.key(i) { androidx.compose.runtime.CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides C.mut) { BlockView(x) } } }
            }
        }
        is MdList -> Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            b.items.forEachIndexed { i, item ->
                Row {
                    val marker = when {
                        item.task != null -> if (item.task) "☑" else "☐"
                        b.ordered -> "${b.start + i}."
                        else -> "•"
                    }
                    Text(marker, style = T.body, color = if (item.task == true) C.green else C.faint, modifier = Modifier.width(if (b.ordered) 30.dp else 22.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        item.blocks.forEachIndexed { j, x -> androidx.compose.runtime.key(j) { BlockView(x) } }
                    }
                }
            }
        }
        is MdTable -> TableView(b, open)
        is Rule -> Divider(Modifier.padding(vertical = 6.dp))
        is MathBlock -> Text(b.text, style = T.body.copy(fontSize = 17.sp), modifier = Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 4.dp))
    }
}

@Composable
private fun TableView(t: MdTable, open: (String) -> Unit) {
    val cols = t.header.size
    Layout(
        modifier = Modifier.horizontalScroll(rememberScrollState()),
        content = {
            t.header.forEachIndexed { c, head -> Cell(inlineText(head, open), header = true, align = t.aligns[c]) }
            t.rows.forEach { row -> for (c in 0 until cols) Cell(inlineText(row.getOrElse(c) { emptyList() }, open), header = false, align = t.aligns[c]) }
            repeat(t.rows.size + 1) { Divider() }
        },
    ) { parts, _ ->
        // Columns are as wide as their longest cell, up to a limit; longer text wraps, and a row is as tall as its tallest cell.
        val rows = t.rows.size + 1
        val gap = 18.dp.roundToPx()
        val most = 240.dp.roundToPx()
        val cells = parts.subList(0, rows * cols)
        val widths = IntArray(cols) { c -> (0 until rows).maxOf { r -> cells[r * cols + c].maxIntrinsicWidth(Constraints.Infinity) }.coerceIn(1, most) }
        val placed = cells.mapIndexed { i, m -> m.measure(Constraints.fixedWidth(widths[i % cols])) }
        val heights = IntArray(rows) { r -> (0 until cols).maxOf { c -> placed[r * cols + c].height } }
        val width = widths.sum() + gap * (cols - 1)
        val lines = parts.subList(rows * cols, parts.size).map { it.measure(Constraints.fixedWidth(width)) }
        layout(width, heights.sum() + lines.sumOf { it.height }) {
            var y = 0
            for (r in 0 until rows) {
                var x = 0
                for (c in 0 until cols) { placed[r * cols + c].place(x, y); x += widths[c] + gap }
                y += heights[r]
                lines[r].place(0, y)
                y += lines[r].height
            }
        }
    }
}

@Composable
private fun Cell(text: AnnotatedString, header: Boolean, align: Align) {
    Text(
        text, textAlign = when (align) { Align.Start -> TextAlign.Start; Align.Center -> TextAlign.Center; Align.End -> TextAlign.End },
        style = if (header) T.small.copy(fontSize = 13.sp, color = C.mut, fontWeight = FontWeight.Medium) else T.small,
        modifier = Modifier.padding(vertical = 7.dp),
    )
}

private fun colorOf(kind: Tok): Color = when (kind) {
    Tok.Keyword -> Color(0xFFE7B7A0)
    Tok.Str -> Color(0xFFA9D8A0)
    Tok.Comment -> C.faint
    Tok.Num -> Color(0xFFE9CE8D)
    Tok.Func -> Color(0xFFA8C9E0)
    Tok.Plain -> C.text
}

@Composable
private fun CodeView(b: CodeBlock) {
    val context = LocalContext.current
    var copied by remember { mutableStateOf(false) }
    LaunchedEffect(copied) { if (copied) { delay(1500); copied = false } }
    val styled = remember(b.code, b.lang) {
        buildAnnotatedString {
            append(b.code)
            for (s in Highlight.spans(b.code, b.lang)) addStyle(SpanStyle(color = colorOf(s.kind)), s.start, s.end)
        }
    }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(C.code).border(1.dp, C.line, RoundedCornerShape(8.dp))) {
        Row(Modifier.fillMaxWidth().padding(start = 13.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(b.lang.ifEmpty { "text" }, style = T.monoSmall, modifier = Modifier.weight(1f))
            Row(
                Modifier.heightIn(min = 44.dp).clip(RoundedCornerShape(5.dp)).clickable { copyText(context, b.code); copied = true }.padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(if (copied) Ic.check else Ic.copy, null, Modifier.size(14.dp), tint = if (copied) C.green else C.mut)
                Text(if (copied) "Copied" else "Copy", style = T.meta.copy(fontSize = 12.sp))
            }
        }
        Divider()
        Text(styled, style = T.mono.copy(fontSize = 13.sp, lineHeight = 21.sp), softWrap = false, modifier = Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 12.dp))
    }
}
