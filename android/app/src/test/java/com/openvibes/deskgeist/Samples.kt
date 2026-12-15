package com.openvibes.deskgeist

import org.json.JSONObject

/** Answers taken from the demo server (made-up data), kept in src/test/resources/samples. */
object Samples {
    fun text(name: String): String = Samples::class.java.getResource("/samples/$name")!!.readText()
    fun json(name: String) = JSONObject(text(name))

    /** The `data:` payloads of a saved event stream. */
    fun events(name: String): List<RunEvent> {
        val p = SseParser()
        return text(name).lines().plus("").mapNotNull { p.line(it) }.map { Run.parse(it)!! }
    }
}
