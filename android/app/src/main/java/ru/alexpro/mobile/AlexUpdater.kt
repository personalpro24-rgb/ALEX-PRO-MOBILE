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
        .readTimeout(45, TimeUnit.SECONDS).followSslRedirects(false).followRedirects(true).build()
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

    suspend fun check(server: String): MobileUpdate? = withContext(Dispatchers.IO) {
        val current = version(context.packageManager.getPackageInfo(context.packageName, 0))
        val root = Uri.parse(server)
        require(root.scheme == "https" && !root.host.isNullOrBlank()) { "Нужен HTTPS-адрес сервера" }
        val request = Request.Builder().url(server.trimEnd('/') + "/mobile/version.json").build()
        client.newBuilder().followRedirects(false).build().newCall(request).execute().use { r ->
            if (!r.isSuccessful) error("Сервер обновлений недоступен: HTTP "+r.code)
            val manifest = JSONObject(r.body?.string() ?: error("Пустой ответ"))
            val code=manifest.getLong("code")
            val name=manifest.getString("version")
            val size=manifest.getLong("size")
            val digest=manifest.getString("sha256")
            require(code in 1..999999999 && size in 1..maxSize && digest.matches(Regex("[a-fA-F0-9]{64}"))) { "Неверные данные обновления" }
            if(code<=current) return@withContext null
            MobileUpdate(code,name,server.trimEnd('/')+"/mobile/ALEX-PRO-Mobile-"+code+".apk",size,digest)
        }
    }

    suspend fun checkPublic(): MobileUpdate? = withContext(Dispatchers.IO) {
        val current = version(context.packageManager.getPackageInfo(context.packageName, 0))
        val root = "https://github.com/$repo/releases"
        val request = Request.Builder().url("$root/latest/download/version.json")
            .header("Cache-Control", "no-cache").build()
        client.newCall(request).execute().use { r ->
            if (r.code == 404) error("Релиз обновления не опубликован или недоступен")
            check(r.isSuccessful) {"Проверка обновлений: HTTP ${r.code}"}
            val manifest=JSONObject(r.body?.string() ?: error("Пустой ответ"))
            val code=manifest.getLong("code")
            val name=manifest.getString("version")
            val size=manifest.getLong("size")
            val digest=manifest.getString("sha256")
            require(code in 1..999999999 && name.matches(Regex("[0-9]+[.][0-9]+[.][0-9]+")) && size in 1..maxSize && digest.matches(Regex("[a-fA-F0-9]{64}"))) {"Неверные данные обновления"}
            if(code<=current) return@withContext null
            MobileUpdate(code,name,"$root/download/v$name/ALEX-PRO-Mobile-$code.apk",size,digest)
        }
    }

    private fun validateApk(apk: File, update: MobileUpdate) {
        val pm = context.packageManager
        val installed = pm.getPackageInfo(context.packageName, signingFlags)
        val incoming = pm.getPackageArchiveInfo(apk.absolutePath, signingFlags) ?: error("Некорректный APK")
        require(incoming.packageName == context.packageName && version(incoming) == update.code && version(incoming) > version(installed)) { "Не та версия ALEX PRO" }
        val signers = signerSet(installed)
        require(signers.isNotEmpty() && signerSet(incoming) == signers) { "Подпись APK не совпадает. Обновление остановлено." }
    }

    suspend fun download(update: MobileUpdate, progress: (Int) -> Unit): File = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        val tmp = File(dir, "download.tmp.apk")
        val apk = File(dir, "alex-update.apk")
        if (apk.isFile && apk.length()==update.size && update.sha256!=null) {
            val cached = MessageDigest.getInstance("SHA-256")
            apk.inputStream().use { input -> val b=ByteArray(65536); while(true){val n=input.read(b);if(n<0)break;cached.update(b,0,n)} }
            if(cached.digest().joinToString(""){ "%02x".format(it.toInt() and 255) }.equals(update.sha256,true)){
                validateApk(apk,update)
                withContext(Dispatchers.Main){progress(100)}
                return@withContext apk
            }
        }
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
            validateApk(tmp,update)
            if (apk.exists()) apk.delete()
            check(tmp.renameTo(apk)) { "Не удалось сохранить APK" }
            apk
        } finally { tmp.delete() }
    }

    fun install(activity: Context, apk: File) {
        if (!context.packageManager.canRequestPackageInstalls()) {
            activity.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}")))
            error("Разрешите установку из этого источника, вернитесь в ALEX PRO и снова нажмите «Установить».")
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.updates", apk)
        activity.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
    }
}
