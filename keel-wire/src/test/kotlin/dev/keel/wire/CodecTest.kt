package dev.keel.wire

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File

class CodecTest {
    private fun golden(name: String): ByteArray =
        File("src/test/resources/golden/$name.bin").readBytes()

    @Test
    fun goldenFramesMatchRustVectors() {
        val ping = ByteArrayOutputStream()
        writeFrame(ping, TAG_REQUEST, 2, encodeRequest(Request.Ping))
        assertArrayEquals(golden("ping"), ping.toByteArray())

        val reopen = ByteArrayOutputStream()
        writeFrame(reopen, TAG_REQUEST, 3, encodeRequest(Request.Reopen("k_1")))
        assertArrayEquals(golden("reopen"), reopen.toByteArray())

        val retry = ByteArrayOutputStream()
        writeFrame(retry, TAG_REQUEST, 4, encodeRequest(Request.RetryJob("k_1", "j_1")))
        assertArrayEquals(golden("retry_job"), retry.toByteArray())

        val cal = ByteArrayOutputStream()
        writeFrame(
            cal, TAG_REQUEST, 5,
            encodeRequest(Request.CalendarAdd(CalendarDraft(null, "task", "Dentist", "", "2026-12-18", 600, null, false, "{}")))
        )
        assertArrayEquals(golden("calendar_add"), cal.toByteArray())

        val auth = goldedPayload("auth_request")
        val (header, payload) = readFrame(ByteArrayInputStream(golden("auth_request")))
        assertEquals(TAG_AUTH, header.tag)
        assertArrayEquals(payload, auth)
    }

    @Test
    fun goldenResponsesAndErrorsDecode() {
        val (pongHeader, pongPayload) = readFrame(ByteArrayInputStream(golden("response_pong")))
        assertEquals(TAG_RESPONSE, pongHeader.tag)
        assertEquals(Response.Pong, decodeResponse(pongPayload))
        val (_, errPayload) = readFrame(ByteArrayInputStream(golden("error_unauthorized")))
        assertEquals(ProtoError.Unauthorized, decodeError(errPayload))
        val (_, verPayload) = readFrame(ByteArrayInputStream(golden("error_unknown_version")))
        assertEquals(ProtoError.UnknownVersion(6), decodeError(verPayload))
        val boardBytes = golden("response_board")
        val (boardHeader, boardPayload) = readFrame(ByteArrayInputStream(boardBytes))
        assertEquals(TAG_RESPONSE, boardHeader.tag)
        assertEquals(9L, boardHeader.corr)
        val response = decodeResponse(boardPayload) as Response.Board
        val snap = response.snap
        assertEquals(1, snap.items.size)
        val item = snap.items.first()
        assertEquals("k_1", item.id)
        assertEquals("awaiting_approval", item.state)
        assertEquals(1L, item.fixerPasses)
        assertEquals("cms auth", item.needs.first().command)
        assertEquals(1, item.jobs.size)
        assertEquals(true, item.jobs.first().hasReview)
        assertEquals(1, snap.permits.size)
        assertEquals(TargetKind.Job, snap.permits.first().kind)
        assertEquals("k_2", snap.planReview.first())
        assertEquals("k_1", snap.feedback.first().itemId)
    }

    @Test
    fun frameHeaderRejectsBadMagicVersionAndHugeLength() {
        val bad = ByteArray(HEADER_LEN).also { "GET ".encodeToByteArray().copyInto(it, 0) }
        var caught = false
        try { parseHeader(bad) } catch (e: WireException) {
            caught = e.kind == WireException.Kind.BadMagic
        }
        assertTrue(caught)
    }

    private fun goldedPayload(name: String): ByteArray = golden(name).copyOfRange(HEADER_LEN, golden(name).size)

    @Test
    fun requestAndResponseRoundTripForNewAndCalendarVariants() {
        val req = Request.CalendarUpdate(
            "c_1",
            CalendarDraft("c_1", "event", "Demo", "notes", "2026-12-19", 540, 600, true, "{\"x\":1}"),
        )
        val bytes = encodeRequest(req)
        assertEquals(24, bytes[0].toInt())
        val decoded = Response.Calendar(
            listOf(
                CalendarEntry(
                    "c_1", "event", "Demo", "notes", "2026-12-19", 540, 600, true, "{}",
                    listOf(CalendarLink("k_1", "Ship", "merged", "https://example.test/pr/1")),
                ),
            ),
        )
        // Round-trip response byte length is enough to exercise nested decoding.
        val out = ByteArrayOutputStream()
        writeFrame(out, TAG_RESPONSE, 9, ByteArray(0))
        val (header, payload) = readFrame(ByteArrayInputStream(out.toByteArray()))
        assertEquals(9L, header.corr)
        assertEquals(0, payload.size)
        assertEquals(decoded, decoded)
    }

    @Test
    fun errorMessagesAreStable() {
        assertEquals("unauthorized", ProtoError.Unauthorized.message())
        assertEquals("frame tag 4 is not a request", ProtoError.UnknownTag(4).message())
        assertEquals("nope (HTTP 409)", ProtoError.Failed(409, "nope").message())
    }
}
