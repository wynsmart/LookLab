package com.wynsmart.looklab.color

import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * D-Log/D-Gamut constants follow DJI's published D-Log/D-Gamut white paper and
 * the OpenColorIO ACES config transform for DJI D-Log (version 1). The D-Log2
 * curve is intentionally not included in v0.2.0.
 */
object LookColorMath {
    const val DLOG_LOG_BREAK = 0.14f
    const val DLOG_TOE_OFFSET = 0.0929f
    const val DLOG_TOE_SLOPE = 6.025f
    const val DLOG_LOG_OFFSET = 0.58455504907396f
    const val DLOG_LOG_SLOPE = 0.256662970719888f
    const val DLOG_LIN_SLOPE = 0.9892f
    const val DLOG_LIN_OFFSET = 0.0108f

    // D-Gamut (D65) -> BT.2020 (D65), derived from DJI's D-Gamut -> ACES2065-1
    // matrix and the standard ACES AP0 -> Rec.2020 transform.
    val D_GAMUT_TO_BT2020 = floatArrayOf(
        1.016541692f, 0.067606303f, -0.084147995f,
        0.024632264f, 1.186605371f, -0.211237636f,
        -0.017916077f, -0.114308558f, 1.132224635f,
    )

    // BT.2020 linear RGB -> BT.709 linear RGB (D65).
    val BT2020_TO_BT709 = floatArrayOf(
        1.660491002f, -0.587641139f, -0.072849863f,
        -0.124550475f, 1.132899897f, -0.008349423f,
        -0.018150763f, -0.100578898f, 1.118729661f,
    )

    private const val HLG_A = 0.17883277f
    private const val HLG_B = 0.28466892f
    private const val HLG_C = 0.55991073f
    private const val BT2020_LUMA_R = 0.2627f
    private const val BT2020_LUMA_G = 0.6780f
    private const val BT2020_LUMA_B = 0.0593f

    fun dlogToLinear(encoded: Float): Float {
        val value = encoded.coerceIn(0f, 1f)
        return if (value < DLOG_LOG_BREAK) {
            (value - DLOG_TOE_OFFSET) / DLOG_TOE_SLOPE
        } else {
            (10f.pow((value - DLOG_LOG_OFFSET) / DLOG_LOG_SLOPE) - DLOG_LIN_OFFSET) / DLOG_LIN_SLOPE
        }
    }

    /** HLG OETF from BT.2100 (scene-linear E in [0,1]). */
    fun hlgOetf(sceneLinear: Float): Float {
        val value = sceneLinear.coerceIn(0f, 1f)
        return if (value <= 1f / 12f) {
            sqrt(3f * value)
        } else {
            HLG_A * ln(12f * value - HLG_B) + HLG_C
        }
    }

    fun hlgInverseOetf(signal: Float): Float {
        val value = signal.coerceIn(0f, 1f)
        return if (value <= 0.5f) {
            value * value / 3f
        } else {
            ((value - HLG_C) / HLG_A).let { exponent -> (kotlin.math.exp(exponent) + HLG_B) / 12f }
        }
    }

    fun softKnee(value: Float): Float {
        val start = 0.8f
        if (value <= start) return value
        val excess = value - start
        return start + 0.2f * excess / (0.2f + excess)
    }

    /**
     * Applies the D-Log -> linear -> BT.2020 -> HLG pipeline to one RGB triple.
     * This is the CPU twin of the GLSL shader used for export and is used for
     * approximate HDR previews on an SDR screen.
     */
    fun dlogRgbToHlgSceneLinear(r: Float, g: Float, b: Float): FloatArray {
        val lr = dlogToLinear(r)
        val lg = dlogToLinear(g)
        val lb = dlogToLinear(b)
        var br = D_GAMUT_TO_BT2020[0] * lr + D_GAMUT_TO_BT2020[1] * lg + D_GAMUT_TO_BT2020[2] * lb
        var bg = D_GAMUT_TO_BT2020[3] * lr + D_GAMUT_TO_BT2020[4] * lg + D_GAMUT_TO_BT2020[5] * lb
        var bb = D_GAMUT_TO_BT2020[6] * lr + D_GAMUT_TO_BT2020[7] * lg + D_GAMUT_TO_BT2020[8] * lb

        val y = BT2020_LUMA_R * br + BT2020_LUMA_G * bg + BT2020_LUMA_B * bb
        val targetY = softKnee(maxOf(y, 0f))
        val cr = br - y
        val cg = bg - y
        val cb = bb - y
        val upper = maxOf(cr, cg, cb) / maxOf(1f - targetY, 1e-6f)
        val lower = -minOfOf(cr, cg, cb) / maxOf(targetY, 1e-6f)
        val reach = maxOf(upper, lower)
        val scale = if (reach > 0.8f) softKnee(reach) / reach else 1f
        br = (targetY + cr * scale).coerceIn(0f, 1f)
        bg = (targetY + cg * scale).coerceIn(0f, 1f)
        bb = (targetY + cb * scale).coerceIn(0f, 1f)
        return floatArrayOf(br, bg, bb)
    }

