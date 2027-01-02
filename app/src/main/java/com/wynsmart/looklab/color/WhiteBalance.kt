package com.wynsmart.looklab.color

import com.wynsmart.looklab.media.LogType
import kotlin.math.exp
import kotlin.math.pow

enum class WhiteBalanceMode {
    ABSOLUTE,
    RELATIVE,
}

/**
 * Batch-wide white-balance state.
 *
 * Absolute mode uses the camera-recorded source Kelvin as the starting point
 * and exposes a target Kelvin. Relative mode keeps the same gain model around a
 * neutral 6500K reference, so 0/0 is always a no-op.
 */
data class WhiteBalanceAdjustment(
    val mode: WhiteBalanceMode = WhiteBalanceMode.RELATIVE,
    val sourceKelvin: Int? = null,
    val targetKelvin: Int? = null,
    val relativeTemperature: Int = 0,
    val tint: Int = 0,
) {
    val isDefault: Boolean
        get() = when (mode) {
            WhiteBalanceMode.ABSOLUTE -> targetKelvin == sourceKelvin && tint == 0
            WhiteBalanceMode.RELATIVE -> relativeTemperature == 0 && tint == 0
        }

    val isAbsolute: Boolean get() = mode == WhiteBalanceMode.ABSOLUTE
}

data class BatchWhiteBalance(
    val mode: WhiteBalanceMode,
    val sourceKelvin: Int?,
)

data class WhiteBalanceReconciliation(
    val adjustment: WhiteBalanceAdjustment,
    val modeChanged: Boolean,
    val sourceChanged: Boolean,
)

/** What to write to the exported file's DJI white-balance tags. */
data class WhiteBalanceMetadataUpdate(
    val kelvin: Int? = null,
    val tintCc: Int? = null,
    val remove: Boolean = false,
)

object WhiteBalancePolicy {
    const val MIN_KELVIN = 2000
    const val MAX_KELVIN = 10000
    const val KELVIN_STEP = 50
    const val RELATIVE_MIN = -100
    const val RELATIVE_MAX = 100
    const val TINT_MIN = -100
    const val TINT_MAX = 100
    const val REFERENCE_KELVIN = 6500
    const val RELATIVE_KELVIN_PER_UNIT = 35

    fun isValidSourceKelvin(kelvin: Int?): Boolean = kelvin != null && kelvin in MIN_KELVIN..MAX_KELVIN

    fun clampKelvin(kelvin: Int): Int =
        ((kelvin + KELVIN_STEP / 2) / KELVIN_STEP * KELVIN_STEP).coerceIn(MIN_KELVIN, MAX_KELVIN)

    fun clampRelative(value: Int): Int = value.coerceIn(RELATIVE_MIN, RELATIVE_MAX)

    fun clampTint(value: Int): Int = value.coerceIn(TINT_MIN, TINT_MAX)

    /**
     * Absolute mode requires every video in the batch to carry the same valid
     * Kelvin value. Any missing, invalid, or inconsistent value falls back to
     * relative mode for the whole batch.
     */
    fun batchSource(kelvins: List<Int?>): BatchWhiteBalance {
        if (kelvins.isEmpty()) return BatchWhiteBalance(WhiteBalanceMode.RELATIVE, null)
        val validEverything = kelvins.all { isValidSourceKelvin(it) }
        val first = kelvins.first()
        val consistent = kelvins.all { it == first }
        return if (validEverything && consistent) {
            BatchWhiteBalance(WhiteBalanceMode.ABSOLUTE, first)
        } else {
            BatchWhiteBalance(WhiteBalanceMode.RELATIVE, null)
        }
    }

    fun defaultFor(batch: BatchWhiteBalance): WhiteBalanceAdjustment =
        if (batch.mode == WhiteBalanceMode.ABSOLUTE) {
            WhiteBalanceAdjustment(
                mode = WhiteBalanceMode.ABSOLUTE,
                sourceKelvin = batch.sourceKelvin,
                targetKelvin = batch.sourceKelvin,
            )
        } else {
            WhiteBalanceAdjustment()
        }

