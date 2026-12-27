package dev.glass.soundbar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LockscreenNotificationRoutingTest {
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
            params = GlassOpticalParams(blurScale = 1.8f, refractionScale = 1.4f, customBlur = true),
        )
        val notificationOverride = PanelSettings(
            enabled = true,
            lockscreenLiquidGlass = true,
            notificationLiquidGlass = true,
            shadeOverlayOpacity = 0.30f,
        ).withCustomOpticalParams(
            params = GlassOpticalParams(blurScale = 0.4f, refractionScale = 0.5f, customBlur = true),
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
        assertEquals(1.8f, lockscreen.effectiveOpticalParams().blurScale, 0.0001f)
        assertEquals(1.4f, lockscreen.effectiveOpticalParams().refractionScale, 0.0001f)
        assertEquals(0.30f, notification.shadeOverlayOpacity, 0.0001f)
        assertEquals(0.4f, notification.effectiveOpticalParams().blurScale, 0.0001f)
        assertEquals(0.5f, notification.effectiveOpticalParams().refractionScale, 0.0001f)
    }
}
