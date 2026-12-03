package com.sergey.powerwidget

import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

/**
 * Модуль автоматической проверки и установки обновлений APK из GitHub Releases.
 */
object AppUpdater {
    private const val GITHUB_REPO = "Sergey0006/power-widget-android"
    private const val API_URL = "https://api.github.com/repos/$GITHUB_REPO/releases/latest"
    private const val KEY_LAST_UPDATE_CHECK_MS = "last_update_check_ms"
    private const val AUTO_CHECK_INTERVAL_MS = 24L * 60L * 60L * 1000L

    /** Информация о доступном обновлении приложения. */
    data class UpdateInfo(
        val version: String,
        val notes: String,
        val downloadUrl: String
    )

    /** Отложенное обновление, найденное на экране загрузки. */
    @Volatile
    var pendingUpdate: UpdateInfo? = null

    /** Проверяет, пора ли делать фоновую проверку обновлений (не чаще раза в сутки). */
    fun shouldRunAutoCheck(context: Context): Boolean {
        val prefs = context.getSharedPreferences(PowerWidgetProvider.PREFS_NAME, Context.MODE_PRIVATE)
        val lastMs = prefs.getLong(KEY_LAST_UPDATE_CHECK_MS, 0L)
        return System.currentTimeMillis() - lastMs >= AUTO_CHECK_INTERVAL_MS
    }

    /**
     * Синхронно проверяет наличие новой версии на GitHub Releases.
     * Возвращает UpdateInfo при наличии новой версии или null (если актуально / ошибка).
     */
    fun fetchLatestUpdateInfo(context: Context, timeoutMs: Int = 3000): UpdateInfo? {
        return try {
            queryLatestUpdate(context, timeoutMs)
        } catch (_: Exception) {
            null
        }
    }

    /** Показывает диалог обновления, если оно было предварительно найдено на SplashActivity. */
    fun showPendingUpdateIfAny(context: Context) {
        val info = pendingUpdate ?: return
        pendingUpdate = null
        showUpdateDialog(context, info.version, info.notes, info.downloadUrl)
    }

    fun checkForUpdate(context: Context, showToastIfLatest: Boolean = false, onComplete: (() -> Unit)? = null) {
        if (!showToastIfLatest && !shouldRunAutoCheck(context)) {
            onComplete?.let { android.os.Handler(context.mainLooper).post(it) }
            return
        }
        val ctx = LocaleHelper.wrap(context)
        thread {
            try {
                val info = queryLatestUpdate(context, timeoutMs = 8000)
                if (info != null) {
                    android.os.Handler(context.mainLooper).post {
                        showUpdateDialog(context, info.version, info.notes, info.downloadUrl)
                    }
                } else if (showToastIfLatest) {
                    val currentVersion = ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName
                    android.os.Handler(context.mainLooper).post {
                        Toast.makeText(
                            context,
                            ctx.getString(R.string.update_latest_fmt, currentVersion),
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }
            } catch (e: Exception) {
                if (showToastIfLatest) {
                    android.os.Handler(context.mainLooper).post {
                        Toast.makeText(
                            context,
                            ctx.getString(R.string.update_check_failed_fmt, e.localizedMessage ?: ""),
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }
            } finally {
                onComplete?.let { android.os.Handler(context.mainLooper).post(it) }
            }
        }
    }

    private fun queryLatestUpdate(context: Context, timeoutMs: Int): UpdateInfo? {
        val ctx = LocaleHelper.wrap(context)
        val conn = URL(API_URL).openConnection() as HttpURLConnection
        conn.setRequestProperty("User-Agent", "PowerWidget-App")
        conn.connectTimeout = timeoutMs
        conn.readTimeout = timeoutMs

        if (conn.responseCode != 200) return null

        context.getSharedPreferences(PowerWidgetProvider.PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putLong(KEY_LAST_UPDATE_CHECK_MS, System.currentTimeMillis())
            .apply()

        val body = conn.inputStream.bufferedReader().use { it.readText() }
        val json = JSONObject(body)
        val tagName = json.optString("tag_name", "").removePrefix("v")
        val currentVersion = ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: ""

        val assets = json.optJSONArray("assets")
        var downloadUrl: String? = null
        if (assets != null) {
            for (i in 0 until assets.length()) {
                val asset = assets.getJSONObject(i)
                val name = asset.optString("name", "")
                if (name.endsWith(".apk")) {
                    downloadUrl = asset.optString("browser_download_url")
                    break
                }
            }
        }

        if (isNewerVersion(tagName, currentVersion) && !downloadUrl.isNullOrEmpty()) {
            val releaseNotes = json.optString("body", ctx.getString(R.string.update_default_notes))
            return UpdateInfo(tagName, releaseNotes, downloadUrl)
        }
        return null
    }

    private fun isNewerVersion(remote: String, current: String): Boolean {
        if (remote.isEmpty() || current.isEmpty()) return false
        val rParts = remote.split(".").mapNotNull { it.toIntOrNull() }
        val cParts = current.split(".").mapNotNull { it.toIntOrNull() }
        val maxLen = maxOf(rParts.size, cParts.size)
        for (i in 0 until maxLen) {
            val r = rParts.getOrElse(i) { 0 }
            val c = cParts.getOrElse(i) { 0 }
            if (r > c) return true
            if (r < c) return false
        }
        return false
    }

    private fun showUpdateDialog(context: Context, newVersion: String, notes: String, downloadUrl: String) {
        if (context is android.app.Activity && (context.isFinishing || context.isDestroyed)) return
        val ctx = LocaleHelper.wrap(context)
        AlertDialog.Builder(context)
            .setTitle(ctx.getString(R.string.update_available_title_fmt, newVersion))
            .setMessage(ctx.getString(R.string.update_available_message_fmt, notes))
            .setPositiveButton(ctx.getString(R.string.update_btn_now)) { _, _ ->
                downloadAndInstall(context, downloadUrl)
            }
            .setNegativeButton(ctx.getString(R.string.update_btn_later), null)
            .show()
    }

    private fun downloadAndInstall(context: Context, downloadUrl: String) {
        val ctx = LocaleHelper.wrap(context)
        Toast.makeText(context, ctx.getString(R.string.update_downloading), Toast.LENGTH_SHORT).show()
        thread {
            try {
                val url = URL(downloadUrl)
                val conn = url.openConnection() as HttpURLConnection
                conn.connectTimeout = 15000
                conn.readTimeout = 30000

                val cacheDir = context.externalCacheDir ?: context.cacheDir
                val apkFile = File(cacheDir, "update.apk")
                if (apkFile.exists()) apkFile.delete()

                conn.inputStream.use { input ->
                    FileOutputStream(apkFile).use { output ->
                        input.copyTo(output)
                    }
                }

                android.os.Handler(context.mainLooper).post {
                    installApk(context, apkFile)
                }
            } catch (e: Exception) {
                android.os.Handler(context.mainLooper).post {
                    Toast.makeText(
                        context,
                        ctx.getString(R.string.update_download_error_fmt, e.localizedMessage ?: ""),
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }
    }

    private fun installApk(context: Context, file: File) {
        val ctx = LocaleHelper.wrap(context)
        try {
            val uri: Uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                file
            )
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION
            }
            context.startActivity(intent)
        } catch (e: Exception) {
            Toast.makeText(
                context,
                ctx.getString(R.string.update_install_error_fmt, e.localizedMessage ?: ""),
                Toast.LENGTH_LONG
            ).show()
        }
    }
}
