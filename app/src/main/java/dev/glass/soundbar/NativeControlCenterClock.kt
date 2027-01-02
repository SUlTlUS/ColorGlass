package dev.glass.soundbar

import android.content.Context
import android.net.Uri
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.WeakHashMap
import java.util.concurrent.atomic.AtomicBoolean

internal data class ClockWeatherSnapshot(
    val temp: String? = null,
    val feel: String? = null,
    val weather: String? = null,
    val low: String? = null,
    val high: String? = null,
    val city: String? = null,
    val humidity: String? = null,
    val aqi: String? = null,
) {
    companion object {
        val SAMPLE = ClockWeatherSnapshot(
            temp = "23",
            feel = "24",
            weather = "Sunny",
            low = "17",
            high = "26",
            city = "Wuhan",
            humidity = "60",
            aqi = "50",
        )
    }
}

internal object ControlCenterClockPolicy {
    const val CENTERED_COLON = '\u2236'
    const val MAX_FORMAT_LENGTH = 120
    const val MAX_LINES = 4
    private const val PATTERN_CHARS = "yMdEHhmsaS"

    fun sanitizeFormat(raw: String?): String {
        if (raw == null) return ""
        val normalized = raw.replace("\r\n", "\n").replace('\r', '\n')
        val lines = normalized.split('\n')
        var start = 0
        var end = lines.size
        while (start < end && lines[start].isBlank()) start++
        while (end > start && lines[end - 1].isBlank()) end--
        if (start >= end) return ""
        return lines.subList(start, end)
            .take(MAX_LINES)
            .joinToString("\n") { it.trimEnd() }
            .take(MAX_FORMAT_LENGTH)
            .trimEnd()
    }

    fun isValidFormat(pattern: String): Boolean {
        sanitizeFormat(pattern)
        return true
    }

    fun templateNeedsSeconds(pattern: String): Boolean {
        val clean = sanitizeFormat(pattern)
        if (clean.isEmpty()) return false
        var i = 0
        var inQuote = false
        var inTag = false
        while (i < clean.length) {
            val ch = clean[i]
            when {
                inQuote -> {
                    if (ch == '\'') {
                        if (i + 1 < clean.length && clean[i + 1] == '\'') {
                            i++
                        } else {
                            inQuote = false
                        }
                    }
                }
                inTag -> {
                    if (ch == '}') inTag = false
                }
                ch == '\'' -> inQuote = true
                ch == '{' -> inTag = true
                ch == 's' -> return true
            }
            i++
        }
        return false
    }

    fun resolveShowSeconds(settings: PanelSettings, stockShowSeconds: Boolean): Boolean {
        if (!settings.enabled) return stockShowSeconds
        return if (settings.controlCenterClockShowSeconds || templateNeedsSeconds(settings.controlCenterClockFormat)) {
            true
        } else {
            stockShowSeconds
        }
    }

    fun scaledTextSizePx(stockTextSizePx: Float, lineCount: Int): Float = when {
        lineCount <= 1 -> stockTextSizePx
        lineCount == 2 -> stockTextSizePx * 0.72f
        else -> stockTextSizePx * 0.56f
    }

    private fun resolveWeatherTag(tag: String, weather: ClockWeatherSnapshot?): String? {
        if (weather == null) return null
        val value = when (tag.lowercase(Locale.ROOT)) {
            "temp" -> weather.temp
            "feel" -> weather.feel?.takeIf { it.isNotBlank() } ?: weather.temp
            "weather" -> weather.weather
            "low" -> weather.low
            "high" -> weather.high
            "city" -> weather.city
            "humidity" -> weather.humidity
            "aqi" -> weather.aqi
            else -> return null
        }
        return value?.trim()?.takeIf { it.isNotEmpty() }
    }

    private fun isKnownWeatherTag(tag: String): Boolean = when (tag.lowercase(Locale.ROOT)) {
        "temp", "feel", "weather", "low", "high", "city", "humidity", "aqi" -> true
        else -> false
    }

