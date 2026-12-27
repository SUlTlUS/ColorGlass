package dev.glass.soundbar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LockscreenNotificationRoutingTest {
    @Test fun shadeRowsIgnoreStaleBannerFlags() {
        with(NotificationFeatureRouting) {
            assertFalse(useHeadsUpRowFlag(true, "SHADE_LIGHT"))
            assertFalse(useHeadsUpRowFlag(true, "SHADE_DARK"))
            assertTrue(useHeadsUpRowFlag(false, "SHADE_LIGHT"))
            assertTrue(useHeadsUpRowFlag(true, null))
        }
    }
    @Test fun lockscreenShortcutsAndCapsuleSharePanelBlur() {
        assertEquals(LiquidGlassSurfaceRole.PANEL, LockscreenPanelGlass.role)
        for (radius in listOf(1, 20, 47, 80)) {
            val settings = PanelSettings().withCustomOpticalParams(
                params = GlassOpticalParams(blurRadius = radius, customBlur = true),
            )
            LiquidGlassFeature.entries.forEach { feature ->
                assertEquals(radius, settings.forFeature(feature).effectiveOpticalParams().blurRadius)
            }
        }
    }

    @Test fun rowAndStackTakePrecedenceOverBlurMode() {
        with(NotificationFeatureRouting) {
            assertTrue(onKeyguard(true, 0, 0, "SHADE_LIGHT"))
            assertTrue(onKeyguard(false, 1, 0, "SHADE_DARK"))
            assertTrue(onKeyguard(null, null, 1, "SHADE_DARK"))
            assertFalse(onKeyguard(false, 0, 1, "WALLPAPER_A"))
            assertFalse(onKeyguard(null, null, 0, "WALLPAPER_B"))
            assertTrue(onKeyguard(null, null, null, "WALLPAPER_B"))
            assertFalse(onKeyguard(null, null, null, null))
        }
    }

    @Test fun reusedRowSwitchesConfigurationsWithoutChangingSettings() {
        val settings = PanelSettings(enabled = true, lockscreenLiquidGlass = true, notificationLiquidGlass = false)
            .withFeatureConfig(LiquidGlassFeature.LOCKSCREEN, PanelSettings(shadeOverlayOpacity = 0.8f))
            .withFeatureConfig(LiquidGlassFeature.NOTIFICATION, PanelSettings(shadeOverlayOpacity = 0.2f))
        val features = listOf(false, true, false).map { locked ->
            val keyguard = NotificationFeatureRouting.onKeyguard(locked, 0, 0, "SHADE_LIGHT")
            NotificationFeatureRouting.resolveNotificationFeature(false, keyguard)
        }
        assertEquals(listOf(false, true, false), features.map { NotificationFeatureRouting.isFeatureEnabled(settings, it) })
        assertEquals(listOf(0.2f, 0.8f, 0.2f), features.map { settings.forFeature(it).shadeOverlayOpacity })
    }

    @Test fun resolvesNotificationFeatureByHeadsUpAndKeyguardState() {
        assertEquals(
            LiquidGlassFeature.HEADS_UP,
            NotificationFeatureRouting.resolveNotificationFeature(isHeadsUp = true, onKeyguard = true),
        )
        assertEquals(
            LiquidGlassFeature.HEADS_UP,
            NotificationFeatureRouting.resolveNotificationFeature(isHeadsUp = true, onKeyguard = false),
        )
        assertEquals(
            LiquidGlassFeature.LOCKSCREEN,
            NotificationFeatureRouting.resolveNotificationFeature(isHeadsUp = false, onKeyguard = true),
        )
        assertEquals(
            LiquidGlassFeature.NOTIFICATION,
            NotificationFeatureRouting.resolveNotificationFeature(isHeadsUp = false, onKeyguard = false),
        )
    }

    @Test fun featureEnabledFollowsIndependentLockscreenAndNotificationToggles() {
        val lockscreenOnly = PanelSettings(
            enabled = true,
            lockscreenLiquidGlass = true,
            notificationLiquidGlass = false,
            headsUpLiquidGlass = false,
        )
        assertTrue(NotificationFeatureRouting.isFeatureEnabled(lockscreenOnly, LiquidGlassFeature.LOCKSCREEN))
        assertFalse(NotificationFeatureRouting.isFeatureEnabled(lockscreenOnly, LiquidGlassFeature.NOTIFICATION))
        assertFalse(NotificationFeatureRouting.isFeatureEnabled(lockscreenOnly, LiquidGlassFeature.HEADS_UP))

        val notificationOnly = PanelSettings(
            enabled = true,
            lockscreenLiquidGlass = false,
            notificationLiquidGlass = true,
            headsUpLiquidGlass = true,
        )
        assertFalse(NotificationFeatureRouting.isFeatureEnabled(notificationOnly, LiquidGlassFeature.LOCKSCREEN))
        assertTrue(NotificationFeatureRouting.isFeatureEnabled(notificationOnly, LiquidGlassFeature.NOTIFICATION))
        assertTrue(NotificationFeatureRouting.isFeatureEnabled(notificationOnly, LiquidGlassFeature.HEADS_UP))
    }

    @Test fun forFeatureLockscreenUsesLockscreenOverridesIndependently() {
        val lockscreenOverride = PanelSettings(
            enabled = true,
            lockscreenLiquidGlass = true,
            notificationLiquidGlass = true,
            shadeOverlayOpacity = 0.65f,
        ).withCustomOpticalParams(
            params = GlassOpticalParams(blurRadius = 36, refractionScale = 1.4f, customBlur = true),
        )
        val notificationOverride = PanelSettings(
            enabled = true,
            lockscreenLiquidGlass = true,
            notificationLiquidGlass = true,
            shadeOverlayOpacity = 0.30f,
        ).withCustomOpticalParams(
            params = GlassOpticalParams(blurRadius = 8, refractionScale = 0.5f, customBlur = true),
        )
        val settings = PanelSettings(
            enabled = true,
            lockscreenLiquidGlass = true,
            notificationLiquidGlass = true,
        )
            .withFeatureConfig(LiquidGlassFeature.LOCKSCREEN, lockscreenOverride)
            .withFeatureConfig(LiquidGlassFeature.NOTIFICATION, notificationOverride)

        val lockscreen = settings.forFeature(LiquidGlassFeature.LOCKSCREEN)
        val notification = settings.forFeature(LiquidGlassFeature.NOTIFICATION)
        assertEquals(0.65f, lockscreen.shadeOverlayOpacity, 0.0001f)
        assertEquals(36, lockscreen.effectiveOpticalParams().blurRadius)
        assertEquals(1.4f, lockscreen.effectiveOpticalParams().refractionScale, 0.0001f)
        assertEquals(0.30f, notification.shadeOverlayOpacity, 0.0001f)
        assertEquals(8, notification.effectiveOpticalParams().blurRadius)
        assertEquals(0.5f, notification.effectiveOpticalParams().refractionScale, 0.0001f)
    }
}
