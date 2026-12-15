package com.openvibes.deskgeist

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class LogicTest {
    // ---- server address
    @Test fun addressAcceptsBareHostAndSlashes() {
        assertEquals("http://100.64.0.1:8920", cleanAddress("100.64.0.1:8920"))
        assertEquals("http://100.64.0.1:8920", cleanAddress("  http://100.64.0.1:8920/ "))
        assertEquals("https://deskgeist.example.com", cleanAddress("https://deskgeist.example.com//"))
        assertEquals("http://100.64.0.1:8920", cleanAddress("http://100.64.0.1:8920/app/"))
        assertEquals("http://100.64.0.1:8920", cleanAddress("100.64.0.1:8920/api/v1"))
    }

    @Test fun addressRejectsNonsense() {
        assertNull(cleanAddress(""))
        assertNull(cleanAddress("   "))
        assertNull(cleanAddress("ftp://example.com"))
        assertNull(cleanAddress("http://"))
        assertNull(cleanAddress("two words"))
    }

    @Test fun usualPortOnlyWhenNoneWasTyped() {
        assertEquals("http://100.64.0.1:8920", withUsualPort("http://100.64.0.1"))
        assertEquals("http://my-pc:8920", withUsualPort("http://my-pc"))
        assertNull(withUsualPort("http://100.64.0.1:8080"))
        assertNull(withUsualPort("https://deskgeist.example.com"))
        assertNull(withUsualPort("http://example.com/chat"))
    }

    // ---- notification text
    @Test fun notificationLineHasNoMarkdown() {
        assertEquals("Hello there", plainLine("\n**Hello** there\n\nMore"))
        assertEquals("Plan", plainLine("## Plan\n- one"))
        assertEquals("one and two", plainLine("- `one` and [two](https://example.com)"))
        assertEquals("After the line", plainLine("---\nAfter the line"))
        assertEquals("", plainLine("   "))
    }

    // ---- settings levels
    private val spec = Parse.settings(Samples.json("settings.json")).spec
    private val model = Parse.models(Samples.json("models.json")).models.first().copy(settings = mapOf("temperature" to 0.3))

    @Test fun levelsChatModelDefaultsOwnStandard() {
        val levels = Levels(spec, defaults = mapOf("temperature" to 0.9, "top_k" to 50), model = model, modelOwn = mapOf("top_k" to 20, "top_p" to 0.95))
        assertEquals(Below(0.3, "from ${model.name}"), levels.belowChat("temperature"))
        assertEquals(Below(50, "your default"), levels.belowChat("top_k"))
        assertEquals(Below(0.95, "the model's own"), levels.belowChat("top_p"))
        assertEquals(Below(16384, "standard"), levels.belowChat("ctx").let { it.copy(value = (it.value as Number).toInt()) })
        assertEquals("", levels.belowChat("gpu_layers").from)
        assertEquals(0.5, levels.effective("temperature", mapOf("temperature" to 0.5)))
        assertEquals(0.3, levels.effective("temperature", emptyMap()))
    }

    @Test fun modelLevelSkipsItself() {
        val levels = Levels(spec, defaults = mapOf("temperature" to 0.9), model = model, modelOwn = mapOf("top_k" to 20))
        assertEquals("your default", levels.belowModel("temperature").from)
        assertEquals("the model's own", levels.belowModel("top_k").from)
    }

    @Test fun defaultsLevelSaysWhoDecides() {
        val levels = Levels(spec, emptyMap())
        assertEquals("the model decides", levels.belowDefaults("gpu_layers").from)
        assertEquals("standard", levels.belowDefaults("ctx").from)
    }

    @Test fun showValues() {
        val ctx = spec.first { it.key == "ctx" }
        assertEquals("16k", Levels.show(ctx, 16384))
        assertEquals("automatic", Levels.show(ctx, null))
        assertEquals("on", Levels.show(spec.first { it.key == "think" }, true))
        assertEquals("Drop the oldest messages", Levels.show(spec.first { it.key == "overflow" }, "rolling"))
    }

    // ---- suggestions
    @Test fun suggestionsFollowConnectedApps() {
        assertEquals(listOf("Explain a context window like I'm ten", "Write a shell script that finds my biggest files", "Help me plan a quiet weekend"), Suggestions.ideas(emptyList()))
        val s = Suggestions.ideas(listOf("Paperloft", "WebYard"))
        assertEquals(4, s.size)
        assertEquals("Which of my apps are down?", s[0])
        assertEquals("What did I write in my notes this week?", s[1])
        assertEquals("Explain a context window like I'm ten", s[2])
    }

    // ---- wording
    @Test fun numbers() {
        assertEquals("5.8k", Fmt.tokens(5939))
        assertEquals("16k", Fmt.tokens(16384))
        assertEquals("512", Fmt.tokens(512))
        assertEquals("256k", Fmt.tokens(262144))
        assertEquals("6.6 GB", Fmt.bytes(6_550_825_373))
        assertEquals("999 B", Fmt.bytes(999))
        assertEquals("2.1 s", Fmt.secs(2148))
        assertEquals("12 s", Fmt.secs(12_000))
        assertEquals("1 min 5 s", Fmt.secs(65_000))
        assertEquals("0.6 s", Fmt.secs(584))
    }

    @Test fun dayGroups() {
        val zone = ZoneId.of("UTC")
        val today = LocalDate.of(2026, 12, 14)
        assertEquals("Today", Fmt.dayGroup("2026-12-14T01:00:00Z", today, zone))
        assertEquals("Yesterday", Fmt.dayGroup("2026-12-13T23:00:00Z", today, zone))
        assertEquals("This week", Fmt.dayGroup("2026-12-09T10:00:00Z", today, zone))
        assertEquals("Earlier", Fmt.dayGroup("2026-11-01T10:00:00Z", today, zone))
    }

    @Test fun greeting() {
        assertEquals("Still up?", Fmt.greeting(3))
        assertEquals("Good morning.", Fmt.greeting(9))
        assertEquals("Good afternoon.", Fmt.greeting(15))
        assertEquals("Good evening.", Fmt.greeting(21))
    }
}
