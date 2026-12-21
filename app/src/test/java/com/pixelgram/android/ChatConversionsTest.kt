package com.pixelgram.android

import com.pixelgram.android.util.*
import java.time.Instant
import java.time.ZoneOffset
import org.junit.Assert.*
import org.junit.Test

class ChatConversionsTest {
    private val winter = Instant.parse("2024-01-12T12:00:00Z")
    private val summer = Instant.parse("2024-07-12T12:00:00Z")
    private val prefs = ConversionPrefs()
    private fun answer(s: String, p: ConversionPrefs = prefs, date: Instant = winter) =
        ChatConversions.suggestion(s, p, date, ZoneOffset.ofHours(1))

    @Test fun defaultsSurviveSettingsRoundTrip() {
        assertEquals(prefs, ConversionPrefs.decode(prefs.encode()))
        val custom = prefs.copy(preferred = mapOf(Quantity.Length to Measure.IN))
        assertEquals(custom, ConversionPrefs.decode(custom.encode()))
    }

    @Test fun zones() {
        for (s in listOf("8 мск", "08:00 МСК", "8 по Москве", "8 MSK")) assertEquals("06:00", answer("в $s="))
        for (s in listOf("8:00 utc -3", "8 gmt−3", "8:00 UTC-03:00")) {
            assertEquals("12:00", answer("$s="))
            assertEquals(" 12:00", answer("$s ="))
            assertEquals("13:00", answer("$s=", prefs.copy(zone = "+02:00")))
        }
        for (s in listOf("8:00 киев", "8 по киеву", "8 Київ", "8 Kyiv")) {
            assertEquals("07:00", answer("$s="))
            assertEquals("06:00", answer("$s=", date = summer))
        }
        assertEquals("03:15", answer("8 UTC+5:45="))
        assertEquals("01:00 (+1)", answer("23 UTC-1="))
        for (s in listOf("10:55", "25:00 utc", "8:60 utc", "8 utc -17", "8 utc-3:99", "10 USD", "10inchx")) {
            assertTrue(s, ChatConversions.matches(s, prefs).isEmpty())
            assertNull(s, answer("$s="))
        }
    }

    @Test fun units() {
        for (s in listOf("10cm", "10 см", "10 сантиметров", "10 CENTIMETERS", "10 сантиметрів", "10厘米")) {
            assertEquals("3.94 in", answer("$s="))
            assertEquals(" 3.94 in", answer("$s ="))
            assertTrue(ChatConversions.matches(s, prefs).isEmpty())
            val shown = ChatConversions.matches(s, prefs.copy(showOwn = true)).single()
            assertEquals("≈ 3.94 in", shown.label)
            assertEquals("100 mm", shown.choices["mm"])
        }
        for (s in listOf("1 cm to m", "1 cm m", "1cm m", "1 см в м", "1см м")) {
            assertEquals("0.01 m", answer("$s="))
            assertEquals(" 0.01 m", answer("$s ="))
        }
        assertEquals("100 mm", answer("10cm to mm="))
        assertEquals("3.79 L", answer("1 US gal="))
        assertEquals("2.2 lb", answer("1 кг="))
        assertEquals("-40 °C", answer("-40°F="))
        assertEquals("2.64 US gal", answer("10 литров="))
        assertEquals("6.35 cm", answer("2,5 inches="))
        assertNull(answer("10cm to kg="))
    }

    @Test fun metricScalesAndCurrencyCodes() {
        for ((query, expected) in mapOf(
            "1 мкм" to "0.0001 cm", "1 µm to nm" to "1000 nm", "1000μm в мм" to "1 mm",
            "100 см в м" to "1 m", "2 километра в м" to "2000 m", "10 mm" to "1 cm",
            "1 г" to "0.001 kg", "20 граммов" to "0.02 kg", "10 мг" to "0.00001 kg",
            "1 мкг" to "0.000000001 kg", "2 тонны" to "2000 kg", "5 т" to "5000 kg",
        )) assertEquals(query, expected, answer("$query="))
        val grams = prefs.copy(preferred = mapOf(Quantity.Mass to Measure.G))
        assertTrue(ChatConversions.hidesMassAlias("5 граммов", ChatRates.amounts("5 граммов").single(), grams))
        assertFalse(ChatConversions.hidesMassAlias("5 GRAM", ChatRates.amounts("5 GRAM").single(), grams))
        for (symbol in listOf("TON", "GRAM")) {
            assertNull(answer("1 $symbol="))
            assertNotNull(ChatRates.expression("1 $symbol="))
        }
    }

    @Test fun preferences() {
        val p = prefs.copy(zone = "+02:00", preferred = mapOf(Quantity.Length to Measure.IN), inlineTimes = false, inlineUnits = false)
        val saved = ConversionPrefs.decode(p.encode())
        assertNull(answer("8 мск=", saved))
        assertNull(answer("10cm=", saved))
        val results = ChatConversions.matches("10cm, 8 мск, 10in", saved, winter)
        assertEquals(listOf("3.94 in", "07:00"), results.map { it.answer })
        assertEquals(listOf(0..3, 6..10), results.map { it.range })
    }
}
