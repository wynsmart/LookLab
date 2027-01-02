package com.wynsmart.looklab.color

import com.wynsmart.looklab.media.LogType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WhiteBalanceTest {
    @Test
    fun batchModeRequiresValidConsistentKelvin() {
        assertEquals(
            BatchWhiteBalance(WhiteBalanceMode.ABSOLUTE, 5500),
            WhiteBalancePolicy.batchSource(listOf(5500, 5500, 5500)),
        )
        assertEquals(
            BatchWhiteBalance(WhiteBalanceMode.RELATIVE, null),
            WhiteBalancePolicy.batchSource(listOf(5500, null)),
        )
        assertEquals(
            BatchWhiteBalance(WhiteBalanceMode.RELATIVE, null),
            WhiteBalancePolicy.batchSource(listOf(5500, 6500)),
        )
        assertEquals(
            BatchWhiteBalance(WhiteBalanceMode.RELATIVE, null),
            WhiteBalancePolicy.batchSource(listOf(1500)),
        )
        assertEquals(
            BatchWhiteBalance(WhiteBalanceMode.RELATIVE, null),
            WhiteBalancePolicy.batchSource(emptyList()),
        )
    }

    @Test
    fun reconcileResetsOnlyWhenBatchModeOrSourceChanges() {
        val adjusted = WhiteBalanceAdjustment(
            mode = WhiteBalanceMode.ABSOLUTE,
            sourceKelvin = 5500,
            targetKelvin = 6500,
            tint = 20,
        )
        val same = WhiteBalancePolicy.reconcile(adjusted, true, listOf(5500, 5500))
        assertEquals(adjusted, same.adjustment)
        assertFalse(same.modeChanged)
        assertFalse(same.sourceChanged)

        val mixed = WhiteBalancePolicy.reconcile(adjusted, true, listOf(5500, 6000))
        assertEquals(WhiteBalanceMode.RELATIVE, mixed.adjustment.mode)
        assertTrue(mixed.adjustment.isDefault)
        assertTrue(mixed.modeChanged)

        val cleared = WhiteBalancePolicy.reconcile(adjusted, true, emptyList())
        assertEquals(WhiteBalanceAdjustment(), cleared.adjustment)

        val firstVideo = WhiteBalancePolicy.reconcile(
            WhiteBalanceAdjustment(),
            false,
            listOf(5500),
        )
        assertEquals(WhiteBalanceMode.ABSOLUTE, firstVideo.adjustment.mode)
        assertEquals(5500, firstVideo.adjustment.sourceKelvin)
        assertEquals(5500, firstVideo.adjustment.targetKelvin)
        assertEquals(0, firstVideo.adjustment.tint)
    }

    @Test
    fun defaultsAreNoOpsForBothLogTypes() {
        for (logType in listOf(LogType.D_LOG, LogType.D_LOG2)) {
            assertTrue(
                WhiteBalanceMath.isIdentity(
                    WhiteBalanceMath.gains(WhiteBalanceAdjustment(), logType),
                ),
            )
            assertTrue(
                WhiteBalanceMath.isIdentity(
                    WhiteBalanceMath.gains(
                        WhiteBalanceAdjustment(
                            mode = WhiteBalanceMode.ABSOLUTE,
                            sourceKelvin = 5500,
                            targetKelvin = 5500,
                        ),
                        logType,
                    ),
                ),
            )
        }
    }

    @Test
    fun positiveTemperatureWarmsAndNegativeCools() {
        for (logType in listOf(LogType.D_LOG, LogType.D_LOG2)) {
            val warm = WhiteBalanceMath.gains(
                WhiteBalanceAdjustment(relativeTemperature = 40),
                logType,
            )
            assertTrue(warm[0] > 1f)
            assertTrue(warm[2] < 1f)

            val cool = WhiteBalanceMath.gains(
                WhiteBalanceAdjustment(relativeTemperature = -40),
                logType,
            )
            assertTrue(cool[0] < 1f)
            assertTrue(cool[2] > 1f)

            val absoluteWarm = WhiteBalanceMath.gains(
                WhiteBalanceAdjustment(
                    mode = WhiteBalanceMode.ABSOLUTE,
                    sourceKelvin = 5500,
                    targetKelvin = 7000,
                ),
                logType,
            )
            assertTrue(absoluteWarm[0] > 1f)
            assertTrue(absoluteWarm[2] < 1f)

            val absoluteCool = WhiteBalanceMath.gains(
                WhiteBalanceAdjustment(
                    mode = WhiteBalanceMode.ABSOLUTE,
                    sourceKelvin = 5500,
                    targetKelvin = 4000,
                ),
                logType,
            )
            assertTrue(absoluteCool[0] < 1f)
            assertTrue(absoluteCool[2] > 1f)
        }
    }

    @Test
    fun tintMovesBetweenGreenAndMagenta() {
        val magenta = WhiteBalanceMath.gains(WhiteBalanceAdjustment(tint = 50), LogType.D_LOG)
        assertTrue(magenta[1] < magenta[0])
        assertTrue(magenta[1] < magenta[2])

        val green = WhiteBalanceMath.gains(WhiteBalanceAdjustment(tint = -50), LogType.D_LOG)
        assertTrue(green[1] > green[0])
        assertTrue(green[1] > green[2])
    }

    @Test
    fun gainsPreserveNeutralLuminance() {
        val settings = WhiteBalanceAdjustment(
            mode = WhiteBalanceMode.ABSOLUTE,
            sourceKelvin = 5500,
            targetKelvin = 7000,
            tint = 25,
        )
        val dlogGrey = 0.4f
        val base = LookColorMath.dlogRgbToHlgSceneLinear(dlogGrey, dlogGrey, dlogGrey)
        val balanced = LookColorMath.dlogRgbToHlgSceneLinear(
            dlogGrey,
            dlogGrey,
            dlogGrey,
            WhiteBalanceMath.gains(settings, LogType.D_LOG),
        )
        assertEquals(luma(base), luma(balanced), 2e-3f)

        val dlog2Grey = 0.304985337f
        val base2 = LookColorMath.dlog2RgbToHlgSceneLinear(dlog2Grey, dlog2Grey, dlog2Grey)
        val balanced2 = LookColorMath.dlog2RgbToHlgSceneLinear(
            dlog2Grey,
            dlog2Grey,
            dlog2Grey,
            WhiteBalanceMath.gains(settings, LogType.D_LOG2),
        )
        assertEquals(luma(base2), luma(balanced2), 2e-3f)
    }

    @Test
    fun logWhiteBalancePreviewKeepsDefaultAndWarmerDirection() {
        for (logType in listOf(LogType.D_LOG, LogType.D_LOG2)) {
            val grey = 0.4f
            val identity = FloatArray(3)
            LookColorMath.fillWhiteBalancedLog(
                grey,
                grey,
                grey,
                identity,
                logType,
                floatArrayOf(1f, 1f, 1f),
            )
            assertEquals(grey, identity[0], 2e-5f)

            val warm = FloatArray(3)
            LookColorMath.fillWhiteBalancedLog(
                grey,
                grey,
                grey,
                warm,
                logType,
                WhiteBalanceMath.gains(
                    WhiteBalanceAdjustment(relativeTemperature = 50),
                    logType,
                ),
            )
            assertTrue(warm[0] > warm[2])
        }
    }

    @Test
    fun logForwardTransfersRoundTrip() {
        val dlogValues = listOf(0f, 0.05f, 0.0929f, 0.14f, 0.3f, 0.5f, 0.8f, 1f)
        for (value in dlogValues) {
            assertEquals(value, LookColorMath.linearToDlog(LookColorMath.dlogToLinear(value)), 2e-5f)
        }
        val dlog2Values = listOf(0f, 0.05f, 0.1f, 0.1483148f, 0.2f, 0.304985337f, 0.5f, 0.8f, 1f)
        for (value in dlog2Values) {
            assertEquals(value, LookColorMath.linearToDlog2(LookColorMath.dlog2ToLinear(value)), 2e-5f)
        }
    }

    @Test
    fun exportMetadataFollowsModeAndTintDelta() {
        val absolute = WhiteBalancePolicy.exportMetadata(
            WhiteBalanceAdjustment(
                mode = WhiteBalanceMode.ABSOLUTE,
                sourceKelvin = 5500,
                targetKelvin = 7000,
                tint = 10,
            ),
            sourceKelvin = 5500,
            sourceTintCc = 5,
        )
        assertEquals(7000, absolute.kelvin)
        assertEquals(15, absolute.tintCc)
        assertFalse(absolute.remove)

        val untouchedRelative = WhiteBalancePolicy.exportMetadata(
            WhiteBalanceAdjustment(),
            sourceKelvin = 5500,
            sourceTintCc = 0,
        )
        assertEquals(null, untouchedRelative.kelvin)
        assertEquals(null, untouchedRelative.tintCc)
        assertFalse(untouchedRelative.remove)

        val adjustedRelative = WhiteBalancePolicy.exportMetadata(
            WhiteBalanceAdjustment(relativeTemperature = 10),
            sourceKelvin = 5500,
            sourceTintCc = 0,
        )
        assertTrue(adjustedRelative.remove)

        val missingTint = WhiteBalancePolicy.exportMetadata(
            WhiteBalanceAdjustment(
                mode = WhiteBalanceMode.ABSOLUTE,
                sourceKelvin = 5500,
                targetKelvin = 6000,
            ),
            sourceKelvin = 5500,
            sourceTintCc = null,
        )
        assertEquals(6000, missingTint.kelvin)
        assertEquals(null, missingTint.tintCc)
    }

    private fun luma(rgb: FloatArray): Float =
        0.2627f * rgb[0] + 0.6780f * rgb[1] + 0.0593f * rgb[2]
}
