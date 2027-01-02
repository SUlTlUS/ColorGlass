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

    @Test fun classifiesControlCenterSecondaryPagesWithPriorityOverSliders() {
        assertEquals(
            ControlCenterGlassSurface.SECONDARY_PAGE,
            ControlCenterGlassRouting.classify(
                listOf("com.oplus.systemui.qs.detail.OplusQSDetailView"),
            ),
        )
        assertEquals(
            ControlCenterGlassSurface.SECONDARY_PAGE,
            ControlCenterGlassRouting.classify(
                listOf("com.oplus.systemui.viewdialog.ui.view.SysUIViewDialogFrameLayout"),
            ),
        )
        assertEquals(
            ControlCenterGlassSurface.SECONDARY_PAGE,
            ControlCenterGlassRouting.classify(
                listOf("com.oplus.systemui.qs.media.OplusQsMediaDetailPanelDialog"),
            ),
        )
        assertEquals(
            ControlCenterGlassSurface.SECONDARY_PAGE,
            ControlCenterGlassRouting.classify(
                listOf(
                    "com.oplus.systemui.qs.slider.OplusQsDetailToggleSliderLayout",
                    "com.oplus.systemui.qs.detail.binder.QSDetailContainer",
                ),
            ),
        )
    }

    @Test fun deviceCenterEntranceUsesTheSameRadiusRoutingAsDeviceButtons() {
        val prefix = "com.oplus.deviceplugin.sdk.ui.view.separatecardview."
        for (name in listOf("SquareDeviceCardView", "SquareEntranceCardView")) {
            val hierarchy = listOf("androidx.constraintlayout.widget.ConstraintLayout",
                "android.widget.RelativeLayout", prefix + name)
            assertTrue(ControlCenterGlassRouting.isSquareDeviceCard(prefix + name))
            assertEquals(ControlCenterGlassSurface.SLIDER_OR_DEVICE, ControlCenterGlassRouting.classify(hierarchy))
        }
        assertFalse(ControlCenterGlassRouting.isSquareDeviceCard(prefix + "RectangleEntranceCardView"))
        assertFalse(ControlCenterGlassRouting.isSquareDeviceCard(prefix + "NoDeviceEntranceCardView"))
    }

    @Test fun squareDeviceCardsRespectControlCenterRadiusAndDeviceSwitch() {
        val hierarchy = listOf("androidx.constraintlayout.widget.ConstraintLayout", "android.widget.RelativeLayout",
            "com.oplus.deviceplugin.sdk.ui.view.separatecardview.SquareDeviceCardView")
        val settings = PanelSettings(enabled = true, controlCenterLiquidGlass = true,
            controlCenterSlidersAndDevicesGlass = true, controlCenterRoundSmallTiles = true)
            .withFeatureRadius(LiquidGlassFeature.CONTROL_CENTER, 12)
        assertEquals(ControlCenterGlassSurface.SLIDER_OR_DEVICE, ControlCenterGlassRouting.classify(hierarchy))
        assertFalse(ControlCenterSmallTilePolicy.isSmallTileHost(hierarchy, 217f, 217f))
        assertEquals(12, ControlCenterGlassRouting.deviceRadiusDp(settings, 0))
        assertEquals(null, ControlCenterGlassRouting.deviceRadiusDp(settings, 1))
        assertEquals(null, ControlCenterGlassRouting.deviceRadiusDp(settings.copy(controlCenterSlidersAndDevicesGlass = false), 0))
        assertEquals(null, ControlCenterGlassRouting.deviceRadiusDp(settings.copy(controlCenterLiquidGlass = false), 0))
        assertEquals(null, ControlCenterGlassRouting.deviceRadiusDp(settings.withFeatureRadius(LiquidGlassFeature.CONTROL_CENTER, 0), 0))
    }

    @Test fun mediaDetailUsesOnlyEnabledSecondaryControlCenterRadius() {
        val settings = PanelSettings(enabled = true, controlCenterLiquidGlass = true, controlCenterSecondaryPagesGlass = true)
        fun radius(s: PanelSettings) = ControlCenterGlassRouting.mediaDetailRadiusPx(s, 189f, 3.5f)
        assertEquals(189f, radius(settings))
        assertEquals(112f, radius(settings.withFeatureRadius(LiquidGlassFeature.CONTROL_CENTER, 32)))
        val custom = settings.withFeatureRadius(LiquidGlassFeature.CONTROL_CENTER, 12)
        assertEquals(42f, radius(custom))
        assertEquals(null, radius(custom.copy(controlCenterSecondaryPagesGlass = false)))
        assertEquals(null, radius(custom.copy(controlCenterLiquidGlass = false)))
        assertEquals(189f, radius(custom.withFeatureRadius(LiquidGlassFeature.CONTROL_CENTER, 0)))
    }

    @Test fun classifiesControlCenterTopButtonsSlidersDevicesAndDefaultTiles() {
        assertEquals(
            ControlCenterGlassSurface.TOP_BUTTON,
            ControlCenterGlassRouting.classify(
                listOf(
                    "com.oplus.systemui.qs.base.spotlight.SpotLightImageButton",
                    "com.oplus.systemui.plugins.qs.quickentrance.ui.view.OplusQSQuickEntranceContainerView",
                ),
            ),
        )
        assertEquals(
            ControlCenterGlassSurface.TOP_BUTTON,
            ControlCenterGlassRouting.classify(
                listOf(
                    "com.oplus.systemui.qs.base.spotlight.SpotLightImageButton",
                    "com.oplus.systemui.qs.OplusQuickStatusBarHeader",
                ),
            ),
        )
        assertEquals(
            ControlCenterGlassSurface.TOP_BUTTON,
            ControlCenterGlassRouting.classify(
                listOf("com.oplus.systemui.qs.OplusQsFooterSettingsSpotLightImageView"),
            ),
        )
        assertEquals(
            ControlCenterGlassSurface.SLIDER_OR_DEVICE,
            ControlCenterGlassRouting.classify(
                listOf("com.oplus.systemui.qs.base.seek.OplusQsVerticalSeekBar"),
            ),
        )
        assertEquals(
            ControlCenterGlassSurface.SLIDER_OR_DEVICE,
            ControlCenterGlassRouting.classify(
                listOf("com.oplus.systemui.qs.widget.OplusQsToggleSliderLayout"),
            ),
        )
        assertEquals(
            ControlCenterGlassSurface.SLIDER_OR_DEVICE,
            ControlCenterGlassRouting.classify(
                listOf("com.oplus.systemui.qs.mydevice.MyDevicePanel"),
            ),
        )
        assertEquals(
            ControlCenterGlassSurface.SLIDER_OR_DEVICE,
            ControlCenterGlassRouting.classify(
                listOf("com.oplus.systemui.qs.tiles.OplusDeviceControlsTile"),
            ),
        )
        assertEquals(
            ControlCenterGlassSurface.TILES_AND_PANELS,
            ControlCenterGlassRouting.classify(
                listOf("com.oplus.systemui.qs.tileimpl.OplusQSTileView"),
            ),
        )
        assertEquals(
            ControlCenterGlassSurface.TILES_AND_PANELS,
            ControlCenterGlassRouting.classify(
                listOf("com.oplus.systemui.qs.media.OplusQsNormalMediaPanelView"),
            ),
        )
    }

    @Test fun controlCenterMasterAndSubSwitchesGateEachSurface() {
        val masterOff = PanelSettings(
            enabled = true,
            controlCenterLiquidGlass = false,
            controlCenterTopButtonsGlass = true,
            controlCenterSlidersAndDevicesGlass = true,
            controlCenterSecondaryPagesGlass = true,
        )
        ControlCenterGlassSurface.entries.forEach { surface ->
            assertFalse(ControlCenterGlassRouting.isEnabled(masterOff, surface))
        }

        val selective = PanelSettings(
            enabled = true,
            controlCenterLiquidGlass = true,
            controlCenterTopButtonsGlass = false,
            controlCenterSlidersAndDevicesGlass = true,
            controlCenterSecondaryPagesGlass = false,
        )
        assertTrue(ControlCenterGlassRouting.isEnabled(selective, ControlCenterGlassSurface.TILES_AND_PANELS))
        assertFalse(ControlCenterGlassRouting.isEnabled(selective, ControlCenterGlassSurface.TOP_BUTTON))
        assertTrue(ControlCenterGlassRouting.isEnabled(selective, ControlCenterGlassSurface.SLIDER_OR_DEVICE))
        assertFalse(ControlCenterGlassRouting.isEnabled(selective, ControlCenterGlassSurface.SECONDARY_PAGE))

        val globalOff = selective.copy(enabled = false)
        assertFalse(ControlCenterGlassRouting.isEnabled(globalOff, ControlCenterGlassSurface.TILES_AND_PANELS))
    }

    @Test fun controlCenterHeaderPolicyHidesAndRestoresIndependently() {
        val globalOff = PanelSettings(
            enabled = false,
            hideControlCenterEditButton = true,
            hideControlCenterSettingsButton = true,
        )
        assertFalse(ControlCenterHeaderPolicy.shouldHide(globalOff, ControlCenterHeaderButton.EDIT))
        assertFalse(ControlCenterHeaderPolicy.shouldHide(globalOff, ControlCenterHeaderButton.SETTINGS))

        val editOnly = PanelSettings(
            enabled = true,
            hideControlCenterEditButton = true,
            hideControlCenterSettingsButton = false,
        )
        assertTrue(ControlCenterHeaderPolicy.shouldHide(editOnly, ControlCenterHeaderButton.EDIT))
        assertFalse(ControlCenterHeaderPolicy.shouldHide(editOnly, ControlCenterHeaderButton.SETTINGS))

        // Hide visible button (0 -> 8, saves 0)
        assertEquals(
            ControlCenterHeaderPolicy.VISIBILITY_GONE to 0,
            ControlCenterHeaderPolicy.resolveVisibility(true, 0, null),
        )
        // Preserve stock GONE (e.g. editBtnRedDot: 8 -> 8, saves 8)
        assertEquals(
            ControlCenterHeaderPolicy.VISIBILITY_GONE to ControlCenterHeaderPolicy.VISIBILITY_GONE,
            ControlCenterHeaderPolicy.resolveVisibility(true, ControlCenterHeaderPolicy.VISIBILITY_GONE, null),
        )
        // Update saved stock when SystemUI resets a hidden view back to VISIBLE (0)
        assertEquals(
            ControlCenterHeaderPolicy.VISIBILITY_GONE to 0,
            ControlCenterHeaderPolicy.resolveVisibility(true, 0, ControlCenterHeaderPolicy.VISIBILITY_GONE),
        )
        // Restore saved stock visibility when toggled back off
        assertEquals(
            0 to null,
            ControlCenterHeaderPolicy.resolveVisibility(false, ControlCenterHeaderPolicy.VISIBILITY_GONE, 0),
        )
        assertEquals(
            ControlCenterHeaderPolicy.VISIBILITY_GONE to null,
            ControlCenterHeaderPolicy.resolveVisibility(
                false,
                ControlCenterHeaderPolicy.VISIBILITY_GONE,
                ControlCenterHeaderPolicy.VISIBILITY_GONE,
            ),
        )
        // No-op when already unhidden with no saved visibility
        assertEquals(
            4 to null,
            ControlCenterHeaderPolicy.resolveVisibility(false, 4, null),
        )
    }

    @Test fun controlCenterSmallTilePolicyTargetsOnlySquareSmallTiles() {
        val disabled = PanelSettings(enabled = true, controlCenterRoundSmallTiles = false)
        assertFalse(ControlCenterSmallTilePolicy.isEnabled(disabled))
        val globalOff = PanelSettings(enabled = false, controlCenterRoundSmallTiles = true)
        assertFalse(ControlCenterSmallTilePolicy.isEnabled(globalOff))
        val enabled = PanelSettings(enabled = true, controlCenterRoundSmallTiles = true)
        assertTrue(ControlCenterSmallTilePolicy.isEnabled(enabled))

        assertTrue(
            ControlCenterSmallTilePolicy.isSmallTileHost(
                listOf("com.oplus.systemui.plugins.qs.customize.view.tile.OplusQSResizeableTileViewOneXOne"),
                180f,
                180f,
            ),
        )
        assertTrue(
            ControlCenterSmallTilePolicy.isSmallTileHost(
                listOf("com.oplus.systemui.qs.scenario.ui.template.ScenarioTileViewOneXOne"),
                172f,
                180f,
            ),
        )
        assertTrue(
            ControlCenterSmallTilePolicy.isSmallTileHost(
                listOf("com.oplus.systemui.qs.tileimpl.OplusQSTileViewImpl"),
                180f,
                180f,
            ),
        )
        assertFalse(
            ControlCenterSmallTilePolicy.isSmallTileHost(
                listOf("com.oplus.systemui.qs.tileimpl.OplusQSTileViewImpl"),
                380f,
                180f,
            ),
        )
        for (excluded in listOf(
            "com.oplus.systemui.plugins.qs.customize.view.tile.OplusQSResizeableTileViewTwoXOne",
            "com.oplus.systemui.plugins.qs.customize.view.tile.OplusQSResizeableTileViewTwoXTwo",
            "com.oplus.systemui.qs.base.tile.OplusQSHighlightTileView",
            "com.oplus.systemui.qs.media.OplusQsNormalMediaPanelView",
            "com.oplus.systemui.plugins.qs.quickentrance.ui.view.OplusQSQuickEntranceContainerView",
            "com.oplus.systemui.qs.base.seek.OplusQsVerticalSeekBar",
            "com.oplus.systemui.qs.mydevice.MyDevicePanel",
            "com.oplus.systemui.qs.detail.OplusQSDetailView",
        )) {
            assertFalse(
                "Expected excluded class $excluded",
                ControlCenterSmallTilePolicy.isSmallTileHost(
                    listOf(
                        "com.oplus.systemui.qs.tileimpl.OplusQSTileViewImpl",
                        excluded,
                    ),
                    180f,
                    180f,
                ),
            )
        }
    }

    @Test fun controlCenterClockPolicyFormatsValidatesAndCentersColon() {
        val enabledSeconds = PanelSettings(enabled = true, controlCenterClockShowSeconds = true)
        val disabledSeconds = PanelSettings(enabled = true, controlCenterClockShowSeconds = false)
        val templateSeconds = PanelSettings(enabled = true, controlCenterClockFormat = "HH:mm:ss")
        val globalOff = PanelSettings(enabled = false, controlCenterClockShowSeconds = true)

        assertTrue(ControlCenterClockPolicy.resolveShowSeconds(enabledSeconds, false))
        assertTrue(ControlCenterClockPolicy.resolveShowSeconds(templateSeconds, false))
        assertTrue(ControlCenterClockPolicy.resolveShowSeconds(disabledSeconds, true))
        assertFalse(ControlCenterClockPolicy.resolveShowSeconds(disabledSeconds, false))
        assertFalse(ControlCenterClockPolicy.resolveShowSeconds(globalOff, false))

        assertFalse(ControlCenterClockPolicy.templateNeedsSeconds("HH:mm"))
        assertTrue(ControlCenterClockPolicy.templateNeedsSeconds("HH:mm:ss"))
        assertFalse(ControlCenterClockPolicy.templateNeedsSeconds("{weather}"))

        assertEquals(100f, ControlCenterClockPolicy.scaledTextSizePx(100f, 1), 0.01f)
        assertEquals(72f, ControlCenterClockPolicy.scaledTextSizePx(100f, 2), 0.01f)
        assertEquals(56f, ControlCenterClockPolicy.scaledTextSizePx(100f, 3), 0.01f)

        // 2026-12-28 09:05:07 UTC
        val fixedMillis = 1798448707000L
        val utc = java.util.TimeZone.getTimeZone("UTC")
        val oshinTemplate = "溫度 {feel}°\nyy:MM:dd\nHH:mm:ss"

        assertEquals(
            "溫度 1°\n26:12:28\n09:05:07",
            ControlCenterClockPolicy.formatText(
                fixedMillis,
                java.util.Locale.US,
                utc,
                "9:05",
                oshinTemplate,
                false,
                ClockWeatherSnapshot(temp = "3", feel = "1"),
            ),
        )
        assertEquals(
            "溫度 3°\n26:12:28\n09:05:07",
            ControlCenterClockPolicy.formatText(
                fixedMillis,
                java.util.Locale.US,
                utc,
                "9:05",
                oshinTemplate,
                false,
                ClockWeatherSnapshot(temp = "3", feel = null),
            ),
        )
        assertEquals(
            "26:12:28\n09:05:07",
            ControlCenterClockPolicy.formatText(
                fixedMillis,
                java.util.Locale.US,
                utc,
                "9:05",
                oshinTemplate,
                false,
                null,
            ),
        )
        assertEquals(
            "溫度 24°\n26\u223612\u223628\n09\u223605\u223607",
            ControlCenterClockPolicy.previewFormat(oshinTemplate, true, fixedMillis, java.util.Locale.US, utc),
        )
        assertEquals(
            "9\u223605",
            ControlCenterClockPolicy.formatText(fixedMillis, java.util.Locale.US, utc, "9:05", "", true),
        )
        assertEquals(
            "09\u223605",
            ControlCenterClockPolicy.previewFormat("", true, fixedMillis, java.util.Locale.US, utc),
        )
        assertEquals(
            "Temp 24°\n26:12:28\n09:05:07",
            ControlCenterClockPolicy.previewFormat(
                "'Temp' {feel}°\nyy:MM:dd\nHH:mm:ss",
                false,
                fixedMillis,
                java.util.Locale.US,
                utc,
            ),
        )
        assertFalse(ControlCenterClockPolicy.templateNeedsSeconds("'Feels' HH:mm"))
        assertEquals(
            "09:05 맑음 우한",
            ControlCenterClockPolicy.previewFormat(
                "HH:mm {weather} {city}",
                false,
                fixedMillis,
                java.util.Locale.KOREA,
                utc,
                ClockWeatherSnapshot.SAMPLE.copy(weather = "맑음", city = "우한"),
            ),
        )
    }

    @Test fun controlCenterCarrierPolicyHidesCustomizesAndRestores() {
        val globalOff = PanelSettings(
            enabled = false,
            hideControlCenterCarrier = true,
            customControlCenterCarrier = "Custom",
        )
        assertFalse(ControlCenterCarrierPolicy.shouldHide(globalOff))
        assertEquals("China Mobile", ControlCenterCarrierPolicy.resolveText(globalOff, "China Mobile"))

        val customOnly = PanelSettings(
            enabled = true,
            hideControlCenterCarrier = false,
            customControlCenterCarrier = " ColorGlass 5G\n",
        )
        assertFalse(ControlCenterCarrierPolicy.shouldHide(customOnly))
        assertEquals("ColorGlass 5G", ControlCenterCarrierPolicy.resolveText(customOnly, "China Mobile"))

        val blankCustom = PanelSettings(
            enabled = true,
            hideControlCenterCarrier = false,
            customControlCenterCarrier = "   ",
        )
        assertEquals("China Mobile", ControlCenterCarrierPolicy.resolveText(blankCustom, "China Mobile"))

        val hidden = PanelSettings(enabled = true, hideControlCenterCarrier = true)
        assertTrue(ControlCenterCarrierPolicy.shouldHide(hidden))
        assertEquals(
            ControlCenterCarrierPolicy.VISIBILITY_GONE to 0,
            ControlCenterCarrierPolicy.resolveVisibility(true, 0, null),
        )
        assertEquals(
            ControlCenterCarrierPolicy.VISIBILITY_GONE to ControlCenterCarrierPolicy.VISIBILITY_GONE,
            ControlCenterCarrierPolicy.resolveVisibility(true, ControlCenterCarrierPolicy.VISIBILITY_GONE, null),
        )
        assertEquals(
            ControlCenterCarrierPolicy.VISIBILITY_GONE to 0,
            ControlCenterCarrierPolicy.resolveVisibility(true, 0, ControlCenterCarrierPolicy.VISIBILITY_GONE),
        )
        assertEquals(
            0 to null,
            ControlCenterCarrierPolicy.resolveVisibility(false, ControlCenterCarrierPolicy.VISIBILITY_GONE, 0),
        )
        assertEquals(
            4 to null,
            ControlCenterCarrierPolicy.resolveVisibility(false, 4, null),
        )
    }
}
