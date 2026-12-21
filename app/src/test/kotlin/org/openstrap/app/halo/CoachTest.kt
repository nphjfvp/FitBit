package org.openstrap.app.halo

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.openstrap.app.halo.Coach.Msg
import java.time.LocalDateTime
import java.time.ZoneOffset

class CoachTest {
    private val tools = """[{"type":"function","function":{"name":"add_note","parameters":{"type":"object"}}}]"""

    @Test fun `Venice asks for no system prompt of its own, OpenRouter for no logging`() {
        val history = listOf(Msg("user", "Hallo"))
        val venice = JSONObject(Coach.body(Coach.Provider.Venice, "m", "sys", history, tools))
        assertFalse(venice.getJSONObject("venice_parameters").getBoolean("include_venice_system_prompt"))
        assertEquals("system", venice.getJSONArray("messages").getJSONObject(0).getString("role"))
        assertEquals("Hallo", venice.getJSONArray("messages").getJSONObject(1).getString("content"))
        assertEquals("add_note", venice.getJSONArray("tools").getJSONObject(0).getJSONObject("function").getString("name"))
        val router = JSONObject(Coach.body(Coach.Provider.OpenRouter, "m", "sys", history, tools))
        assertTrue(router.getJSONObject("provider").getBoolean("zdr"))
        assertEquals("deny", router.getJSONObject("provider").getString("data_collection"))
    }

    @Test fun `a reply with tool calls keeps them, and they go back as sent`() {
        val raw = """{"choices":[{"message":{"role":"assistant","content":null,"tool_calls":[
            {"id":"c1","type":"function","function":{"name":"add_note","arguments":"{\"text\":\"x\"}"}}]}}]}"""
        val m = Coach.reply(raw)
        assertEquals("c1", m.calls.single().id)
        assertEquals("""{"text":"x"}""", m.calls.single().args)
        val sent = JSONObject(Coach.body(Coach.Provider.Venice, "m", "s", listOf(m, Msg("tool", "{}", callId = "c1")), tools))
        val back = sent.getJSONArray("messages")
        assertEquals("c1", back.getJSONObject(1).getJSONArray("tool_calls").getJSONObject(0).getString("id"))
        assertEquals("c1", back.getJSONObject(2).getString("tool_call_id"))
    }

    @Test fun `an error reply says so`() {
        val m = Coach.reply("""{"error":{"message":"bad key"}}""")
        assertEquals("bad key", m.error)
    }

    @Test fun `history round-trips`() {
        val h = listOf(Msg("user", "a"), Msg("assistant", null, calls = listOf(Coach.Call("i", "n", "{}"))), Msg("tool", "r", callId = "i"))
        assertEquals(h, Coach.historyOf(Coach.historyJson(h)))
        assertEquals(emptyList<Msg>(), Coach.historyOf("junk"))
    }

    @Test fun `Venice models need tools and privacy, OpenRouter models need tools`() {
        val venice = """{"data":[
            {"id":"a","model_spec":{"privacy":"private","capabilities":{"supportsFunctionCalling":true,"supportsVision":true}}},
            {"id":"b","model_spec":{"privacy":"anonymized","capabilities":{"supportsFunctionCalling":true}}},
            {"id":"c","model_spec":{"privacy":"private","capabilities":{"supportsFunctionCalling":false}}}]}"""
        assertEquals(listOf(Coach.Model("a", vision = true)), Coach.models(Coach.Provider.Venice, venice))
        val router = """{"data":[
            {"id":"x","supported_parameters":["tools"],"architecture":{"input_modalities":["text","image"]}},
            {"id":"y","supported_parameters":["temperature"]}]}"""
        assertEquals(listOf(Coach.Model("x", vision = true)), Coach.models(Coach.Provider.OpenRouter, router))
    }

    @Test fun `an intake from the chat lands on the day and time it names`() {
        val zone = ZoneOffset.UTC
        val now = LocalDateTime.of(2026, 12, 13, 15, 0).toEpochSecond(zone)
        val i = Coach.intakeOf(JSONObject("""{"kind":"elvanse","mg":15,"time":"13:30"}"""), dose = 30, zone, now)!!
        assertEquals(MedPlan.Kind.Elvanse, i.kind)
        assertEquals(15, i.mg)
        assertEquals(LocalDateTime.of(2026, 12, 13, 13, 30).toEpochSecond(zone), i.at)
        val past = Coach.intakeOf(JSONObject("""{"kind":"elvanse","time":"08:00","date":"2026-12-10"}"""), 30, zone, now)!!
        assertEquals(30, past.mg)
        assertEquals(LocalDateTime.of(2026, 12, 10, 8, 0).toEpochSecond(zone), past.at)
        assertEquals(0, Coach.intakeOf(JSONObject("""{"kind":"caffeine","time":"9:05"}"""), 30, zone, now)!!.mg)
        assertEquals(60, Coach.intakeOf(JSONObject("""{"kind":"caffeine","time":"9:05","mg":60}"""), 30, zone, now)!!.mg)
        assertNull(Coach.intakeOf(JSONObject("""{"kind":"elvanse","time":"18:00"}"""), 30, zone, now))
        assertNull(Coach.intakeOf(JSONObject("""{"kind":"wine","time":"12:00"}"""), 30, zone, now))
    }

    @Test fun `an answer without words is a problem, not silence`() {
        val call = Coach.Msg("assistant", null, listOf(Coach.Call("1", "add_note", "{}")))
        assertEquals(Coach.EMPTY, Coach.problem(listOf(Coach.Msg("assistant", " "))))
        assertEquals(Coach.EMPTY, Coach.problem(listOf(call, Coach.Msg("tool", "{}", callId = "1"))))
        assertEquals("bad key", Coach.problem(listOf(Coach.Msg("assistant", null, error = "bad key"))))
        assertNull(Coach.problem(listOf(call, Coach.Msg("tool", "{}", callId = "1"), Coach.Msg("assistant", "Notiert."))))
    }
}