    fun reconcile(
        previous: WhiteBalanceAdjustment,
        previousHadVideos: Boolean,
        kelvins: List<Int?>,
    ): WhiteBalanceReconciliation {
        val batch = batchSource(kelvins)
        val modeChanged = previous.mode != batch.mode
        val sourceChanged = previous.sourceKelvin != batch.sourceKelvin
        val reset = kelvins.isEmpty() || !previousHadVideos || modeChanged || sourceChanged
        return WhiteBalanceReconciliation(
            adjustment = if (reset) defaultFor(batch) else previous,
            modeChanged = modeChanged,
            sourceChanged = sourceChanged,
        )
    }

    /**
     * Absolute mode records the target camera setting in the exported file.
     * Relative mode can only keep the source tags while untouched; once the
     * pixels change, the old absolute tags no longer describe the result and
     * are removed from the export.
     */
    fun exportMetadata(
        adjustment: WhiteBalanceAdjustment,
        sourceKelvin: Int?,
        sourceTintCc: Int?,
    ): WhiteBalanceMetadataUpdate {
        if (adjustment.mode == WhiteBalanceMode.ABSOLUTE) {
            val targetKelvin = adjustment.targetKelvin ?: sourceKelvin ?: return WhiteBalanceMetadataUpdate()
            val targetTint = sourceTintCc?.let { it + adjustment.tint }
            return WhiteBalanceMetadataUpdate(
                kelvin = targetKelvin,
                tintCc = targetTint,
                remove = false,
            )
        }
        if (adjustment.relativeTemperature == 0 && adjustment.tint == 0) {
            return WhiteBalanceMetadataUpdate()
        }
        return WhiteBalanceMetadataUpdate(remove = true)
    }
}

object WhiteBalanceMath {
    private const val TINT_LOG_GAIN = 0.35

    private val BT2020_TO_XYZ = doubleArrayOf(
        0.6369580483012914, 0.14461690358620832, 0.1688809751641721,
        0.2627002120112671, 0.6779980715188708, 0.05930171646986196,
        0.0, 0.028072693049087428, 1.060985057710791,
    )

    /**
     * Returns linear-light RGB gains in the source Log's native gamut. The
     * gains are normalized so that the luminance of neutral grey is preserved.
     */
    fun gains(adjustment: WhiteBalanceAdjustment, logType: LogType): FloatArray {
        if (adjustment.isDefault) return floatArrayOf(1f, 1f, 1f)

        val sourceKelvin = if (adjustment.mode == WhiteBalanceMode.ABSOLUTE) {
            adjustment.sourceKelvin ?: WhiteBalancePolicy.REFERENCE_KELVIN
        } else {
            WhiteBalancePolicy.REFERENCE_KELVIN
        }
        val targetKelvin = if (adjustment.mode == WhiteBalanceMode.ABSOLUTE) {
            adjustment.targetKelvin ?: sourceKelvin
        } else {
            WhiteBalancePolicy.REFERENCE_KELVIN +
                adjustment.relativeTemperature * WhiteBalancePolicy.RELATIVE_KELVIN_PER_UNIT
        }

        val camToXyz = camToXyz(logType)
        val fromXyz = invert3x3(camToXyz)
        var r = 1.0
        var g = 1.0
        var b = 1.0
        val source = sourceKelvin.coerceIn(1667, 25000)
        val target = targetKelvin.coerceIn(1667, 25000)
        if (source != target) {
            val sourceRgb = multiply(fromXyz, xyzFromKelvin(source.toDouble()))
            val targetRgb = multiply(fromXyz, xyzFromKelvin(target.toDouble()))
            r = sourceRgb[0] / targetRgb[0]
            g = sourceRgb[1] / targetRgb[1]
            b = sourceRgb[2] / targetRgb[2]
        }

        // Positive tint moves toward magenta (less green), negative toward green.
        g *= exp(-TINT_LOG_GAIN * (adjustment.tint / 100.0))

        val luminance = camToXyz[3] * r + camToXyz[4] * g + camToXyz[5] * b
        if (luminance > 1e-12) {
            r /= luminance
            g /= luminance
            b /= luminance
        }
        return floatArrayOf(r.toFloat(), g.toFloat(), b.toFloat())
    }