    fun formatText(
        nowMillis: Long,
        locale: Locale,
        timeZone: TimeZone,
        stockText: String,
        customFormat: String,
        centerColon: Boolean,
        weather: ClockWeatherSnapshot? = null,
    ): String {
        val clean = sanitizeFormat(customFormat)
        if (clean.isEmpty()) {
            return if (centerColon) stockText.replace(':', CENTERED_COLON) else stockText
        }
        val date = Date(nowMillis)
        val outLines = ArrayList<String>(4)
        for (line in clean.split('\n')) {
            val sb = StringBuilder()
            var hasWeatherTag = false
            var anyWeatherResolved = false
            var hasDateToken = false
            var i = 0
            while (i < line.length) {
                val ch = line[i]
                when {
                    ch == '{' -> {
                        val close = line.indexOf('}', i + 1)
                        if (close > i + 1) {
                            val tag = line.substring(i + 1, close)
                            if (isKnownWeatherTag(tag)) {
                                hasWeatherTag = true
                                val resolved = resolveWeatherTag(tag, weather)
                                if (resolved != null) {
                                    anyWeatherResolved = true
                                    sb.append(resolved)
                                }
                            } else {
                                sb.append(line, i, close + 1)
                            }
                            i = close + 1
                        } else {
                            sb.append(ch)
                            i++
                        }
                    }
                    ch == '\'' -> {
                        var j = i + 1
                        var closed = false
                        val lit = StringBuilder()
                        while (j < line.length) {
                            val c = line[j]
                            if (c == '\'') {
                                if (j + 1 < line.length && line[j + 1] == '\'') {
                                    lit.append('\'')
                                    j += 2
                                } else {
                                    closed = true
                                    j++
                                    break
                                }
                            } else {
                                lit.append(c)
                                j++
                            }
                        }
                        if (closed) {
                            sb.append(lit)
                            i = j
                        } else {
                            sb.append(ch)
                            i++
                        }
                    }
                    ch in PATTERN_CHARS -> {
                        var j = i + 1
                        while (j < line.length && line[j] == ch) j++
                        val token = line.substring(i, j)
                        val formatted = runCatching {
                            SimpleDateFormat(token, locale).apply {
                                this.timeZone = timeZone
                            }.format(date)
                        }.getOrDefault(token)
                        sb.append(formatted)
                        hasDateToken = true
                        i = j
                    }
                    else -> {
                        sb.append(ch)
                        i++
                    }
                }
            }
            if (hasWeatherTag && !anyWeatherResolved && !hasDateToken) {
                continue
            }
            val lineText = sb.toString()
            if (lineText.isNotEmpty()) {
                outLines.add(lineText)
            }
        }
        val combined = if (outLines.isEmpty()) stockText else outLines.joinToString("\n")
        return if (centerColon) combined.replace(':', CENTERED_COLON) else combined
    }

    fun previewFormat(
        pattern: String,
        centerColon: Boolean,
        nowMillis: Long = System.currentTimeMillis(),
        locale: Locale = Locale.getDefault(),
        timeZone: TimeZone = TimeZone.getDefault(),
        weather: ClockWeatherSnapshot = ClockWeatherSnapshot.SAMPLE,
    ): String {
        val effective = sanitizeFormat(pattern).ifEmpty { "HH:mm" }
        return formatText(
            nowMillis = nowMillis,
            locale = locale,
            timeZone = timeZone,
            stockText = "00:00",
            customFormat = effective,
            centerColon = centerColon,
            weather = weather,
        )
    }
}

internal object SystemWeatherCache {
    private const val REFRESH_INTERVAL_MS = 180_000L
    private val cityUris = arrayOf(
        "content://com.oplusos.weather.service.provider.data/quick_card_loc_weather",
        "content://com.coloros.weather.service.provider.data/attent_city",
    )
    private val weatherUris = arrayOf(
        "content://com.coloros.weather.service.provider.data/weather_info",
        "content://com.oplusos.weather.service.provider.data/weather_info",
    )

    @Volatile private var cached: ClockWeatherSnapshot? = null
    @Volatile private var lastFetchUptimeMs: Long = 0L
    private val fetching = AtomicBoolean(false)

    fun currentOrTriggerFetch(context: Context, onUpdated: (() -> Unit)? = null): ClockWeatherSnapshot? {
        val now = android.os.SystemClock.uptimeMillis()
        val snap = cached
        val stale = snap == null || now - lastFetchUptimeMs >= REFRESH_INTERVAL_MS
        if (stale && fetching.compareAndSet(false, true)) {
            val appContext = context.applicationContext ?: context
            Thread({
                try {
                    val fetched = fetch(appContext)
                    lastFetchUptimeMs = android.os.SystemClock.uptimeMillis()
                    if (fetched != null) {
                        val changed = fetched != cached
                        cached = fetched
                        if (changed) onUpdated?.invoke()
                    }
                } catch (t: Throwable) {
                    ModuleDebugLog.w("GlassSoundbar", "Weather fetch failed", t)
                } finally {
                    fetching.set(false)
                }
            }, "ColorGlassWeather").apply {
                isDaemon = true
                start()
            }
        }
        return snap
    }

