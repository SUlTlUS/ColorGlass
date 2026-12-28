package dev.glass.soundbar

import android.graphics.drawable.Drawable
import android.view.View
import android.view.ViewOutlineProvider
import java.util.WeakHashMap
import kotlin.math.abs
import kotlin.math.min

internal object ControlCenterSmallTilePolicy {
    private val includedMarkers = arrayOf(
        "OplusQSResizeableTileViewOneXOne",
        "ScenarioTileViewOneXOne",
        "OplusQSTileViewImpl",
        "OplusQSTileBaseViewImpl",
    )

    private val excludedMarkers = arrayOf(
        "TwoXOne",
        "TwoXTwo",
        "FourXOne",
        "ThreeStage",
        "HighlightTile",
        "MediaPanel",
        "MediaCarousel",
        "QuickEntrance",
        "SeekBar",
        "Slider",
        "MyDevice",
        "ViewDialog",
        "QSDetail",
        "QsDetail",
        "DetailDialog",
    )

    fun isEnabled(settings: PanelSettings): Boolean =
        settings.enabled && settings.controlCenterRoundSmallTiles

    fun isSmallTileClassName(className: String): Boolean =
        includedMarkers.any { className.contains(it) }

    fun isSmallTileHost(
        ancestorClassNames: List<String>,
        width: Float = 0f,
        height: Float = 0f,
    ): Boolean {
        if (ancestorClassNames.any { name -> excludedMarkers.any { name.contains(it) } }) {
            return false
        }
        if (ancestorClassNames.none(::isSmallTileClassName)) {
            return false
        }
        if (width > 0f && height > 0f) {
            return abs(width - height) <= min(width, height) * 0.28f
        }
        return true
    }
}

internal object NativeControlCenterTiles {
    private val savedOutlines = WeakHashMap<Drawable, Any>()
    private val savedViewOutlines = WeakHashMap<View, ViewOutlineProvider?>()

    private fun resolveOvalOutline(loader: ClassLoader?): Any? = runCatching {
        Class.forName(
            "com.oplusos.systemui.common.outline.OvalOutlineProvider",
            false,
            loader,
        ).getField("INSTANCE").get(null)
    }.getOrNull()

    fun findSmallTileAncestor(view: View): View? {
        val names = ArrayList<String>(8)
        var matchedTile: View? = null
        var cur: Any? = view
        var depth = 0
        while (cur is View && depth < 8) {
            val name = cur.javaClass.name
            names.add(name)
            if (matchedTile == null && ControlCenterSmallTilePolicy.isSmallTileClassName(name)) {
                matchedTile = cur
            }
            cur = cur.parent
            depth++
        }
        val tile = matchedTile ?: return null
        val w = if (view.width > 0) view.width.toFloat() else tile.width.toFloat()
        val h = if (view.height > 0) view.height.toFloat() else tile.height.toFloat()
        return if (ControlCenterSmallTilePolicy.isSmallTileHost(names, w, h)) tile else null
    }

    fun isSmallTile(view: View): Boolean = findSmallTileAncestor(view) != null

    fun shouldClearCornerWeight(tileView: View): Boolean {
        val settings = PanelSettings.read(tileView.context)
        return ControlCenterSmallTilePolicy.isEnabled(settings) && isSmallTile(tileView)
    }

    fun syncTileView(tileView: View?, settings: PanelSettings? = null) {
        if (tileView == null) return
        val effectiveSettings = settings ?: PanelSettings.read(tileView.context)
        val enableRound = ControlCenterSmallTilePolicy.isEnabled(effectiveSettings)
        val oval = resolveOvalOutline(tileView.javaClass.classLoader) ?: return

        val candidateDrawables = ArrayList<Drawable>(4)
        for ((getter, fieldName) in arrayOf(
            "getTransitionDrawable" to "transitionDrawable",
            "getBgDrawable" to "bgDrawable",
            "getThemeDrawable" to "themeDrawable",
        )) {
            val d = runCatching { Reflect.call(tileView, getter) as? Drawable }.getOrNull()
                ?: runCatching { Reflect.fieldOrNull(tileView, fieldName) as? Drawable }.getOrNull()
            if (d != null) candidateDrawables.add(d)
        }
        tileView.background?.let { candidateDrawables.add(it) }

        synchronized(savedOutlines) {
            for (drawable in candidateDrawables) {
                syncDrawableOutline(drawable, oval, enableRound)
            }
        }

        val bgView = runCatching { Reflect.call(tileView, "getBg") as? View }.getOrNull()
        if (bgView != null && oval is ViewOutlineProvider) {
            synchronized(savedViewOutlines) {
                if (enableRound) {
                    if (bgView.outlineProvider !== oval) {
                        savedViewOutlines.putIfAbsent(bgView, bgView.outlineProvider)
                        bgView.outlineProvider = oval
                        bgView.invalidateOutline()
                    }
                } else if (savedViewOutlines.containsKey(bgView)) {
                    bgView.outlineProvider = savedViewOutlines.remove(bgView)
                    bgView.invalidateOutline()
                }
            }
        }
    }

    private fun syncDrawableOutline(drawable: Drawable, oval: Any, enableRound: Boolean) {
        val current = runCatching { Reflect.call(drawable, "getPathProvider") }.getOrElse { return }
        if (enableRound) {
            if (current != null && current !== oval) {
                savedOutlines[drawable] = current
            }
            if (current !== oval) {
                runCatching {
                    Reflect.call(drawable, "setPathProvider", oval)
                    Reflect.call(drawable, "invalidatePath")
                }
            }
        } else {
            val stock = savedOutlines.remove(drawable) ?: return
            if (current === oval) {
                runCatching {
                    Reflect.call(drawable, "setPathProvider", stock)
                    Reflect.call(drawable, "invalidatePath")
                }
            }
        }
    }
}
