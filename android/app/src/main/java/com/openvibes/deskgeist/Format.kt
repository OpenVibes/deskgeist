package com.openvibes.deskgeist

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale

/** Number and time wording shared with the web app (js/ui.js), so both say the same thing. */
object Fmt {
    fun secs(ms: Long): String = when {
        ms < 950 -> "${maxOf(1L, Math.round(ms / 100.0)) / 10.0} s"
        ms < 60_000 -> {
            val s = String.format(Locale.US, if (ms < 9950) "%.1f" else "%.0f", ms / 1000.0)
            s.removeSuffix(".0") + " s"
        }
        else -> "${ms / 60_000} min ${Math.round(ms % 60_000 / 1000.0)} s"
    }

    fun bytes(n: Long?): String {
        if (n == null) return ""
        var v = n.toDouble()
        var i = 0
        val units = listOf("B", "KB", "MB", "GB", "TB")
        while (v >= 1000 && i < 4) { v /= 1000; i++ }
        return (if (i > 1) String.format(Locale.US, if (v < 10) "%.1f" else "%.0f", v) else Math.round(v).toString()) + " " + units[i]
    }

    fun tokens(n: Int?): String = when {
        n == null -> ""
        n >= 1024 * 1000 -> String.format(Locale.US, "%.1f", n / 1048576.0).removeSuffix(".0") + "M"
        n >= 1024 -> if (n % 1024 == 0) "${n / 1024}k" else String.format(Locale.US, "%.1f", n / 1024.0).removeSuffix(".0") + "k"
        else -> n.toString()
    }

    fun thousands(n: Long): String = String.format(Locale.US, "%,d", n)

    fun ago(iso: String?, now: Instant = Instant.now()): String {
        val t = instant(iso) ?: return "never"
        val s = (now.epochSecond - t.epochSecond).toDouble()
        return when {
            s < 45 -> "just now"
            s < 3600 -> "${Math.round(s / 60)} min ago"
            s < 86_400 -> "${Math.round(s / 3600)} h ago"
            s < 86_400 * 7 -> "${Math.round(s / 86_400)} d ago"
            else -> java.time.format.DateTimeFormatter.ofPattern("d MMM", Locale.getDefault()).format(t.atZone(ZoneId.systemDefault()))
        }
    }

    fun instant(iso: String?): Instant? = try { if (iso.isNullOrBlank()) null else Instant.parse(iso) } catch (_: Exception) { null }

    /** The list heading a chat belongs under. */
    fun dayGroup(iso: String, today: LocalDate = LocalDate.now(), zone: ZoneId = ZoneId.systemDefault()): String {
        val d = instant(iso)?.atZone(zone)?.toLocalDate() ?: return "Earlier"
        return when {
            !d.isBefore(today) -> "Today"
            !d.isBefore(today.minusDays(1)) -> "Yesterday"
            !d.isBefore(today.minusDays(6)) -> "This week"
            else -> "Earlier"
        }
    }

    fun greeting(hour: Int) = when {
        hour < 5 -> "Still up?"
        hour < 12 -> "Good morning."
        hour < 18 -> "Good afternoon."
        else -> "Good evening."
    }

    /** One line that says what a tool call was about: its first text argument, shortened. */
    fun peek(args: org.json.JSONObject): String {
        for (k in args.keys()) {
            val v = args.opt(k)
            if (v is String && v.length > 1) return if (v.length > 60) v.take(58) + "…" else v
        }
        return ""
    }

    fun words(s: String) = s.replace(Regex("[_-]+"), " ").replaceFirstChar { it.uppercase() }
}

/** The first line of an answer without its Markdown marks, for a notification. */
fun plainLine(markdown: String): String {
    val line = markdown.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() && !it.startsWith("```") && !it.all { c -> c in "-*_=|: " } }.orEmpty()
    return line.replace(Regex("^(#{1,6}|>|[-*+]|\\d+[.)])\\s+"), "")
        .replace(Regex("!?\\[([^\\]]*)]\\([^)]*\\)"), "$1")
        .replace(Regex("\\*\\*|__|~~|`"), "")
        .trim().take(240)
}
