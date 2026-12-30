package com.wynsmart.looklab.color

import org.junit.Assert.assertEquals
import org.junit.Test

class LookColorMathTest {
    @Test
    fun dlogInverseMatchesKnownCurvePoints() {
        assertEquals(0f, LookColorMath.dlogToLinear(0.0929f), 1e-5f)
        assertEquals(0.0078173f, LookColorMath.dlogToLinear(0.14f), 1e-4f)
        assertEquals(0.18212768f, LookColorMath.dlogToLinear(0.4f), 1e-4f)
        assertEquals(0.46253402f, LookColorMath.dlogToLinear(0.5f), 1e-4f)
    }

    @Test
    fun hlgOetfMatchesStandardPoints() {
        assertEquals(0.5f, LookColorMath.hlgOetf(1f / 12f), 1e-5f)
        assertEquals(0.67235815f, LookColorMath.hlgOetf(0.18f), 1e-4f)
        assertEquals(1f, LookColorMath.hlgOetf(1f), 1e-4f)
    }

    @Test
    fun hdrPreviewStaysInDisplayRange() {
        val out = FloatArray(3)
        LookColorMath.fillHdrPreview(0.4f, 0.4f, 0.4f, out)
        for (channel in out) {
            assertEquals(true, channel in 0f..1f)
        }
        // 18% grey decoded from D-Log should be a mid-tone, not clipped.
        assertEquals(true, out[0] in 0.3f..0.8f)
    }

    @Test
    fun hlgInverseRoundTrips() {
        for (value in listOf(0f, 0.01f, 0.18f, 0.5f, 1f)) {
            val hlg = LookColorMath.hlgOetf(value)
            val decoded = LookColorMath.hlgInverseOetf(hlg)
            assertEquals(value, decoded, 1e-4f)
        }
    }
}
