package com.sergey.powerwidget

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import com.google.android.material.button.MaterialButton
import kotlin.concurrent.thread

/**
 * Пошаговый мастер первого входа:
 * 1) Выбор языка (в 1 тап);
 * 2) Выбор 1–4 избранных очередей ЦЕК (1.1–6.2) и основной очереди для уведомлений;
 * 3) Необязательный ввод адреса в Жёлтых Водах для уведомлений о ремонтах.
 */
class OnboardingActivity : AppCompatActivity() {

    private var currentStep = STEP_LANGUAGE
    private val selectedFavorites = mutableListOf<String>()
    private var primaryQueue = PowerWidgetProvider.DEFAULT_QUEUE
    private var cachedRepairs: List<RepairOutageItem> = emptyList()
    private var suppressSuggestions = false

    private lateinit var tvStep: TextView
    private lateinit var stepLanguage: LinearLayout
    private lateinit var stepQueues: LinearLayout
    private lateinit var stepAddress: LinearLayout

    private lateinit var queuesGrid: LinearLayout
    private lateinit var tvSelectedCount: TextView
    private lateinit var primaryBlock: LinearLayout
    private lateinit var primaryChips: LinearLayout
    private lateinit var btnQueuesNext: MaterialButton

    private lateinit var etStreet: EditText
    private lateinit var llSuggestions: LinearLayout
    private lateinit var etHouse: EditText

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(LocaleHelper.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_onboarding)
        window.statusBarColor = Color.parseColor("#090D16")
        WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightStatusBars = false

        currentStep = intent.getIntExtra(EXTRA_STEP, STEP_LANGUAGE).coerceIn(STEP_LANGUAGE, STEP_ADDRESS)
        cachedRepairs = PowerRepository.getCachedRepairs(this)

