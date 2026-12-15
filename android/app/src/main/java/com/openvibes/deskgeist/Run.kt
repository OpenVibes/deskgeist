package com.openvibes.deskgeist

import org.json.JSONObject

/** One answer being followed: the message as drawn so far, and what the model is doing. */
data class RunView(val message: Message, val state: String)

sealed interface RunEvent {
    data class Snapshot(val message: Message, val state: String) : RunEvent
    data class State(val state: String) : RunEvent
    data class PartSet(val index: Int, val part: Part) : RunEvent
    data class Delta(val index: Int, val text: String) : RunEvent
    data class Done(val message: Message, val context: ChatContext?) : RunEvent
}

object Run {
    fun parse(data: String): RunEvent? = try {
        val o = JSONObject(data)
        when (o.str("type")) {
            "snapshot" -> RunEvent.Snapshot(Parse.message(o.getJSONObject("message")), o.str("state"))
            "state" -> RunEvent.State(o.str("state"))
            "part" -> RunEvent.PartSet(o.getInt("index"), Parse.part(o.getJSONObject("part")))
            "delta" -> RunEvent.Delta(o.getInt("index"), o.str("text"))
            "done" -> RunEvent.Done(Parse.message(o.getJSONObject("message")), Parse.context(o.obj("context")))
            else -> null
        }
    } catch (_: Exception) {
        null
    }

    /**
     * Apply one event. A snapshot redraws everything (it can come first, or again later after a failed step was
     * taken back). `view` is null until the first snapshot; events before it are ignored.
     */
    fun reduce(view: RunView?, e: RunEvent): RunView? = when (e) {
        is RunEvent.Snapshot -> RunView(e.message.keepSiblings(view?.message), e.state)
        is RunEvent.Done -> RunView(e.message.keepSiblings(view?.message), "done")
        is RunEvent.State -> view?.copy(state = e.state)
        is RunEvent.PartSet -> view?.copy(message = view.message.copy(parts = setPart(view.message.parts, e.index, e.part)))
        is RunEvent.Delta -> view?.copy(message = view.message.copy(parts = append(view.message.parts, e.index, e.text)))
    }

    private fun Message.keepSiblings(old: Message?) = if (siblings.isEmpty() && old != null) copy(siblings = old.siblings) else this

    private fun setPart(parts: List<Part>, index: Int, part: Part): List<Part> {
        if (index < 0) return parts
        val out = parts.toMutableList()
        while (out.size <= index) out.add(Part.Unknown)
        out[index] = part
        return out
    }

    /** A delta belongs to the part that is at that index now; one for a part that became something else is dropped. */
    private fun append(parts: List<Part>, index: Int, text: String): List<Part> {
        val next = when (val p = parts.getOrNull(index)) {
            is Part.Text -> p.copy(text = p.text + text)
            is Part.Thinking -> p.copy(text = p.text + text)
            else -> return parts
        }
        return parts.toMutableList().also { it[index] = next }
    }
}

/** Server-sent events: collects `data:` lines and hands out one payload per blank line. */
class SseParser {
    private val data = StringBuilder()
    private var any = false

    fun line(raw: String): String? {
        val line = raw.trimEnd('\r')
        if (line.isEmpty()) {
            if (!any) return null
            val out = data.toString().removeSuffix("\n")
            data.clear()
            any = false
            return out
        }
        if (line.startsWith("data:")) {
            data.append(line.removePrefix("data:").removePrefix(" ")).append('\n')
            any = true
        }
        return null
    }
}

/** Seconds to wait before reconnecting after `failures` in a row: 1, 2, 4 … 30. */
fun backoffSeconds(failures: Int): Long = minOf(30L, 1L shl (failures - 1).coerceIn(0, 5))
