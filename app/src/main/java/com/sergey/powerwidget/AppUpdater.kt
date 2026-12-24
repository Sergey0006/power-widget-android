package com.sergey.powerwidget

import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.view.LayoutInflater
import android.view.ViewGroup
import android.view.Window
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

/**
 * Модуль автоматической проверки и установки обновлений APK из GitHub Releases.
 */
object AppUpdater {
    const val EXTRA_OPEN_UPDATE = "extra_open_update"
    private const val GITHUB_REPO = "Sergey0006/power-widget-android"
    private const val API_URL = "https://api.github.com/repos/$GITHUB_REPO/releases/latest"
    private const val KEY_LAST_UPDATE_CHECK_MS = "last_update_check_ms"
    private const val AUTO_CHECK_INTERVAL_MS = 12L * 60L * 60L * 1000L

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

    /** Возвращает установленную версию приложения (versionName). */
    fun getInstalledVersionName(context: Context): String {
        return try {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: ""
        } catch (_: Exception) {
            ""
        }
    }

    fun checkForUpdate(
        context: Context,
        showToastIfLatest: Boolean = false,
        forceCheck: Boolean = false,
        onComplete: (() -> Unit)? = null
    ) {
        if (!showToastIfLatest && !forceCheck && !shouldRunAutoCheck(context)) {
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
        val conn = URL(API_URL).openConnection() as HttpURLConnection
        return try {
            readLatestUpdate(context, conn, timeoutMs)
        } finally {
            conn.disconnect()
        }
    }

    private fun readLatestUpdate(context: Context, conn: HttpURLConnection, timeoutMs: Int): UpdateInfo? {
        val ctx = LocaleHelper.wrap(context)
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

    fun isNewerVersion(remote: String, current: String): Boolean {
        if (remote.isEmpty() || current.isEmpty()) return false
        // Суффиксы вроде «-beta» или «+build» отбрасываем, иначе «2.4.5-beta» превращается в «2.4».
        val rParts = remote.substringBefore('-').substringBefore('+').split(".").mapNotNull { it.toIntOrNull() }
        val cParts = current.substringBefore('-').substringBefore('+').split(".").mapNotNull { it.toIntOrNull() }
        val maxLen = maxOf(rParts.size, cParts.size)
        for (i in 0 until maxLen) {
            val r = rParts.getOrElse(i) { 0 }
            val c = cParts.getOrElse(i) { 0 }
            if (r > c) return true
            if (r < c) return false
        }
        return false
    }

    /**
     * Извлекает блок описания релиза для выбранного языка приложения (маркеры <!-- lang:ru/uk/en -->).
     * Если маркеров нет (старые релизы), возвращает текст целиком.
     */
    fun extractLocalizedNotes(rawNotes: String, lang: String): String {
        val markerRegex = Regex("<!--\\s*lang:([a-z]{2})\\s*-->", RegexOption.IGNORE_CASE)
        val matches = markerRegex.findAll(rawNotes).toList()
        if (matches.isEmpty()) return rawNotes.trim()

        val sections = mutableMapOf<String, String>()
        for (i in matches.indices) {
            val code = matches[i].groupValues[1].lowercase()
            val start = matches[i].range.last + 1
            val end = if (i + 1 < matches.size) matches[i + 1].range.first else rawNotes.length
            sections[code] = rawNotes.substring(start, end).trim()
        }
        val safeLang = lang.lowercase()
        return sections[safeLang]
            ?: sections["uk"]
            ?: sections.values.firstOrNull()
            ?: rawNotes.trim()
    }

    /** Преобразует простой Markdown (**жирный**, ### Заголовок, - пункт) в аккуратный Spannable-текст. */
    private fun formatReleaseNotes(raw: String, accentColor: Int): CharSequence {
        val sb = SpannableStringBuilder()
        val boldRegex = Regex("\\*\\*(.+?)\\*\\*")
        val lines = raw.replace("\r\n", "\n").lines()

        lines.forEachIndexed { idx, origLine ->
            val trimmed = origLine.trim()
            if (trimmed.isEmpty()) {
                if (sb.isNotEmpty() && !sb.endsWith("\n\n")) sb.append("\n")
                return@forEachIndexed
            }
            if (sb.isNotEmpty() && !sb.endsWith("\n")) sb.append("\n")

            if (trimmed.startsWith("#")) {
                val heading = trimmed.trimStart('#').trim()
                val start = sb.length
                sb.append(heading)
                sb.setSpan(StyleSpan(Typeface.BOLD), start, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                sb.setSpan(ForegroundColorSpan(accentColor), start, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                sb.append("\n")
                return@forEachIndexed
            }

            val lineBody = when {
                trimmed.startsWith("- ") -> "• " + trimmed.substring(2)
                trimmed.startsWith("* ") -> "• " + trimmed.substring(2)
                else -> trimmed
            }

            var cursor = 0
            for (m in boldRegex.findAll(lineBody)) {
                if (m.range.first > cursor) {
                    sb.append(lineBody.substring(cursor, m.range.first))
                }
                val bStart = sb.length
                sb.append(m.groupValues[1])
                sb.setSpan(StyleSpan(Typeface.BOLD), bStart, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                sb.setSpan(ForegroundColorSpan(Color.WHITE), bStart, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                cursor = m.range.last + 1
            }
            if (cursor < lineBody.length) {
                sb.append(lineBody.substring(cursor))
            }
            if (idx < lines.lastIndex) {
                sb.append("\n")
            }
        }
        return sb.toString().let { if (it.isBlank()) raw else sb }
    }

    private fun showUpdateDialog(context: Context, newVersion: String, notes: String, downloadUrl: String) {
        if (context is android.app.Activity && (context.isFinishing || context.isDestroyed)) return
        val ctx = LocaleHelper.wrap(context)
        val lang = LocaleHelper.getLanguage(context)
        val palette = AppTheme.getPalette(context)
        val density = ctx.resources.displayMetrics.density

        try {
            val dialog = Dialog(context)
            dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
            // Инфлейтим через контекст самой Activity (с темой), а переводы берём из ctx
            val view = LayoutInflater.from(context).inflate(R.layout.dialog_app_update, null)
            dialog.setContentView(view)
            dialog.window?.apply {
                setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
                setLayout(
                    (ctx.resources.displayMetrics.widthPixels * 0.90).toInt(),
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
            }

            val flIconBg = view.findViewById<FrameLayout>(R.id.fl_update_icon_bg)
            val ivIcon = view.findViewById<ImageView>(R.id.iv_update_icon)
            val tvTitle = view.findViewById<TextView>(R.id.tv_update_title)
            val tvBadge = view.findViewById<TextView>(R.id.tv_update_version_badge)
            val svNotes = view.findViewById<ScrollView>(R.id.sv_update_notes)
            val tvNotes = view.findViewById<TextView>(R.id.tv_update_notes)
            val btnLater = view.findViewById<TextView>(R.id.btn_update_later)
            val btnNow = view.findViewById<TextView>(R.id.btn_update_now)

            flIconBg.background = AppTheme.makeRoundedDrawable(
                fillColor = AppTheme.withAlpha(palette.powerOnAccent, 0x24),
                strokeColor = AppTheme.withAlpha(palette.powerOnAccent, 0x55),
                cornerDp = 12f,
                strokeDp = 1f,
                density = density
            )
            ivIcon.imageTintList = ColorStateList.valueOf(palette.powerOnAccent)

            tvTitle.text = ctx.getString(R.string.update_available_title_fmt, newVersion)
            tvBadge.text = "v$newVersion"
            tvBadge.setTextColor(palette.powerOnAccent)
            tvBadge.background = AppTheme.makeRoundedDrawable(
                fillColor = AppTheme.withAlpha(palette.powerOnAccent, 0x22),
                strokeColor = AppTheme.withAlpha(palette.powerOnAccent, 0x4D),
                cornerDp = 8f,
                strokeDp = 1f,
                density = density
            )

            tvNotes.background = AppTheme.makeRoundedDrawable(
                fillColor = palette.cardBgColor,
                strokeColor = palette.cardStrokeColor,
                cornerDp = 14f,
                strokeDp = 1f,
                density = density
            )

            val localizedNotes = extractLocalizedNotes(notes, lang).ifBlank {
                ctx.getString(R.string.update_default_notes)
            }
            tvNotes.text = formatReleaseNotes(localizedNotes, palette.powerOnAccent)
            svNotes.post {
                val maxH = (260 * density).toInt()
                if (svNotes.height > maxH) {
                    svNotes.layoutParams = svNotes.layoutParams.apply { height = maxH }
                }
            }

            btnLater.text = ctx.getString(R.string.update_btn_later)
            btnLater.background = AppTheme.makeRoundedDrawable(
                fillColor = Color.TRANSPARENT,
                strokeColor = Color.parseColor("#33FFFFFF"),
                cornerDp = 12f,
                strokeDp = 1f,
                density = density
            )
            btnNow.text = ctx.getString(R.string.update_btn_now)
            btnNow.background = AppTheme.makeRoundedDrawable(
                fillColor = palette.powerOnPrimaryFill,
                strokeColor = Color.TRANSPARENT,
                cornerDp = 12f,
                strokeDp = 0f,
                density = density
            )
            btnNow.setTextColor(palette.powerOnPrimaryText)

            btnLater.setOnClickListener { dialog.dismiss() }
            btnNow.setOnClickListener {
                dialog.dismiss()
                openDownloadInBrowser(context, downloadUrl)
            }

            dialog.show()
        } catch (_: Throwable) {
            openDownloadInBrowser(context, downloadUrl)
        }
    }

    /** Открывает прямую ссылку на скачивание APK в браузере (без разрешения REQUEST_INSTALL_PACKAGES). */
    private fun openDownloadInBrowser(context: Context, downloadUrl: String) {
        val ctx = LocaleHelper.wrap(context)
        try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(downloadUrl)).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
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
