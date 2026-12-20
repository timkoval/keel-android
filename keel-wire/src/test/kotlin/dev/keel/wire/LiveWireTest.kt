package dev.keel.wire

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.ServerSocket
import java.util.concurrent.Executors
import kotlinx.coroutines.runBlocking

class LiveWireTest {
    @Test
    fun tcpAuthAndPingOverPlainSocket() = runBlocking {
        val server = ServerSocket(0)
        val token = "test-token-0123456789"
        val pool = Executors.newSingleThreadExecutor()
        pool.submit {
            server.accept().use { sock ->
                val input = sock.getInputStream()
                val output = sock.getOutputStream()
                val (h, p) = readFrame(input, AUTH_FRAME_MAX.toLong())
                assertEquals(TAG_AUTH, h.tag)
                val req = PostcardReader(p).let { r -> AuthRequest(r.string(), r.string()) }
                assertTrue(req.token == token)
                writeFrame(output, TAG_AUTH_OK, h.corr, PostcardWriter().apply {
                    string("0.1.0"); u16(VERSION); string("default")
                }.toByteArray())
                val (ph, pp) = readFrame(input)
                assertEquals(TAG_REQUEST, ph.tag)
                assertEquals(0, pp[0].toInt())
                writeFrame(output, TAG_RESPONSE, ph.corr, byteArrayOf(0))
            }
        }
        val client = KeelWireClient(
            PairingConfig("test", "tcp://127.0.0.1:${server.localPort}", "", token),
            connectTimeoutMs = 3000,
        )
        val response = client.call(Request.Ping)
        assertEquals(Response.Pong, response)
        assertEquals("0.1.0", client.authInfo?.daemonVersion)
        client.close()
        server.close()
        pool.shutdown()
    }

    @Test
    fun wrongTokenIsReportedUnauthorized() = runBlocking {
        val server = ServerSocket(0)
        val pool = Executors.newSingleThreadExecutor()
        pool.submit {
            server.accept().use { sock ->
                val input = sock.getInputStream()
                val (h, _) = readFrame(input, AUTH_FRAME_MAX.toLong())
                writeFrame(sock.getOutputStream(), TAG_ERROR, h.corr, byteArrayOf(5))
            }
        }
        val client = KeelWireClient(
            PairingConfig("test", "tcp://127.0.0.1:${server.localPort}", "", "bad"),
            connectTimeoutMs = 3000,
        )
        var unauthorized = false
        try {
            client.call(Request.Ping)
        } catch (e: WireCallError.Unauthorized) {
            unauthorized = true
        }
        assertTrue(unauthorized)
        server.close()
        pool.shutdown()
    }

    @Test
    fun errorDecodingAndVersionMismatch() = runBlocking {
        val server = ServerSocket(0)
        val pool = Executors.newSingleThreadExecutor()
        pool.submit {
            server.accept().use { sock ->
                val input = sock.getInputStream()
                val (h, _) = readFrame(input, AUTH_FRAME_MAX.toLong())
                writeFrame(sock.getOutputStream(), TAG_AUTH_OK, h.corr, PostcardWriter().apply {
                    string("0.1.0"); u16(6); string("default")
                }.toByteArray())
            }
        }
        val client = KeelWireClient(
            PairingConfig("test", "tcp://127.0.0.1:${server.localPort}", "", "t"),
            connectTimeoutMs = 3000,
        )
        var mismatch = false
        try { client.call(Request.Ping) } catch (e: WireCallError.VersionMismatch) {
            mismatch = e.hostVersion == 6
        }
        assertTrue(mismatch)
        server.close()
        pool.shutdown()
    }
}

class LiveTailnetTest {
    @org.junit.Test
    fun optionalLiveTailnetPairingProbe() = runBlocking {
        val wire = System.getenv("KEEL_LIVE_WIRE") ?: return@runBlocking
        val token = System.getenv("KEEL_LIVE_TOKEN") ?: return@runBlocking
        val client = KeelWireClient(
            PairingConfig("ai", wire, "", token),
            allowPlaintext = false,
        )
        val pong = client.call(Request.Ping)
        org.junit.Assert.assertEquals(Response.Pong, pong)
        org.junit.Assert.assertEquals(7, client.authInfo?.wireVersion)
        client.close()
    }
}
