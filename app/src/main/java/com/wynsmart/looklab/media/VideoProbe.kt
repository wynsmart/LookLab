package com.wynsmart.looklab.media

import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaCodecInfo
import android.net.Uri
import android.provider.OpenableColumns
import java.util.Locale
import kotlin.math.max

enum class LogType(val label: String) {
    D_LOG("D-Log"),
    D_LOG2("D-Log2"),
    OTHER("其他 Log"),
    UNKNOWN("未识别 Log"),
}

data class VideoInfo(
    val uri: Uri,
    val displayName: String,
    val width: Int,
    val height: Int,
    val rotationDegrees: Int,
    val fps: Float,
    val durationUs: Long,
    val videoMime: String,
    val codecLabel: String,
    val bitrate: Long?,
    val bitDepth: Int,
    val hasAudio: Boolean,
    val audioMime: String?,
    val audioLabel: String?,
    val audioSampleRate: Int?,
    val audioChannels: Int?,
    val audioBitrate: Long?,
    val logType: LogType,
    val logSource: String?,
    val colorGammaRaw: String?,
    val whiteBalanceKelvin: Int?,
    val whiteBalanceTintCc: Int?,
    val creationTimeMs: Long?,
    val fileSize: Long?,
    val mp4Readable: Boolean,
    val supported: Boolean,
    val unsupportedReason: String?,
) {
    val durationSeconds: Double get() = durationUs / 1_000_000.0
}

private val SUPPORTED_VIDEO_MIMES = setOf(
    MediaFormat.MIMETYPE_VIDEO_HEVC,
    MediaFormat.MIMETYPE_VIDEO_AVC,
    "video/x-vnd.on2.vp9",
    "video/av01",
    "video/mp4v-es",
    "video/x-vnd.on2.vp8",
)

object VideoProbe {
    fun probe(context: Context, uri: Uri): VideoInfo {
        val (displayName, fileSize) = queryNameAndSize(context, uri)
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(context, uri, null)
            val formats = (0 until extractor.trackCount).map { extractor.getTrackFormat(it) }

            var videoTrackIndex = -1
            var videoFormat: MediaFormat? = null
            var bestArea = -1L
            for (i in formats.indices) {
                val format = formats[i]
                val mime = format.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime !in SUPPORTED_VIDEO_MIMES) continue
                val width = format.intOrNull(MediaFormat.KEY_WIDTH) ?: 0
                val height = format.intOrNull(MediaFormat.KEY_HEIGHT) ?: 0
                val area = width.toLong() * height.toLong()
                if (area > bestArea) {
                    bestArea = area
                    videoTrackIndex = i
                    videoFormat = format
                }
            }