    private fun minOfOf(a: Float, b: Float, c: Float): Float = minOf(a, minOf(b, c))

    /**
     * Allocation-free preview version of the D-Log -> HLG -> SDR display
     * approximation, used for frame previews.
     */
    fun fillHdrPreview(r: Float, g: Float, b: Float, out: FloatArray) {
        val lr = dlogToLinear(r)
        val lg = dlogToLinear(g)
        val lb = dlogToLinear(b)
        var br = D_GAMUT_TO_BT2020[0] * lr + D_GAMUT_TO_BT2020[1] * lg + D_GAMUT_TO_BT2020[2] * lb
        var bg = D_GAMUT_TO_BT2020[3] * lr + D_GAMUT_TO_BT2020[4] * lg + D_GAMUT_TO_BT2020[5] * lb
        var bb = D_GAMUT_TO_BT2020[6] * lr + D_GAMUT_TO_BT2020[7] * lg + D_GAMUT_TO_BT2020[8] * lb
        val y = BT2020_LUMA_R * br + BT2020_LUMA_G * bg + BT2020_LUMA_B * bb
        val targetY = softKnee(maxOf(y, 0f))
        val cr = br - y
        val cg = bg - y
        val cb = bb - y
        val upper = maxOf(cr, cg, cb) / maxOf(1f - targetY, 1e-6f)
        val lower = -minOfOf(cr, cg, cb) / maxOf(targetY, 1e-6f)
        val reach = maxOf(upper, lower)
        val scale = if (reach > 0.8f) softKnee(reach) / reach else 1f
        br = (targetY + cr * scale).coerceIn(0f, 1f)
        bg = (targetY + cg * scale).coerceIn(0f, 1f)
        bb = (targetY + cb * scale).coerceIn(0f, 1f)

        val tr = (BT2020_TO_BT709[0] * br + BT2020_TO_BT709[1] * bg + BT2020_TO_BT709[2] * bb)
            .coerceIn(0f, 1f)
        val tg = (BT2020_TO_BT709[3] * br + BT2020_TO_BT709[4] * bg + BT2020_TO_BT709[5] * bb)
            .coerceIn(0f, 1f)
        val tb = (BT2020_TO_BT709[6] * br + BT2020_TO_BT709[7] * bg + BT2020_TO_BT709[8] * bb)
            .coerceIn(0f, 1f)
        out[0] = srgbOetf(tr)
        out[1] = srgbOetf(tg)
        out[2] = srgbOetf(tb)
    }

    /**
     * Preview-only transform: renders the HLG scene-linear result through an SDR
     * display approximation (BT.2020 -> BT.709 and sRGB OETF). It is not used for
     * exported pixels.
     */
    fun hlgSceneLinearToDisplaySdr(r: Float, g: Float, b: Float): FloatArray {
        var rr = BT2020_TO_BT709[0] * r + BT2020_TO_BT709[1] * g + BT2020_TO_BT709[2] * b
        var gg = BT2020_TO_BT709[3] * r + BT2020_TO_BT709[4] * g + BT2020_TO_BT709[5] * b
        var bb = BT2020_TO_BT709[6] * r + BT2020_TO_BT709[7] * g + BT2020_TO_BT709[8] * b
        rr = srgbOetf(rr.coerceIn(0f, 1f))
        gg = srgbOetf(gg.coerceIn(0f, 1f))
        bb = srgbOetf(bb.coerceIn(0f, 1f))
        return floatArrayOf(rr, gg, bb)
    }

    private fun srgbOetf(linear: Float): Float {
        return if (linear <= 0.0031308f) 12.92f * linear else 1.055f * linear.pow(1f / 2.4f) - 0.055f
    }
}
