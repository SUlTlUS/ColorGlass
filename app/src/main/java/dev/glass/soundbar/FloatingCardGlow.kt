package dev.glass.soundbar

import android.animation.ValueAnimator
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RuntimeShader
import android.graphics.drawable.Drawable
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import java.lang.ref.WeakReference
import java.util.WeakHashMap
import kotlin.math.min
import kotlin.random.Random

internal object FloatingCardGlow {
    fun eligible(feature: LiquidGlassFeature?, widthDp: Float, heightDp: Float): Boolean =
        when (feature) {
            // The plugin also supplies backgrounds for the compact island and nested controls.
            LiquidGlassFeature.FLUID_CLOUD -> widthDp >= 180f && heightDp >= 56f
            else -> false
        }

    private val gradientPaint by lazy { createPaint() }
    private val dotsPaint by lazy { createPaint() }

    private fun createPaint(): Paint? =
        runCatching { Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = RuntimeShader(SOURCE) } }
            .onFailure { ModuleDebugLog.w("GlassSoundbar", "Card glow shader unavailable", it) }
            .getOrNull()

    fun detach(host: View) {
        unregisterRippleHost(host)
    }

    private const val EXPAND_RIPPLE_DURATION_MS = 1600L
    private const val TAP_RIPPLE_DURATION_MS = 1250L
    internal const val MAX_RIPPLES = 4

    internal data class Ripple(
        val startMs: Long,
        val durationMs: Long,
        val originU: Float,
        val originV: Float,
        val startColor: Float,
    )

    internal class RippleQueue(private val maxCount: Int = MAX_RIPPLES) {
        private val items = ArrayList<Ripple>(maxCount)

        private fun prune(now: Long) {
            items.removeAll { rippleProgress(now - it.startMs, it.durationMs) == null }
        }

        fun add(
            u: Float,
            v: Float,
            durationMs: Long,
            now: Long,
            startColor: Float = Random.nextFloat() * 6f,
        ) {
            prune(now)
            if (items.size >= maxCount) {
                items.removeAt(0)
            }
            items.add(Ripple(now, durationMs, u.coerceIn(0f, 1f), v.coerceIn(0f, 1f), startColor))
        }

        fun active(now: Long): List<Ripple> {
            prune(now)
            return items
        }

        fun clear() {
            items.clear()
        }
    }

    @Volatile var hasRippleHosts: Boolean = false
        private set
    private val rippleRoots = WeakHashMap<View, MutableList<WeakReference<View>>>()

    private fun registerRippleHost(host: View) {
        val root = host.rootView ?: return
        synchronized(rippleRoots) {
            val iter = rippleRoots.entries.iterator()
            while (iter.hasNext()) {
                val list = iter.next().value
                list.removeAll { it.get()?.let { v -> !v.isAttachedToWindow } ?: true }
                if (list.isEmpty()) iter.remove()
            }
            val list = rippleRoots.getOrPut(root) { ArrayList() }
            if (list.none { it.get() === host }) {
                list.add(WeakReference(host))
            }
            hasRippleHosts = rippleRoots.isNotEmpty()
        }
    }

    private fun unregisterRippleHost(host: View) {
        synchronized(rippleRoots) {
            val iter = rippleRoots.entries.iterator()
            while (iter.hasNext()) {
                val list = iter.next().value
                list.removeAll { it.get()?.let { v -> v === host || !v.isAttachedToWindow } ?: true }
                if (list.isEmpty()) iter.remove()
            }
            hasRippleHosts = rippleRoots.isNotEmpty()
        }
    }

    fun onWindowTouchDown(viewGroup: ViewGroup, event: MotionEvent) {
        if (viewGroup !== viewGroup.rootView) return
        val hosts = synchronized(rippleRoots) {
            val list = rippleRoots[viewGroup] ?: return
            list.removeAll { it.get()?.let { v -> !v.isAttachedToWindow } ?: true }
            if (list.isEmpty()) {
                rippleRoots.remove(viewGroup)
                hasRippleHosts = rippleRoots.isNotEmpty()
                return
            }
            list.mapNotNull { it.get() }
        }
        val rootLoc = IntArray(2)
        viewGroup.getLocationInWindow(rootLoc)
        val hostLoc = IntArray(2)
        val now = SystemClock.uptimeMillis()
        for (host in hosts) {
            if (!host.isAttachedToWindow || !host.isShown || host.width <= 0 || host.height <= 0) continue
            host.getLocationInWindow(hostLoc)
            val lx = event.x - (hostLoc[0] - rootLoc[0])
            val ly = event.y - (hostLoc[1] - rootLoc[1])
            if (lx in 0f..host.width.toFloat() && ly in 0f..host.height.toFloat()) {
                val frame = dotFrames.getOrPut(host) { Frame(host) }
                frame.previousEffect = CardEffect.DOTS_RIPPLE
                frame.last = now
                frame.ripples.add(lx / host.width.toFloat(), ly / host.height.toFloat(), TAP_RIPPLE_DURATION_MS, now)
                host.invalidate()
            }
        }
    }

    internal fun rippleProgress(elapsedMs: Long, durationMs: Long): Float? {
        if (durationMs <= 0L || elapsedMs < 0L || elapsedMs >= durationMs) return null
        return (elapsedMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
    }

    internal fun phase(elapsedMs: Long, startColor: Float = 0f): Float =
        ((elapsedMs % 6000L) / 1000f + startColor) % 6f

    // Slow both the glow palette and its wave motion on the same clock.
    internal fun animationTimeMs(elapsedMs: Long, effect: CardEffect): Long =
        if (effect == CardEffect.GLOW) elapsedMs * 4L / 5L else elapsedMs

    private class Frame(host: View) : Runnable {
        private val view = WeakReference(host)
        private var start = 0L
        var last = 0L
        private var pending = false
        var previousEffect: CardEffect? = null
        var startColor = 0f
        private var bend = 0f
        private var swell = 0f
        private var ripple = 0f
        val ripples = RippleQueue()
        val transition = CoverTransition()

        fun needsExpandRipple(now: Long): Boolean =
            previousEffect != CardEffect.DOTS_RIPPLE || now - last > 500L

        fun bind(shader: RuntimeShader, now: Long, animate: Boolean, effect: CardEffect): Float {
            if (previousEffect != effect || (animate && now - last > 500L)) {
                previousEffect = effect
                start = now
                startColor = Random.nextFloat() * 6f
                bend = Random.nextFloat() * 6.283185f
                swell = Random.nextFloat() * 6.283185f
                ripple = Random.nextFloat() * 6.283185f
            }
            last = now
            val elapsed = if (animate) animationTimeMs(now - start, effect) else 0L
            // Shape evolves across five palette cycles. Keep the random offsets fixed per appearance.
            shader.setFloatUniform("flow", bend, swell, ripple, (elapsed % 30000L) * (6.283185f / 30000f))
            return phase(elapsed, startColor)
        }

        fun request(host: View) {
            if (!pending) {
                pending = true
                host.postOnAnimationDelayed(this, 24L)
            }
        }

        override fun run() {
            pending = false
            val host = view.get()?.takeIf { it.isAttachedToWindow && it.isShown } ?: return
            host.invalidate()
        }
    }

    private val gradientFrames = WeakHashMap<View, Frame>()
    private val dotFrames = WeakHashMap<View, Frame>()

    private class CoverColors(val samples: List<Int>) {
        val palette = AlbumPalette.fromSwatches(samples)
    }

    private fun distinctFrom(color: Int, others: List<Int>): Boolean = others.all { other ->
        val dr = ((color ushr 16) and 255) - ((other ushr 16) and 255)
        val dg = ((color ushr 8) and 255) - ((other ushr 8) and 255)
        val db = (color and 255) - (other and 255)
        dr * dr + dg * dg + db * db >= 60 * 60
    }


    private val mediaRootColors = WeakHashMap<View, CoverColors>()
    private val spreadLights = WeakHashMap<Drawable, Boolean>()

    // The player uses one native drawable for outline (1), shadow (2) and cover diffusion (3).
    internal fun lightType(model: Any?): Int? = model?.let { Reflect.fieldOrNull(it, "b") as? Int }

    fun allowSpreadLight(drawable: Drawable?) = drawable != null && spreadLights.containsKey(drawable)

    fun recordSpreadLight(drawable: Drawable?) {
        if (drawable != null) spreadLights[drawable] = true
    }

    @PublishedApi
    internal val suppressEmptyLightParams: ThreadLocal<Boolean> = ThreadLocal.withInitial { false }

    inline fun <T> whileSuppressingEmptyLightParams(block: () -> T): T {
        val prev = suppressEmptyLightParams.get() == true
        suppressEmptyLightParams.set(true)
        return try {
            block()
        } finally {
            suppressEmptyLightParams.set(prev)
        }
    }

    @Volatile private var latestPluginCoverColors: CoverColors? = null

    internal fun extractLightModelColors(item: Any?): Pair<Int, Int> {
        if (item == null) return 0 to 0
        val c = Reflect.fieldOrNull(item, "c") as? Int ?: return 0 to 0
        if ((c and 0x00FFFFFF) == 0) return 0 to 0
        val d = Reflect.fieldOrNull(item, "d") as? Int
        val primary = c or 0xFF000000.toInt()
        val secondary = if (d != null && (d and 0x00FFFFFF) != 0) d or 0xFF000000.toInt() else 0
        return primary to secondary
    }

    internal fun extractLightColors(items: List<*>?): List<Int> = buildList {
        for (item in items.orEmpty()) {
            val (primary, secondary) = extractLightModelColors(item)
            if (primary != 0 && distinctFrom(primary, this)) add(primary)
            if (size < 4 && secondary != 0 && distinctFrom(secondary, this)) add(secondary)
            if (size == 4) break
        }
    }

    private fun resolveDrawableRoot(drawable: Drawable?): View? {
        var cb: Drawable.Callback? = drawable?.callback
        var hops = 0
        while (cb is Drawable && hops < 4) {
            cb = cb.callback
            hops++
        }
        return (cb as? View)?.rootView
    }

    fun onPluginMediaLightModel(drawable: Drawable?, model: Any?) {
        val (primary, secondary) = extractLightModelColors(model)
        if (primary == 0) return
        val root = resolveDrawableRoot(drawable)
        val existing = synchronized(mediaRootColors) { mediaRootColors[root] }
        if (existing != null && primary in existing.samples && (secondary == 0 || secondary in existing.samples)) return
        val colors = CoverColors(if (secondary == 0) listOf(primary) else listOf(primary, secondary))
        latestPluginCoverColors = colors
        root?.let {
            synchronized(mediaRootColors) { mediaRootColors[root] = colors }
        }
    }

    fun onPluginMediaLightParams(drawable: Drawable?, items: List<*>?) {
        val samples = extractLightColors(items)
        if (samples.isEmpty() && suppressEmptyLightParams.get() == true) return
        val root = resolveDrawableRoot(drawable)
        if (samples.isNotEmpty()) {
            val colors = CoverColors(samples)
            latestPluginCoverColors = colors
            if (root != null) {
                synchronized(mediaRootColors) { mediaRootColors[root] = colors }
            }
        } else {
            latestPluginCoverColors = null
            if (root != null) {
                synchronized(mediaRootColors) { mediaRootColors.remove(root) }
            }
        }
    }

    private fun hasMediaViewInTree(view: View?): Boolean {
        if (view == null) return false
        val queue = ArrayDeque<Pair<View, Int>>()
        queue.addLast(view to 0)
        var visited = 0
        while (queue.isNotEmpty() && visited < 96) {
            val (cur, depth) = queue.removeFirst()
            visited++
            val name = cur.javaClass.name
            if (name.contains("MediaBackGround") ||
                name.contains("MediaPlayer") ||
                name.contains("component.media.") ||
                name.contains("section.media.") ||
                name.contains("MediaProgress")
            ) {
                return true
            }
            if (cur is ViewGroup && depth < 8) {
                for (i in 0 until cur.childCount) {
                    cur.getChildAt(i)?.let { queue.addLast(it to (depth + 1)) }
                }
            }
        }
        return false
    }

    private fun cardRoot(host: View): View {
        // Sibling cards share a window and its cached album colors.
        var current = host
        while (true) {
            if (current.javaClass.simpleName == "CardView") return current
            val parent = current.parent as? View ?: return host.parent as? View ?: host
            if (parent.javaClass.simpleName == "CardContainer") return current
            current = parent
        }
    }

    private var singleCover: CoverColors? = null
    private fun singleCoverColor(rgb: Int): CoverColors {
        val color = rgb or 0xFF000000.toInt()
        return singleCover?.takeIf { it.samples.first() == color }
            ?: CoverColors(listOf(color)).also { singleCover = it }
    }

    private fun resolveMediaCoverColors(host: View): CoverColors? {
        val root = host.rootView
        root?.let {
            synchronized(mediaRootColors) { mediaRootColors[it] }?.let { colors -> return colors }
        }
        latestPluginCoverColors?.let { return it }
        val rim = NativeSystemUiGlass.resolveMediaRimColor(host)
        if ((rim and 0x00FFFFFF) != 0) return singleCoverColor(rim)
        val current = NativeSystemUiGlass.currentMediaCoverColor()
        if ((current and 0x00FFFFFF) != 0) return singleCoverColor(current)
        return null
    }

    fun draw(canvas: Canvas, host: View, drawable: Drawable, feature: LiquidGlassFeature?, settings: PanelSettings) {
        val b = drawable.bounds
        if (!canvas.isHardwareAccelerated || b.isEmpty || drawable.alpha == 0 ||
            !host.isAttachedToWindow || !host.isShown || host.windowVisibility != View.VISIBLE) return
        val d = host.resources.displayMetrics.density.coerceAtLeast(1f)
        val w = b.width().toFloat()
        val h = b.height().toFloat()
        if (!eligible(feature, w / d, h / d)) return
        val card = cardRoot(host)
        val player = hasMediaViewInTree(card)
        val effects = if (player) settings.fluidCloudEffect else settings.otherFluidCloudEffect
        if (effects.dots != CardEffect.DOTS_RIPPLE && hasRippleHosts) unregisterRippleHost(host)
        // Each layer owns its shader uniforms and animation clock. Drawing the glow
        // must not reset a touch ripple or unregister its host between frames.
        val cover = if (player && (effects.gradient == CardEffect.GLOW || effects.dots == CardEffect.DOTS)) {
            AlbumArtwork.read(card) ?: resolveMediaCoverColors(host)?.palette
        } else null
        if (effects.gradient == CardEffect.BLACK) {
            NativeSystemUiGlass.drawCardBlackGradient(canvas, host, drawable, settings)
        } else if (effects.gradient == CardEffect.GLOW) {
            drawLayer(canvas, host, drawable, settings, effects.gradient, w, h, d, cover, player)
        }
        if (effects.dots != CardEffect.NONE) {
            drawLayer(canvas, host, drawable, settings, effects.dots, w, h, d, cover)
        }
    }

    private fun drawLayer(
        canvas: Canvas, host: View, drawable: Drawable, settings: PanelSettings,
        effect: CardEffect, w: Float, h: Float, d: Float, cover: AlbumPalette?,
        playerGlow: Boolean = false,
    ) {
        val b = drawable.bounds
        val glow = effect == CardEffect.GLOW
        val ink = (if (glow) gradientPaint else dotsPaint) ?: return
        val shader = ink.shader as RuntimeShader
        val radius = LiquidGlassParams.unifiedSystemUiCornerRadius(
            LiquidGlassSurfaceRole.PANEL, w, h, d, settings.radiusFor(LiquidGlassFeature.FLUID_CLOUD),
        ) ?: return
        val animate = ValueAnimator.areAnimatorsEnabled()
        val frame = (if (glow) gradientFrames else dotFrames).getOrPut(host) { Frame(host) }
        val nowMs = SystemClock.uptimeMillis()
        val stops = if (glow) frame.transition.update(
            cover, nowMs, playerGlow && animate && frame.previousEffect == effect && nowMs - frame.last <= 500L,
        ) else null
        val drawHeight: Float
        val mode: Float
        val time: Float
        if (effect == CardEffect.DOTS_RIPPLE) {
            registerRippleHost(host)
            if (!animate) return
            val now = SystemClock.uptimeMillis()
            if (frame.needsExpandRipple(now)) {
                frame.ripples.clear()
                frame.previousEffect = CardEffect.DOTS_RIPPLE
                frame.ripples.add(0.5f, 0f, EXPAND_RIPPLE_DURATION_MS, now)
            }
            frame.last = now
            val active = frame.ripples.active(now)
            if (active.isEmpty()) return
            drawHeight = h
            mode = 2f
            time = 0f
            shader.setFloatUniform("flow", 0f, 0f, 0f, 0f)
            for (i in 0 until MAX_RIPPLES) {
                val r = active.getOrNull(i)
                if (r != null) {
                    val prog = rippleProgress(now - r.startMs, r.durationMs)!!
                    val colorPhase = phase(now - r.startMs, r.startColor)
                    shader.setFloatUniform("ripple$i", r.originU * w, r.originV * h, prog, colorPhase)
                } else {
                    shader.setFloatUniform("ripple$i", 0f, 0f, -1f, 0f)
                }
            }
        } else {
            drawHeight = if (effect == CardEffect.DOTS) min(h * 0.5f, 128f * d) else min(h * 0.92f, 96f * d)
            mode = if (effect == CardEffect.DOTS) 1f else 0f
            time = frame.bind(shader, SystemClock.uptimeMillis(), animate, effect)
            for (i in 0 until MAX_RIPPLES) {
                shader.setFloatUniform("ripple$i", 0f, 0f, -1f, 0f)
            }
        }
        if ((cover == null && stops == null) || effect == CardEffect.DOTS_RIPPLE) {
            shader.setColorUniform("coverPrimary", 0)
        } else {
            fun color(i: Int) = stops?.get(i) ?: requireNotNull(cover).stop(i)
            shader.setColorUniform("coverPrimary", color(0))
            shader.setColorUniform("coverSecond", color(1))
            shader.setColorUniform("coverThird", color(2))
            shader.setColorUniform("coverFourth", color(3))
            shader.setColorUniform("coverFifth", color(4))
            shader.setColorUniform("coverSixth", color(5))
        }
        shader.setFloatUniform("geometry", w, drawHeight, d, time)
        shader.setFloatUniform("dotsOnly", mode)
        ink.alpha = drawable.alpha
        val save = canvas.save()
        try {
            canvas.translate(b.left.toFloat(), b.top.toFloat())
            if (effect == CardEffect.DOTS) {
                // Anchor the field at the bottom so it fades towards the midpoint.
                canvas.translate(0f, h)
                canvas.scale(1f, -1f)
            }
            if (!canvas.clipRect(0f, 0f, w, drawHeight)) return
            canvas.drawRoundRect(0f, 0f, w, h, radius, radius, ink)
        } finally {
            canvas.restoreToCount(save)
        }
        // Only a successful draw requests another frame. Hidden and reclassified rows stop naturally.
        if (animate) frame.request(host)
    }

    private const val SOURCE = """
        uniform float4 geometry;
        uniform float dotsOnly;
        uniform float4 flow;
        uniform float4 ripple0;
        uniform float4 ripple1;
        uniform float4 ripple2;
        uniform float4 ripple3;
        layout(color) uniform float4 coverPrimary;
        layout(color) uniform float4 coverSecond;
        layout(color) uniform float4 coverThird;
        layout(color) uniform float4 coverFourth;
        layout(color) uniform float4 coverFifth;
        layout(color) uniform float4 coverSixth;
        // A traveling wash, with the left side reaching each color first.
        float3 palette(float seconds) {
            float s = mod(seconds, 6.0);
            bool media = coverPrimary.a > 0.5;
            float3 first = media ? coverPrimary.rgb : float3(0.16, 0.35, 0.82);
            float3 c = mix(first, media ? coverSecond.rgb : float3(0.03, 0.55, 0.72), smoothstep(0.35, 1.55, s));
            c = mix(c, media ? coverThird.rgb : float3(0.02, 0.67, 0.30), smoothstep(1.40, 2.45, s));
            c = mix(c, media ? coverFourth.rgb : float3(0.96, 0.80, 0.02), smoothstep(2.55, 3.85, s));
            c = mix(c, media ? coverFifth.rgb : float3(0.98, 0.54, 0.13), smoothstep(3.85, 4.35, s));
            c = mix(c, media ? coverSixth.rgb : float3(0.79, 0.24, 0.64), smoothstep(4.28, 4.98, s));
            return mix(c, first, smoothstep(4.96, 5.94, s));
        }
        float lobe(float2 pos, float2 center, float2 extent) {
            float2 delta = (pos - center) / extent;
            return exp(-dot(delta, delta));
        }
        float4 rippleContribution(float2 p, float4 rip) {
            if (rip.z < 0.0) return float4(0.0);
            float prog = clamp(rip.z, 0.0, 1.0);
            float eased = 1.0 - pow(1.0 - prog, 1.8);
            float2 origin = rip.xy;
            float maxR = length(float2(max(origin.x, geometry.x - origin.x), max(origin.y, geometry.y - origin.y)));
            float waveR = eased * (maxR + 88.0 * geometry.z);
            float dOrigin = length(p - origin);
            float band = mix(72.0, 130.0, eased) * geometry.z;
            float delta = (dOrigin - waveR) / band;
            float ring = exp(-delta * delta * 1.15);
            float env = smoothstep(0.0, 0.08, prog) * (1.0 - smoothstep(0.60, 1.0, prog));
            float pw = clamp(ring * env * 1.15, 0.0, 1.0);
            float3 col = mix(palette(rip.w - 0.97 + (dOrigin / max(maxR, 1.0)) * 1.6), float3(1.0), 0.28);
            return float4(col * pw, pw);
        }
        half4 main(float2 p) {
            float u = p.x / geometry.x;
            float v = p.y / geometry.y;
            float t = geometry.w * 1.04719755;
            float drift = sin(4.7*u + t + 1.6*v);
            float curl = sin(8.3*u - 2.0*t + 1.4*drift - 2.1*v);
            float2 uv = float2(u + 0.047*curl, v + 0.058*drift);
            float broad = sin(6.8*u + flow.x - 4.0*flow.w + 0.72*drift);
            float fold = sin(13.7*u + flow.y + 7.0*flow.w + 1.21*broad);
            float small = sin(24.2*u + flow.z - 9.0*flow.w + 1.5*fold);
            if (dotsOnly < 0.5) {
                float reach = clamp(0.60 + 0.245*broad + 0.17*fold + 0.064*small, 0.20, 0.99);
                float y = v / reach;
                float shift = 0.56 - 1.12*u + 0.34*fold + 0.46*drift*v + 0.18*curl;
                float3 glow = palette(geometry.w + shift);
                float wash = (0.66 + 0.09*fold + 0.07*broad) * exp(-1.85*y*y)
                           * (1.0 - smoothstep(0.62,1.0,y));
                return half4(glow*wash, wash);
            }

            if (dotsOnly >= 1.5) {
                float pitch = clamp(geometry.x / 33.0, 7.0*geometry.z, 12.0*geometry.z);
                float2 grid = p / pitch;
                float2 cell = fract(float2(grid.x+grid.y, grid.x-grid.y)) - 0.5;
                float2 xy = abs(float2(cell.x+cell.y, cell.x-cell.y)) * 0.5;
                float4 acc = rippleContribution(p, ripple0)
                           + rippleContribution(p, ripple1)
                           + rippleContribution(p, ripple2)
                           + rippleContribution(p, ripple3);
                float power = min(1.0, acc.w);
                float dist = xy.x + xy.y + 4.5*xy.x*xy.y;
                float aa = 0.88 / pitch;
                float r = 0.02 + 0.27*power;
                float star = (1.0 - smoothstep(r-aa, r+aa, dist)) * power * 0.95;
                float3 ink = acc.w > 0.001 ? acc.rgb / acc.w : float3(1.0);
                return half4(ink*star, star);
            }

            // Keep the diagonal lattice stationary; only dot size and brightness pulse with the moving clusters.
            float turnA = flow.x + 3.0*flow.w;
            float turnB = flow.y - 5.0*flow.w;
            float turnC = flow.z + 7.0*flow.w;
            float pitch = clamp(geometry.x / 33.0, 7.0*geometry.z, 12.0*geometry.z);
            float2 grid = p / pitch;
            float2 cell = fract(float2(grid.x+grid.y, grid.x-grid.y)) - 0.5;
            float2 xy = abs(float2(cell.x+cell.y, cell.x-cell.y)) * 0.5;
            float2 field = uv + float2(0.06*sin(6.0*v+turnA+curl), 0.11*curl+0.08*sin(15.0*u+turnC));
            float a = lobe(field, float2(0.24+0.21*sin(turnA), 0.34+0.14*sin(turnB)),
                           float2(0.26+0.075*cos(turnC), 0.42+0.07*sin(turnA)));
            float b = lobe(field, float2(0.71+0.24*sin(turnC), 0.33+0.15*cos(turnA)),
                           float2(0.27+0.08*sin(turnB), 0.38+0.07*cos(turnC)));
            float c = lobe(field, float2(0.50+0.41*cos(turnB), 0.46+0.14*sin(turnC)),
                           float2(0.22+0.07*cos(turnA), 0.32));
            float dotReach = clamp(0.84 + 0.18*broad + 0.12*fold + 0.05*small, 0.48, 1.0);
            float dy = v / dotReach;
            float power = min(1.0, 0.10 + 0.08*(0.5 + 0.5*broad) + 0.95*a + 0.88*b + 0.78*c)
                        * smoothstep(-0.10, 0.16, v) * (1.0 - smoothstep(0.55, 1.0, dy));
            float dist = xy.x + xy.y + 4.5*xy.x*xy.y;
            float aa = 0.88 / pitch;
            float r = 0.02 + 0.26*power;
            float star = (1.0 - smoothstep(r-aa,r+aa,dist)) * power * 0.90;
            float3 ink = mix(palette(geometry.w-0.97-0.18*u+0.28*v), float3(1.0), 0.28);
            return half4(ink*star, star);
        }
    """
}
