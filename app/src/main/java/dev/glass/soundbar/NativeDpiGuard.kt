package dev.glass.soundbar

import android.content.Context
import android.os.Binder
import android.util.Log
import io.github.libxposed.api.XposedModule
import java.lang.reflect.Method

internal object CustomDpiResetPolicy {
    const val SYSTEM_UID = 1000
    const val DEFAULT_DISPLAY = 0
    const val SETTINGS_PACKAGE = "com.android.settings"

    fun shouldBlockDensityChange(
        guardEnabled: Boolean,
        displayId: Int,
        callingUid: Int,
        currentBaseDensity: Int,
        initialDensity: Int,
        isDensityForced: Boolean,
        targetDensity: Int?,
        focusedWindowPackage: String?,
        focusedAppPackage: String?,
    ): Boolean {
        if (!guardEnabled) return false
        if (displayId != DEFAULT_DISPLAY) return false
        if (callingUid != SYSTEM_UID) return false
        if (currentBaseDensity <= 0) return false
        if (!isDensityForced && (initialDensity <= 0 || currentBaseDensity == initialDensity)) return false
        if (targetDensity != null && targetDensity == currentBaseDensity) return false
        if (focusedWindowPackage == SETTINGS_PACKAGE || focusedAppPackage == SETTINGS_PACKAGE) return false
        return true
    }
}

internal object NativeDpiGuard {
    private const val TAG = "GlassSoundbar"
    private const val WMS_CLASS = "com.android.server.wm.WindowManagerService"

    private data class DisplaySnapshot(
        val baseDensity: Int,
        val initialDensity: Int,
        val isDensityForced: Boolean,
        val focusedWindowPackage: String?,
        val focusedAppPackage: String?,
    )

    @Volatile private var loggingInitialized = false

    fun install(
        module: XposedModule,
        classLoader: ClassLoader,
        isEnabled: () -> Boolean,
        log: (Int, String, String, Throwable?) -> Unit,
    ) {
        val wmsClass = Class.forName(WMS_CLASS, false, classLoader)
        val intType = Int::class.javaPrimitiveType!!
        val getDefaultDisplay = findDeclaredMethod(wmsClass, "getDefaultDisplayContentLocked")

        hookDensityMethod(
            module = module,
            wmsClass = wmsClass,
            methodName = "setForcedDisplayDensityForUser",
            parameterTypes = arrayOf(intType, intType, intType),
            isClear = false,
            getDefaultDisplay = getDefaultDisplay,
            isEnabled = isEnabled,
            log = log,
        )
        hookDensityMethod(
            module = module,
            wmsClass = wmsClass,
            methodName = "clearForcedDisplayDensityForUser",
            parameterTypes = arrayOf(intType, intType),
            isClear = true,
            getDefaultDisplay = getDefaultDisplay,
            isEnabled = isEnabled,
            log = log,
        )
    }

