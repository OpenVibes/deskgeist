package com.openvibes.deskgeist

sealed interface Inline {
    data class Text(val s: String) : Inline
    data class Bold(val c: List<Inline>) : Inline
    data class Italic(val c: List<Inline>) : Inline
    data class Strike(val c: List<Inline>) : Inline
    data class Code(val s: String) : Inline
    data class Link(val c: List<Inline>, val url: String) : Inline
    /** Maths, already turned into readable text. */
    data class Math(val s: String) : Inline
    data object Break : Inline
}

enum class Align { Start, Center, End }

sealed interface Block {
    /** The source text of this block; an unchanged `raw` means the block can be reused (see [Markdown.update]). */
    val raw: String
}

data class Para(override val raw: String, val inl: List<Inline>) : Block
data class Heading(override val raw: String, val level: Int, val inl: List<Inline>) : Block
data class CodeBlock(override val raw: String, val lang: String, val code: String, val closed: Boolean) : Block
data class Quote(override val raw: String, val blocks: List<Block>) : Block
data class ListItem(val task: Boolean?, val blocks: List<Block>)
data class MdList(override val raw: String, val ordered: Boolean, val start: Int, val items: List<ListItem>) : Block
data class MdTable(override val raw: String, val header: List<List<Inline>>, val aligns: List<Align>, val rows: List<List<List<Inline>>>) : Block
data class Rule(override val raw: String) : Block
data class MathBlock(override val raw: String, val text: String) : Block

/** Markdown for chat answers, to a small tree the UI draws. Parsing is forgiving: half-written Markdown stays text. */
object Markdown {
    fun parse(text: String): List<Block> = chunks(text).map(::block)

    /** Parse again after the text grew: blocks whose source didn't change are kept as the very same objects. */
    fun update(previous: List<Block>, text: String): List<Block> =
        chunks(text).mapIndexed { i, raw -> previous.getOrNull(i)?.takeIf { it.raw == raw } ?: block(raw) }

    // ---------------------------------------------------------------- splitting into blocks

    private val fenceRe = Regex("^ {0,3}(`{3,}|~{3,})(.*)$")
    private val headingRe = Regex("^ {0,3}(#{1,6})(?: +(.*?))?(?: +#+)? *$")
    private val ruleRe = Regex("^ {0,3}([-*_])( *\\1){2,} *$")
    private val bulletRe = Regex("^( *)([-*+]) +(.*)$")
    private val orderedRe = Regex("^( *)(\\d{1,9})[.)] +(.*)$")
    private val delimRe = Regex("^ *\\|? *:?-{1,}:? *(\\| *:?-{1,}:? *)*\\|? *$")

    private fun isFence(l: String) = fenceRe.matches(l) && !(l.trim().startsWith("`") && l.trim().drop(3).contains('`'))
    private fun isItem(l: String) = bulletRe.matches(l) || orderedRe.matches(l)
    private fun isTableStart(lines: List<String>, i: Int) = lines[i].contains('|') && i + 1 < lines.size && lines[i + 1].contains('-') && delimRe.matches(lines[i + 1]) && lines[i + 1].trim() != "-"
    private fun mathOpen(l: String): String? = l.trim().let { if (it.startsWith("$$")) "$$" else if (it.startsWith("\\[")) "\\]" else null }

    private fun startsBlock(lines: List<String>, i: Int): Boolean {
        val l = lines[i]
        return isFence(l) || headingRe.matches(l) || ruleRe.matches(l) || l.trimStart().startsWith(">") || bulletRe.matches(l) ||
            (orderedRe.matchEntire(l)?.groupValues?.get(2) == "1") || isTableStart(lines, i) || mathClosing(lines, i) != null
    }

    /** The line where a `$$ … $$` or `\[ … \]` block that starts at line `i` ends, if it does. */
    private fun mathClosing(lines: List<String>, i: Int): Int? {
        val closer = mathOpen(lines[i]) ?: return null
        val first = lines[i].trim()
        val open = if (closer == "$$") "$$" else "\\["
        if (first.length >= open.length + closer.length && first.endsWith(closer) && first.length > open.length) return i
        for (j in i + 1 until lines.size) if (lines[j].contains(closer)) return if (lines[j].trim().endsWith(closer)) j else null
        return null
    }

