package com.harsh.pdf.data

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

data class UpdateInfo(
    val tag: String,
    val title: String,
    val notes: String,
    val apkUrl: String,
    val apkSize: Long,
    val pageUrl: String,
)

sealed interface InstallOutcome {
    data object Started : InstallOutcome
    /** The user has to allow "install unknown apps" for HARSH PDF first (we already opened that settings page). */
    data object NeedsPermission : InstallOutcome
    data class Rejected(val message: String) : InstallOutcome
}

/** Checks the GitHub Releases of the project and installs the APK attached to the newest one. */
object Updater {
    const val REPO = "harsh96483517-code/Oner-pdf"
    private const val API = "https://api.github.com/repos/$REPO/releases/latest"

    private fun open(url: String): HttpURLConnection {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 15_000
        c.readTimeout = 30_000
        c.instanceFollowRedirects = true
        c.setRequestProperty("User-Agent", "HARSH-PDF-updater")
        c.setRequestProperty("Accept", "application/vnd.github+json")
        return c
    }

    /** Newest release that carries an APK, or null when there is none (or the network is unavailable). */
    suspend fun fetchLatest(): UpdateInfo? = withContext(Dispatchers.IO) {
        val c = open(API)
        try {
            if (c.responseCode != 200) return@withContext null
            val json = JSONObject(c.inputStream.bufferedReader().use { it.readText() })
            val assets = json.optJSONArray("assets") ?: return@withContext null
            for (i in 0 until assets.length()) {
                val a = assets.getJSONObject(i)
                if (a.optString("name").endsWith(".apk", ignoreCase = true)) {
                    return@withContext UpdateInfo(
                        tag = json.optString("tag_name"),
                        title = json.optString("name").ifBlank { json.optString("tag_name") },
                        notes = json.optString("body").trim(),
                        apkUrl = a.getString("browser_download_url"),
                        apkSize = a.optLong("size"),
                        pageUrl = json.optString("html_url"),
                    )
                }
            }
            null
        } catch (_: Exception) {
            null
        } finally {
            c.disconnect()
        }
    }

    private fun numbers(s: String): List<Int> = Regex("\\d+").findAll(s).map { it.value.toIntOrNull() ?: 0 }.toList()

    /** True when [tag] (e.g. "v1.1.17") is a higher version than the installed [installedName] (e.g. "1.1.15"). */
    fun isNewer(tag: String, installedName: String): Boolean {
        val a = numbers(tag)
        val b = numbers(installedName)
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }

    fun installedVersionName(context: Context): String =
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "0"

    suspend fun download(context: Context, info: UpdateInfo, onProgress: (Int) -> Unit): File = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val out = File(dir, "HARSH-PDF-${info.tag}.apk")
        val c = open(info.apkUrl)
        try {
            c.setRequestProperty("Accept", "application/octet-stream")
            check(c.responseCode == 200) { "Download failed (HTTP ${c.responseCode})." }
            val total = c.contentLengthLong.takeIf { it > 0 } ?: info.apkSize
            var done = 0L
            var lastPct = -1
            c.inputStream.use { input ->
                FileOutputStream(out).use { o ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val n = input.read(buf)
                        if (n < 0) break
                        o.write(buf, 0, n)
                        done += n
                        if (total > 0) {
                            val pct = (done * 100 / total).toInt().coerceIn(0, 100)
                            if (pct != lastPct) { lastPct = pct; onProgress(pct) }
                        }
                    }
                }
            }
            out
        } catch (e: Exception) {
            out.delete()
            throw e
        } finally {
            c.disconnect()
        }
    }

    private fun certs(context: Context, info: android.content.pm.PackageInfo?): Set<String> {
        val signers = info?.signingInfo?.apkContentsSigners ?: return emptySet()
        return signers.map { s ->
            MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
        }.toSet()
    }

    /** Checks the downloaded file is a HARSH PDF APK signed with the same key as the installed app. */
    @Suppress("DEPRECATION")
    fun verify(context: Context, apk: File): String? {
        val pm = context.packageManager
        val flags = PackageManager.GET_SIGNING_CERTIFICATES
        val archive = pm.getPackageArchiveInfo(apk.absolutePath, flags) ?: return "The downloaded file is not a valid APK."
        if (archive.packageName != context.packageName) return "The downloaded APK belongs to a different app."
        val installed = runCatching { pm.getPackageInfo(context.packageName, flags) }.getOrNull()
        val a = certs(context, archive)
        val b = certs(context, installed)
        if (a.isNotEmpty() && b.isNotEmpty() && a != b) {
            return "This update is signed with a different key than the installed app, so Android will not install it over this version. " +
                "Uninstall HARSH PDF once (your PDFs are not deleted) and install the new APK; later updates will work in place."
        }
        return null
    }

    fun install(context: Context, apk: File): InstallOutcome {
        if (!context.packageManager.canRequestPackageInstalls()) {
            context.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
            return InstallOutcome.NeedsPermission
        }
        return try {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apk)
            context.startActivity(
                Intent(Intent.ACTION_VIEW)
                    .setDataAndType(uri, "application/vnd.android.package-archive")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK),
            )
            InstallOutcome.Started
        } catch (e: Exception) {
            InstallOutcome.Rejected(e.message ?: "Could not open the installer.")
        }
    }
}
