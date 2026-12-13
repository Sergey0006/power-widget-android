package com.sergey.powerwidget

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import com.google.android.material.button.MaterialButton

/**
 * Общие UI-компоненты для выбора из 12 очередей ЦЕК (1.1–6.2),
 * выбора основной очереди уведомлений и отображения подсказок улиц.
 */
object QueuePickerUi {

    private fun dp(context: Context, value: Float): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value, context.resources.displayMetrics)
            .toInt()
            .coerceAtLeast(1)

    /**
     * Отрисовывает сетку из 12 очередей (по 4 в 3 ряда) с отметкой датчика 📡 и основной очереди ★.
     */
    fun renderQueueGrid(
        context: Context,
        container: LinearLayout,
        selectedQueues: Set<String>,
        primaryQueue: String? = null,
        multiSelect: Boolean = true,
        columns: Int = 3,
        onQueueClick: (String) -> Unit
    ) {
        container.removeAllViews()
        val density = context.resources.displayMetrics.density
        val palette = AppTheme.getPalette(context)
        val gap = (6 * density).toInt()
        val strokePx = density.toInt().coerceAtLeast(1)
        val activeTint = ColorStateList.valueOf(palette.powerOnPrimaryFill)
        val favTint = ColorStateList.valueOf(AppTheme.withAlpha(palette.powerOnPrimaryFill, 0x2E))
        val clearTint = ColorStateList.valueOf(Color.TRANSPARENT)
        val strokeActive = ColorStateList.valueOf(palette.powerOnAccent)
        val strokeIdle = ColorStateList.valueOf(Color.parseColor("#33FFFFFF"))
        val textMuted = Color.parseColor("#CCFFFFFF")

        val isZvOnly = QueuePrefs.isZhovtiVodyOnly(context)

        // Компактный переключатель «Жёлтые Воды (4) | Все ЦЕК (12)» прямо над сеткой выбора очередей
        val filterRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = (8 * density).toInt()
            }
            setPadding(dp(context, 3f), dp(context, 3f), dp(context, 3f), dp(context, 3f))
            background = AppTheme.makeRoundedDrawable(
                fillColor = palette.cardBgColor,
                strokeColor = Color.parseColor("#26FFFFFF"),
                cornerDp = 11f,
                strokeDp = 1f,
                density = density
            )
        }
        val activeFilterBg = AppTheme.makeRoundedDrawable(
            fillColor = palette.powerOnPrimaryFill,
            strokeColor = Color.TRANSPARENT,
            cornerDp = 8.5f,
            strokeDp = 0f,
            density = density
        )
        fun makeFilterTab(title: String, active: Boolean, targetZvOnly: Boolean): TextView = TextView(context).apply {
            layoutParams = LinearLayout.LayoutParams(0, dp(context, 32f), 1f)
            gravity = android.view.Gravity.CENTER
            text = title
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            background = if (active) activeFilterBg else null
            setTextColor(if (active) palette.powerOnPrimaryText else Color.parseColor("#A6FFFFFF"))
            setOnClickListener {
                if (QueuePrefs.isZhovtiVodyOnly(context) != targetZvOnly) {
                    QueuePrefs.setZhovtiVodyOnly(context, targetZvOnly)
                    renderQueueGrid(context, container, selectedQueues, primaryQueue, multiSelect, columns, onQueueClick)
                }
            }
        }
        filterRow.addView(makeFilterTab(context.getString(R.string.queue_filter_zv), isZvOnly, true))
        filterRow.addView(makeFilterTab(context.getString(R.string.queue_filter_all), !isZvOnly, false))
        container.addView(filterRow)

        val visibleQueues = if (isZvOnly) {
            QueuePrefs.sortQueues(QueuePrefs.ZHOVTI_VODY_QUEUES + selectedQueues)
        } else {
            QueuePrefs.ALL_QUEUES
        }
        val effectiveCols = if (visibleQueues.size <= 4) 2 else columns
        val rows = visibleQueues.chunked(effectiveCols)
        rows.forEachIndexed { rowIdx, rowQueues ->
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply {
                    if (rowIdx < rows.lastIndex) bottomMargin = gap
                }
            }

            rowQueues.forEachIndexed { colIdx, q ->
                val isSelected = q in selectedQueues
                val isPrimary = (q == primaryQueue)
                val sensorIcon = if (QueuePrefs.hasSensor(q)) " 📡" else ""
                val prefix = if (multiSelect && isPrimary && selectedQueues.size > 1) "★ " else ""

                val btn = MaterialButton(
                    context,
                    null,
                    com.google.android.material.R.attr.materialButtonOutlinedStyle
                ).apply {
                    layoutParams = LinearLayout.LayoutParams(0, dp(context, 44f), 1f).apply {
                        if (colIdx > 0) marginStart = gap
                    }
                    text = "$prefix$q$sensorIcon"
                    isAllCaps = false
                    textSize = 13.5f
                    typeface = Typeface.DEFAULT_BOLD
                    insetTop = 0
                    insetBottom = 0
                    setPadding(dp(context, 4f), 0, dp(context, 4f), 0)
                    cornerRadius = dp(context, 12f)

                    if (isSelected && (!multiSelect || isPrimary || selectedQueues.size == 1)) {
                        backgroundTintList = activeTint
                        strokeWidth = 0
                        setTextColor(Color.WHITE)
                    } else if (isSelected) {
                        backgroundTintList = favTint
                        strokeColor = strokeActive
                        strokeWidth = strokePx
                        setTextColor(Color.WHITE)
                    } else {
                        backgroundTintList = clearTint
                        strokeColor = strokeIdle
                        strokeWidth = strokePx
                        setTextColor(textMuted)
                    }

                    setOnClickListener { onQueueClick(q) }
                }
                row.addView(btn)
            }
            container.addView(row)
        }
    }

    /** Отрисовывает ряд чипов для выбора основной ★ очереди уведомлений среди избранных. */
    fun renderPrimaryChips(
        context: Context,
        container: LinearLayout,
        favorites: List<String>,
        primaryQueue: String,
        onPickPrimary: (String) -> Unit
    ) {
        container.removeAllViews()
        val palette = AppTheme.getPalette(context)
        val gap = dp(context, 6f)
        val strokePx = dp(context, 1f)
        val activeTint = ColorStateList.valueOf(palette.powerOnPrimaryFill)
        val clearTint = ColorStateList.valueOf(Color.TRANSPARENT)
        val strokeIdle = ColorStateList.valueOf(Color.parseColor("#33FFFFFF"))

        favorites.forEachIndexed { idx, q ->
            val isPrimary = (q == primaryQueue)
            val btn = MaterialButton(
                context,
                null,
                com.google.android.material.R.attr.materialButtonOutlinedStyle
            ).apply {
                layoutParams = LinearLayout.LayoutParams(0, dp(context, 38f), 1f).apply {
                    if (idx > 0) marginStart = gap
                }
                text = if (isPrimary) "★ $q" else q
                isAllCaps = false
                textSize = 13f
                typeface = Typeface.DEFAULT_BOLD
                insetTop = 0
                insetBottom = 0
                setPadding(dp(context, 4f), 0, dp(context, 4f), 0)
                cornerRadius = dp(context, 10f)

                if (isPrimary) {
                    backgroundTintList = activeTint
                    strokeWidth = 0
                    setTextColor(Color.WHITE)
                } else {
                    backgroundTintList = clearTint
                    strokeColor = strokeIdle
                    strokeWidth = strokePx
                    setTextColor(Color.parseColor("#CCFFFFFF"))
                }
                setOnClickListener { onPickPrimary(q) }
            }
            container.addView(btn)
        }
    }

    /** Отрисовывает чипы вкл/выкл колокольчика уведомлений 🔔/🔕 для каждой избранной очереди. */
    fun renderNotifToggleChips(
        context: Context,
        container: LinearLayout,
        favorites: List<String>,
        mutedQueues: Set<String>,
        onToggle: (String) -> Unit
    ) {
        container.removeAllViews()
        val palette = AppTheme.getPalette(context)
        val gap = dp(context, 6f)
        val strokePx = dp(context, 1f)
        val enabledBg = ColorStateList.valueOf(AppTheme.withAlpha(palette.powerOnPrimaryFill, 0x33))
        val enabledStroke = ColorStateList.valueOf(palette.powerOnAccent)
        val mutedBg = ColorStateList.valueOf(Color.TRANSPARENT)
        val mutedStroke = ColorStateList.valueOf(Color.parseColor("#33FFFFFF"))

        favorites.forEachIndexed { idx, q ->
            val enabled = q !in mutedQueues
            val btn = MaterialButton(
                context,
                null,
                com.google.android.material.R.attr.materialButtonOutlinedStyle
            ).apply {
                layoutParams = LinearLayout.LayoutParams(0, dp(context, 38f), 1f).apply {
                    if (idx > 0) marginStart = gap
                }
                text = if (enabled) "🔔 $q" else "🔕 $q"
                isAllCaps = false
                textSize = 12.5f
                typeface = Typeface.DEFAULT_BOLD
                insetTop = 0
                insetBottom = 0
                setPadding(dp(context, 4f), 0, dp(context, 4f), 0)
                cornerRadius = dp(context, 10f)
                backgroundTintList = if (enabled) enabledBg else mutedBg
                strokeColor = if (enabled) enabledStroke else mutedStroke
                strokeWidth = strokePx
                setTextColor(if (enabled) Color.WHITE else Color.parseColor("#88FFFFFF"))
                setOnClickListener { onToggle(q) }
            }
            container.addView(btn)
        }
    }

    /** Отрисовывает список подсказок улиц (общий для настроек и первого входа). */
    fun renderStreetSuggestions(
        context: Context,
        container: LinearLayout,
        suggestions: List<StreetSuggestion>,
        onPick: (StreetSuggestion) -> Unit
    ) {
        container.removeAllViews()
        if (suggestions.isEmpty()) {
            container.visibility = View.GONE
            return
        }
        container.visibility = View.VISIBLE
        val density = context.resources.displayMetrics.density
        val padH = (12 * density).toInt()
        val padV = (9 * density).toInt()

        suggestions.forEachIndexed { index, item ->
            val row = TextView(context).apply {
                val hintText = when {
                    item.isCorrection -> context.getString(R.string.suggestion_typo_hint)
                    !item.matchedAlias.isNullOrEmpty() ->
                        context.getString(R.string.suggestion_alias_fmt, item.matchedAlias)
                    else -> ""
                }
                text = if (hintText.isNotEmpty()) "${item.officialName} ($hintText)" else item.officialName
                textSize = 13f
                setTextColor(Color.parseColor("#F2FFFFFF"))
                setPadding(padH, padV, padH, padV)
                setOnClickListener { onPick(item) }
            }
            container.addView(row)
            if (index < suggestions.lastIndex) {
                val divider = View(context).apply {
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        density.toInt().coerceAtLeast(1)
                    )
                    setBackgroundColor(Color.parseColor("#1AFFFFFF"))
                }
                container.addView(divider)
            }
        }
    }
}
