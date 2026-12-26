package com.sergey.powerwidget

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Единый построитель карточек ремонтов ЦЕК для окна на главном экране и раздела настроек.
 * Сохраняет исходный внешний вид карточек и добавляет сворачивание длинных списков адресов
 * с кнопкой «Показати повністю ⌄» / «Згорнути ^».
 */
object RepairCardHelper {

    private const val COLLAPSED_MAX_LINES = 3
    private const val COLLAPSE_CHAR_THRESHOLD = 140

    fun populateRepairsList(
        context: Context,
        container: LinearLayout,
        paired: List<Pair<RepairOutageItem, List<String>>>
    ) {
        container.removeAllViews()
        val density = context.resources.displayMetrics.density
        val vPad = (10 * density).toInt()
        val matchPad = (12 * density).toInt()
        val smallGap = (4 * density).toInt()

        paired.forEachIndexed { index, (item, matches) ->
            val isMatch = matches.isNotEmpty()
            val card = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                if (isMatch) {
                    setBackgroundResource(R.drawable.bg_repair_match_card)
                    setPadding(matchPad, vPad, matchPad, vPad)
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply {
                        topMargin = (6 * density).toInt()
                        bottomMargin = (4 * density).toInt()
                    }
                } else {
                    setPadding(0, vPad, 0, vPad)
                }
            }

            if (isMatch) {
                val tvBadge = TextView(context).apply {
                    text = context.getString(R.string.repair_match_badge_fmt, matches.joinToString(", "))
                    textSize = 12f
                    typeface = Typeface.DEFAULT_BOLD
                    setTextColor(Color.parseColor("#FBBF24"))
                    setPadding(0, 0, 0, smallGap)
                }
                card.addView(tvBadge)
            }

            val tvType = TextView(context).apply {
                text = context.getString(
                    if (item.isAccident) R.string.repair_type_accident else R.string.repair_type_planned
                )
                textSize = 13f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.parseColor(if (item.isAccident) "#F87171" else "#38BDF8"))
            }
            card.addView(tvType)

            if (item.start.isNotEmpty() || item.end.isNotEmpty()) {
                val tvPeriod = TextView(context).apply {
                    text = context.getString(R.string.repair_period_fmt, item.start, item.end)
                    textSize = 12f
                    setTextColor(Color.parseColor("#FDE68A"))
                    setPadding(0, smallGap, 0, 0)
                }
                card.addView(tvPeriod)
            }

            val isLongByText = item.addresses.length > COLLAPSE_CHAR_THRESHOLD ||
                item.addresses.count { it == '\n' } >= COLLAPSED_MAX_LINES

            val tvAddr = TextView(context).apply {
                text = item.addresses
                textSize = 13f
                setTextColor(Color.parseColor("#F2FFFFFF"))
                setPadding(0, smallGap, 0, 0)
                if (isLongByText) {
                    maxLines = COLLAPSED_MAX_LINES
                    ellipsize = TextUtils.TruncateAt.END
                }
            }
            card.addView(tvAddr)

            var tvReason: TextView? = null
            if (item.reason.isNotEmpty()) {
                tvReason = TextView(context).apply {
                    text = item.reason
                    textSize = 12f
                    setTextColor(Color.parseColor("#99FFFFFF"))
                    setPadding(0, smallGap, 0, 0)
                    visibility = if (isLongByText) View.GONE else View.VISIBLE
                }
                card.addView(tvReason)
            }

