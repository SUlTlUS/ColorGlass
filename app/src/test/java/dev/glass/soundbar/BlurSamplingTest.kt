package dev.glass.soundbar

import org.junit.Assert.assertEquals
import org.junit.Test

class BlurSamplingTest {
    @Test fun sliderStopsMatchCaptureSizesAndBackups() {
        for (percent in listOf(25, 50, 75, 100)) {
            assertEquals(percent, BlurSampling.percentAt(BlurSampling.progress(percent)))
            assertEquals(1272 * percent / 100, BlurSampling.bufferSize("BufferBlur_panel", 1272, 318, percent))
            assertEquals(2800 * percent / 100, BlurSampling.pixels(2800, percent))
            val settings = PanelSettings(glassSamplingPercent = percent, glassBlurFps = 120)
            val copy = PanelSettingsJson.decode(PanelSettingsJson.encode(settings)).getOrThrow()
            assertEquals(percent, copy.glassSamplingPercent)
            assertEquals(120, copy.glassBlurFps)
        }
    }

    @Test fun legacyAndInvalidSamplingUseHalfResolution() {
        assertEquals(50, PanelSettingsJson.decode("""{"enabled":true}""").getOrThrow().glassSamplingPercent)
        assertEquals(50, PanelSettingsJson.decode("""{"glass_sampling_percent":999}""").getOrThrow().glassSamplingPercent)
        assertEquals(50, BlurSampling.percentAt(0.333f))
        assertEquals(75, BlurSampling.percentAt(0.667f))
    }

    @Test fun halfSizeForStockBufferBlur() {
        assertEquals(636, BlurSampling.bufferSize("BufferBlur_panel", 1272, 318))
        assertEquals(1400, BlurSampling.bufferSize("BufferBlur_panel", 2800, 700))
        assertEquals(51, BlurSampling.bufferSize("BufferBlur_crop", 101, 25))
    }

    @Test fun keepUnrelatedOrAlreadyScaledBuffers() {
        assertEquals(318, BlurSampling.bufferSize("panel", 1272, 318))
        assertEquals(636, BlurSampling.bufferSize("BufferBlur_panel", 1272, 636))
        assertEquals(1, BlurSampling.bufferSize("BufferBlur_empty", 0, 1))
    }
}
