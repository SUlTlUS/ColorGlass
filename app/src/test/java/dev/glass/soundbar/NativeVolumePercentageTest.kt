package dev.glass.soundbar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NativeVolumePercentageTest {
    @Test fun computesPercentageForStandardAndScaledRanges() {
        assertEquals(0, NativeVolumePercentage.computePercent(0, 16))
        assertEquals(6, NativeVolumePercentage.computePercent(1, 16))
        assertEquals(46, NativeVolumePercentage.computePercent(7, 15))
        assertEquals(62, NativeVolumePercentage.computePercent(10, 16))
        assertEquals(75, NativeVolumePercentage.computePercent(12, 16))
        assertEquals(81, NativeVolumePercentage.computePercent(13, 16))
        assertEquals(100, NativeVolumePercentage.computePercent(16, 16))
        assertEquals(100, NativeVolumePercentage.computePercent(150_000, 150_000))
    }

    @Test fun clampsOutOfRangeAndRejectsNonPositiveMax() {
        assertNull(NativeVolumePercentage.computePercent(5, 0))
        assertNull(NativeVolumePercentage.computePercent(5, -1))
        assertEquals(0, NativeVolumePercentage.computePercent(-3, 16))
        assertEquals(100, NativeVolumePercentage.computePercent(20, 16))
    }

    @Test fun widthVisibilityAlphaFadesSmoothlyWhenAutoThinning() {
        val d = 3f
        assertEquals(0f, NativeVolumePercentage.widthVisibilityAlpha(16f * d, d), 0.0001f)
        assertEquals(0f, NativeVolumePercentage.widthVisibilityAlpha(24f * d, d), 0.0001f)
        assertEquals(0.5f, NativeVolumePercentage.widthVisibilityAlpha(30f * d, d), 0.0001f)
        assertEquals(1f, NativeVolumePercentage.widthVisibilityAlpha(36f * d, d), 0.0001f)
        assertEquals(1f, NativeVolumePercentage.widthVisibilityAlpha(46f * d, d), 0.0001f)
        assertEquals(0f, NativeVolumePercentage.widthVisibilityAlpha(46f * d, 0f), 0.0001f)
    }
}
