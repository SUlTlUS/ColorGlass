package dev.glass.soundbar

import android.content.Context
import android.graphics.Canvas
import android.graphics.RenderNode
import android.view.View
import java.util.WeakHashMap
import kotlin.math.abs
import kotlin.math.roundToInt

/** Launcher owns its depth layer and overview scrim in a different process from SystemUI. */
internal object RecentsBackdrop {
    internal data class DepthState(
        val factor: Float,
        val progress: Float,
        val materialColor: Int,
        val adjustMaterial: Boolean,
    )

    internal val DEFAULT_DEPTH_BLEND = floatArrayOf(0.10980392f, 0.14901961f, 0.20392157f, 0.3f)

    private val overlays = WeakHashMap<View, RenderNode>()
    private val depthOverlays = WeakHashMap<View, RenderNode>()
    private val depthState = ThreadLocal<DepthState>()

    fun scale(settings: PanelSettings, overview: Boolean): Float =
        if (overview && settings.enabled && settings.recentsLiquidGlass) {
            settings.recentsBackdropBlurScale.coerceIn(0f, 1f) / PanelSettings.DEFAULT_TINT_OPACITY
        } else 1f

    fun radius(stock: Int, factor: Float): Int =
        if (stock <= 0 || factor == 1f) stock else (stock * factor).roundToInt().coerceIn(0, 300)

    fun overlayColor(rgb: Int, alpha: Int, settings: PanelSettings): Int {
        val color = (rgb and 0xFFFFFF) or (alpha.coerceIn(0, 255) shl 24)
        return NativePanelTone.adjustColor(
            color, settings.recentsBackdropTone * 0.55f,
            settings.recentsBackdropOpacity / PanelSettings.DEFAULT_TINT_OPACITY,
        )
    }

    fun depthOverlayColor(blend: FloatArray?, progress: Float, settings: PanelSettings): Int {
        val p = progress.coerceIn(0f, 1f)
        if (p <= 0.001f || !settings.enabled || !settings.recentsLiquidGlass) return 0
        val b = blend?.takeIf { it.size >= 4 } ?: DEFAULT_DEPTH_BLEND
        val r = (b[0].coerceIn(0f, 1f) * 255f).roundToInt()
        val g = (b[1].coerceIn(0f, 1f) * 255f).roundToInt()
        val bl = (b[2].coerceIn(0f, 1f) * 255f).roundToInt()
        val alpha = (b[3].coerceIn(0f, 1f) * p * 255f).roundToInt().coerceIn(0, 255)
        if (alpha <= 0) return 0
        return overlayColor((r shl 16) or (g shl 8) or bl, alpha, settings)
            .takeIf { it ushr 24 != 0 } ?: 0
    }

    fun depthMaterialFloats(argb: Int, progress: Float): FloatArray {
        val p = progress.coerceIn(0f, 1f)
        val a = ((argb ushr 24) / 255f * 10000f).roundToInt() / 10000f
        val r = ((argb ushr 16) and 0xFF) / 255f * p
        val g = ((argb ushr 8) and 0xFF) / 255f * p
        val b = (argb and 0xFF) / 255f * p
        return floatArrayOf(r, g, b, a)
    }

    private fun isOverview(launcher: Context): Boolean {
        val manager = runCatching { Reflect.call(launcher, "getStateManager") }.getOrNull() ?: return false
        val state = runCatching { Reflect.call(manager, "getState") }.getOrNull()
        val targetState = runCatching { Reflect.call(manager, "getTargetState") }.getOrNull()
        return Reflect.fieldOrNull(state ?: Any(), "overviewUi") == true ||
            (targetState != null && Reflect.fieldOrNull(targetState, "overviewUi") == true)
    }

    fun depthFactor(controller: Any): Float {
        val launcher = Reflect.fieldOrNull(controller, "mLauncher") as? Context ?: return 1f
        if (!isOverview(launcher)) return 1f
        return scale(PanelSettings.read(launcher), true)
    }

