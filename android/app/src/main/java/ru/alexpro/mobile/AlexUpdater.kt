package ru.alexpro.mobile

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

data class MobileUpdate(val code: Long, val version: String, val url: String, val size: Long, val sha256: String?)

class AlexUpdater(private val context: Context) {
    private val repo = "personalpro24-rgb/ALEX-PRO-MOBILE"
    private val client = OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS).followSslRedirects(false).build()
    private val maxSize = 200L * 1024 * 1024

    @Suppress("DEPRECATION")
    private fun version(p: android.content.pm.PackageInfo): Long =
        if (Build.VERSION.SDK_INT >= 28) p.longVersionCode else p.versionCode.toLong()

    @Suppress("DEPRECATION")
    private val signingFlags: Int
        get() = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES

    @Suppress("DEPRECATION")
    private fun signerSet(p: android.content.pm.PackageInfo): Set<String> {
        val certs = if (Build.VERSION.SDK_INT >= 28) p.signingInfo?.apkContentsSigners else p.signatures
        return certs.orEmpty().map { sha(it.toByteArray()) }.toSet()
    }

    private fun sha(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it.toInt() and 255) }

    suspend fun check(): MobileUpdate? = withContext(Dispatchers.IO) {
        val current = version(context.packageManager.getPackageInfo(context.packageName, 0))
        val request = Request.Builder().url("https://api.github.com/repos/$repo/releases/latest")
            .header("Accept", "application/vnd.github+json").build()
        client.newCall(request).execute().use { r ->
            if (r.code == 404) error("Публичная сборка ещё не опубликована.")
            if (!r.isSuccessful) error("GitHub HTTP ${r.code}")
            val release = JSONObject(r.body?.string() ?: error("Пустой ответ"))
            if (release.optBoolean("draft") || release.optBoolean("prerelease")) return@withContext null
            val assets = release.optJSONArray("assets") ?: return@withContext null
            val versions = (0 until assets.length()).mapNotNull { i ->
                val asset = assets.getJSONObject(i)
                val name = asset.optString("name")
                val code = Regex("""ALEX-PRO-Mobile-(\d+)\.apk""").matchEntire(name)?.groupValues?.get(1)?.toLongOrNull() ?: return@mapNotNull null
                val url = Uri.parse(asset.optString("browser_download_url"))
                val size = asset.optLong("size")
                if (url.scheme != "https" || url.host != "github.com" ||
                    !url.path.orEmpty().startsWith("/$repo/releases/download/") ||
                    url.lastPathSegment != name || size !in 1..maxSize) return@mapNotNull null
                MobileUpdate(code, release.optString("tag_name").removePrefix("v"), url.toString(), size,
                    asset.optString("digest").takeIf { it.matches(Regex("sha256:[0-9a-fA-F]{64}")) }?.substringAfter(":"))
            }
            if (versions.isEmpty()) error("В релизе нет подходящего APK.")
            versions.filter { it.code > current }.maxByOrNull { it.code }
        }
    }

    suspend fun download(update: MobileUpdate, progress: (Int) -> Unit): File = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        val tmp = File(dir, "download.tmp.apk")
        val apk = File(dir, "alex-update.apk")
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            client.newCall(Request.Builder().url(update.url).build()).execute().use { response ->
                if (!response.isSuccessful) error("Загрузка HTTP ${response.code}")
                val body = response.body ?: error("Пустой APK")
                var total = 0L
                var previous = -1
                body.byteStream().use { input ->
                    tmp.outputStream().use { output ->
                        val buffer = ByteArray(32768)
                        while (true) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            total += count
                            require(total <= update.size && total <= maxSize) { "Размер APK превышен" }
                            output.write(buffer, 0, count)
                            digest.update(buffer, 0, count)
                            val percent = (100 * total / update.size).toInt()
                            if (percent != previous) { previous = percent; withContext(Dispatchers.Main) { progress(percent) } }
                        }
                    }
                }
                require(total == update.size) { "APK скачан не полностью" }
            }
            if (update.sha256 != null) {
                val hash = digest.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
                require(hash.equals(update.sha256, true)) { "Контрольная сумма APK не совпадает" }
            }
            val pm = context.packageManager
            val installed = pm.getPackageInfo(context.packageName, signingFlags)
            val incoming = pm.getPackageArchiveInfo(tmp.absolutePath, signingFlags) ?: error("Некорректный APK")
            require(incoming.packageName == context.packageName && version(incoming) == update.code && version(incoming) > version(installed)) { "Не та версия ALEX PRO" }
            val signers = signerSet(installed)
            require(signers.isNotEmpty() && signerSet(incoming) == signers) { "Подпись APK не совпадает. Обновление остановлено." }
            if (apk.exists()) apk.delete()
            check(tmp.renameTo(apk)) { "Не удалось сохранить APK" }
            apk
        } finally { tmp.delete() }
    }

    fun install(activity: Context, apk: File) {
        if (!context.packageManager.canRequestPackageInstalls()) {
            activity.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}")))
            error("Разрешите установку из этого источника и снова нажмите «Проверить обновления» → «Обновить».")
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.updates", apk)
        activity.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
    }
}
