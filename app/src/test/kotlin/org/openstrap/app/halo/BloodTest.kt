package org.openstrap.app.halo

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.openstrap.app.halo.Blood.Value
import java.time.LocalDate

class BloodTest {
    private val today = LocalDate.of(2026, 12, 13)

    @Test fun `a model's answer is read through code fences, German commas and a missing date`() {
        val answer = """Hier die Werte:
            ```json
            {"date":"2026-11-02","values":[
              {"name":"Ferritin","value":"45,5","unit":"ng/ml","ref_low":30,"ref_high":"400"},
              {"name":"TSH","value":1.2,"unit":"mU/l","ref_low":null,"ref_high":4},
              {"name":"CRP","value":"<0,5","unit":"mg/l"},
              {"name":"","value":3},
              {"name":"Leukozyten","value":"n.b."}
            ]}
            ```"""
        val v = Blood.read(answer, today)
        assertEquals(listOf("Ferritin", "TSH", "CRP"), v.map { it.name })
        assertEquals(Value(LocalDate.of(2026, 11, 2), "Ferritin", 45.5, "ng/ml", 30.0, 400.0), v[0])
        assertNull(v[1].low)
        assertEquals(0.5, v[2].value, 0.0)
        assertEquals(today, Blood.read("""{"values":[{"name":"TSH","value":2}]}""", today).single().date)
        assertEquals(emptyList<Value>(), Blood.read("kein Befund zu sehen", today))
    }

    @Test fun `a date in German order or in the future falls back to today`() {
        assertEquals(LocalDate.of(2025, 3, 4), Blood.read("""{"date":"04.03.2025","values":[{"name":"A","value":1}]}""", today)[0].date)
        assertEquals(today, Blood.read("""{"date":"2027-01-01","values":[{"name":"A","value":1}]}""", today)[0].date)
    }

    @Test fun `stored values come back as they went in`() {
        val v = listOf(Value(today, "Ferritin", 45.5, "ng/ml", 30.0, null), Value(today.minusDays(9), "TSH", 1.0, "", null, 4.0))
        assertEquals(v, Blood.parse(Blood.format(v)))
        assertEquals(emptyList<Value>(), Blood.parse(null))
        assertEquals(emptyList<Value>(), Blood.parse("kaputt"))
    }

    @Test fun `a value read again for the same day and name replaces the old one`() {
        val old = listOf(Value(today, "ferritin", 40.0, "ng/ml"), Value(today.minusDays(30), "Ferritin", 30.0, "ng/ml"))
        val merged = Blood.merge(old, listOf(Value(today, "Ferritin", 45.0, "ng/ml")))
        assertEquals(listOf(30.0, 45.0), merged.map { it.value })
    }

    @Test fun `values group by name whatever the case, each oldest first`() {
        val g = Blood.byName(
            listOf(Value(today, "TSH", 2.0, ""), Value(today.minusDays(5), "tsh", 1.0, ""), Value(today, "Ferritin", 3.0, "")),
        )
        assertEquals(listOf("Ferritin", "TSH"), g.map { it.last().name })
        assertEquals(listOf(1.0, 2.0), g[1].map { it.value })
    }

    @Test fun `a value outside its range is flagged`() {
        assertEquals(Blood.Flag.Low, Value(today, "A", 1.0, "", low = 2.0).flag)
        assertEquals(Blood.Flag.High, Value(today, "A", 5.0, "", high = 4.0).flag)
        assertNull(Value(today, "A", 3.0, "", 2.0, 4.0).flag)
    }

    @Test fun `a log_blood call needs a name and a number, not a day to come`() {
        val ok = Blood.valueOf(JSONObject("""{"name":"Vitamin D","value":"32,1","unit":"ng/ml","date":"2026-06-01","ref_low":30}"""), today)
        assertEquals(Value(LocalDate.of(2026, 6, 1), "Vitamin D", 32.1, "ng/ml", 30.0, null), ok)
        assertNull(Blood.valueOf(JSONObject("""{"name":"A"}"""), today))
        assertNull(Blood.valueOf(JSONObject("""{"name":"A","value":1,"date":"2027-01-01"}"""), today))
    }

    @Test fun `the vision request carries the pictures and no tools`() {
        val o = JSONObject(Coach.lookBody(Coach.Provider.OpenRouter, "m", "lies", listOf("QUJD")))
        val content = o.getJSONArray("messages").getJSONObject(0).getJSONArray("content")
        assertEquals("lies", content.getJSONObject(0).getString("text"))
        assertEquals("data:image/jpeg;base64,QUJD", content.getJSONObject(1).getJSONObject("image_url").getString("url"))
        assertTrue(!o.has("tools") && o.getJSONObject("provider").getBoolean("zdr"))
    }

    @Test fun `a thousands point before a decimal comma is read as one`() {
        assertEquals(1234.5, Blood.number("1.234,5")!!, 0.0)
        assertEquals(1234.5, Blood.number("1,234.5")!!, 0.0)
        assertEquals(12.5, Blood.number("12,5")!!, 0.0)
        assertEquals(4.75, Blood.number("4.75")!!, 0.0)
    }

    @Test fun `one damaged value doesn't take the others with it`() {
        val v = listOf(Value(today.minusDays(1), "A", 1.0, ""), Value(today, "B", 2.0, ""))
        assertEquals(listOf(v[1]), Blood.parse(Blood.format(v).replaceFirst(today.minusDays(1).toString(), "kaputt")))
    }

    @Test fun `a date can be typed with whatever marks the keyboard has`() {
        val d = LocalDate.of(2026, 3, 4)
        for (typed in listOf("4.3.2026", "04,03,2026", "4/3/2026", "4 3 2026", "04032026", "2026-03-04")) {
            assertEquals(typed, d, Blood.dateOf(typed, today))
        }
        assertNull(Blood.dateOf("4.3", today))
    }
}
