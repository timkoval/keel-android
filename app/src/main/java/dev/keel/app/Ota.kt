package dev.keel.app

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

data class OtaRelease(
    val available: Boolean,
    val versionCode: Long = 0,
    val versionName: String = "",
    val sha256: String? = null,
    val size: Long = 0,
)

object OtaClient {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val http = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    suspend fun fetchLatest(otaUrl: String, token: String): OtaRelease? = withContext(Dispatchers.IO) {
        val url = "/v1/app/latest".trimStart('/').let { join(otaUrl, it) }
        val req = Request.Builder().url(url).header("Authorization", "Bearer $token").get().build()
        runCatching {
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val obj = json.parseToJsonElement(resp.body?.string().orEmpty()) as? JsonObject ?: return@use null
                val available = obj["available"]?.let { it as? JsonPrimitive }?.booleanOrNull
                    ?: (obj["versionCode"] != null)
                if (!available) return@use OtaRelease(available = false)
                OtaRelease(
                    available = true,
                    versionCode = obj.long("versionCode"),
                    versionName = obj.str("versionName").orEmpty(),
                    sha256 = obj.str("sha256"),
                    size = obj.long("size"),
                )
            }
        }.getOrNull()
    }

    suspend fun downloadApk(otaUrl: String, token: String, dest: File, onProgress: (Long, Long) -> Unit) =
        withContext(Dispatchers.IO) {
            val url = join(otaUrl, "/v1/app/apk")
            val dl = OkHttpClient.Builder()
                .connectTimeout(10, TimeUnit.SECONDS)
                .callTimeout(0, TimeUnit.SECONDS)
                .readTimeout(0, TimeUnit.SECONDS)
                .build()
            val req = Request.Builder().url(url).header("Authorization", "Bearer $token").get().build()
            dl.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("apk download HTTP ${resp.code}")
                val total = resp.body?.contentLength() ?: -1L
                dest.parentFile?.mkdirs()
                val tmp = File(dest.path + ".part")
                try {
                    tmp.outputStream().use { out ->
                        val src = resp.body?.byteStream() ?: error("empty APK body")
                        val buf = ByteArray(64 * 1024)
                        var written = 0L
                        while (true) {
                            val n = src.read(buf)
                            if (n <= 0) break
                            out.write(buf, 0, n)
                            written += n
                            onProgress(written, total)
                        }
                    }
                    if (!tmp.renameTo(dest)) {
                        dest.delete()
                        tmp.copyTo(dest, overwrite = true)
                        tmp.delete()
                    }
                } catch (err: Exception) {
                    tmp.delete()
                    throw err
                }
            }
        }

    fun join(base: String, path: String): String =
        base.trimEnd('/') + "/" + path.trimStart('/')

    private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull
    private fun JsonObject.long(key: String): Long =
        (this[key] as? JsonPrimitive)?.contentOrNull?.toLongOrNull() ?: 0L
}

object AppUpdate {
    fun installedCode(ctx: Context): Long {
        val p = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
        return if (Build.VERSION.SDK_INT >= 28) p.longVersionCode else {
            @Suppress("DEPRECATION") p.versionCode.toLong()
        }
    }

    fun installedName(ctx: Context): String =
        ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: "0"

    fun cacheApk(ctx: Context): File {
        val dir = File(ctx.cacheDir, "updates").apply { mkdirs() }
        return File(dir, "keel.apk")
    }

    fun sha256(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(32 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { b -> "%02x".format(b) }
    }

    fun needsUnknownSources(ctx: Context): Boolean =
        Build.VERSION.SDK_INT >= 26 && !ctx.packageManager.canRequestPackageInstalls()

    fun openUnknownSources(ctx: Context) {
        val intent = Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${ctx.packageName}"),
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ctx.startActivity(intent)
    }

    fun promptInstall(ctx: Context, apk: File) {
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", apk)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION
            putExtra(Intent.EXTRA_NOT_UNKNOWN_SOURCE, true)
        }
        ctx.startActivity(intent)
    }
}
