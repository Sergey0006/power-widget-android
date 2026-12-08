package com.sergey.powerwidget

import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.widget.ProgressBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/**
 * Экран запуска приложения: показывает фирменный логотип,
 * предварительно загружает график и датчик, проверяет наличие обновлений
 * и плавно открывает главный экран.
 */
class SplashActivity : AppCompatActivity() {

    private lateinit var centerBlock: View
    private lateinit var splashGlow: View
    private lateinit var pbSplash: ProgressBar
    private lateinit var tvSplashStatus: TextView
    private lateinit var tvSplashVersion: TextView

    private val mainHandler = Handler(Looper.getMainLooper())
    private val navigated = AtomicBoolean(false)
    private val animators = mutableListOf<ValueAnimator>()
    private var progressAnimator: ObjectAnimator? = null

    private val watchdogRunnable = Runnable {
        navigateToMain(freshFetched = PowerRepository.preloadedStatus != null)
    }

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(LocaleHelper.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_splash)
        configureSystemBars()

        centerBlock = findViewById(R.id.splash_center_block)
        splashGlow = findViewById(R.id.splash_glow)
        pbSplash = findViewById(R.id.pb_splash)
        tvSplashStatus = findViewById(R.id.tv_splash_status)
        tvSplashVersion = findViewById(R.id.tv_splash_version)

        val versionName = try {
            packageManager.getPackageInfo(packageName, 0).versionName ?: "2.0.0"
        } catch (_: Exception) {
            "2.0.0"
        }
        tvSplashVersion.text = getString(R.string.splash_version_fmt, versionName)

