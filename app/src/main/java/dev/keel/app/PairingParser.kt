package dev.keel.app

import dev.keel.wire.PairingConfig
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

object PairingParser {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    fun parse(raw: String): PairingConfig? {
        val text = raw.trim()
        if (text.isEmpty()) return null
        val obj = runCatching { json.parseToJsonElement(text) as? JsonObject }.getOrNull() ?: return null
        val wire = obj.str("wire") ?: obj.str("wireUrl") ?: return null
        val token = obj.str("token") ?: return null
        return PairingConfig(
            hostName = obj.str("name") ?: obj.str("hostName") ?: "keel",
            wireUrl = normalizeWire(wire) ?: return null,
            otaUrl = (obj.str("ota") ?: obj.str("otaUrl") ?: "").trim().trimEnd('/'),
            token = token,
        )
    }

    fun normalizeWire(raw: String): String? {
        val t = raw.trim().trimEnd('/')
        if (t.isEmpty()) return null
        val withScheme = if (t.startsWith("tls://") || t.startsWith("tcp://")) t else "tls://$t"
        val rest = withScheme.substringAfter("://")
        val port = rest.substringAfterLast(':').toIntOrNull() ?: return null
        if (port !in 1..65535) return null
        return withScheme
    }

    private fun JsonObject.str(key: String): String? =
        (this[key] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
}
