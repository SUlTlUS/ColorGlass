package dev.glass.soundbar

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NativeDpiGuardTest {
    @Test fun disabledGuardAllowsChanges() {
        assertFalse(
            CustomDpiResetPolicy.shouldBlockDensityChange(
                guardEnabled = false,
                displayId = CustomDpiResetPolicy.DEFAULT_DISPLAY,
                callingUid = CustomDpiResetPolicy.SYSTEM_UID,
                currentBaseDensity = 396,
                initialDensity = 560,
                isDensityForced = true,
                targetDensity = 476,
                focusedWindowPackage = "com.android.launcher",
                focusedAppPackage = "com.android.launcher",
            ),
        )
    }

    @Test fun nonDefaultDisplayAllowsChanges() {
        assertFalse(
            CustomDpiResetPolicy.shouldBlockDensityChange(
                guardEnabled = true,
                displayId = 2,
                callingUid = CustomDpiResetPolicy.SYSTEM_UID,
                currentBaseDensity = 396,
                initialDensity = 560,
                isDensityForced = true,
                targetDensity = 476,
                focusedWindowPackage = "com.android.launcher",
                focusedAppPackage = "com.android.launcher",
            ),
        )
    }

    @Test fun nonSystemUidsAllowChanges() {
        assertFalse(
            CustomDpiResetPolicy.shouldBlockDensityChange(
                guardEnabled = true,
                displayId = CustomDpiResetPolicy.DEFAULT_DISPLAY,
                callingUid = 2000,
                currentBaseDensity = 396,
                initialDensity = 560,
                isDensityForced = true,
                targetDensity = 420,
                focusedWindowPackage = "com.android.launcher",
                focusedAppPackage = "com.android.launcher",
            ),
        )
        assertFalse(
            CustomDpiResetPolicy.shouldBlockDensityChange(
                guardEnabled = true,
                displayId = CustomDpiResetPolicy.DEFAULT_DISPLAY,
                callingUid = 0,
                currentBaseDensity = 396,
                initialDensity = 560,
                isDensityForced = true,
                targetDensity = 420,
                focusedWindowPackage = null,
                focusedAppPackage = null,
            ),
        )
    }

    @Test fun backgroundSystemResetBlocksChange() {
        assertTrue(
            CustomDpiResetPolicy.shouldBlockDensityChange(
                guardEnabled = true,
                displayId = CustomDpiResetPolicy.DEFAULT_DISPLAY,
                callingUid = CustomDpiResetPolicy.SYSTEM_UID,
                currentBaseDensity = 396,
                initialDensity = 560,
                isDensityForced = true,
                targetDensity = 476,
                focusedWindowPackage = "com.suqi8.oshin",
                focusedAppPackage = "com.suqi8.oshin",
            ),
        )
        assertTrue(
            CustomDpiResetPolicy.shouldBlockDensityChange(
                guardEnabled = true,
                displayId = CustomDpiResetPolicy.DEFAULT_DISPLAY,
                callingUid = CustomDpiResetPolicy.SYSTEM_UID,
                currentBaseDensity = 396,
                initialDensity = 560,
                isDensityForced = true,
                targetDensity = 476,
                focusedWindowPackage = null,
                focusedAppPackage = null,
            ),
        )
    }

    @Test fun backgroundSystemClearBlocksChange() {
        assertTrue(
            CustomDpiResetPolicy.shouldBlockDensityChange(
                guardEnabled = true,
                displayId = CustomDpiResetPolicy.DEFAULT_DISPLAY,
                callingUid = CustomDpiResetPolicy.SYSTEM_UID,
                currentBaseDensity = 396,
                initialDensity = 560,
                isDensityForced = true,
                targetDensity = null,
                focusedWindowPackage = "com.android.launcher",
                focusedAppPackage = "com.android.launcher",
            ),
        )
        assertTrue(
            CustomDpiResetPolicy.shouldBlockDensityChange(
                guardEnabled = true,
                displayId = CustomDpiResetPolicy.DEFAULT_DISPLAY,
                callingUid = CustomDpiResetPolicy.SYSTEM_UID,
                currentBaseDensity = 396,
                initialDensity = 560,
                isDensityForced = true,
                targetDensity = null,
                focusedWindowPackage = null,
                focusedAppPackage = null,
            ),
        )
    }

    @Test fun foregroundSettingsWindowOrAppAllowsChanges() {
        assertFalse(
            CustomDpiResetPolicy.shouldBlockDensityChange(
                guardEnabled = true,
                displayId = CustomDpiResetPolicy.DEFAULT_DISPLAY,
                callingUid = CustomDpiResetPolicy.SYSTEM_UID,
                currentBaseDensity = 396,
                initialDensity = 560,
                isDensityForced = true,
                targetDensity = 476,
                focusedWindowPackage = CustomDpiResetPolicy.SETTINGS_PACKAGE,
                focusedAppPackage = "com.android.launcher",
            ),
        )
        assertFalse(
            CustomDpiResetPolicy.shouldBlockDensityChange(
                guardEnabled = true,
                displayId = CustomDpiResetPolicy.DEFAULT_DISPLAY,
                callingUid = CustomDpiResetPolicy.SYSTEM_UID,
                currentBaseDensity = 396,
                initialDensity = 560,
                isDensityForced = true,
                targetDensity = null,
                focusedWindowPackage = "com.android.systemui",
                focusedAppPackage = CustomDpiResetPolicy.SETTINGS_PACKAGE,
            ),
        )
    }

    @Test fun noActiveForcedDensityAllowsChanges() {
        assertFalse(
            CustomDpiResetPolicy.shouldBlockDensityChange(
                guardEnabled = true,
                displayId = CustomDpiResetPolicy.DEFAULT_DISPLAY,
                callingUid = CustomDpiResetPolicy.SYSTEM_UID,
                currentBaseDensity = 560,
                initialDensity = 560,
                isDensityForced = false,
                targetDensity = 476,
                focusedWindowPackage = "com.android.launcher",
                focusedAppPackage = "com.android.launcher",
            ),
        )
        assertFalse(
            CustomDpiResetPolicy.shouldBlockDensityChange(
                guardEnabled = true,
                displayId = CustomDpiResetPolicy.DEFAULT_DISPLAY,
                callingUid = CustomDpiResetPolicy.SYSTEM_UID,
                currentBaseDensity = 476,
                initialDensity = 0,
                isDensityForced = false,
                targetDensity = 560,
                focusedWindowPackage = null,
                focusedAppPackage = null,
            ),
        )
    }

    @Test fun noOpTargetEqualToCurrentAllowsChanges() {
        assertFalse(
            CustomDpiResetPolicy.shouldBlockDensityChange(
                guardEnabled = true,
                displayId = CustomDpiResetPolicy.DEFAULT_DISPLAY,
                callingUid = CustomDpiResetPolicy.SYSTEM_UID,
                currentBaseDensity = 396,
                initialDensity = 560,
                isDensityForced = true,
                targetDensity = 396,
                focusedWindowPackage = null,
                focusedAppPackage = null,
            ),
        )
    }
}