        startIntroAnimations()
        mainHandler.postDelayed(watchdogRunnable, 4500L)
        runStartupSequence()
    }

    private fun configureSystemBars() {
        window.statusBarColor = Color.parseColor("#090D16")
        window.navigationBarColor = Color.parseColor("#090D16")
        WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightStatusBars = false
    }

    private fun startIntroAnimations() {
        centerBlock.alpha = 0f
        centerBlock.scaleX = 0.9f
        centerBlock.scaleY = 0.9f

        val alphaIn = ObjectAnimator.ofFloat(centerBlock, View.ALPHA, 0f, 1f)
        val scaleXIn = ObjectAnimator.ofFloat(centerBlock, View.SCALE_X, 0.9f, 1f)
        val scaleYIn = ObjectAnimator.ofFloat(centerBlock, View.SCALE_Y, 0.9f, 1f)
        AnimatorSet().apply {
            playTogether(alphaIn, scaleXIn, scaleYIn)
            duration = 450L
            interpolator = DecelerateInterpolator()
            start()
        }

        val glowScaleX = ObjectAnimator.ofFloat(splashGlow, View.SCALE_X, 0.90f, 1.12f).apply {
            duration = 1400L
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.REVERSE
        }
        val glowScaleY = ObjectAnimator.ofFloat(splashGlow, View.SCALE_Y, 0.90f, 1.12f).apply {
            duration = 1400L
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.REVERSE
        }
        val glowAlpha = ObjectAnimator.ofFloat(splashGlow, View.ALPHA, 0.55f, 1.0f).apply {
            duration = 1400L
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.REVERSE
        }
        glowScaleX.start()
        glowScaleY.start()
        glowAlpha.start()
        animators.addAll(listOf(glowScaleX, glowScaleY, glowAlpha))
    }

    private fun updateStage(progress: Int, statusText: String) {
        runOnUiThread {
            if (isFinishing || isDestroyed) return@runOnUiThread
            tvSplashStatus.text = statusText
            progressAnimator?.cancel()
            progressAnimator = ObjectAnimator.ofInt(pbSplash, "progress", pbSplash.progress, progress).apply {
                duration = 240L
                interpolator = DecelerateInterpolator()
                start()
            }
        }
    }

    private fun runStartupSequence() {
        thread {
            val startTime = System.currentTimeMillis()
            var onlineStatus: PowerStatusData? = null
            var updateInfo: AppUpdater.UpdateInfo? = null

            try {
                // Первый вход нового пользователя — открываем мастер настройки (язык, очереди, адрес)
                if (QueuePrefs.needsOnboarding(this)) {
                    val remain = 450L - (System.currentTimeMillis() - startTime)
                    if (remain > 0) Thread.sleep(remain)
                    runOnUiThread {
                        if (!isFinishing && !isDestroyed) {
                            startActivity(Intent(this, OnboardingActivity::class.java))
                            overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
                            finish()
                        }
                    }
                    return@thread
                }

                // Этап 1: подготовка локальных сервисов и очереди
                updateStage(22, getString(R.string.splash_step_init))
                PowerNotificationManager.createChannels(this)
                NotificationScheduler.syncAll(this)
                val queue = QueuePrefs.getPrimaryQueue(this)
                QueuePrefs.setSelectedViewQueue(this, queue)

                val hasNet = PowerRepository.isNetworkAvailable(this)
                val hasCache = PowerRepository.getCachedStatus(this, queue) != null
                if (!hasNet && hasCache) {
                    // В офлайне с готовым кэшем не ждём сеть — сразу открываем главный экран
                    updateStage(100, getString(R.string.splash_step_ready))
                    val remain = 650L - (System.currentTimeMillis() - startTime)
                    if (remain > 0) Thread.sleep(remain)
                    navigateToMain(freshFetched = false)
                    return@thread
                }

                // Этап 2: быстрая загрузка графика/датчика и (не чаще раза в сутки) проверка обновлений
                updateStage(55, getString(R.string.splash_step_schedule))
                val checkUpdatesToday = hasNet && AppUpdater.shouldRunAutoCheck(this)
                val scheduleLatch = CountDownLatch(1)
                val updateLatch = CountDownLatch(if (checkUpdatesToday) 1 else 0)

                thread {
                    try {
                        val outcome = PowerRepository.fetchStatus(
                            this,
                            queue,
                            maxAttempts = 1,
                            connectTimeoutMs = 2400,
                            readTimeoutMs = 2600
                        )
                        val fresh = outcome.status
                        if (fresh != null) {
                            onlineStatus = fresh
                            PowerRepository.preloadedStatus = fresh
                            PowerNotificationManager.handleStatusUpdate(this, fresh, allowNotify = false)
                            NotificationScheduler.scheduleReminders(this)
                        }
                    } finally {
                        scheduleLatch.countDown()
                    }
                }

                if (checkUpdatesToday) {
                    thread {
                        try {
                            updateInfo = AppUpdater.fetchLatestUpdateInfo(this, timeoutMs = 2500)
                        } finally {
                            updateLatch.countDown()
                        }
                    }
                }

                scheduleLatch.await(2600L, TimeUnit.MILLISECONDS)

                // Этап 3: ожидание ответа проверки обновлений (только если она нужна сегодня)
                if (checkUpdatesToday) {
                    updateStage(82, getString(R.string.splash_step_update))
                    updateLatch.await(1000L, TimeUnit.MILLISECONDS)

                    val foundUpdate = updateInfo
                    if (foundUpdate != null) {
                        AppUpdater.pendingUpdate = foundUpdate
                        updateStage(94, getString(R.string.splash_step_update_found_fmt, foundUpdate.version))
                        Thread.sleep(450L)
                    }
                }

                // Этап 4: завершение и плавный вход в главный экран (не короче 1150 мс)
                updateStage(100, getString(R.string.splash_step_ready))
                val elapsed = System.currentTimeMillis() - startTime
                val remain = 1150L - elapsed
                if (remain > 0) {
                    Thread.sleep(remain)
                }
            } catch (_: InterruptedException) {
                // Игнорируем прерывание при закрытии активности
            } catch (_: Exception) {
                // Даже при сбое на старте всё равно переходим в главный экран с офлайн-кэшем
            }

            navigateToMain(freshFetched = onlineStatus != null)
        }
    }

    @Suppress("DEPRECATION")
    private fun navigateToMain(freshFetched: Boolean) {
        if (!navigated.compareAndSet(false, true)) return
        runOnUiThread {
            mainHandler.removeCallbacks(watchdogRunnable)
            if (isFinishing || isDestroyed) return@runOnUiThread
            val intent = Intent(this, MainActivity::class.java).apply {
                putExtra(MainActivity.EXTRA_FROM_SPLASH, true)
                putExtra(MainActivity.EXTRA_FRESH_FETCHED, freshFetched)
            }
            startActivity(intent)
            overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
            finish()
        }
    }

    override fun onDestroy() {
        mainHandler.removeCallbacks(watchdogRunnable)
        progressAnimator?.cancel()
        animators.forEach { it.cancel() }
        animators.clear()
        super.onDestroy()
    }
}
