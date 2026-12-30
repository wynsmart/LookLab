package com.wynsmart.looklab.workbench

import com.wynsmart.looklab.export.ExportMode
import com.wynsmart.looklab.media.LogType
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LogBatchPolicyTest {
    @Test
    fun batchAcceptsOnlyOneLogType() {
        assertTrue(LogBatchPolicy.canAddToBatch(null, LogType.D_LOG2))
        assertTrue(LogBatchPolicy.canAddToBatch(LogType.D_LOG2, LogType.D_LOG2))
        assertFalse(LogBatchPolicy.canAddToBatch(LogType.D_LOG, LogType.D_LOG2))
        assertFalse(LogBatchPolicy.canAddToBatch(LogType.D_LOG2, LogType.D_LOG))
    }

    @Test
    fun sdrRequiresMatchingLutButHdrIgnoresIt() {
        assertTrue(LogBatchPolicy.lutMatchesBatch(ExportMode.SDR, LogType.D_LOG2, LogType.D_LOG2))
        assertFalse(LogBatchPolicy.lutMatchesBatch(ExportMode.SDR, LogType.D_LOG2, LogType.D_LOG))
        assertFalse(LogBatchPolicy.lutMatchesBatch(ExportMode.SDR, LogType.D_LOG, LogType.D_LOG2))
        // HDR uses the built-in pipeline and must not care about the selected LUT.
        assertTrue(LogBatchPolicy.lutMatchesBatch(ExportMode.HDR, LogType.D_LOG2, LogType.D_LOG))
        assertTrue(LogBatchPolicy.lutMatchesBatch(ExportMode.HDR, LogType.D_LOG, LogType.D_LOG2))
        // No batch yet: nothing to compare against.
        assertTrue(LogBatchPolicy.lutMatchesBatch(ExportMode.SDR, null, LogType.D_LOG2))
    }

    @Test
    fun importAutoSelectsOnlyWhenCompatible() {
        assertTrue(LogBatchPolicy.canAutoSelectLut(null, LogType.D_LOG2))
        assertTrue(LogBatchPolicy.canAutoSelectLut(LogType.D_LOG2, LogType.D_LOG2))
        assertFalse(LogBatchPolicy.canAutoSelectLut(LogType.D_LOG, LogType.D_LOG2))
    }
}
