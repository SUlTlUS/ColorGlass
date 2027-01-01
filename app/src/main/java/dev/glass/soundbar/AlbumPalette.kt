package dev.glass.soundbar

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.DrawableWrapper
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.LayerDrawable
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import java.lang.ref.WeakReference
import java.util.WeakHashMap
import java.util.concurrent.Executors

internal data class AlbumPalette private constructor(val colors: List<Int>) {
    // Repeat the selected colors across the original six animation stops.
    fun stop(index: Int): Int = colors[index % colors.size]

    companion object {
        fun fromSwatches(colors: List<Int>): AlbumPalette {
            if (colors.size > 1) return AlbumPalette(colors.take(3))
            val base = colors.single()
            // Vary lightness only. Never introduce unrelated accent hues.
            fun shade(target: Int, amount: Int): Int {
                fun channel(shift: Int) = (((base ushr shift) and 255) * (100 - amount) + target * amount) / 100
                return (255 shl 24) or (channel(16) shl 16) or (channel(8) shl 8) or channel(0)
            }
            return AlbumPalette(listOf(base, shade(255, 32), shade(0, 25)))
        }

        private fun distance(a: Int, b: Int): Int {
            val r = ((a shr 16) and 255) - ((b shr 16) and 255)
            val g = ((a shr 8) and 255) - ((b shr 8) and 255)
            val blue = (a and 255) - (b and 255)
            return r*r + g*g + blue*blue
        }

        fun sample(pixels: IntArray): AlbumPalette? {
            // Seed with the largest RGB bin, then favor both area and separation.
            val counts = HashMap<Int, Int>()
            for (pixel in pixels) {
                val alpha = pixel ushr 24
                if (alpha == 0) continue
                val bin = pixel and 0xf0f0f0
                counts[bin] = (counts[bin] ?: 0) + alpha
            }
            val centers = mutableListOf(counts.maxByOrNull { it.value }?.key ?: return null)
            while (centers.size < 4) {
                val next = counts.maxByOrNull { (color, area) ->
                    val d = centers.minOf { distance(it, color) }
                    if (d < 3600) 0L else area.toLong() * d
                }!!.key
                if (centers.any { distance(it, next) < 3600 }) break
                centers.add(next)
            }
            val mass = IntArray(centers.size)
            repeat(5) {
                val red = IntArray(centers.size)
                val green = IntArray(centers.size)
                val blue = IntArray(centers.size)
                mass.fill(0)
                for (pixel in pixels) {
                    val alpha = pixel ushr 24
                    if (alpha == 0) continue
                    val i = centers.indices.minBy { distance(centers[it], pixel) }
                    mass[i] += alpha
                    red[i] += ((pixel shr 16) and 255) * alpha
                    green[i] += ((pixel shr 8) and 255) * alpha
                    blue[i] += (pixel and 255) * alpha
                }
                for (i in centers.indices) {
                    val n = mass[i]
                    if (n > 0) centers[i] = (255 shl 24) or ((red[i] / n) shl 16) or
                        ((green[i] / n) shl 8) or (blue[i] / n)
                }
            }
            val order = centers.indices.filter { mass[it] > 0 }.sortedByDescending { mass[it] }
            return fromSwatches(order.take(3).map { centers[it] })
        }
    }
}

// Reuse the same six stops across frames, including when a second skip interrupts a fade.
internal class CoverTransition {
    private val from = IntArray(6)
    private val current = IntArray(6)
    private var target: AlbumPalette? = null
    private var started = 0L

    fun update(next: AlbumPalette?, now: Long, animate: Boolean): IntArray? {
        val previous = target
        if (previous == null || !animate) {
            target = next ?: return null
            for (i in current.indices) current[i] = next.stop(i)
            current.copyInto(from)
            started = now
            return current
        }
        val t = ((now - started) / 800f).coerceIn(0f, 1f)
        val blend = t * t * (3f - 2f * t)
        for (i in current.indices) {
            val a = from[i]
            val b = previous.stop(i)
            current[i] = if (a == b || t >= 1f) b else {
                fun channel(shift: Int): Int {
                    val start = (a ushr shift) and 255
                    val end = (b ushr shift) and 255
                    return (start + (end - start) * blend + 0.5f).toInt() shl shift
                }
                (255 shl 24) or channel(16) or channel(8) or channel(0)
            }
        }
        if (next != null && next != previous) {
            current.copyInto(from)
            target = next
            started = now
        }
        return current
    }
}

