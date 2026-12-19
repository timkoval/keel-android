package dev.keel.app

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

class PairingStore(context: Context) {
    private val prefs: SharedPreferences?

    init {
        prefs = runCatching {
            val masterKey = MasterKey.Builder(context)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            EncryptedSharedPreferences.create(
                context,
                "keel_pairing",
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
            )
        }.onFailure {
            runCatching { context.getSharedPreferences("keel_pairing", Context.MODE_PRIVATE).edit().clear().apply() }
        }.getOrNull()
    }

    var hostName: String
        get() = prefs?.getString("hostName", "") ?: ""
        set(value) { prefs?.edit()?.putString("hostName", value)?.apply() }
    var wireUrl: String
        get() = prefs?.getString("wireUrl", "") ?: ""
        set(value) { prefs?.edit()?.putString("wireUrl", value)?.apply() }
    var otaUrl: String
        get() = prefs?.getString("otaUrl", "") ?: ""
        set(value) { prefs?.edit()?.putString("otaUrl", value)?.apply() }
    var token: String
        get() = prefs?.getString("token", "") ?: ""
        set(value) { prefs?.edit()?.putString("token", value)?.apply() }
    var biometric: Boolean
        get() = prefs?.getBoolean("biometric", false) ?: false
        set(value) { prefs?.edit()?.putBoolean("biometric", value)?.apply() }

    fun paired(): Boolean = token.isNotBlank() && wireUrl.isNotBlank()

    fun save(host: String, wire: String, ota: String, token: String) {
        prefs?.edit()
            ?.putString("hostName", host)
            ?.putString("wireUrl", wire)
            ?.putString("otaUrl", ota)
            ?.putString("token", token)
            ?.apply()
    }

    fun clear() {
        prefs?.edit()?.clear()?.apply()
    }
}