    fun chunks(text: String): List<String> {
        val lines = text.replace("\r\n", "\n").split('\n')
        val out = mutableListOf<String>()
        var i = 0
        fun take(to: Int) { out.add(lines.subList(i, to + 1).joinToString("\n")); i = to + 1 }
        while (i < lines.size) {
            val l = lines[i]
            if (l.isBlank()) { i++; continue }
            val fence = if (isFence(l)) fenceRe.find(l) else null
            if (fence != null) {
                val mark = fence.groupValues[1]
                var j = i + 1
                while (j < lines.size && !(lines[j].trim().startsWith(mark) && lines[j].trim().all { it == mark[0] })) j++
                take(minOf(j, lines.size - 1))
                continue
            }
            val mathEnd = mathClosing(lines, i)
            if (mathEnd != null) { take(mathEnd); continue }
            if (headingRe.matches(l) || ruleRe.matches(l) && !isItem(l)) { take(i); continue }
            if (isTableStart(lines, i)) {
                var j = i + 2
                while (j < lines.size && lines[j].isNotBlank() && lines[j].contains('|')) j++
                take(j - 1)
                continue
            }
            if (l.trimStart().startsWith(">")) {
                var j = i
                while (j + 1 < lines.size && lines[j + 1].trimStart().startsWith(">")) j++
                take(j)
                continue
            }
            if (isItem(l)) { take(listEnd(lines, i)); continue }
            var j = i
            while (j + 1 < lines.size && lines[j + 1].isNotBlank() && !startsBlock(lines, j + 1)) j++
            take(j)
        }
        return out
    }

    private fun listEnd(lines: List<String>, from: Int): Int {
        var j = from
        while (j + 1 < lines.size) {
            val n = lines[j + 1]
            if (n.isBlank()) {
                var k = j + 2
                while (k < lines.size && lines[k].isBlank()) k++
                if (k < lines.size && (lines[k].startsWith(" ") || isItem(lines[k]))) { j = k - 1; continue }
                break
            }
            if (!n.startsWith(" ") && !isItem(n) && startsBlock(lines, j + 1)) break
            j++
        }
        return j
    }

    // ---------------------------------------------------------------- one block

    private fun block(raw: String): Block {
        val lines = raw.split('\n')
        val first = lines[0]
        fenceRe.find(first)?.takeIf { isFence(first) }?.let { m ->
            val mark = m.groupValues[1]
            val lang = m.groupValues[2].trim().split(Regex("\\s+"))[0]
            val last = lines.last().trim()
            val closed = lines.size > 1 && last.startsWith(mark) && last.all { it == mark[0] }
            val body = lines.subList(1, if (closed) lines.size - 1 else lines.size).joinToString("\n")
            return CodeBlock(raw, lang, body, closed)
        }
        mathOpen(first)?.let { closer ->
            val t = raw.trim()
            val open = if (closer == "$$") "$$" else "\\["
            if (t.length > open.length + closer.length && t.endsWith(closer)) {
                return MathBlock(raw, Tex.convert(t.removePrefix(open).removeSuffix(closer).trim()))
            }
        }
        headingRe.find(first)?.let { m -> return Heading(raw, m.groupValues[1].length, inline(m.groupValues[2])) }
        if (ruleRe.matches(first) && !isItem(first)) return Rule(raw)
        if (lines.size >= 2 && first.contains('|') && delimRe.matches(lines[1]) && lines[1].contains('-')) return table(raw, lines)
        if (first.trimStart().startsWith(">")) {
            return Quote(raw, parse(lines.joinToString("\n") { it.trimStart().removePrefix(">").removePrefix(" ") }))
        }
        if (isItem(first)) return list(raw, lines)
        return Para(raw, inline(lines.joinToString("\n") { it.trim() }))
    }