            // Кнопка сворачивания/раскрытия (показывается только если список реально длинный)
            val toggleBtn = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
                isClickable = true
                isFocusable = true
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    (36 * density).toInt()
                ).apply {
                    topMargin = (8 * density).toInt()
                }
                val outValue = TypedValue()
                if (context.theme.resolveAttribute(android.R.attr.selectableItemBackground, outValue, true)) {
                    foreground = context.getDrawable(outValue.resourceId)
                }
                visibility = if (isLongByText) View.VISIBLE else View.GONE
            }

            val tvToggle = TextView(context).apply {
                text = context.getString(R.string.repair_btn_show_full)
                textSize = 12.5f
                typeface = Typeface.DEFAULT_BOLD
            }
            val ivChevron = ImageView(context).apply {
                setImageResource(R.drawable.ic_chevron_down)
                contentDescription = null
                layoutParams = LinearLayout.LayoutParams(
                    (16 * density).toInt(),
                    (16 * density).toInt()
                ).apply {
                    marginStart = (6 * density).toInt()
                }
            }
            toggleBtn.addView(tvToggle)
            toggleBtn.addView(ivChevron)

            fun styleToggle(expanded: Boolean) {
                val fillColor: Int
                val strokeColor: Int
                val contentColor: Int
                if (!expanded) {
                    // Единый тёплый янтарно-золотой акцент в стиле темы «Ночная лампа»
                    fillColor = Color.parseColor("#1CF59E0B")
                    strokeColor = Color.parseColor("#66FBBF24")
                    contentColor = Color.parseColor("#FDE047")
                } else {
                    fillColor = Color.parseColor("#14FFFFFF")
                    strokeColor = Color.parseColor("#2EFFFFFF")
                    contentColor = Color.parseColor("#D9FFFFFF")
                }
                toggleBtn.background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = 10f * density
                    setColor(fillColor)
                    setStroke((1f * density).toInt().coerceAtLeast(1), strokeColor)
                }
                tvToggle.setTextColor(contentColor)
                ivChevron.setColorFilter(contentColor)
            }

            var isExpanded = false
            styleToggle(expanded = false)

            fun applyExpandState(expanded: Boolean, animateIcon: Boolean) {
                isExpanded = expanded
                if (expanded) {
                    tvAddr.maxLines = Integer.MAX_VALUE
                    tvAddr.ellipsize = null
                    tvReason?.visibility = View.VISIBLE
                    tvToggle.text = context.getString(R.string.repair_btn_collapse)
                } else {
                    tvAddr.maxLines = COLLAPSED_MAX_LINES
                    tvAddr.ellipsize = TextUtils.TruncateAt.END
                    tvReason?.visibility = View.GONE
                    tvToggle.text = context.getString(R.string.repair_btn_show_full)
                }
                styleToggle(expanded)
                val targetRot = if (expanded) 180f else 0f
                if (animateIcon) {
                    ivChevron.animate().rotation(targetRot).setDuration(180L).start()
                } else {
                    ivChevron.rotation = targetRot
                }
            }

            toggleBtn.setOnClickListener {
                applyExpandState(expanded = !isExpanded, animateIcon = true)
            }
            tvAddr.setOnClickListener {
                if (toggleBtn.visibility == View.VISIBLE) {
                    applyExpandState(expanded = !isExpanded, animateIcon = true)
                }
            }

            card.addView(toggleBtn)

            // Точная проверка после замера текста: на широком экране не показываем лишнюю кнопку,
            // а на узком — сворачиваем даже если текст чуть короче порога, но не влез в 3 строки.
            tvAddr.post {
                val layout = tvAddr.layout ?: return@post
                if (isLongByText && !isExpanded) {
                    val lastLine = (layout.lineCount - 1).coerceAtLeast(0)
                    val actuallyTruncated = layout.lineCount > COLLAPSED_MAX_LINES ||
                        layout.getEllipsisCount(lastLine) > 0
                    if (!actuallyTruncated) {
                        toggleBtn.visibility = View.GONE
                        tvReason?.visibility = View.VISIBLE
                    }
                } else if (!isLongByText && layout.lineCount > COLLAPSED_MAX_LINES) {
                    toggleBtn.visibility = View.VISIBLE
                    applyExpandState(expanded = false, animateIcon = false)
                }
            }

            container.addView(card)

            if (index < paired.lastIndex && !isMatch) {
                val divider = View(context).apply {
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        (1 * density).toInt().coerceAtLeast(1)
                    )
                    setBackgroundColor(Color.parseColor("#1AFFFFFF"))
                }
                container.addView(divider)
            }
        }
    }
}
