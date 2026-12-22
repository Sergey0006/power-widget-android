package com.sergey.powerwidget

import android.animation.Animator
import android.animation.Keyframe
import android.animation.ObjectAnimator
import android.animation.PropertyValuesHolder
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.animation.DecelerateInterpolator
import java.util.WeakHashMap
import kotlin.math.min

/**
 * Лёгкие анимации карточек главного экрана.
 *
 * 1. [cascadeIn] — каскадное появление при входе и смене очереди: карточки по очереди сверху вниз
 *    плавно выезжают снизу (задержка ~45 мс между блоками).
 * 2. [refreshWave] — волна при ручном обновлении: текст не пропадает, по карточкам сверху вниз
 *    проходит короткий импульс (лёгкое «вдохновение» масштаба и подсветка).
 *
 * Все аниматоры учитывают системную настройку «Масштаб анимации» (при 0 эффект пропадает сам).
 * Вызывать только из UI-потока.
 */
object CardAnimator {
    private const val CASCADE_STAGGER_MS = 45L
    private const val CASCADE_TOTAL_STAGGER_CAP_MS = 360L
    private const val CASCADE_DURATION_MS = 260L
    private const val CASCADE_SHIFT_DP = 20f

    private const val WAVE_SPAN_MS = 140L
    private const val WAVE_PULSE_MS = 220L
    private const val WAVE_SCALE_PEAK = 1.012f
    private const val WAVE_ALPHA_DIP = 0.86f

    /** Запущенные аниматоры по карточкам — чтобы новая анимация корректно прерывала старую. */
    private val running = WeakHashMap<View, Animator>()

    private fun resetToNeutral(v: View) {
        running.remove(v)?.cancel()
        v.alpha = 1f
        v.translationY = 0f
        v.scaleX = 1f
        v.scaleY = 1f
    }

    /** Каскад: карточки по очереди выезжают снизу вверх на место (порядок — сверху вниз). */
    fun cascadeIn(cards: List<View>) {
        if (cards.isEmpty()) return
        val shiftPx = cards.first().resources.displayMetrics.density * CASCADE_SHIFT_DP
        val stagger = min(CASCADE_STAGGER_MS, CASCADE_TOTAL_STAGGER_CAP_MS / cards.size)

        cards.forEachIndexed { index, card ->
            resetToNeutral(card)
            card.alpha = 0f
            card.translationY = shiftPx
            val anim = ObjectAnimator.ofPropertyValuesHolder(
                card,
                PropertyValuesHolder.ofFloat(View.ALPHA, 0f, 1f),
                PropertyValuesHolder.ofFloat(View.TRANSLATION_Y, shiftPx, 0f)
            ).apply {
                startDelay = index * stagger
                duration = CASCADE_DURATION_MS
                interpolator = DecelerateInterpolator(1.6f)
            }
            running[card] = anim
            anim.start()
        }
    }

    /** Волна при ручном обновлении: быстрый импульс проходит по карточкам сверху вниз (~0.35 с). */
    fun refreshWave(cards: List<View>) {
        if (cards.isEmpty()) return
        val step = if (cards.size > 1) WAVE_SPAN_MS / (cards.size - 1) else 0L

        cards.forEachIndexed { index, card ->
            resetToNeutral(card)
            val alphaKf = PropertyValuesHolder.ofKeyframe(
                View.ALPHA,
                Keyframe.ofFloat(0f, 1f),
                Keyframe.ofFloat(0.4f, WAVE_ALPHA_DIP),
                Keyframe.ofFloat(1f, 1f)
            )
            val scaleXKf = PropertyValuesHolder.ofKeyframe(
                View.SCALE_X,
                Keyframe.ofFloat(0f, 1f),
                Keyframe.ofFloat(0.4f, WAVE_SCALE_PEAK),
                Keyframe.ofFloat(1f, 1f)
            )
            val scaleYKf = PropertyValuesHolder.ofKeyframe(
                View.SCALE_Y,
                Keyframe.ofFloat(0f, 1f),
                Keyframe.ofFloat(0.4f, WAVE_SCALE_PEAK),
                Keyframe.ofFloat(1f, 1f)
            )
            val anim = ObjectAnimator.ofPropertyValuesHolder(card, alphaKf, scaleXKf, scaleYKf).apply {
                startDelay = index * step
                duration = WAVE_PULSE_MS
                interpolator = AccelerateDecelerateInterpolator()
            }
            running[card] = anim
            anim.start()
        }
    }