    private fun fetch(context: Context): ClockWeatherSnapshot? {
        val resolver = context.contentResolver
        var cityId: String? = null
        var cityName: String? = null
        for (rawUri in cityUris) {
            val hit = runCatching {
                val selection = if (rawUri.endsWith("/attent_city")) "location=1" else null
                resolver.query(Uri.parse(rawUri), null, selection, null, null)?.use { c ->
                    if (!c.moveToFirst()) return@use false
                    val idIdx = c.getColumnIndex("_id")
                    val cityIdx = c.getColumnIndex("city_name")
                    if (idIdx >= 0 && !c.isNull(idIdx)) cityId = c.getString(idIdx)
                    if (cityIdx >= 0 && !c.isNull(cityIdx)) cityName = c.getString(cityIdx)
                    cityId != null || !cityName.isNullOrBlank()
                } ?: false
            }.getOrDefault(false)
            if (hit) break
        }
        for (rawUri in weatherUris) {
            val result = runCatching {
                val selection = if (!cityId.isNullOrBlank()) {
                    "weather_index=0 AND city_id=?"
                } else {
                    "weather_index=0"
                }
                val args = if (!cityId.isNullOrBlank()) arrayOf(cityId) else null
                resolver.query(Uri.parse(rawUri), null, selection, args, null)?.use { c ->
                    if (!c.moveToFirst()) return@use null
                    fun colStr(name: String): String? {
                        val idx = c.getColumnIndex(name)
                        if (idx < 0 || c.isNull(idx)) return null
                        return c.getString(idx)?.trim()?.takeIf { it.isNotEmpty() && !it.equals("NULL", ignoreCase = true) }
                    }
                    val temp = colStr("current_temp")
                    val feel = colStr("real_feel_temp")
                    val desc = colStr("current_weather")
                    val high = colStr("day_temp")
                    val low = colStr("night_temp")
                    val humidity = colStr("current_humidity")
                    val aqi = colStr("avg_aqi")
                    if (temp == null && feel == null && desc == null && high == null && low == null) null
                    else ClockWeatherSnapshot(
                        temp = temp,
                        feel = feel,
                        weather = desc,
                        low = low,
                        high = high,
                        city = cityName,
                        humidity = humidity,
                        aqi = aqi,
                    )
                }
            }.getOrNull()
            if (result != null) return result
        }
        return null
    }
}

internal object NativeControlCenterClock {
    private data class StockClockStyle(
        val textSizePx: Float,
        val maxLines: Int,
        val gravity: Int,
        val includeFontPadding: Boolean,
        val lineSpacingAdd: Float,
        val lineSpacingMult: Float,
        val minWidth: Int,
    )

    private val savedStockShowSeconds = WeakHashMap<View, Boolean>()
    private val savedStyles = WeakHashMap<TextView, StockClockStyle>()
    private val syncingSeconds = ThreadLocal<Boolean>()

    fun isHeaderClock(candidate: Any?): Boolean {
        if (candidate !is TextView) return false
        var type: Class<*>? = candidate.javaClass
        while (type != null && type != Any::class.java) {
            if (type.name == "com.oplus.systemui.qs.widget.OplusQSClock") return true
            type = type.superclass
        }
        return false
    }

    fun isStatusBarClock(candidate: Any?): Boolean {
        if (candidate !is TextView) return false
        var type: Class<*>? = candidate.javaClass
        while (type != null && type != Any::class.java) {
            if (type.name == "com.oplus.systemui.statusbar.widget.StatClock") return true
            type = type.superclass
        }
        return false
    }

    fun isSupportedClock(candidate: Any?): Boolean =
        isHeaderClock(candidate) || isStatusBarClock(candidate)

    fun isTargetClock(candidate: Any?, settings: PanelSettings? = null): Boolean {
        if (isHeaderClock(candidate)) return true
        if (isStatusBarClock(candidate)) {
            val s = settings ?: (candidate as? View)?.context?.let(PanelSettings::read) ?: return false
            return s.enabled && s.statusBarClockEnabled
        }
        return false
    }

    fun resolveShowSecondsArg(clock: View, stockArg: Boolean): Boolean {
        synchronized(savedStockShowSeconds) {
            savedStockShowSeconds[clock] = stockArg
        }
        val settings = PanelSettings.read(clock.context)
        return if (isTargetClock(clock, settings)) {
            ControlCenterClockPolicy.resolveShowSeconds(settings, stockArg)
        } else {
            stockArg
        }
    }

