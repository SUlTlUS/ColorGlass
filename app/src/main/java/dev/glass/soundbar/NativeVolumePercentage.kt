package dev.glass.soundbar

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.view.View
import android.view.ViewGroup
import kotlin.math.roundToInt

/**
 * Draws a compact translucent percentage pill at the top inside each vertical
 * OplusVolumeSeekBar capsule (collapsed bar, expanded sliders, and multi-app sliders).
 */
internal object NativeVolumePercentage {
    private const val THIN_WIDTH_DP = 16f
    private const val FULL_WIDTH_DP = 36f
    private const val THIN_MIN_SCALE = 0.80f
    private const val THIN_MIN_ALPHA_FACTOR = 0.70f
    private const val BASE_TEXT_SIZE_DP = 11f
    private const val MIN_TEXT_SIZE_DP = 8.5f
    private const val TOP_INSET_DP = 7f
    private const val HORIZONTAL_MARGIN_DP = 2f
    private const val PILL_PAD_H_DP = 5.5f
    private const val PILL_PAD_V_DP = 2.5f
    private const val PILL_BG_ALPHA = 122
    private const val TEXT_ALPHA = 235

    private val tmpRect by lazy(LazyThreadSafetyMode.NONE) { Rect() }
    private val pillRect by lazy(LazyThreadSafetyMode.NONE) { RectF() }
    private val fontMetrics by lazy(LazyThreadSafetyMode.NONE) { Paint.FontMetrics() }
    private val pillPaint by lazy(LazyThreadSafetyMode.NONE) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
        }
    }
    private val textPaint by lazy(LazyThreadSafetyMode.NONE) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            fontFeatureSettings = "tnum"
        }
    }

    internal fun computePercent(progress: Int, max: Int): Int? {
        if (max <= 0) return null
        val clamped = progress.coerceIn(0, max)
        return ((clamped.toLong() * 100L) / max.toLong()).toInt().coerceIn(0, 100)
    }

    internal fun thinProgress(capsuleWidthPx: Float, density: Float): Float {
        if (density <= 0f) return 1f
        val widthDp = capsuleWidthPx / density
        return ((FULL_WIDTH_DP - widthDp) / (FULL_WIDTH_DP - THIN_WIDTH_DP)).coerceIn(0f, 1f)
    }

    internal fun pillScale(capsuleWidthPx: Float, density: Float): Float =
        1f - (1f - THIN_MIN_SCALE) * thinProgress(capsuleWidthPx, density)

    internal fun effectiveAlpha(capsuleWidthPx: Float, density: Float, opacity: Float): Float =
        (1f - (1f - THIN_MIN_ALPHA_FACTOR) * thinProgress(capsuleWidthPx, density)) * opacity.coerceIn(0f, 1f)

    internal fun clampedPillCenterX(
        targetCenterX: Float,
        pillWidth: Float,
        minX: Float,
        maxX: Float,
    ): Float {
        val half = pillWidth * 0.5f
        val minCx = minX + half
        val maxCx = maxX - half
        return if (minCx > maxCx) {
            (minX + maxX) * 0.5f
        } else {
            targetCenterX.coerceIn(minCx, maxCx)
        }
    }

    private fun isExpandedSlider(slider: View): Boolean {
        val activeRoot = NativePanelLayout.activeRoot
        var parent = slider.parent
        var depth = 0
        while (parent != null && depth < 10) {
            if (activeRoot != null && parent === activeRoot) return true
            if (parent is ViewGroup &&
                parent.javaClass.name.contains("RecyclerView") &&
                parent.childCount > 1
            ) {
                return true
            }
            parent = parent.parent
            depth++
        }
        return false
    }

    fun drawAfter(slider: View, canvas: Canvas) {
        if (!slider.isShown || slider.width <= 0 || slider.height <= 0) return
        val settings = PanelSettings.read(slider.context)
        if (!settings.enabled) return
        val enabled = if (isExpandedSlider(slider)) {
            settings.showExpandedVolumePercentage
        } else {
            settings.showCollapsedVolumePercentage
        }
        if (!enabled) return

        val max = (Reflect.call(slider, "getMax") as? Int)
            ?: (Reflect.field(slider, "mMax") as? Int)
            ?: return
        val progress = (Reflect.call(slider, "getProgress") as? Int)
            ?: (Reflect.field(slider, "mProgress") as? Int)
            ?: return
        val percent = computePercent(progress, max) ?: return

        resolveVisualRect(slider, tmpRect)
        if (tmpRect.isEmpty) return

        val density = slider.resources.displayMetrics.density.coerceAtLeast(1f)
        val capsuleWidthPx = tmpRect.width().toFloat()
        val scale = pillScale(capsuleWidthPx, density)
        val alpha = effectiveAlpha(capsuleWidthPx, density, settings.volumePercentageOpacity)
        if (alpha <= 0.02f) return

        val label = "$percent%"
        val margin = HORIZONTAL_MARGIN_DP * density
        val minX = minOf(0, tmpRect.left) + margin
        val maxX = maxOf(slider.width, tmpRect.right) - margin
        val maxPillWidth = (maxX - minX).coerceAtLeast(0f)
        if (maxPillWidth <= 0f) return

        val padH = PILL_PAD_H_DP * density * scale
        val padV = PILL_PAD_V_DP * density * scale
        var textSizePx = BASE_TEXT_SIZE_DP * density * scale
        textPaint.textSize = textSizePx
        var textWidth = textPaint.measureText(label)
        val availableTextWidth = (maxPillWidth - 2f * padH).coerceAtLeast(0f)
        if (textWidth > availableTextWidth && textWidth > 0f) {
            textSizePx = (textSizePx * (availableTextWidth / textWidth))
                .coerceAtLeast(MIN_TEXT_SIZE_DP * density * scale)
            textPaint.textSize = textSizePx
            textWidth = textPaint.measureText(label)
        }

        textPaint.getFontMetrics(fontMetrics)
        val textHeight = fontMetrics.descent - fontMetrics.ascent
        val pillWidth = (textWidth + 2f * padH).coerceAtMost(maxPillWidth)
        val pillHeight = textHeight + 2f * padV
        val topInset = TOP_INSET_DP * density * scale
        if (tmpRect.height() < pillHeight + topInset * 2f + 24f * density) return

        val cx = clampedPillCenterX(tmpRect.exactCenterX(), pillWidth, minX, maxX)
        val top = tmpRect.top + topInset
        pillRect.set(
            cx - pillWidth * 0.5f,
            top,
            cx + pillWidth * 0.5f,
            top + pillHeight,
        )
        val radius = pillHeight * 0.5f
        val baseline = pillRect.centerY() - (fontMetrics.ascent + fontMetrics.descent) * 0.5f

        pillPaint.color = Color.argb((PILL_BG_ALPHA * alpha).roundToInt().coerceIn(0, 255), 0, 0, 0)
        textPaint.color = Color.argb((TEXT_ALPHA * alpha).roundToInt().coerceIn(0, 255), 255, 255, 255)

        canvas.drawRoundRect(pillRect, radius, radius, pillPaint)
        canvas.drawText(label, cx, baseline, textPaint)
    }

    private fun resolveVisualRect(slider: View, out: Rect) {
        out.setEmpty()
        val host = Reflect.field(slider, "mMaterialHost")
        val profile = DeviceProfile.current
        if (host != null && profile != null) {
            runCatching { Reflect.call(host, profile.visualBoundsMethod, out) }
        }
        if (out.isEmpty) {
            runCatching { Reflect.call(slider, "copyBackgroundRect", out) }
        }
        if (out.isEmpty) {
            out.set(0, 0, slider.width, slider.height)
        }
    }
}