    /** Мягкое «перелистывание» текста (например, большого таймера) при смене значения. */
    fun animateTextChange(tv: android.widget.TextView, newText: CharSequence) {
        val oldStr = tv.text?.toString().orEmpty()
        val newStr = newText.toString()
        if (oldStr == newStr) return
        tv.text = newText
        if (oldStr.isEmpty() || oldStr == "--") return

        resetToNeutral(tv)
        val shiftPx = tv.resources.displayMetrics.density * 5f
        tv.alpha = 0.25f
        tv.translationY = shiftPx
        val anim = ObjectAnimator.ofPropertyValuesHolder(
            tv,
            PropertyValuesHolder.ofFloat(View.ALPHA, 0.25f, 1f),
            PropertyValuesHolder.ofFloat(View.TRANSLATION_Y, shiftPx, 0f)
        ).apply {
            duration = 210L
            interpolator = DecelerateInterpolator(1.5f)
        }
        running[tv] = anim
        anim.start()
    }

    /** Короткий акцентный импульс на изменившемся интервале графика («Что изменилось?»). */
    fun pulseHighlight(view: View) {
        resetToNeutral(view)
        val scaleX = PropertyValuesHolder.ofKeyframe(
            View.SCALE_X,
            Keyframe.ofFloat(0f, 1f),
            Keyframe.ofFloat(0.28f, 1.06f),
            Keyframe.ofFloat(0.55f, 0.99f),
            Keyframe.ofFloat(0.78f, 1.035f),
            Keyframe.ofFloat(1f, 1f)
        )
        val scaleY = PropertyValuesHolder.ofKeyframe(
            View.SCALE_Y,
            Keyframe.ofFloat(0f, 1f),
            Keyframe.ofFloat(0.28f, 1.06f),
            Keyframe.ofFloat(0.55f, 0.99f),
            Keyframe.ofFloat(0.78f, 1.035f),
            Keyframe.ofFloat(1f, 1f)
        )
        val alpha = PropertyValuesHolder.ofKeyframe(
            View.ALPHA,
            Keyframe.ofFloat(0f, 0.65f),
            Keyframe.ofFloat(0.3f, 1f),
            Keyframe.ofFloat(0.65f, 0.82f),
            Keyframe.ofFloat(1f, 1f)
        )
        val anim = ObjectAnimator.ofPropertyValuesHolder(view, scaleX, scaleY, alpha).apply {
            duration = 900L
            interpolator = AccelerateDecelerateInterpolator()
        }
        running[view] = anim
        anim.start()
    }

    /** Короткий pop-отклик иконки подтверждения (✓) после успешного ручного обновления. */
    fun popConfirm(view: View) {
        resetToNeutral(view)
        val scaleX = PropertyValuesHolder.ofKeyframe(
            View.SCALE_X,
            Keyframe.ofFloat(0f, 0.72f),
            Keyframe.ofFloat(0.55f, 1.12f),
            Keyframe.ofFloat(1f, 1f)
        )
        val scaleY = PropertyValuesHolder.ofKeyframe(
            View.SCALE_Y,
            Keyframe.ofFloat(0f, 0.72f),
            Keyframe.ofFloat(0.55f, 1.12f),
            Keyframe.ofFloat(1f, 1f)
        )
        val anim = ObjectAnimator.ofPropertyValuesHolder(view, scaleX, scaleY).apply {
            duration = 250L
            interpolator = DecelerateInterpolator(1.4f)
        }
        running[view] = anim
        anim.start()
    }
}