            var audioTrackIndex = -1
            var audioFormat: MediaFormat? = null
            for (i in formats.indices) {
                val mime = formats[i].getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("audio/")) {
                    audioTrackIndex = i
                    audioFormat = formats[i]
                    break
                }
            }

            val mp4 = Mp4MetadataReader.readFromUri(context, uri)
            val videoMime = videoFormat?.getString(MediaFormat.KEY_MIME).orEmpty()
            val width = videoFormat?.intOrNull(MediaFormat.KEY_WIDTH) ?: 0
            val height = videoFormat?.intOrNull(MediaFormat.KEY_HEIGHT) ?: 0
            val profile = videoFormat?.intOrNull(MediaFormat.KEY_PROFILE) ?: -1
            val mp4Video = mp4?.primaryVideo
            val durationUs = when {
                mp4Video != null && mp4Video.timescale > 0 && mp4Video.duration > 0 ->
                    (mp4Video.duration * 1_000_000.0 / mp4Video.timescale).toLong()
                else -> videoFormat?.longOrNull(MediaFormat.KEY_DURATION) ?: 0L
            }
            var fps = if (
                mp4Video != null &&
                mp4Video.sampleCount > 0 &&
                mp4Video.duration > 0 &&
                mp4Video.timescale > 0
            ) {
                (mp4Video.sampleCount * mp4Video.timescale.toDouble() / mp4Video.duration).toFloat()
            } else {
                0f
            }
            if (fps <= 0f) {
                fps = videoFormat?.floatOrNull(MediaFormat.KEY_FRAME_RATE) ?: 0f
            }
            val bitrate = mp4Video?.bitrate
                ?: videoFormat?.longOrNull(MediaFormat.KEY_BIT_RATE)
                ?: mp4Video?.bitrate
            val rotation = videoFormat?.intOrNull(MediaFormat.KEY_ROTATION) ?: 0
            val bitDepth = bitDepthFor(videoMime, profile)

            val colorGamma = mp4?.colorGamma
            val (logType, logSource) = detectLog(colorGamma, displayName)
            val supported = when {
                videoFormat == null -> false
                logType == LogType.D_LOG || logType == LogType.D_LOG2 -> true
                else -> false
            }
            val unsupportedReason = when {
                videoFormat == null -> "找不到可解码的视频轨道"
                logType == LogType.OTHER ->
                    "检测到其他 Log 类型（${colorGamma ?: "未知"}），目前只支持 D-Log 与 D-Log2"
                logType == LogType.UNKNOWN ->
                    "未识别为 D-Log 或 D-Log2 视频（缺少 DJI Log 元数据或文件名标记）"
                else -> null
            }

            val audioMime = audioFormat?.getString(MediaFormat.KEY_MIME)
            val audioBitrate = mp4?.primaryAudio?.bitrate
                ?: audioFormat?.longOrNull(MediaFormat.KEY_BIT_RATE)
            return VideoInfo(
                uri = uri,
                displayName = displayName,
                width = width,
                height = height,
                rotationDegrees = rotation,
                fps = fps,
                durationUs = durationUs,
                videoMime = videoMime,
                codecLabel = codecLabel(videoMime, profile),
                bitrate = bitrate,
                bitDepth = bitDepth,
                hasAudio = audioFormat != null,
                audioMime = audioMime,
                audioLabel = audioLabel(audioMime),
                audioSampleRate = audioFormat?.intOrNull(MediaFormat.KEY_SAMPLE_RATE),
                audioChannels = audioFormat?.intOrNull(MediaFormat.KEY_CHANNEL_COUNT),
                audioBitrate = audioBitrate,
                logType = logType,
                logSource = logSource,
                colorGammaRaw = colorGamma,
                whiteBalanceKelvin = mp4?.whiteBalanceKelvin,
                whiteBalanceTintCc = mp4?.whiteBalanceTintCc,
                creationTimeMs = mp4?.creationTimeMillis,
                fileSize = fileSize,
                mp4Readable = mp4 != null,
                supported = supported,
                unsupportedReason = unsupportedReason,
            )
        } finally {
            extractor.release()
        }
    }

    private fun detectLog(colorGamma: String?, displayName: String): Pair<LogType, String?> {
        val gamma = colorGamma?.lowercase(Locale.ROOT)
        if (!gamma.isNullOrBlank()) {
            return when {
                gamma.contains("d-log2") || gamma.contains("dlog2") -> LogType.D_LOG2 to "metadata"
                gamma.contains("d-log m") || gamma.contains("dlog m") || gamma.contains("d-log-m") ->
                    LogType.OTHER to "metadata"
                gamma.contains("d-log") || gamma.contains("dlog") -> LogType.D_LOG to "metadata"
                else -> LogType.OTHER to "metadata"
            }
        }
        val name = displayName.lowercase(Locale.ROOT)
        return when {
            name.contains("d-log2") || name.contains("dlog2") -> LogType.D_LOG2 to "filename"
            name.contains("d-log m") || name.contains("dlog m") || name.contains("d-log-m") ->
                LogType.OTHER to "filename"
            name.contains("d-log") || name.contains("dlog") -> LogType.D_LOG to "filename"
            else -> LogType.UNKNOWN to null
        }
    }

    private fun queryNameAndSize(context: Context, uri: Uri): Pair<String, Long?> {
        var name: String? = null
        var size: Long? = null
        context.contentResolver.query(
            uri,
            arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
            null,
            null,
            null,
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (nameIndex >= 0) name = cursor.getString(nameIndex)
                val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) size = cursor.getLong(sizeIndex)
            }
        }
        val fallback = uri.lastPathSegment?.substringAfterLast('/') ?: "video"
        return (name ?: fallback) to size
    }

    private fun bitDepthFor(mime: String, profile: Int): Int {
        return when (mime) {
            MediaFormat.MIMETYPE_VIDEO_HEVC -> if (
                profile == MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10 ||
                profile == MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10HDR10 ||
                profile == MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10HDR10Plus
            ) 10 else 8
            MediaFormat.MIMETYPE_VIDEO_AVC -> if (
                profile == MediaCodecInfo.CodecProfileLevel.AVCProfileHigh10 ||
                profile == MediaCodecInfo.CodecProfileLevel.AVCProfileHigh422 ||
                profile == MediaCodecInfo.CodecProfileLevel.AVCProfileHigh444
            ) 10 else 8
            "video/x-vnd.on2.vp9" -> if (profile == 2 || profile == 3) 10 else 8
            else -> 8
        }
    }

    private fun codecLabel(mime: String, profile: Int): String {
        return when (mime) {
            MediaFormat.MIMETYPE_VIDEO_HEVC -> when (profile) {
                MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10HDR10 -> "HEVC Main10 HDR10"
                MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10HDR10Plus -> "HEVC Main10 HDR10+"
                MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10 -> "HEVC Main10"
                else -> "HEVC"
            }
            MediaFormat.MIMETYPE_VIDEO_AVC -> when (profile) {
                MediaCodecInfo.CodecProfileLevel.AVCProfileHigh10 -> "H.264 High10"
                MediaCodecInfo.CodecProfileLevel.AVCProfileHigh -> "H.264 High"
                else -> "H.264"
            }
            "video/x-vnd.on2.vp9" -> "VP9"
            "video/av01" -> "AV1"
            else -> mime.substringAfter('/').uppercase(Locale.ROOT)
        }
    }

    private fun audioLabel(mime: String?): String? {
        return when (mime) {
            null -> null
            "audio/mp4a-latm" -> "AAC"
            "audio/3gpp" -> "AMR"
            "audio/opus" -> "Opus"
            "audio/mpeg" -> "MP3"
            "audio/raw" -> "PCM"
            else -> mime.substringAfter('/').uppercase(Locale.ROOT)
        }
    }

    private fun MediaFormat.intOrNull(key: String): Int? =
        if (containsKey(key)) runCatching { getInteger(key) }.getOrNull() else null

    private fun MediaFormat.longOrNull(key: String): Long? =
        if (containsKey(key)) runCatching { getLong(key) }.getOrNull() else null

    private fun MediaFormat.floatOrNull(key: String): Float? =
        if (containsKey(key)) {
            runCatching { getFloat(key) }.getOrNull()
                ?: runCatching { getInteger(key).toFloat() }.getOrNull()
        } else null
}