internal object AlbumArtwork {
    private const val ROTATING_ART = ".component.media.view.RotatableImageView"
    private class State {
        var image: WeakReference<View>? = null
        var artworkField: java.lang.reflect.Field? = null
        var drawable: WeakReference<Drawable>? = null
        var nextSnapshot = 0L
        var nextSearch = 0L
        var source: WeakReference<Bitmap>? = null
        var generation = 0
        var palette: AlbumPalette? = null
    }
    private val states = WeakHashMap<View, State>()
    private val worker = Executors.newSingleThreadExecutor()

    private fun find(view: View, depth: Int): View? {
        if (view.visibility != View.VISIBLE || depth > 18) return null
        if (view.alpha > 0f && view.javaClass.name.endsWith(ROTATING_ART)) return view
        if (view is ImageView && view.id != View.NO_ID && view.alpha > 0f) {
            val id = runCatching { view.resources.getResourceEntryName(view.id) }.getOrNull()
            if (id == "img_album_art" || id == "img_large_album_art") return view
        }
        if (view is ViewGroup) for (i in 0 until view.childCount) {
            find(view.getChildAt(i), depth + 1)?.let { return it }
        }
        return null
    }

    private fun bitmap(drawable: Drawable?): Bitmap? {
        val current = drawable?.current
        if (current is BitmapDrawable) return current.bitmap
        if (current is DrawableWrapper) return bitmap(current.drawable)
        if (current is LayerDrawable) for (i in current.numberOfLayers - 1 downTo 0) {
            bitmap(current.getDrawable(i))?.let { return it }
        }
        return null
    }


    private fun snapshot(image: View): Bitmap? = runCatching {
        if (image.width <= 0 || image.height <= 0) return null
        val small = Bitmap.createBitmap(48, 48, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(small)
        canvas.scale(48f / image.width, 48f / image.height)
        image.draw(canvas)
        small
    }.getOrNull()

    fun read(host: View): AlbumPalette? {
        val state = states.getOrPut(host) { State() }
        var image = state.image?.get()
        if (image == null || !image.isShown || image.rootView !== host.rootView) {
            val now = SystemClock.uptimeMillis()
            if (now < state.nextSearch) return null
            state.nextSearch = now + 500
            image = find(host, 0) ?: return null
            state.image = WeakReference(image)
            // ColorOS setEffectBitmap keeps the incoming cover on RotatableImageView.
            // The superclass renders two textures and need not expose an ImageView drawable.
            state.artworkField = if (image.javaClass.name.endsWith(ROTATING_ART)) runCatching {
                val fields = image.javaClass.declaredFields.filter {
                    it.type == Bitmap::class.java && !java.lang.reflect.Modifier.isStatic(it.modifiers)
                }
                (fields.firstOrNull { it.name == "m" } ?: fields.singleOrNull())?.apply { isAccessible = true }
            }.getOrNull() else null
            state.nextSnapshot = 0L
        }
        val drawable = (image as? ImageView)?.drawable
        val artwork = runCatching { state.artworkField?.get(image) as? Bitmap }.getOrNull()
        val direct = artwork?.takeUnless { it.isRecycled } ?: bitmap(drawable)?.takeUnless { it.isRecycled }
        val source = direct ?: run {
            val now = SystemClock.uptimeMillis()
            if (state.drawable?.get() === drawable && now < state.nextSnapshot) return state.palette
            state.nextSnapshot = now + 1000L
            state.drawable = drawable?.let { WeakReference(it) }
            snapshot(image) ?: return null
        }
        val generation = source.generationId
        if (state.source?.get() === source && generation == state.generation) return state.palette
        state.source = WeakReference(source)
        state.generation = generation
        // Keep the last artwork visible while the next bitmap is sampled off-thread.
        worker.execute {
            val result = runCatching {
                val readable = if (source.config == Bitmap.Config.HARDWARE)
                    source.copy(Bitmap.Config.ARGB_8888, false) ?: return@execute else source
                val small = Bitmap.createScaledBitmap(readable, 48, 48, false)
                val pixels = IntArray(48 * 48)
                small.getPixels(pixels, 0, 48, 0, 0, 48, 48)
                AlbumPalette.sample(pixels)
            }.getOrNull() ?: return@execute
            host.post {
                if (state.source?.get() === source && state.generation == generation) {
                    state.palette = result
                    host.invalidate()
                }
            }
        }
        return state.palette
    }
}
