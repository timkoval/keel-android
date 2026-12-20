package dev.keel.wire

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.net.InetSocketAddress
import java.net.Socket
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLParameters
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

data class PairingConfig(
    val hostName: String,
    val wireUrl: String,
    val otaUrl: String,
    val token: String,
)

sealed class WireCallError(message: String, cause: Throwable? = null) : Exception(message, cause) {
    class Proto(val error: ProtoError) : WireCallError(error.message())
    class Unauthorized : WireCallError("unauthorized")
    class VersionMismatch(val hostVersion: Int) : WireCallError("wire version $hostVersion")
    class Network(message: String, cause: Throwable? = null) : WireCallError(message, cause)
}

class KeelWireClient(
    private val config: PairingConfig,
    private val clientLabel: String = "keel-android/0.1.0",
    private val connectTimeoutMs: Int = 10_000,
    private val allowPlaintext: Boolean = true,
) {
    private val mutex = Mutex()
    private var socket: Socket? = null
    private var input: BufferedInputStream? = null
    private var output: BufferedOutputStream? = null
    private var corr = 0L
    @Volatile var authInfo: AuthOk? = null
        private set

    suspend fun close() = withContext(Dispatchers.IO) {
        mutex.withLock { closeLocked() }
    }

    private fun closeLocked() {
        runCatching { socket?.close() }
        socket = null; input = null; output = null
    }

    private fun connectLocked() {
        closeLocked()
        val url = config.wireUrl.trim()
        val tls = url.startsWith("tls://")
        val plain = url.startsWith("tcp://")
        if (!tls && !plain) throw WireCallError.Network("wire URL must start with tls:// or tcp://: $url")
        if (plain && !allowPlaintext) throw WireCallError.Network("plain tcp:// wire is disabled in this build")
        val rest = url.substringAfter("://").trimEnd('/')
        val host = rest.substringBeforeLast(':')
        val port = rest.substringAfterLast(':').toIntOrNull()
            ?: throw WireCallError.Network("wire URL needs host:port")
        var tcp: Socket? = null
        val raw: Socket = try {
            val plain = Socket()
            tcp = plain
            plain.soTimeout = connectTimeoutMs
            plain.connect(InetSocketAddress(host, port), connectTimeoutMs)
            if (tls) {
                val factory = SSLSocketFactory.getDefault() as SSLSocketFactory
                // Layer TLS over the connected TCP socket so SNI and hostname
                // verification are in effect before the handshake starts.
                val ssl = factory.createSocket(plain, host, port, true) as SSLSocket
                tcp = ssl
                val params = ssl.sslParameters
                params.endpointIdentificationAlgorithm = "HTTPS"
                if (!host.contains(':') && !host.matches(Regex("^[0-9.]+$"))) {
                    params.serverNames = listOf(SNIHostName(host))
                }
                ssl.sslParameters = params
                ssl.soTimeout = connectTimeoutMs
                ssl.startHandshake()
                ssl
            } else {
                plain
            }
        } catch (err: Exception) {
            runCatching { tcp?.close() }
            throw err
        }
        val inp = BufferedInputStream(raw.getInputStream())
        val out = BufferedOutputStream(raw.getOutputStream())
        socket = raw; input = inp; output = out
        val authCorr = nextCorr()
        writeFrame(out, TAG_AUTH, authCorr, encodeAuthRequest(AuthRequest(config.token, clientLabel)))
        val (header, payload) = try {
            readFrame(inp, AUTH_FRAME_MAX.toLong())
        } catch (err: WireException) {
            closeLocked()
            if (err.kind == WireException.Kind.UnknownVersion) {
                throw WireCallError.VersionMismatch(err.hostVersion ?: 0)
            }
            throw WireCallError.Network(err.message ?: "auth frame failed", err)
        } catch (err: Exception) {
            closeLocked()
            throw err
        }
        if (header.tag != TAG_ERROR && header.corr != authCorr) {
            closeLocked()
            throw WireCallError.Network("auth correlation mismatch")
        }
        when (header.tag) {
            TAG_AUTH_OK -> {
                val ok = runCatching { decodeAuthOk(payload) }.getOrElse { err ->
                    closeLocked()
                    throw WireCallError.Network("auth reply did not decode", err)
                }
                if (ok.wireVersion != VERSION) {
                    closeLocked()
                    throw WireCallError.VersionMismatch(ok.wireVersion)
                }
                authInfo = ok
            }
            TAG_ERROR -> {
                val err = runCatching { decodeError(payload) }.getOrElse { decodeErr ->
                    closeLocked()
                    throw WireCallError.Network("auth error did not decode", decodeErr)
                }
                closeLocked()
                throw protoError(err)
            }
            else -> {
                closeLocked()
                throw WireCallError.Network("unexpected auth tag ${header.tag}")
            }
        }
    }

    private fun nextCorr(): Long {
        corr = (corr + 1) and 0xffffffffL
        if (corr == 0L) corr = 1L
        return corr
    }

    private fun protoError(err: ProtoError): WireCallError = when (err) {
        is ProtoError.UnknownVersion -> WireCallError.VersionMismatch(err.version)
        ProtoError.Unauthorized -> WireCallError.Unauthorized()
        else -> WireCallError.Proto(err)
    }

    suspend fun call(request: Request, timeoutMs: Int = 10_000): Response = withContext(Dispatchers.IO) {
        mutex.withLock {
            var retried = false
            while (true) {
                try {
                    if (socket == null) connectLocked()
                    val raw = socket!!
                    raw.soTimeout = timeoutMs
                    val id = nextCorr()
                    writeFrame(output!!, TAG_REQUEST, id, encodeRequest(request))
                    val (header, payload) = readFrame(input!!)
                    if (header.corr != id) throw WireCallError.Network("correlation mismatch")
                    when (header.tag) {
                        TAG_RESPONSE -> return@withLock decodeResponse(payload)
                        TAG_ERROR -> throw protoError(decodeError(payload))
                        else -> throw WireCallError.Network("unexpected tag ${header.tag}")
                    }
                } catch (err: WireCallError.Network) {
                    closeLocked()
                    if (!retried && request.isIdempotent()) {
                        retried = true
                        continue
                    }
                    throw err
                } catch (err: java.io.IOException) {
                    closeLocked()
                    if (!retried && request.isIdempotent()) {
                        retried = true
                        continue
                    }
                    throw WireCallError.Network(err.message ?: "io error", err)
                } catch (err: WireException) {
                    closeLocked()
                    if (err.kind == WireException.Kind.UnknownVersion) {
                        throw WireCallError.VersionMismatch(err.hostVersion ?: 0)
                    }
                    throw WireCallError.Network(err.message ?: "wire error", err)
                }
            }
            @Suppress("UNREACHABLE_CODE") throw IllegalStateException()
        }
    }
}

private fun Request.isIdempotent(): Boolean = when (this) {
    Request.Ping, Request.Board, is Request.Card, is Request.Plan, is Request.Review, is Request.Calendar -> true
    else -> false
}

/** URL parsing + normalized pairing modes, shared with tests. */
object WireUrl {
    fun normalize(raw: String): String? {
        val t = raw.trim().trimEnd('/')
        if (t.isEmpty()) return null
        return if (t.startsWith("tls://") || t.startsWith("tcp://")) t else "tls://$t"
    }
}
