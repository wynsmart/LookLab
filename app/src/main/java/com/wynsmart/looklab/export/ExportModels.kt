package com.wynsmart.looklab.export

import android.net.Uri

enum class ExportMode(val label: String) {
    SDR("SDR"),
    HDR("HDR"),
}

data class ExportResult(
    val outputUri: Uri,
    val outputName: String,
    val locationLabel: String,
    val mode: ExportMode,
    val codecLabel: String,
    val bitDepth: Int,
    val targetBitrate: Long,
    val actualBitrate: Long,
    val bitrateModeLabel: String,
    val audioPreserved: Boolean,
    val sourceMetadataPreserved: Boolean,
    val hdrFormat: String?,
)

class ExportCancelledException : Exception("已取消")
