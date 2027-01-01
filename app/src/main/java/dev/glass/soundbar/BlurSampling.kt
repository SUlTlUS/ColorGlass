package dev.glass.soundbar

import android.graphics.Rect
import android.hardware.HardwareBuffer
import android.os.Bundle
import android.view.SurfaceControl
import io.github.libxposed.api.XposedModule
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.roundToInt

/** ColorOS BlurService 17.0.9. Capture, workspace and client coordinates share one scale. */
internal object BlurSampling {
    const val PACKAGE = "com.oplus.blur"
    private const val STOCK = 0.25f
    const val KEY = "glass_sampling_percent"
    const val DEFAULT_PERCENT = 50
    fun normalize(percent: Int): Int = when (percent) {
        25, 50, 75, 100 -> percent
        else -> DEFAULT_PERCENT
    }

    fun percentAt(progress: Float): Int = 25 * (1 + (progress.coerceIn(0f, 1f) * 3).roundToInt())
    fun progress(percent: Int): Float = (normalize(percent) - 25) / 75f
    fun pixels(dimension: Int, percent: Int): Int =
        (dimension * (normalize(percent) / 100f)).roundToInt().coerceAtLeast(1)
    private const val SCALE_KEY = "on_blur_ready_buffer_scale"

    fun bufferSize(name: String, dimension: Int, original: Int, percent: Int = DEFAULT_PERCENT): Int {
        if (!name.startsWith("BufferBlur_") || dimension <= 0 ||
            original != (dimension * STOCK).roundToInt().coerceAtLeast(1)
        ) return original
        return pixels(dimension, percent)
    }

    fun install(module: XposedModule, loader: ClassLoader, percent: Int) {
        // Cached native workspaces must use the same scale throughout the process lifetime.
        val target = normalize(percent) / 100f
        if (target == STOCK) return
        fun type(name: String) = Class.forName(name, false, loader)
        val capture = type("com.oplus.blur.util.CaptureLayerUtils")
        capture.getDeclaredMethod("d", SurfaceControl::class.java, Rect::class.java, Boolean::class.javaPrimitiveType)
        capture.getDeclaredMethod("b", SurfaceControl::class.java, java.lang.Float::class.java,
            Integer::class.java, java.lang.Long::class.java, Rect::class.java)
        val floatType = Float::class.javaPrimitiveType!!
        val intType = Int::class.javaPrimitiveType!!
        val setters = listOf("ScreenCapture", "ScreenCaptureInternal").mapNotNull { name ->
            runCatching {
                type("android.window.$name\$LayerCaptureArgs\$Builder").getMethod("setFrameScale", floatType)
            }.getOrNull()
        }.distinct()
        check(setters.isNotEmpty())
        val engine = type("org.vfx.renderkit.RenderEngine")
        val size = engine.getDeclaredMethod("b", String::class.java, intType)
        val create = engine.getDeclaredMethod("nativeCreate", intType, intType, floatType)
        check(size.returnType == intType && create.returnType == Long::class.javaPrimitiveType)
        val reply = type("q.c")
        val writers = listOf(
            reply.getDeclaredMethod("a", Bundle::class.java, ArrayList::class.java,
                HardwareBuffer::class.java, intType, Rect::class.java),
            reply.getDeclaredMethod("b", Bundle::class.java, List::class.java,
                List::class.java, intType, Rect::class.java),
        )
        // Do not change any call if a hook fails partway through installation.
        val ready = AtomicBoolean(false)
        for (setter in setters) {
            module.hook(setter).intercept { chain ->
                if (ready.get() && chain.getArg(0) == STOCK) chain.proceed(arrayOf(target))
                else chain.proceed()
            }
        }
        module.hook(size).intercept { chain ->
            val original = chain.proceed() as Int
            if (ready.get()) bufferSize(chain.getArg(0) as String, chain.getArg(1) as Int, original, percent)
            else original
        }
        module.hook(create).intercept { chain ->
            if (ready.get() && chain.getArg(2) == STOCK) {
                chain.proceed(arrayOf(chain.getArg(0), chain.getArg(1), target))
            } else chain.proceed()
        }
        for (writer in writers) {
            module.hook(writer).intercept { chain ->
                val result = chain.proceed()
                val bundle = chain.getArg(0) as Bundle
                if (ready.get() && bundle.getFloat(SCALE_KEY) == STOCK) bundle.putFloat(SCALE_KEY, target)
                result
            }
        }
        ready.set(true)
    }
}
