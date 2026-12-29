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
    private val savedOutlines = WeakHashMap<Drawable, Any?>()
    private val customOutlines = WeakHashMap<View, Pair<Float, ViewOutlineProvider>>()

    private fun roundedOutline(tile: View, radius: Float): ViewOutlineProvider? {
        customOutlines[tile]?.let { if (it.first == radius) return it.second }
        return runCatching {
            val type = Class.forName("com.oplusos.systemui.common.outline.RoundRectOutlineProvider",
                false, tile.javaClass.classLoader)
            val provider = type.getConstructor(Float::class.javaPrimitiveType, Float::class.javaObjectType)
                .newInstance(radius, null) as ViewOutlineProvider
            customOutlines[tile] = radius to provider
            provider
        }.getOrNull()
    }
    private val savedViewOutlines = WeakHashMap<View, ViewOutlineProvider?>()

    private fun resolveOvalOutline(loader: ClassLoader?): Any? = runCatching {
        Class.forName(
            "com.oplusos.systemui.common.outline.OvalOutlineProvider",
            false,
            loader,
        ).getField("INSTANCE").get(null)
    }.getOrNull()

    // A card can stay bound while the user changes the radius. Refresh its existing
    // drawable and both clipping layers without touching the circular battery indicator.
    fun syncDeviceCard(host: View, settings: PanelSettings, previous: PanelSettings?) {
        var card = host
        for (depth in 0..3) {
            if (ControlCenterGlassRouting.isSquareDeviceCard(card.javaClass.name)) break
            card = card.parent as? View ?: return
        }
        if (!ControlCenterGlassRouting.isSquareDeviceCard(card.javaClass.name)) return
        val dp = ControlCenterGlassRouting.deviceRadiusDp(settings, 0)
        if (dp == null && (previous == null || ControlCenterGlassRouting.deviceRadiusDp(previous, 0) == null)) return
        runCatching {
            val drawable = Reflect.call(card, "getBlurDrawable") ?: return
            val utils = Class.forName("com.oplus.deviceplugin.sdk.utils.PluginUtils", false, card.javaClass.classLoader)
            val corner = utils.getDeclaredMethod("getSeparateSmoothCorner",
                android.content.res.Resources::class.java, Int::class.javaPrimitiveType).invoke(null, card.resources, 0) ?: return
            val radius = dp?.let { LiquidGlassParams.controlCenterRadius(
                card.width.toFloat(), card.height.toFloat(), card.resources.displayMetrics.density, it,
            ) } ?: Reflect.call(corner, "getRadius") as Float
            Reflect.call(drawable, "setCornerRadius", radius, if (dp == null) Reflect.call(corner, "getWeight") else 0f)
            val outline = Reflect.call(drawable, "getPathProvider") as? ViewOutlineProvider ?: return
            for (view in listOf(card, host).distinct()) {
                if (view.clipToOutline) {
                    view.outlineProvider = outline
                    view.invalidateOutline()
                }
            }
        }.onFailure { ModuleDebugLog.w("GlassSoundbar", "Device card corner update failed", it) }
    }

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
        val dp = effectiveSettings.radiusFor(LiquidGlassFeature.CONTROL_CENTER)
        val outline = when {
            enableRound -> resolveOvalOutline(tileView.javaClass.classLoader) as? ViewOutlineProvider
            effectiveSettings.enabled && effectiveSettings.controlCenterLiquidGlass && dp > 0 -> {
                val bg = runCatching { Reflect.call(tileView, "getBg") as? View }.getOrNull() ?: tileView
                val px = LiquidGlassParams.controlCenterRadius(bg.width.toFloat(), bg.height.toFloat(),
                    bg.resources.displayMetrics.density, dp)
                px?.let { roundedOutline(tileView, it) }
            }
            else -> null
        }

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
                syncDrawableOutline(drawable, outline)
            }
        }

        val bgView = runCatching { Reflect.call(tileView, "getBg") as? View }.getOrNull()
        if (bgView != null) {
            synchronized(savedViewOutlines) {
                if (outline != null) {
                    if (bgView.outlineProvider !== outline) {
                        if (!savedViewOutlines.containsKey(bgView)) savedViewOutlines[bgView] = bgView.outlineProvider
                        bgView.outlineProvider = outline
                        bgView.invalidateOutline()
                    }
                } else if (savedViewOutlines.containsKey(bgView)) {
                    bgView.outlineProvider = savedViewOutlines.remove(bgView)
                    bgView.invalidateOutline()
                }
            }
        }
    }

    private fun syncDrawableOutline(drawable: Drawable, outline: ViewOutlineProvider?) {
        val current = runCatching { Reflect.call(drawable, "getPathProvider") }.getOrElse { return }
        val next = if (outline != null) {
            if (current === outline) return
            if (!savedOutlines.containsKey(drawable)) savedOutlines[drawable] = current
            outline
        } else {
            if (!savedOutlines.containsKey(drawable)) return
            savedOutlines.remove(drawable)
        }
        runCatching {
            Reflect.call(drawable, "setPathProvider", next)
            Reflect.call(drawable, "invalidatePath")
        }
    }
}
