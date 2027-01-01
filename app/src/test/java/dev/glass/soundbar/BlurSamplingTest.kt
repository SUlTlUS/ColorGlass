package dev.glass.soundbar

import org.junit.Assert.assertEquals
import org.junit.Test

class BlurSamplingTest {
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
