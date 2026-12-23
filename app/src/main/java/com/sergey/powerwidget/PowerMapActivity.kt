package com.sergey.powerwidget

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.ProgressBar
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import com.google.android.material.button.MaterialButton

/**
 * Встроенный экран интерактивной карты отключений и датчиков Жёлтых Вод.
 */
class PowerMapActivity : AppCompatActivity() {

    companion object {
        const val MAP_URL = "https://pm-schedule-bot.onrender.com/map"
    }

    private lateinit var rootLayout: View
    private lateinit var headerLayout: View
    private lateinit var btnBack: View
    private lateinit var btnRefresh: View
    private lateinit var btnBrowser: View
    private lateinit var progressBar: ProgressBar
    private lateinit var webView: WebView
    private lateinit var errorLayout: View
    private lateinit var btnRetry: MaterialButton

    private var hasMainFrameError = false

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(LocaleHelper.wrap(newBase))
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_power_map)

        rootLayout = findViewById(R.id.power_map_root)
        headerLayout = findViewById(R.id.power_map_header)
        btnBack = findViewById(R.id.btn_map_back)
        btnRefresh = findViewById(R.id.btn_map_refresh)
        btnBrowser = findViewById(R.id.btn_map_browser)
        progressBar = findViewById(R.id.progress_map_load)
        webView = findViewById(R.id.web_power_map)
        errorLayout = findViewById(R.id.layout_map_error)
        btnRetry = findViewById(R.id.btn_map_retry)

        applyTheme()
        configureWebView()

        btnBack.setOnClickListener { finish() }
        btnRefresh.setOnClickListener { reloadMap(forceFresh = true) }
        btnRetry.setOnClickListener { reloadMap(forceFresh = true) }
        btnBrowser.setOnClickListener {
            runCatching {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(MAP_URL)))
            }
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                finish()
            }
        })

        reloadMap()
    }

    private fun applyTheme() {
        val palette = AppTheme.getPalette(this)
        window.statusBarColor = palette.baseBgColor
        window.navigationBarColor = palette.baseBgColor
        WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightStatusBars = false

        rootLayout.setBackgroundColor(palette.baseBgColor)
        headerLayout.setBackgroundColor(palette.baseBgColor)
        webView.setBackgroundColor(palette.baseBgColor)
        progressBar.progressTintList = ColorStateList.valueOf(palette.powerOnAccent)
        btnRetry.backgroundTintList = ColorStateList.valueOf(palette.powerOnPrimaryFill)
        btnRetry.setTextColor(palette.powerOnPrimaryText)
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun configureWebView() {
        webView.setLayerType(View.LAYER_TYPE_HARDWARE, null)
        webView.overScrollMode = View.OVER_SCROLL_NEVER

        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            cacheMode = WebSettings.LOAD_DEFAULT
            useWideViewPort = true
            loadWithOverviewMode = true
            setSupportZoom(false)
            builtInZoomControls = false
            displayZoomControls = false
            allowFileAccess = false
            allowContentAccess = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        }

        webView.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                progressBar.progress = newProgress
                progressBar.visibility = if (newProgress in 1..99) View.VISIBLE else View.GONE
            }
        }

        webView.webViewClient = object : WebViewClient() {
            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                hasMainFrameError = false
                errorLayout.visibility = View.GONE
                progressBar.visibility = View.VISIBLE
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                progressBar.visibility = View.GONE
                if (!hasMainFrameError) {
                    errorLayout.visibility = View.GONE
                }
            }

            override fun onReceivedError(
                view: WebView?,
                request: WebResourceRequest?,
                error: WebResourceError?
            ) {
                if (request?.isForMainFrame == true) {
                    hasMainFrameError = true
                    progressBar.visibility = View.GONE
                    errorLayout.visibility = View.VISIBLE
                }
            }

            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest?
            ): Boolean {
                val uri = request?.url ?: return false
                val host = uri.host.orEmpty()
                if (host == "pm-schedule-bot.onrender.com") {
                    return false
                }
                runCatching {
                    startActivity(Intent(Intent.ACTION_VIEW, uri))
                }
                return true
            }
        }
    }

    private fun reloadMap(forceFresh: Boolean = false) {
        hasMainFrameError = false
        errorLayout.visibility = View.GONE
        progressBar.progress = 10
        progressBar.visibility = View.VISIBLE
        if (forceFresh) {
            webView.clearCache(false)
        }
        if (webView.url == null) {
            webView.loadUrl(MAP_URL)
        } else {
            webView.reload()
        }
    }

    override fun onResume() {
        super.onResume()
        webView.onResume()
    }

    override fun onPause() {
        webView.onPause()
        super.onPause()
    }

    override fun onDestroy() {
        (webView.parent as? ViewGroup)?.removeView(webView)
        webView.stopLoading()
        webView.webChromeClient = null
        webView.destroy()
        super.onDestroy()
    }
}
