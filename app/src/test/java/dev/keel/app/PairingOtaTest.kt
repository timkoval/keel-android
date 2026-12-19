package dev.keel.app

import dev.keel.wire.CalendarDraft
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class PairingOtaTest {
    @Test
    fun pairingJsonParsesAndNormalizesEndpoints() {
        val cfg = PairingParser.parse(
            """{"keel":1,"name":"desk","wire":"desk.ts.net:7432","ota":"https://desk.ts.net:8445/","token":"abc"}""",
        )
        assertNotNull(cfg)
        assertEquals("desk", cfg!!.hostName)
        assertEquals("tls://desk.ts.net:7432", cfg.wireUrl)
        assertEquals("https://desk.ts.net:8445", cfg.otaUrl)
        assertEquals("abc", cfg.token)
        assertNull(PairingParser.parse("not json"))
        assertNull(PairingParser.parse("""{"wire":"bad","token":"x"}"""))
    }

    @Test
    fun calendarValidationMatchesDaemonCaps() {
        assertNull(validateCalendar("task", "Dentist", "", "2026-12-18", 600, null, "{}"))
        assertNotNull(validateCalendar("bogus", "x", "", "2026-12-18", null, null, "{}"))
        assertNotNull(validateCalendar("task", "", "", "2026-12-18", null, null, "{}"))
        assertNotNull(validateCalendar("task", "x", "", "bad-date", null, null, "{}"))
        assertNotNull(validateCalendar("task", "x", "", "2026-12-18", 600, 500, "{}"))
        assertNotNull(validateCalendar("task", "x", "", "2026-12-18", null, 500, "{}"))
        assertNotNull(validateCalendar("task", "x", "", "2026-12-18", null, null, "[]"))
        val draft = CalendarDraft(null, "task", "Dentist", "", "2026-12-18", 600, null, false, "{}")
        assertEquals("Dentist", draft.title)
        assertTrue(LocalDate.parse(draft.date).year == 2026)
        assertFalse(draft.done)
    }

    @Test
    fun otaJoinHandlesSlashes() {
        assertEquals("https://host:8445/v1/app/latest", OtaClient.join("https://host:8445/", "/v1/app/latest"))
        assertEquals("https://host:8445/v1/app/apk", OtaClient.join("https://host:8445", "v1/app/apk"))
    }
}
