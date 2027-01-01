package dev.glass.soundbar

import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import java.util.WeakHashMap

internal object ControlCenterCarrierPolicy {
    const val VISIBILITY_GONE = 8
    const val MAX_CARRIER_LENGTH = 40

    fun sanitizeCarrierName(raw: String?): String =
        raw?.replace("\r", "")?.replace("\n", "")?.trim()?.take(MAX_CARRIER_LENGTH).orEmpty()

    fun shouldHide(settings: PanelSettings): Boolean =
        settings.enabled && settings.hideControlCenterCarrier

    fun resolveText(settings: PanelSettings, stockText: String): String {
        if (!settings.enabled) return stockText
        val custom = sanitizeCarrierName(settings.customControlCenterCarrier)
        return if (custom.isNotEmpty()) custom else stockText
    }

    fun resolveVisibility(
        shouldHide: Boolean,
        currentVisibility: Int,
        savedStockVisibility: Int?,
    ): Pair<Int, Int?> {
        return if (shouldHide) {
            val stock = if (currentVisibility != VISIBILITY_GONE) {
                currentVisibility
            } else {
                savedStockVisibility ?: VISIBILITY_GONE
            }
            VISIBILITY_GONE to stock
        } else {
            if (savedStockVisibility != null) {
                savedStockVisibility to null
            } else {
                currentVisibility to null
            }
        }
    }
}

internal object NativeControlCenterCarrier {
    private val savedVisibilities = WeakHashMap<View, Int>()
    private val savedStockTexts = WeakHashMap<TextView, CharSequence>()
    private val appliedCustomTexts = WeakHashMap<TextView, String>()

    fun isCarrierView(candidate: Any?): Boolean {
        if (candidate !is TextView) return false
        var type: Class<*>? = candidate.javaClass
        while (type != null && type != Any::class.java) {
            when (type.name) {
                "com.oplus.systemui.qs.widget.OplusQSCarrierText",
                "com.oplus.systemui.qs.widget.OplusSecondCarrierText",
                -> return true
            }
            type = type.superclass
        }
        return false
    }

    fun syncCarrierView(view: TextView?, stockTextHint: CharSequence? = null) {
        if (view == null) return
        val settings = PanelSettings.read(view.context)
        val hide = ControlCenterCarrierPolicy.shouldHide(settings)
        synchronized(savedVisibilities) {
            val (target, nextSaved) = ControlCenterCarrierPolicy.resolveVisibility(
                hide,
                view.visibility,
                savedVisibilities[view],
            )
            if (nextSaved == null) {
                savedVisibilities.remove(view)
            } else {
                savedVisibilities[view] = nextSaved
            }
            if (view.visibility != target) {
                view.visibility = target
            }
        }
        synchronized(savedStockTexts) {
            if (stockTextHint != null) {
                savedStockTexts[view] = stockTextHint
            } else {
                val current = view.text
                if (current != null && current.toString() != appliedCustomTexts[view]) {
                    savedStockTexts[view] = current
                }
            }
            val stock = savedStockTexts[view] ?: view.text ?: ""
            val desired = ControlCenterCarrierPolicy.resolveText(settings, stock.toString())
            if (desired != stock.toString()) {
                appliedCustomTexts[view] = desired
                if (view.text?.toString() != desired) {
                    view.text = desired
                }
            } else {
                val hadApplied = appliedCustomTexts.remove(view) != null
                if (hadApplied && view.text?.toString() != stock.toString()) {
                    view.text = stock
                }
            }
        }
    }

    fun syncContainer(root: View?, depth: Int = 0) {
        if (root == null || depth > 6) return
        if (isCarrierView(root)) {
            syncCarrierView(root as TextView)
            return
        }
        if (root is ViewGroup) {
            for (i in 0 until root.childCount) {
                syncContainer(root.getChildAt(i), depth + 1)
            }
        }
    }
}
