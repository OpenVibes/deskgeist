package com.openvibes.deskgeist

import org.junit.Assert.*
import org.junit.Test

class ParseTest {
    @Test fun models() {
        val l = Parse.models(Samples.json("models.json"))
        val m = l.models.first()
        assertEquals("qwen3.5:9b", m.id)
        assertTrue(m.canSee && m.canThink && m.canUseTools)
        assertEquals(16384, m.loaded?.ctx)
        assertEquals("gpu", m.fit)
        assertEquals("qwen3.5:9b", l.defaultModel)
        assertTrue(l.engine.ok)
        assertNotNull(l.gpu)
        assertEquals("#F1E9D6", m.tint)
    }

    @Test fun settingsSpec() {
        val p = Parse.settings(Samples.json("settings.json"))
        val ctx = p.spec.first { it.key == "ctx" }
        assertEquals("int", ctx.type)
        assertTrue(ctx.localOnly)
        assertEquals(16384, (ctx.default as Number).toInt())
        assertNull(p.spec.first { it.key == "gpu_layers" }.default)
        assertEquals(3, p.spec.first { it.key == "overflow" }.options.size)
        assertEquals("Creative", p.presets.first().name)
        assertEquals(1.2, p.presets.first().settings["temperature"])
    }

    @Test fun chats() {
        val page = Parse.chatPage(Samples.json("chats.json"))
        assertTrue(page.chats.first().pinned)
        assertNull(page.chats.first().state)
        assertFalse(page.chats.first().trashed)
    }

    @Test fun chatWithMessages() {
        val c = Parse.chat(Samples.json("chat6.json").getJSONObject("chat"))
        assertEquals(2, c.messages.size)
        assertNull(c.connectors)
        assertNull(c.run)
        assertEquals(16384, c.context?.limit)
        val answer = c.messages.last()
        assertTrue(answer.parts.first() is Part.Tool)
        assertTrue(answer.said.contains("| App | State |"))
        assertEquals(listOf(answer.id), answer.siblings)
        assertEquals(42.6, answer.stats?.tps ?: 0.0, 0.01)
    }

    @Test fun connectors() {
        val l = Parse.connectors(Samples.json("connectors.json"))
        val c = l.connectors.first()
        assertEquals("Paperloft", c.name)
        assertEquals("ok", c.status)
        assertTrue(c.tools.any { it.writes && it.policy == "ask" })
        assertTrue(c.tools.any { !it.writes && it.policy == "allow" })
        assertTrue(l.catalog.any { it.connected })
        assertEquals("Settings → AI access", l.catalog.first().keyWhere)
    }

    @Test fun providersAndCatalog() {
        val p = Parse.providers(Samples.json("providers.json"))
        assertTrue(p.providers.isEmpty())
        assertEquals("openai", p.templates.first().slug)
        val items = Parse.catalog(Samples.json("models_catalog.json"))
        assertTrue(items.first().installed)
        assertFalse(items[1].installed)
    }

    @Test fun sendResult() {
        val r = Parse.send(Samples.json("send.json"))
        assertEquals("running", r.chat.state)
        assertEquals(16, r.runId.length)
        assertEquals("Make a packing list page in my notes", r.user?.said)
        assertTrue(r.message.parts.isEmpty())
    }

    @Test fun nullsAreNotTheWordNull() {
        val o = org.json.JSONObject("""{"error":null,"state":null,"name":"x"}""")
        assertNull(o.strOrNull("error"))
        assertEquals("", o.str("state"))
    }
}
