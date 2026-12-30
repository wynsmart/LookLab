package com.wynsmart.looklab.workbench

import com.wynsmart.looklab.export.ExportMode
import com.wynsmart.looklab.media.LogType

/**
 * Pure batch rules shared by the ViewModel and unit tests:
 * a batch has one Log type, a LUT must match it for SDR, and HDR ignores LUTs.
 */
internal object LogBatchPolicy {
    fun canAddToBatch(batchLogType: LogType?, videoLogType: LogType): Boolean =
        batchLogType == null || batchLogType == videoLogType

    fun lutMatchesBatch(
        mode: ExportMode,
        batchLogType: LogType?,
        lutInputLogType: LogType?,
    ): Boolean = mode == ExportMode.HDR ||
        batchLogType == null ||
        lutInputLogType == null ||
        batchLogType == lutInputLogType

    fun canAutoSelectLut(batchLogType: LogType?, lutInputLogType: LogType): Boolean =
        batchLogType == null || batchLogType == lutInputLogType
}
