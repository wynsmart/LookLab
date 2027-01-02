package com.wynsmart.looklab.color

import com.wynsmart.looklab.media.LogType
import kotlin.math.ln
import kotlin.math.log2
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * D-Log/D-Gamut constants follow DJI's published D-Log/D-Gamut white paper and
 * the OpenColorIO ACES config transform for DJI D-Log (version 1).
 *
 * D-Log2 / D-Gamut2 constants follow the DCTL published by DJI and quoted in
 * aces-aswf/aces-input-and-colorspaces#36. The D-Log2 HDR gain, soft knee and
 * chroma compression follow the reference HLG pipeline in cnstark/dlog-grader
 * (MIT), from which the D-Gamut2 -> BT.2020 matrix below is also taken.
 */
object LookColorMath {
    const val DLOG_LOG_BREAK = 0.14f
    const val DLOG_TOE_OFFSET = 0.0929f
    const val DLOG_TOE_SLOPE = 6.025f
    const val DLOG_LOG_OFFSET = 0.58455504907396f
    const val DLOG_LOG_SLOPE = 0.256662970719888f
    const val DLOG_LIN_SLOPE = 0.9892f
    const val DLOG_LIN_OFFSET = 0.0108f
    const val DLOG_LINEAR_BREAK = 0.0078174274f

    // D-Gamut (D65) -> BT.2020 (D65), derived from DJI's D-Gamut -> ACES2065-1
    // matrix and the standard ACES AP0 -> Rec.2020 transform.
    val D_GAMUT_TO_BT2020 = floatArrayOf(
        1.016541692f, 0.067606303f, -0.084147995f,
        0.024632264f, 1.186605371f, -0.211237636f,
        -0.017916077f, -0.114308558f, 1.132224635f,
    )

    // D-Log2 inverse curve constants (DJI DCTL).
    const val DLOG2_H = 475f
    const val DLOG2_A = 16.285770761945304f
    private const val DLOG2_K1 = 0.059439938321493f
    private const val DLOG2_B1 = 0.304985337243402f
    private const val DLOG2_K2 = 2.960935245492250f
    private const val DLOG2_B2 = 0.148314799066323f
    private const val DLOG2_LINEAR_BREAK_1 = 0.18f
    private const val DLOG2_LINEAR_BREAK_2 = 0.028961695254132f
    private val DLOG2_LOG_SCALE = DLOG2_H / (2f.pow(DLOG2_A) - 1f)

    // D-Gamut2 (D65) -> BT.2020 (D65), columns from the D-Log2 DCTL.
    val D_GAMUT2_TO_BT2020 = floatArrayOf(
        1.098802168139f, -0.024111347891f, -0.074690820248f,
        -0.057361131050f, 1.248432299240f, -0.191071168190f,
        0.001517723000f, -0.033032375409f, 1.031514652408f,
    )

    /** Reference exposure gain applied after the D-Log2 print-style decode for HLG. */
    const val DLOG2_HDR_GAIN = 0.265f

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

    /**
     * Forward D-Log transfer, inverse of [dlogToLinear] for encoded values in
     * [0, 1]. Linear values outside the nominal range are allowed so that a
     * white-balance gain can be applied in linear light and written back to Log
     * before the SDR LUT stage.
     */
    fun linearToDlog(linear: Float): Float {
        val encoded = if (linear < DLOG_LINEAR_BREAK) {
            linear * DLOG_TOE_SLOPE + DLOG_TOE_OFFSET
        } else {
            DLOG_LOG_OFFSET +
                DLOG_LOG_SLOPE * kotlin.math.log10((linear * DLOG_LIN_SLOPE + DLOG_LIN_OFFSET).coerceAtLeast(1e-10f))
        }
        return encoded.coerceIn(0f, 1f)
    }

    /**
     * DJI D-Log2 inverse transfer. The final linear value is scene-linear and is
     * not clamped; the HDR pipeline clamps and tone maps after the gamut matrix.
     */
    fun dlog2ToLinear(encoded: Float): Float {
        val value = encoded.coerceIn(0f, 1f)
        return when {
            value >= DLOG2_B1 -> {
                DLOG2_LOG_SCALE * (2f.pow(DLOG2_A * value) - 1f)
            }
            value >= DLOG2_B2 -> {
                2f.pow((value - DLOG2_B1) / DLOG2_K1 + log2(DLOG2_LINEAR_BREAK_1))
            }
            else -> (value - DLOG2_B2) / DLOG2_K2 + DLOG2_LINEAR_BREAK_2
        }
    }