    private fun hookDensityMethod(
        module: XposedModule,
        wmsClass: Class<*>,
        methodName: String,
        parameterTypes: Array<Class<*>>,
        isClear: Boolean,
        getDefaultDisplay: Method?,
        isEnabled: () -> Boolean,
        log: (Int, String, String, Throwable?) -> Unit,
    ) {
        runCatching {
            val method = wmsClass.getDeclaredMethod(methodName, *parameterTypes).apply {
                isAccessible = true
            }
            module.hook(method).intercept { chain ->
                if (!isEnabled()) return@intercept chain.proceed()
                val wms = chain.thisObject ?: return@intercept chain.proceed()
                val blocked = runCatching {
                    ensureLoggingInitialized(wms)
                    val displayId = chain.getArg(0) as Int
                    val targetDensity = if (isClear) null else chain.getArg(1) as Int
                    val callingUid = Binder.getCallingUid()
                    val callingPid = Binder.getCallingPid()
                    val snapshot = readSnapshot(wms, getDefaultDisplay) ?: return@runCatching false
                    val shouldBlock = CustomDpiResetPolicy.shouldBlockDensityChange(
                        guardEnabled = true,
                        displayId = displayId,
                        callingUid = callingUid,
                        currentBaseDensity = snapshot.baseDensity,
                        initialDensity = snapshot.initialDensity,
                        isDensityForced = snapshot.isDensityForced,
                        targetDensity = targetDensity,
                        focusedWindowPackage = snapshot.focusedWindowPackage,
                        focusedAppPackage = snapshot.focusedAppPackage,
                    )
                    if (shouldBlock) {
                        val action = if (isClear) "clear" else "set"
                        val msg = "Blocked $action forced display density: " +
                            "displayId=$displayId currentBaseDensity=${snapshot.baseDensity} " +
                            "targetDensity=${targetDensity ?: "clear"} " +
                            "callingPid=$callingPid callingUid=$callingUid " +
                            "focusedWindow=${snapshot.focusedWindowPackage} " +
                            "focusedApp=${snapshot.focusedAppPackage}"
                        ModuleDebugLog.i(TAG, msg)
                        log(Log.INFO, TAG, msg, null)
                    }
                    shouldBlock
                }.onFailure {
                    ModuleDebugLog.w(TAG, "Custom DPI reset guard skipped for $methodName", it)
                }.getOrDefault(false)
                if (blocked) null else chain.proceed()
            }
            log(Log.INFO, TAG, "Custom DPI reset guard hook installed: $method", null)
        }.onFailure {
            log(Log.WARN, TAG, "Custom DPI reset guard hook unavailable: $methodName", it)
        }
    }

    private fun ensureLoggingInitialized(wms: Any) {
        if (loggingInitialized) return
        val context = Reflect.fieldOrNull(wms, "mContext") as? Context ?: return
        ModuleDebugLog.initialize(context)
        loggingInitialized = true
    }

    private fun readSnapshot(wms: Any, getDefaultDisplay: Method?): DisplaySnapshot? {
        val displayMethod = getDefaultDisplay ?: findDeclaredMethod(wms.javaClass, "getDefaultDisplayContentLocked")
            ?: return null
        val lock = Reflect.fieldOrNull(wms, "mGlobalLock")
        fun capture(): DisplaySnapshot? {
            val dc = displayMethod.invoke(wms) ?: return null
            val baseDensity = (Reflect.fieldOrNull(dc, "mBaseDisplayDensity") as? Int) ?: return null
            val initialDensity = (Reflect.fieldOrNull(dc, "mInitialDisplayDensity") as? Int) ?: 0
            val isDensityForced = (Reflect.fieldOrNull(dc, "mIsDensityForced") as? Boolean) ?: false
            val focusedWindowPkg = runCatching {
                val window = Reflect.fieldOrNull(dc, "mCurrentFocus") ?: return@runCatching null
                val getter = findDeclaredMethod(window.javaClass, "getOwningPackage")
                (getter?.invoke(window) ?: Reflect.call(window, "getOwningPackage")) as? String
            }.getOrNull()
            val focusedAppPkg = runCatching {
                val activityRecord = Reflect.fieldOrNull(dc, "mFocusedApp") ?: return@runCatching null
                Reflect.fieldOrNull(activityRecord, "packageName") as? String
            }.getOrNull()
            return DisplaySnapshot(
                baseDensity = baseDensity,
                initialDensity = initialDensity,
                isDensityForced = isDensityForced,
                focusedWindowPackage = focusedWindowPkg,
                focusedAppPackage = focusedAppPkg,
            )
        }
        return if (lock != null) synchronized(lock) { capture() } else capture()
    }

    private fun findDeclaredMethod(type: Class<*>, name: String): Method? {
        var current: Class<*>? = type
        while (current != null) {
            try {
                return current.getDeclaredMethod(name).apply { isAccessible = true }
            } catch (_: NoSuchMethodException) {
                current = current.superclass
            }
        }
        return null
    }
}