        val savedQueueArg = intent.getStringArrayListExtra(EXTRA_FAVORITES)
        if (!savedQueueArg.isNullOrEmpty()) {
            selectedFavorites.addAll(savedQueueArg.filter { it in QueuePrefs.ALL_QUEUES }.take(QueuePrefs.MAX_FAVORITES))
            primaryQueue = intent.getStringExtra(EXTRA_PRIMARY) ?: selectedFavorites.first()
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when (currentStep) {
                    STEP_ADDRESS -> {
                        currentStep = STEP_QUEUES
                        renderStep()
                    }
                    STEP_QUEUES -> {
                        currentStep = STEP_LANGUAGE
                        renderStep()
                    }
                    else -> finish()
                }
            }
        })

        initViews()
        setupListeners()
        renderStep()
        preloadServerDataInBackground()
    }

    private fun initViews() {
        tvStep = findViewById(R.id.onb_tv_step)
        stepLanguage = findViewById(R.id.onb_step_language)
        stepQueues = findViewById(R.id.onb_step_queues)
        stepAddress = findViewById(R.id.onb_step_address)

        queuesGrid = findViewById(R.id.onb_queues_grid)
        tvSelectedCount = findViewById(R.id.onb_tv_selected_count)
        primaryBlock = findViewById(R.id.onb_primary_block)
        primaryChips = findViewById(R.id.onb_primary_chips)
        btnQueuesNext = findViewById(R.id.onb_btn_queues_next)

        etStreet = findViewById(R.id.onb_et_street)
        llSuggestions = findViewById(R.id.onb_ll_suggestions)
        etHouse = findViewById(R.id.onb_et_house)
    }

    private fun preloadServerDataInBackground() {
        thread {
            val outcome = PowerRepository.fetchStatus(
                this,
                primaryQueue,
                maxAttempts = 1,
                connectTimeoutMs = 4000,
                readTimeoutMs = 5000
            )
            outcome.status?.let {
                cachedRepairs = it.repairs
            }
        }
    }

    private fun setupListeners() {
        findViewById<View>(R.id.onb_btn_lang_uk).setOnClickListener { pickLanguage(LocaleHelper.LANG_UK) }
        findViewById<View>(R.id.onb_btn_lang_ru).setOnClickListener { pickLanguage(LocaleHelper.LANG_RU) }
        findViewById<View>(R.id.onb_btn_lang_en).setOnClickListener { pickLanguage(LocaleHelper.LANG_EN) }

        findViewById<View>(R.id.onb_btn_queues_back).setOnClickListener {
            currentStep = STEP_LANGUAGE
            renderStep()
        }

        btnQueuesNext.setOnClickListener {
            if (selectedFavorites.isEmpty()) {
                Toast.makeText(this, getString(R.string.onb_pick_at_least_one), Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            currentStep = STEP_ADDRESS
            renderStep()
        }

        etStreet.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                if (suppressSuggestions) {
                    suppressSuggestions = false
                    return
                }
                val query = s?.toString().orEmpty()
                QueuePickerUi.renderStreetSuggestions(
                    this@OnboardingActivity,
                    llSuggestions,
                    AddressMatcher.suggestStreets(this@OnboardingActivity, query, cachedRepairs)
                ) { suggestion ->
                    suppressSuggestions = true
                    etStreet.setText(suggestion.officialName)
                    etStreet.setSelection(suggestion.officialName.length)
                    llSuggestions.visibility = View.GONE
                    etHouse.requestFocus()
                }
            }
        })

        findViewById<View>(R.id.onb_btn_addr_skip).setOnClickListener { finishOnboarding(saveAddress = false) }
        findViewById<View>(R.id.onb_btn_addr_done).setOnClickListener { finishOnboarding(saveAddress = true) }
    }

    private fun pickLanguage(langCode: String) {
        LocaleHelper.setLanguage(this, langCode)
        // Перезапускаем мастер сразу на шаге 2 с новой локалью, чтобы подтянулись все ресурсы
        val nextIntent = Intent(this, OnboardingActivity::class.java).apply {
            putExtra(EXTRA_STEP, STEP_QUEUES)
            if (selectedFavorites.isNotEmpty()) {
                putStringArrayListExtra(EXTRA_FAVORITES, ArrayList(selectedFavorites))
                putExtra(EXTRA_PRIMARY, primaryQueue)
            }
        }
        startActivity(nextIntent)
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
        finish()
    }

    private fun renderStep() {
        tvStep.text = getString(R.string.onb_step_fmt, currentStep)
        stepLanguage.visibility = if (currentStep == STEP_LANGUAGE) View.VISIBLE else View.GONE
        stepQueues.visibility = if (currentStep == STEP_QUEUES) View.VISIBLE else View.GONE
        stepAddress.visibility = if (currentStep == STEP_ADDRESS) View.VISIBLE else View.GONE

        if (currentStep == STEP_QUEUES) {
            renderQueuesStep()
        }
    }

    private fun renderQueuesStep() {
        QueuePickerUi.renderQueueGrid(
            context = this,
            container = queuesGrid,
            selectedQueues = selectedFavorites.toSet(),
            primaryQueue = primaryQueue,
            multiSelect = true,
            columns = 3
        ) { q ->
            if (q in selectedFavorites) {
                selectedFavorites.remove(q)
                if (primaryQueue == q) {
                    primaryQueue = selectedFavorites.firstOrNull() ?: PowerWidgetProvider.DEFAULT_QUEUE
                }
            } else {
                if (selectedFavorites.size >= QueuePrefs.MAX_FAVORITES) {
                    Toast.makeText(this, getString(R.string.onb_max_favorites_toast), Toast.LENGTH_SHORT).show()
                    return@renderQueueGrid
                }
                if (selectedFavorites.isEmpty()) {
                    primaryQueue = q
                }
                selectedFavorites.add(q)
            }
            val sorted = QueuePrefs.sortQueues(selectedFavorites)
            selectedFavorites.clear()
            selectedFavorites.addAll(sorted)
            renderQueuesStep()
        }

        tvSelectedCount.text = getString(R.string.onb_selected_count_fmt, selectedFavorites.size)
        btnQueuesNext.isEnabled = selectedFavorites.isNotEmpty()
        btnQueuesNext.alpha = if (selectedFavorites.isNotEmpty()) 1.0f else 0.5f

        if (selectedFavorites.size >= 2) {
            primaryBlock.visibility = View.VISIBLE
            QueuePickerUi.renderPrimaryChips(
                context = this,
                container = primaryChips,
                favorites = selectedFavorites,
                primaryQueue = primaryQueue
            ) { newPrimary ->
                primaryQueue = newPrimary
                renderQueuesStep()
            }
        } else {
            primaryBlock.visibility = View.GONE
        }
    }

    private fun finishOnboarding(saveAddress: Boolean) {
        val finalFavs = if (selectedFavorites.isEmpty()) listOf(PowerWidgetProvider.DEFAULT_QUEUE) else selectedFavorites
        val finalPrimary = if (primaryQueue in finalFavs) primaryQueue else finalFavs.first()
        QueuePrefs.saveFavorites(this, finalFavs, finalPrimary)

        if (saveAddress) {
            val streetRaw = etStreet.text.toString().trim()
            val houseRaw = etHouse.text.toString().trim()
            if (streetRaw.isNotEmpty()) {
                AddressMatcher.addAddress(this, streetRaw, houseRaw, cachedRepairs)
            }
        }

        NotificationScheduler.syncAll(this)
        val mainIntent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            putExtra(MainActivity.EXTRA_FROM_SPLASH, true)
            putExtra(MainActivity.EXTRA_FRESH_FETCHED, false)
        }
        startActivity(mainIntent)
        finish()
    }

    companion object {
        private const val STEP_LANGUAGE = 1
        private const val STEP_QUEUES = 2
        private const val STEP_ADDRESS = 3
        private const val EXTRA_STEP = "extra_step"
        private const val EXTRA_FAVORITES = "extra_favorites"
        private const val EXTRA_PRIMARY = "extra_primary"
    }
}