    private fun cells(line: String): List<String> {
        var t = line.trim()
        if (t.startsWith("|")) t = t.drop(1)
        if (t.endsWith("|") && !t.endsWith("\\|")) t = t.dropLast(1)
        val out = mutableListOf<String>()
        val sb = StringBuilder()
        var i = 0
        var tick = false
        while (i < t.length) {
            val c = t[i]
            when {
                c == '\\' && i + 1 < t.length && t[i + 1] == '|' -> { sb.append('|'); i++ }
                c == '`' -> { tick = !tick; sb.append(c) }
                c == '|' && !tick -> { out.add(sb.toString().trim()); sb.clear() }
                else -> sb.append(c)
            }
            i++
        }
        out.add(sb.toString().trim())
        return out
    }

    private fun table(raw: String, lines: List<String>): MdTable {
        val head = cells(lines[0])
        val aligns = cells(lines[1]).map { d ->
            when {
                d.startsWith(":") && d.endsWith(":") -> Align.Center
                d.endsWith(":") -> Align.End
                else -> Align.Start
            }
        }
        val rows = lines.drop(2).map { l -> List(head.size) { cells(l).getOrNull(it).orEmpty() }.map(::inline) }
        return MdTable(raw, head.map(::inline), List(head.size) { aligns.getOrElse(it) { Align.Start } }, rows)
    }

    private fun list(raw: String, lines: List<String>): MdList {
        val ordered = orderedRe.matches(lines[0])
        val baseIndent = (if (ordered) orderedRe else bulletRe).find(lines[0])!!.groupValues[1].length
        val start = if (ordered) orderedRe.find(lines[0])!!.groupValues[2].toIntOrNull() ?: 1 else 1
        val items = mutableListOf<MutableList<String>>()
        val widths = mutableListOf<Int>()
        for (l in lines) {
            val m = bulletRe.find(l) ?: orderedRe.find(l)
            if (m != null && m.groupValues[1].length <= baseIndent + 1) {
                val markerEnd = l.length - m.groupValues[3].length
                items.add(mutableListOf(m.groupValues[3]))
                widths.add(markerEnd)
            } else if (items.isNotEmpty()) {
                val strip = minOf(l.length - l.trimStart().length, widths.last())
                items.last().add(l.drop(strip))
            }
        }
        return MdList(raw, ordered, start, items.map { item ->
            var text = item.joinToString("\n")
            var task: Boolean? = null
            Regex("^\\[([ xX])] +").find(text)?.let { task = it.groupValues[1] != " "; text = text.substring(it.value.length) }
            ListItem(task, parse(text))
        })
    }

    // ---------------------------------------------------------------- inline

    private val inlineDollar = Regex("^\\$(?![\\s\\d,.]*\\s)([^$\\n]*[^$\\s\\\\])\\$(?![\\d\\w])")
    private val doubleDollar = Regex("^\\$\\$([^$]+?)\\$\\$")
    private val parenMath = Regex("^\\\\\\(([\\s\\S]+?)\\\\\\)")
    private val bracketMath = Regex("^\\\\\\[([\\s\\S]+?)\\\\]")
    private val urlRe = Regex("^https?://[^\\s<>\\]]+")
    private val punct = "\\`*_{}[]()#+-.!|~<>$\"'/:;,=?@^%&"