    fun isIdentity(gains: FloatArray): Boolean =
        gains.size == 3 && gains.all { kotlin.math.abs(it - 1f) <= 1e-6f }

    private fun camToXyz(logType: LogType): DoubleArray {
        val gamutToBt2020 = if (logType == LogType.D_LOG2) {
            LookColorMath.D_GAMUT2_TO_BT2020
        } else {
            LookColorMath.D_GAMUT_TO_BT2020
        }
        return compose3(BT2020_TO_XYZ, gamutToBt2020.map { it.toDouble() }.toDoubleArray())
    }

    private fun xyzFromKelvin(kelvin: Double): DoubleArray {
        // Kang et al. (2002) approximation of the CIE 1931 Planckian locus.
        val t = kelvin.coerceIn(1667.0, 25000.0)
        val x = if (t <= 4000.0) {
            -0.2661239e9 / t.pow(3) - 0.2343589e6 / t.pow(2) + 0.8776956e3 / t + 0.179910
        } else {
            -3.0258469e9 / t.pow(3) + 2.1070379e6 / t.pow(2) + 0.2236347e3 / t + 0.240390
        }
        val y = when {
            t <= 2222.0 ->
                -1.1063814 * x.pow(3) - 1.34811020 * x.pow(2) + 2.18555832 * x - 0.20219683
            t <= 4000.0 ->
                -0.9549476 * x.pow(3) - 1.37418593 * x.pow(2) + 2.09137015 * x - 0.16748867
            else ->
                3.0817580 * x.pow(3) - 5.87338670 * x.pow(2) + 3.75112997 * x - 0.37001483
        }
        return doubleArrayOf(x / y, 1.0, (1.0 - x - y) / y)
    }

    private fun compose3(a: DoubleArray, b: DoubleArray): DoubleArray {
        val out = DoubleArray(9)
        for (row in 0 until 3) {
            for (col in 0 until 3) {
                var sum = 0.0
                for (k in 0 until 3) {
                    sum += a[row * 3 + k] * b[k * 3 + col]
                }
                out[row * 3 + col] = sum
            }
        }
        return out
    }

    private fun multiply(matrix: DoubleArray, vector: DoubleArray): DoubleArray =
        doubleArrayOf(
            matrix[0] * vector[0] + matrix[1] * vector[1] + matrix[2] * vector[2],
            matrix[3] * vector[0] + matrix[4] * vector[1] + matrix[5] * vector[2],
            matrix[6] * vector[0] + matrix[7] * vector[1] + matrix[8] * vector[2],
        )

    private fun invert3x3(m: DoubleArray): DoubleArray {
        val a = m[0]
        val b = m[1]
        val c = m[2]
        val d = m[3]
        val e = m[4]
        val f = m[5]
        val g = m[6]
        val h = m[7]
        val i = m[8]
        val det = a * (e * i - f * h) - b * (d * i - f * g) + c * (d * h - e * g)
        val invDet = 1.0 / det
        return doubleArrayOf(
            (e * i - f * h) * invDet,
            (c * h - b * i) * invDet,
            (b * f - c * e) * invDet,
            (f * g - d * i) * invDet,
            (a * i - c * g) * invDet,
            (c * d - a * f) * invDet,
            (d * h - e * g) * invDet,
            (b * g - a * h) * invDet,
            (a * e - b * d) * invDet,
        )
    }
}
