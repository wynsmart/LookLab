package com.wynsmart.looklab.color

import org.junit.Assert.assertEquals
import org.junit.Test
import com.wynsmart.looklab.media.LogType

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

    @Test
    fun dlog2InverseMatchesKnownCurvePoints() {
        assertEquals(-0.021128829f, LookColorMath.dlog2ToLinear(0f), 1e-6f)
        assertEquals(0.012644284f, LookColorMath.dlog2ToLinear(0.1f), 1e-5f)
        assertEquals(0.028961695f, LookColorMath.dlog2ToLinear(0.1483148f), 1e-6f)
        // 18% linear grey is encoded at about 0.305 in D-Log2.
        assertEquals(0.18f, LookColorMath.dlog2ToLinear(0.304985337f), 1e-3f)
        assertEquals(0.052915216f, LookColorMath.dlog2ToLinear(0.2f), 1e-5f)
        assertEquals(0.53754967f, LookColorMath.dlog2ToLinear(0.4f), 1e-4f)
        assertEquals(475f, LookColorMath.dlog2ToLinear(1f), 1e-2f)
    }

    @Test
    fun dlog2GamutMatrixPreservesNeutral() {
        for (row in 0 until 3) {
            val sum = LookColorMath.D_GAMUT2_TO_BT2020
                .copyOfRange(row * 3, row * 3 + 3)
                .sum()
            assertEquals(1f, sum, 1e-5f)
        }
    }

    @Test
    fun dlog2HdrAppliesReferenceGain() {
        // Neutral 18% scene-linear grey: D-Gamut2 -> BT.2020 preserves neutral,
        // then the reference HLG pipeline applies its 0.265 gain.
        val encoderGrey = 0.304985337f
        val scene = LookColorMath.dlog2RgbToHlgSceneLinear(encoderGrey, encoderGrey, encoderGrey)
        for (channel in scene) {
            assertEquals(0.18f * 0.265f, channel, 2e-3f)
        }
        // D-Log HDR does not use the D-Log2 gain: 0.18 linear stays 0.18.
        val dlogScene = LookColorMath.dlogRgbToHlgSceneLinear(0.4f, 0.4f, 0.4f)
        for (channel in dlogScene) {
            assertEquals(0.1821277f, channel, 5e-3f)
        }
    }

    @Test
    fun dlog2HdrPreviewStaysInRangeAndIsMidTone() {
        val out = FloatArray(3)
        LookColorMath.fillHdrPreview(0.304985337f, 0.304985337f, 0.304985337f, out, LogType.D_LOG2)
        for (channel in out) {
            assertEquals(true, channel in 0f..1f)
        }
        assertEquals(0.2419f, out[0], 1e-3f)

        LookColorMath.fillHdrPreview(1f, 1f, 1f, out, LogType.D_LOG2)
        for (channel in out) {
            assertEquals(true, channel in 0f..1f)
        }
    }
}