    fun inline(src: String): List<Inline> {
        val out = mutableListOf<Inline>()
        val sb = StringBuilder()
        fun flush() { if (sb.isNotEmpty()) { out.add(Inline.Text(sb.toString())); sb.clear() } }
        var i = 0
        while (i < src.length) {
            val c = src[i]
            val rest = src.substring(i)
            when {
                c == '\n' -> { flush(); out.add(Inline.Break); i++ }
                c == '\\' && rest.length > 1 && (rest[1] == '(' || rest[1] == '[') -> {
                    val m = (if (rest[1] == '(') parenMath else bracketMath).find(rest)
                    if (m != null) { flush(); out.add(Inline.Math(Tex.convert(m.groupValues[1].trim()))); i += m.value.length }
                    else { sb.append(rest[1]); i += 2 }
                }
                c == '\\' && rest.length > 1 && rest[1] in punct -> { sb.append(rest[1]); i += 2 }
                c == '$' -> {
                    val m = doubleDollar.find(rest) ?: inlineDollar.find(rest)
                    if (m != null) { flush(); out.add(Inline.Math(Tex.convert(m.groupValues[1].trim()))); i += m.value.length }
                    else { sb.append(c); i++ }
                }
                c == '`' -> {
                    val n = rest.takeWhile { it == '`' }.length
                    val close = rest.indexOf("`".repeat(n), n).takeIf { it > 0 }
                    if (close != null) {
                        flush()
                        out.add(Inline.Code(rest.substring(n, close).let { if (it.length > 1 && it.startsWith(" ") && it.endsWith(" ")) it.trim(' ') else it }))
                        i += close + n
                    } else { sb.append(rest.take(n)); i += n }
                }
                c == '!' && rest.startsWith("![") && link(rest.substring(1)) != null -> {
                    val (label, url, used) = link(rest.substring(1))!!
                    flush()
                    out.add(Inline.Link(listOf(Inline.Text(label.ifBlank { "picture" })), url))
                    i += used + 1
                }
                c == '[' && link(rest) != null -> {
                    val (label, url, used) = link(rest)!!
                    flush(); out.add(Inline.Link(inline(label), url)); i += used
                }
                c == '<' && Regex("^<(https?://[^>\\s]+)>").find(rest) != null -> {
                    val u = Regex("^<(https?://[^>\\s]+)>").find(rest)!!
                    flush(); out.add(Inline.Link(listOf(Inline.Text(u.groupValues[1])), u.groupValues[1])); i += u.value.length
                }
                c == 'h' && (i == 0 || !src[i - 1].isLetterOrDigit()) && urlRe.find(rest) != null -> {
                    val u = urlRe.find(rest)!!.value.trimEnd('.', ',', ';', ':', ')', '!', '?', '*', '_')
                    flush(); out.add(Inline.Link(listOf(Inline.Text(u)), u)); i += u.length
                }
                (c == '*' || c == '_' || c == '~') && emphasis(rest, c, if (i > 0) src[i - 1] else ' ') != null -> {
                    val (node, used) = emphasis(rest, c, if (i > 0) src[i - 1] else ' ')!!
                    flush(); out.add(node); i += used
                }
                else -> { sb.append(c); i++ }
            }
        }
        flush()
        return out
    }

    private data class Found<T>(val a: String, val b: String, val used: Int)

    private fun link(rest: String): Found<Unit>? {
        if (!rest.startsWith("[")) return null
        var depth = 0
        var j = 0
        while (j < rest.length) {
            when (rest[j]) { '[' -> depth++; ']' -> { depth--; if (depth == 0) break } }
            j++
        }
        if (j >= rest.length || j + 1 >= rest.length || rest[j + 1] != '(') return null
        val end = rest.indexOf(')', j + 2)
        if (end < 0) return null
        val url = rest.substring(j + 2, end).trim().substringBefore(' ').trim('<', '>')
        return Found(rest.substring(1, j), url, end + 1)
    }

    private fun emphasis(rest: String, c: Char, prev: Char): Pair<Inline, Int>? {
        val double = rest.startsWith("$c$c")
        val n = if (double) 2 else 1
        if (c == '~' && !double) return null
        if (rest.length <= n || rest[n].isWhitespace()) return null
        if (c == '_' && prev.isLetterOrDigit()) return null
        val mark = c.toString().repeat(n)
        var j = n
        while (true) {
            j = rest.indexOf(mark, j)
            if (j < 0) return null
            if (j == n) { j += n; continue }
            val before = rest[j - 1]
            val after = rest.getOrNull(j + n)
            val tripled = !double && after == c
            val ok = !before.isWhitespace() && !tripled && !(c == '_' && after?.isLetterOrDigit() == true) && !(n == 1 && before == c)
            if (ok) break
            j += if (tripled) n + 1 else n
        }
        val inner = inline(rest.substring(n, j))
        val node: Inline = when {
            c == '~' -> Inline.Strike(inner)
            double -> Inline.Bold(inner)
            else -> Inline.Italic(inner)
        }
        return node to j + n
    }
}
