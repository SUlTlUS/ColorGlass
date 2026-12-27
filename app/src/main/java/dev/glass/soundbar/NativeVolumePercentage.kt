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
    private const val FADE_START_WIDTH_DP = 24f
    private const val FADE_END_WIDTH_DP = 36f
    private const val BASE_TEXT_SIZE_DP = 11f
    private const val MIN_TEXT_SIZE_DP = 8.5f
    private const val TOP_INSET_DP = 7f
    private const val HORIZONTAL_MARGIN_DP = 3f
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

    internal fun widthVisibilityAlpha(capsuleWidthPx: Float, density: Float): Float {
        if (density <= 0f) return 0f
        val widthDp = capsuleWidthPx / density
        return ((widthDp - FADE_START_WIDTH_DP) / (FADE_END_WIDTH_DP - FADE_START_WIDTH_DP))
            .coerceIn(0f, 1f)
    }

    internal fun effectiveAlpha(capsuleWidthPx: Float, density: Float, opacity: Float): Float =
        widthVisibilityAlpha(capsuleWidthPx, density) * opacity.coerceIn(0f, 1f)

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
        val alpha = effectiveAlpha(tmpRect.width().toFloat(), density, settings.volumePercentageOpacity)
        if (alpha <= 0.02f) return

        val label = "$percent%"
        val maxPillWidth = (tmpRect.width() - 2f * HORIZONTAL_MARGIN_DP * density).coerceAtLeast(0f)
        if (maxPillWidth <= 0f) return

        val padH = PILL_PAD_H_DP * density
        val padV = PILL_PAD_V_DP * density
        var textSizePx = BASE_TEXT_SIZE_DP * density
        textPaint.textSize = textSizePx
        var textWidth = textPaint.measureText(label)
        val availableTextWidth = (maxPillWidth - 2f * padH).coerceAtLeast(0f)
        if (textWidth > availableTextWidth && textWidth > 0f) {
            textSizePx = (textSizePx * (availableTextWidth / textWidth))
                .coerceAtLeast(MIN_TEXT_SIZE_DP * density)
            textPaint.textSize = textSizePx
            textWidth = textPaint.measureText(label)
        }

        textPaint.getFontMetrics(fontMetrics)
        val textHeight = fontMetrics.descent - fontMetrics.ascent
        val pillWidth = (textWidth + 2f * padH).coerceAtMost(maxPillWidth)
        val pillHeight = textHeight + 2f * padV
        val topInset = TOP_INSET_DP * density
        if (tmpRect.height() < pillHeight + topInset * 2f + 24f * density) return

        val cx = tmpRect.exactCenterX()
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

        val save = canvas.save()
        try {
            canvas.clipRect(tmpRect)
            canvas.drawRoundRect(pillRect, radius, radius, pillPaint)
            canvas.drawText(label, cx, baseline, textPaint)
        } finally {
            canvas.restoreToCount(save)
        }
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