    /** Forward D-Log2 transfer, inverse of [dlog2ToLinear] within [0, 1]. */
    fun linearToDlog2(linear: Float): Float {
        val encoded = when {
            linear >= DLOG2_LINEAR_BREAK_1 -> log2(linear / DLOG2_LOG_SCALE + 1f) / DLOG2_A
            linear >= DLOG2_LINEAR_BREAK_2 ->
                DLOG2_K1 * (log2(linear) - log2(DLOG2_LINEAR_BREAK_1)) + DLOG2_B1
            else -> DLOG2_K2 * (linear - DLOG2_LINEAR_BREAK_2) + DLOG2_B2
        }
        return encoded.coerceIn(0f, 1f)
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
    fun dlogRgbToHlgSceneLinear(r: Float, g: Float, b: Float, gains: FloatArray? = null): FloatArray =
        rgbToHlgSceneLinear(r, g, b, LogType.D_LOG, gains)

    fun dlog2RgbToHlgSceneLinear(r: Float, g: Float, b: Float, gains: FloatArray? = null): FloatArray =
        rgbToHlgSceneLinear(r, g, b, LogType.D_LOG2, gains)

    private fun rgbToHlgSceneLinear(
        r: Float,
        g: Float,
        b: Float,
        logType: LogType,
        gains: FloatArray? = null,
    ): FloatArray {
        val dlog2 = logType == LogType.D_LOG2
        val gainR = gains?.get(0) ?: 1f
        val gainG = gains?.get(1) ?: 1f
        val gainB = gains?.get(2) ?: 1f
        val lr = (if (dlog2) dlog2ToLinear(r) else dlogToLinear(r)) * gainR
        val lg = (if (dlog2) dlog2ToLinear(g) else dlogToLinear(g)) * gainG
        val lb = (if (dlog2) dlog2ToLinear(b) else dlogToLinear(b)) * gainB
        val matrix = if (dlog2) D_GAMUT2_TO_BT2020 else D_GAMUT_TO_BT2020
        val gain = if (dlog2) DLOG2_HDR_GAIN else 1f
        var br = (matrix[0] * lr + matrix[1] * lg + matrix[2] * lb) * gain
        var bg = (matrix[3] * lr + matrix[4] * lg + matrix[5] * lb) * gain
        var bb = (matrix[6] * lr + matrix[7] * lg + matrix[8] * lb) * gain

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
        fillHdrPreview(r, g, b, out, LogType.D_LOG)
    }

    /**
     * Allocation-free preview version of the Log -> HLG -> SDR display
     * approximation, used for frame previews. D-Log2 selects its own curve,
     * gamut matrix and the 0.265 HDR gain.
     */
    fun fillHdrPreview(
        r: Float,
        g: Float,
        b: Float,
        out: FloatArray,
        logType: LogType,
        gains: FloatArray? = null,
    ) {
        val scene = rgbToHlgSceneLinear(r, g, b, logType, gains)
        val display = hlgSceneLinearToDisplaySdr(scene[0], scene[1], scene[2])
        out[0] = display[0]
        out[1] = display[1]
        out[2] = display[2]
    }

    /**
     * Applies linear-light white-balance gains and re-encodes the pixel to the
     * source Log curve so the SDR LUT receives the same kind of input as before.
     */
    fun fillWhiteBalancedLog(
        r: Float,
        g: Float,
        b: Float,
        out: FloatArray,
        logType: LogType,
        gains: FloatArray,
    ) {
        val dlog2 = logType == LogType.D_LOG2
        val lr = (if (dlog2) dlog2ToLinear(r) else dlogToLinear(r)) * gains[0]
        val lg = (if (dlog2) dlog2ToLinear(g) else dlogToLinear(g)) * gains[1]
        val lb = (if (dlog2) dlog2ToLinear(b) else dlogToLinear(b)) * gains[2]
        out[0] = if (dlog2) linearToDlog2(lr) else linearToDlog(lr)
        out[1] = if (dlog2) linearToDlog2(lg) else linearToDlog(lg)
        out[2] = if (dlog2) linearToDlog2(lb) else linearToDlog(lb)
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
