package dev.glass.soundbar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FloatingCardGlowTest {
    @Test fun coverFadeHoldsOldStopsDuringSamplingAndHandlesRapidSkips() {
        val red = AlbumPalette.fromSwatches(listOf(0xffff0000.toInt(), 0xff00ff00.toInt()))
        val blue = AlbumPalette.fromSwatches(listOf(0xff0000ff.toInt(), 0xffff0000.toInt()))
        val fade = CoverTransition()
        assertNull(fade.update(null, 0L, true))
        fade.update(red, 1L, true)
        assertEquals(red.stop(0), fade.update(null, 100L, true)!![0])
        assertEquals(red.stop(1), fade.update(blue, 200L, true)!![1])
        val middle = fade.update(blue, 600L, true)!!.toList()
        assertEquals(0xff800080.toInt(), middle[0])
        assertEquals(0xff808000.toInt(), middle[1])
        assertEquals(middle, fade.update(red, 600L, true)!!.toList())
        assertEquals(List(6) { red.stop(it) }, fade.update(red, 1400L, true)!!.toList())
        assertEquals(blue.stop(0), fade.update(blue, 1401L, false)!![0])
    }

    @Test fun nativePlayerLightTypesRemainDistinct() {
        class Light(val b: Int)
        for (type in 1..3) assertEquals(type, FloatingCardGlow.lightType(Light(type)))
        assertNull(FloatingCardGlow.lightType(null))
    }

    @Test fun compactStatusBarCapsuleIsSeparateFromExpandedCards() {
        assertTrue(isStatusBarCapsuleClass("com.oplus.systemui.statusbar.seeding.CapsulePluginContainer"))
        assertTrue(isStatusBarCapsuleClass("com.oplus.systemui.plugins.seedling.capsule.ui.view.CapsuleContainerRoot"))
        assertTrue(isStatusBarCapsuleClass("com.oplus.systemui.plugins.seedling.capsule.ui.view.FakePluginFrame"))
        assertFalse(isStatusBarCapsuleClass("com.oplus.systemui.plugins.seedling.card.ui.view.CardBackgroundView"))
        assertFalse(isStatusBarCapsuleClass("com.oplus.systemui.plugins.shared.template.page.view.PageBackgroundView"))
        assertFalse(isStatusBarCapsuleClass("com.oplus.systemui.notification.lockscreen.capsule.CapsuleBackgroundView"))
    }

    @Test fun legacyBannerEffectsAreIgnoredWhileBannerGlassIsPreserved() {
        val restored = PanelSettings.fromValues(mapOf(
            "heads_up_liquid_glass" to true,
            "heads_up_effect" to "glow+dots_ripple",
            "fluid_cloud_effect" to "black+dots",
        ))
        assertTrue(restored.headsUpLiquidGlass)
        assertFalse(FloatingCardGlow.eligible(LiquidGlassFeature.HEADS_UP, 360f, 92f))
        assertEquals(CardEffects(CardEffect.BLACK, CardEffect.DOTS), restored.fluidCloudEffect)
        assertFalse(PanelSettingsJson.encode(restored).contains("heads_up_effect"))
    }

    @Test fun topThreeRepeatIndependentlyOfArea() {
        val colors = listOf(0xff0000ff.toInt(), 0xff00ff00.toInt(), 0xffff0000.toInt())
        for (counts in listOf(listOf(90, 7, 3), listOf(40, 35, 25))) {
            val pixels = colors.flatMapIndexed { i, color -> List(counts[i]) { color } }
            val palette = AlbumPalette.sample(pixels.toIntArray())!!
            assertEquals(colors + colors, List(6, palette::stop))
        }
    }

    @Test fun albumColorsFollowVisibleArea() {
        val red = 0xffff0000.toInt()
        val blue = 0xff0000ff.toInt()
        val samples = IntArray(100) { if (it < 80) red else blue }
        val result = AlbumPalette.sample(samples + IntArray(20))!!
        assertEquals(listOf(red, blue), result.colors)
        assertEquals(listOf(red, blue, red, blue, red, blue), List(6, result::stop))
        assertNull(AlbumPalette.sample(IntArray(100)))
    }

    @Test fun albumClustersSimilarColorsAndDropsFourthColor() {
        val samples = IntArray(100) {
            when {
                it < 30 -> 0xfff00000.toInt()
                it < 60 -> 0xffff0101.toInt()
                it < 80 -> 0xff00ff00.toInt()
                it < 95 -> 0xff0000ff.toInt()
                else -> 0xffffff00.toInt()
            }
        }
        val palette = AlbumPalette.sample(samples)!!
        assertEquals(listOf(0xfff70000.toInt(), 0xff00ff00.toInt(), 0xff0000ff.toInt()), palette.colors)
    }

    @Test fun cloudEffectsSurviveBackup() {
        val combinations = CardEffects.gradients.flatMap { gradient ->
            CardEffects.dotOptions.map { dots -> CardEffects(gradient, dots) }
        }
        assertEquals(9, combinations.map { it.key }.distinct().size)
        for (cloud in combinations) for (other in combinations) {
            val settings = PanelSettings(fluidCloudEffect = cloud, otherFluidCloudEffect = other)
            val restored = PanelSettingsJson.decode(PanelSettingsJson.encode(settings)).getOrThrow()
            assertEquals(other, restored.otherFluidCloudEffect)
            assertEquals(cloud, restored.fluidCloudEffect)
        }
    }

    @Test fun legacyGradientOnlyAffectsCloud() {
        for (enabled in listOf(false, true)) {
            val settings = PanelSettings.fromValues(mapOf("fluid_cloud_top_gradient" to enabled))
            assertEquals(CardEffects(if (enabled) CardEffect.BLACK else CardEffect.NONE), settings.fluidCloudEffect)
        }
        val saved = PanelSettings.fromValues(mapOf("fluid_cloud_effect" to "dots", "fluid_cloud_top_gradient" to true))
        assertEquals(CardEffects(CardEffect.NONE, CardEffect.DOTS), saved.fluidCloudEffect)
        assertEquals(CardEffects(CardEffect.NONE, CardEffect.DOTS_RIPPLE), CardEffects.read("dots_ripple"))
    }

    @Test fun slowerGlowCompletesOneCycleIn7500msWithoutSlowingDots() {
        assertEquals(3000L, FloatingCardGlow.animationTimeMs(3750L, CardEffect.GLOW))
        assertEquals(6000L, FloatingCardGlow.animationTimeMs(7500L, CardEffect.GLOW))
        assertEquals(6000L, FloatingCardGlow.animationTimeMs(6000L, CardEffect.DOTS))
        assertEquals(750L, FloatingCardGlow.animationTimeMs(750L, CardEffect.DOTS_RIPPLE))
    }

    @Test fun paletteKeepsItsOrderFromAnyStartingColor() {
        assertEquals(4.75f, FloatingCardGlow.phase(0, 4.75f), 0.001f)
        assertEquals(0.25f, FloatingCardGlow.phase(1500, 4.75f), 0.001f)
        assertEquals(4.75f, FloatingCardGlow.phase(6000, 4.75f), 0.001f)
        assertEquals(0f, FloatingCardGlow.phase(0), 0f)
        assertEquals(2.5f, FloatingCardGlow.phase(2500), 0f)
        assertEquals(0f, FloatingCardGlow.phase(6000), 0f)
        assertEquals(2.5f, FloatingCardGlow.phase(8500), 0f)
    }

    @Test fun onlyFluidCloudQualifiesForEffects() {
        for (feature in LiquidGlassFeature.entries) {
            val expected = feature == LiquidGlassFeature.FLUID_CLOUD
            assertEquals(expected, FloatingCardGlow.eligible(feature, 360f, 92f))
        }
        assertFalse(FloatingCardGlow.eligible(null, 360f, 92f))
    }

    @Test fun compactIslandAndSmallControlsStayUnchanged() {
        assertFalse(FloatingCardGlow.eligible(LiquidGlassFeature.FLUID_CLOUD, 210f, 36f))
        assertFalse(FloatingCardGlow.eligible(LiquidGlassFeature.FLUID_CLOUD, 72f, 72f))
    }

    @Test fun dotsRippleKeyAndProgress() {
        assertEquals(CardEffect.DOTS_RIPPLE, CardEffect.read("dots_ripple"))
        assertEquals(0f, FloatingCardGlow.rippleProgress(0, 750)!!, 0.0001f)
        assertEquals(0.5f, FloatingCardGlow.rippleProgress(375, 750)!!, 0.0001f)
        assertNull(FloatingCardGlow.rippleProgress(750, 750))
        assertNull(FloatingCardGlow.rippleProgress(-1, 750))
    }

    @Test fun multipleTapsStackWithoutClearingActiveRipples() {
        val queue = FloatingCardGlow.RippleQueue()
        queue.add(0.2f, 0.5f, 1250L, 0L, 0f)
        queue.add(0.8f, 0.5f, 1250L, 200L, 1f)
        val both = queue.active(300L)
        assertEquals(2, both.size)
        assertEquals(0.2f, both[0].originU, 0.0001f)
        assertEquals(0.8f, both[1].originU, 0.0001f)

        // Adding 3 more concurrent ripples keeps the 4 newest (evicts the oldest).
        queue.add(0.3f, 0.5f, 1250L, 300L, 2f)
        queue.add(0.4f, 0.5f, 1250L, 400L, 3f)
        queue.add(0.5f, 0.5f, 1250L, 500L, 4f)
        val capped = queue.active(600L)
        assertEquals(FloatingCardGlow.MAX_RIPPLES, capped.size)
        assertEquals(0.8f, capped[0].originU, 0.0001f)
        assertEquals(0.5f, capped[3].originU, 0.0001f)

        // Expired ripples are pruned once now >= startMs + durationMs.
        val afterFirstExpires = queue.active(1450L)
        assertEquals(3, afterFirstExpires.size)
        assertEquals(0.3f, afterFirstExpires[0].originU, 0.0001f)
        assertEquals(0, queue.active(1750L).size)
    }

    private class FakeLightModel(val c: Int, val d: Int?)

    @Test fun extractLightColorsReadsPrimaryAndSubColor() {
        assertEquals(0 to 0, FloatingCardGlow.extractLightModelColors(null))
        assertEquals(0xFF224466.toInt() to 0xFFAABBCC.toInt(), FloatingCardGlow.extractLightModelColors(FakeLightModel(0x80224466.toInt(), 0x40AABBCC)))
        assertTrue(FloatingCardGlow.extractLightColors(null).isEmpty())
        assertTrue(FloatingCardGlow.extractLightColors(emptyList<Any>()).isEmpty())
        val skipped = listOf(FakeLightModel(0x00000000, 0xFF112233.toInt()), FakeLightModel(0x80224466.toInt(), 0x40AABBCC))
        assertEquals(listOf(0xFF224466.toInt(), 0xFFAABBCC.toInt()), FloatingCardGlow.extractLightColors(skipped))
        val noSub = listOf(FakeLightModel(0x50113355, null))
        assertEquals(listOf(0xFF113355.toInt()), FloatingCardGlow.extractLightColors(noSub))
        val zeroSub = listOf(FakeLightModel(0x50113355, 0xFF000000.toInt()))
        assertEquals(listOf(0xFF113355.toInt()), FloatingCardGlow.extractLightColors(zeroSub))
    }

    @Test fun coverPaletteUsesLaterModelsAndSkipsNearDuplicates() {
        val colors = FloatingCardGlow.extractLightColors(listOf(
            FakeLightModel(0xff0000, 0xff0101), FakeLightModel(0x00ff00, 0x0000ff),
            FakeLightModel(0xffff00, 0xff00ff),
        ))
        assertEquals(listOf(0xff0000, 0x00ff00, 0x0000ff, 0xffff00), colors.map { it and 0xffffff })
        assertEquals(colors.take(3), AlbumPalette.fromSwatches(colors).colors)
    }

    @Test fun singleCoverColorDoesNotIntroduceUnrelatedHues() {
        for (color in listOf(0xff888888.toInt(), -1, 0xff010101.toInt(), 0xff2255dd.toInt())) {
            val stops = AlbumPalette.fromSwatches(listOf(color)).colors
            assertEquals(color, stops.first())
            assertTrue(stops.distinct().size >= 2)
            for (stop in stops) {
                val r = (stop ushr 16) and 255
                val g = (stop ushr 8) and 255
                val b = stop and 255
                if (color == 0xff2255dd.toInt()) assertTrue(r < g && g < b)
                else assertTrue(r == g && g == b)
            }
        }
    }

    @Test fun legacyMediaOnlyMigratesWithoutChangingPlayerOrOtherCards() {
        val old = mapOf("fluid_cloud_effect" to "black+dots")
        val shared = PanelSettings.fromValues(old)
        assertEquals(shared.fluidCloudEffect, shared.otherFluidCloudEffect)
        val only = PanelSettings.fromValues(old + ("fluid_cloud_effect_media_only" to true))
        assertEquals(CardEffects(CardEffect.BLACK, CardEffect.DOTS), only.fluidCloudEffect)
        assertEquals(CardEffects(CardEffect.NONE, CardEffect.NONE), only.otherFluidCloudEffect)
        val edited = only.copy(otherFluidCloudEffect = CardEffects(CardEffect.GLOW, CardEffect.DOTS_RIPPLE))
        val restored = PanelSettingsJson.decode(PanelSettingsJson.encode(edited)).getOrThrow()
        assertEquals(only.fluidCloudEffect, restored.fluidCloudEffect)
        assertEquals(edited.otherFluidCloudEffect, restored.otherFluidCloudEffect)
    }
}
