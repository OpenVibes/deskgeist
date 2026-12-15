package com.openvibes.deskgeist

import org.junit.Assert.*
import org.junit.Test

class RunTest {
    private fun replay(name: String): List<RunView?> {
        var v: RunView? = null
        return Samples.events(name).map { v = Run.reduce(v, it); v }
    }

    @Test fun snapshotCanComeFirstWithAQuestionWaiting() {
        val views = replay("run_approval.sse")
        val v = views.last()!!
        assertEquals("approval", v.state)
        val tool = v.message.parts.single() as Part.Tool
        assertEquals("approval", tool.status)
        assertEquals("Paperloft", tool.connector?.name)
        assertEquals("Packing list", tool.args.getString("title"))
    }

    @Test fun codeRunSnapshotPartDeltaDone() {
        val events = Samples.events("run_code.sse")
        assertTrue(events.first() is RunEvent.Snapshot)
        assertTrue(events.last() is RunEvent.Done)
        var v: RunView? = null
        for (e in events) {
            v = Run.reduce(v, e)
            if (e is RunEvent.Done) break
        }
        assertEquals("done", v!!.state)
        assertTrue(v.message.parts.any { it is Part.Thinking })
        val text = v.message.parts.filterIsInstance<Part.Text>().joinToString { it.text }
        assertTrue(text.isNotBlank())
        assertEquals("done", v.message.status)
    }

    @Test fun deltasBuildUpTheFinalText() {
        val events = Samples.events("run_tool.sse")
        var v: RunView? = null
        var beforeDone: RunView? = null
        for (e in events) {
            if (e is RunEvent.Done) beforeDone = v
            v = Run.reduce(v, e)
        }
        val streamed = (beforeDone!!.message.parts.last() as Part.Text).text
        val final = (v!!.message.parts.last() as Part.Text).text
        assertEquals(final, streamed)
    }

    @Test fun secondSnapshotRedraws() {
        val a = Samples.events("run_approval.sse").first() as RunEvent.Snapshot
        var v = Run.reduce(null, a)
        v = Run.reduce(v, RunEvent.PartSet(1, Part.Text("later")))
        assertEquals(2, v!!.message.parts.size)
        v = Run.reduce(v, a)
        assertEquals(1, v!!.message.parts.size)
        assertEquals("approval", v.state)
    }

    @Test fun deltaForAPartThatWasReplacedFollowsTheReplacement() {
        val snap = RunEvent.Snapshot(base(), "writing")
        var v = Run.reduce(null, snap)
        v = Run.reduce(v, RunEvent.PartSet(0, Part.Text("one ")))
        v = Run.reduce(v, RunEvent.Delta(0, "two"))
        v = Run.reduce(v, RunEvent.PartSet(0, Part.Text("fresh")))
        v = Run.reduce(v, RunEvent.Delta(0, " start"))
        assertEquals("fresh start", (v!!.message.parts[0] as Part.Text).text)
    }

    @Test fun deltaForAPartThatBecameAToolOrIsMissingIsDropped() {
        var v = Run.reduce(null, RunEvent.Snapshot(base(), "writing"))
        v = Run.reduce(v, RunEvent.PartSet(0, Parse.part(org.json.JSONObject("""{"type":"tool","id":"c1","name":"x","title":"X","args":{},"status":"running"}"""))))
        val before = v
        v = Run.reduce(v, RunEvent.Delta(0, "stray"))
        v = Run.reduce(v, RunEvent.Delta(5, "stray"))
        assertEquals(before, v)
    }

    @Test fun eventsBeforeTheFirstSnapshotAreIgnored() {
        assertNull(Run.reduce(null, RunEvent.State("writing")))
        assertNull(Run.reduce(null, RunEvent.Delta(0, "x")))
    }

    @Test fun siblingsSurviveASnapshotWithoutThem() {
        var v = Run.reduce(null, RunEvent.Snapshot(base().copy(siblings = listOf(3, 4)), "reading"))
        v = Run.reduce(v, RunEvent.Snapshot(base().copy(siblings = emptyList()), "writing"))
        assertEquals(listOf(3L, 4L), v!!.message.siblings)
    }

    @Test fun sseParserAndBackoff() {
        val p = SseParser()
        assertNull(p.line(": ping"))
        assertNull(p.line("data: {\"a\":1}"))
        assertEquals("{\"a\":1}", p.line(""))
        assertNull(p.line(""))
        assertEquals(listOf(1L, 2L, 4L, 8L, 16L, 30L, 30L), (1..7).map(::backoffSeconds))
    }

    @Test fun badEventsAreSkipped() {
        assertNull(Run.parse("not json"))
        assertNull(Run.parse("""{"type":"hello"}"""))
    }

    private fun base() = Message(7, 1, null, "assistant", "m", emptyList(), emptyList(), "running", null, null, "", listOf(7))
}