    fun recordDepthOverlay(controller: Any, progress: Float, staticBlur: Boolean): DepthState {
        val launcher = Reflect.fieldOrNull(controller, "mLauncher") as? Context
            ?: return DepthState(1f, progress, 0, false)
        val settings = PanelSettings.read(launcher)
        val overview = isOverview(launcher)
        val root = (runCatching { Reflect.call(launcher, "getRootView") }.getOrNull() as? View)?.rootView
        val factor = scale(settings, overview)
        if (staticBlur || !overview || !settings.enabled || !settings.recentsLiquidGlass || progress <= 0.001f) {
            root?.let { depthOverlays[it] }?.takeIf { it.hasDisplayList() }?.discardDisplayList()
            return DepthState(factor, progress, 0, false)
        }
        val blend = Reflect.fieldOrNull(controller, "mBlurBlendColor") as? FloatArray
        val color = depthOverlayColor(blend, progress, settings)
        if (root != null && root.width > 0 && root.height > 0) {
            if (color ushr 24 == 0) {
                depthOverlays[root]?.takeIf { it.hasDisplayList() }?.discardDisplayList()
            } else {
                val node = depthOverlays.getOrPut(root) { RenderNode("ColorGlassOverviewDepth") }
                node.setPosition(0, 0, root.width, root.height)
                val recording = node.beginRecording(root.width, root.height)
                try {
                    recording.drawColor(color)
                } finally {
                    node.endRecording()
                }
            }
        }
        val adjustMaterial = abs(settings.recentsBackdropTone) > 0.001f ||
            abs(settings.recentsBackdropOpacity - PanelSettings.DEFAULT_TINT_OPACITY) > 0.001f
        return DepthState(factor, progress, color, adjustMaterial)
    }

    // Only affect transactions emitted inside the overview depth update. Keep the
    // launcher's animation progress and mirror parameters untouched.
    fun <T> withDepth(factor: Float, draw: () -> T): T =
        withDepthState(DepthState(factor, 0f, 0, false), draw)

    fun <T> withDepthState(state: DepthState, draw: () -> T): T {
        val previous = depthState.get()
        depthState.set(state)
        return try {
            draw()
        } finally {
            if (previous == null) depthState.remove() else depthState.set(previous)
        }
    }

    fun transactionRadius(stock: Int): Int = radius(stock, depthState.get()?.factor ?: 1f)

    fun applyDepthMaterial(blurParam: Any?) {
        val state = depthState.get() ?: return
        if (!state.adjustMaterial || blurParam == null) return
        val floats = depthMaterialFloats(state.materialColor, state.progress)
        runCatching { Reflect.call(blurParam, "setMaterialParams", 1, FloatArray(4), floats) }
    }

    fun drawScrim(scrim: Any, canvas: Canvas): Boolean {
        if (scrim.javaClass.simpleName != "OplusOverviewScrim") return false
        val root = Reflect.fieldOrNull(scrim, "mRoot") as? View ?: return false
        val settings = PanelSettings.read(root.context)
        val alpha = Reflect.fieldOrNull(scrim, "mScrimAlpha") as? Int ?: return false
        if (!settings.enabled || !settings.recentsLiquidGlass || alpha <= 0 ||
            !canvas.isHardwareAccelerated || root.width <= 0 || root.height <= 0
        ) {
            // Keep the node referenced by cached button display lists across overview visits.
            overlays[root.rootView]?.takeIf { it.hasDisplayList() }?.discardDisplayList()
            return false
        }
        val rgb = Reflect.fieldOrNull(scrim, "mScrimColor") as? Int ?: return false
        val color = overlayColor(rgb, alpha, settings)
        val node = overlays.getOrPut(root.rootView) { RenderNode("ColorGlassOverviewScrim") }
        node.setPosition(0, 0, root.width, root.height)
        val recording = node.beginRecording(root.width, root.height)
        try {
            recording.drawColor(color)
        } finally {
            node.endRecording()
        }
        canvas.drawRenderNode(node)
        return true
    }

    // The launcher backdrop node can sample wallpaper below the overview scrim and depth mask.
    // Replay the same animated depth mask and scrim inside the button before blur and refraction.
    fun drawButtonOverlay(host: View, canvas: Canvas) {
        val root = host.rootView
        val depthNode = depthOverlays.getOrPut(root) { RenderNode("ColorGlassOverviewDepth") }
        if (!depthNode.hasDisplayList()) {
            depthNode.setPosition(0, 0, root.width, root.height)
            depthNode.beginRecording(root.width, root.height)
            depthNode.endRecording()
        }
        canvas.drawRenderNode(depthNode)
        val node = overlays.getOrPut(root) { RenderNode("ColorGlassOverviewScrim") }
        if (!node.hasDisplayList()) {
            node.setPosition(0, 0, root.width, root.height)
            node.beginRecording(root.width, root.height)
            node.endRecording()
        }
        canvas.drawRenderNode(node)
    }
}