    private fun applyClockLayout(clock: TextView, formatted: CharSequence, settings: PanelSettings) {
        val active = settings.enabled && (isHeaderClock(clock) || settings.statusBarClockEnabled)
        val lineCount = formatted.count { it == '\n' } + 1
        val needsMultiLine = active && lineCount > 1
        synchronized(savedStyles) {
            if (needsMultiLine) {
                val stock = savedStyles.getOrPut(clock) {
                    StockClockStyle(
                        textSizePx = clock.textSize,
                        maxLines = clock.maxLines,
                        gravity = clock.gravity,
                        includeFontPadding = clock.includeFontPadding,
                        lineSpacingAdd = clock.lineSpacingExtra,
                        lineSpacingMult = clock.lineSpacingMultiplier,
                        minWidth = clock.minWidth,
                    )
                }
                clock.isSingleLine = false
                clock.maxLines = lineCount
                clock.includeFontPadding = false
                clock.setLineSpacing(0f, 0.90f)
                clock.gravity = Gravity.CENTER
                if (isStatusBarClock(clock)) {
                    clock.setTextSize(
                        TypedValue.COMPLEX_UNIT_PX,
                        ControlCenterClockPolicy.scaledTextSizePx(stock.textSizePx, lineCount),
                    )
                    clock.minWidth = 0
                }
            } else {
                val stock = savedStyles.remove(clock) ?: return
                clock.maxLines = stock.maxLines
                clock.isSingleLine = stock.maxLines == 1
                clock.includeFontPadding = stock.includeFontPadding
                clock.setLineSpacing(stock.lineSpacingAdd, stock.lineSpacingMult)
                clock.gravity = stock.gravity
                clock.setTextSize(TypedValue.COMPLEX_UNIT_PX, stock.textSizePx)
                clock.minWidth = stock.minWidth
            }
        }
    }

    fun formatSmallTime(clock: View, stockTime: CharSequence): CharSequence {
        val settings = PanelSettings.read(clock.context)
        val tv = clock as? TextView
        if (!isTargetClock(clock, settings)) {
            if (tv != null) applyClockLayout(tv, stockTime, settings)
            return stockTime
        }
        if (!settings.enabled) {
            if (tv != null) applyClockLayout(tv, stockTime, settings)
            return stockTime
        }
        val cleanPattern = ControlCenterClockPolicy.sanitizeFormat(settings.controlCenterClockFormat)
        val out: CharSequence = if (cleanPattern.isEmpty()) {
            if (!settings.controlCenterClockCenterColon) {
                stockTime
            } else if (stockTime is Spanned) {
                SpannableStringBuilder(stockTime).apply {
                    for (i in indices) {
                        if (this[i] == ':') {
                            replace(i, i + 1, ControlCenterClockPolicy.CENTERED_COLON.toString())
                        }
                    }
                }
            } else {
                stockTime.toString().replace(':', ControlCenterClockPolicy.CENTERED_COLON)
            }
        } else {
            val weather = if (cleanPattern.contains('{')) {
                SystemWeatherCache.currentOrTriggerFetch(clock.context) {
                    clock.post { refreshClock(clock) }
                }
            } else {
                null
            }
            val cal = runCatching { Reflect.fieldOrNull(clock, "mCalendar") as? Calendar }.getOrNull()
            val nowMillis = cal?.timeInMillis ?: System.currentTimeMillis()
            val tz = cal?.timeZone ?: TimeZone.getDefault()
            ControlCenterClockPolicy.formatText(
                nowMillis = nowMillis,
                locale = Locale.getDefault(),
                timeZone = tz,
                stockText = stockTime.toString(),
                customFormat = cleanPattern,
                centerColon = settings.controlCenterClockCenterColon,
                weather = weather,
            )
        }
        if (tv != null) applyClockLayout(tv, out, settings)
        return out
    }

    fun syncShowSeconds(clock: View) {
        if (syncingSeconds.get() == true) return
        val settings = PanelSettings.read(clock.context)
        val current = runCatching { Reflect.fieldOrNull(clock, "mShowSeconds") as? Boolean }.getOrNull() ?: return
        val stock = synchronized(savedStockShowSeconds) {
            savedStockShowSeconds.getOrPut(clock) { current }
        }
        val desired = if (isTargetClock(clock, settings)) {
            ControlCenterClockPolicy.resolveShowSeconds(settings, stock)
        } else {
            stock
        }
        if (current != desired) {
            syncingSeconds.set(true)
            try {
                runCatching { Reflect.call(clock, "applyShowSecondsFromController", desired) }
            } finally {
                syncingSeconds.set(false)
            }
        }
    }

    fun refreshClock(clock: Any?) {
        if (!isSupportedClock(clock)) return
        val view = clock as View
        syncShowSeconds(view)
        runCatching { Reflect.call(view, "updateClock") }
    }
}
