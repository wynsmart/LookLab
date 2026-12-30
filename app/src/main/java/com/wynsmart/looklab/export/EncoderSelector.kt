package com.wynsmart.looklab.export

import android.media.MediaCodecInfo
import android.media.MediaCodecInfo.CodecCapabilities
import android.media.MediaCodecInfo.CodecProfileLevel
import android.media.MediaCodecList
import android.media.MediaFormat
import com.wynsmart.looklab.media.VideoInfo

internal data class EncoderCandidate(
    val codecName: String,
    val mime: String,
    val bitDepth: Int,
    val profile: Int?,
    val label: String,
    val targetBitrate: Long,
    val fps: Float,
    val hlGEditing: Boolean,
    val bitrateMode: Int,
    val bitrateModeLabel: String,
)

internal object EncoderSelector {
    /** Device-level check used to disable HDR before the user starts a job. */
    fun deviceSupportsHdr(): Boolean {
        return MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.any { info ->
            if (!info.isEncoder || MediaFormat.MIMETYPE_VIDEO_HEVC !in info.supportedTypes) {
                false
            } else {
                runCatching {
                    val caps = info.getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_HEVC)
                    CodecCapabilities.COLOR_FormatSurface in caps.colorFormats &&
                        caps.profileLevels.any { level ->
                            level.profile == CodecProfileLevel.HEVCProfileMain10 ||
                                level.profile == CodecProfileLevel.HEVCProfileMain10HDR10 ||
                                level.profile == CodecProfileLevel.HEVCProfileMain10HDR10Plus
                        }
                }.getOrDefault(false)
            }
        }
    }

    fun candidates(video: VideoInfo, mode: ExportMode): List<EncoderCandidate> {
        if (video.width <= 0 || video.height <= 0) return emptyList()
        val desiredDepth = if (mode == ExportMode.HDR || video.bitDepth >= 10) 10 else 8
        val depths = if (mode == ExportMode.HDR) {
            listOf(10)
        } else {
            buildList {
                add(desiredDepth)
                if (desiredDepth == 10) add(8)
            }
        }
        val sourceMime = video.videoMime.takeIf {
            it == MediaFormat.MIMETYPE_VIDEO_HEVC || it == MediaFormat.MIMETYPE_VIDEO_AVC
        }
        val mimes = if (mode == ExportMode.HDR) {
            listOf(MediaFormat.MIMETYPE_VIDEO_HEVC)
        } else {
            listOfNotNull(
                sourceMime,
                MediaFormat.MIMETYPE_VIDEO_HEVC,
                MediaFormat.MIMETYPE_VIDEO_AVC,
            ).distinct()
        }
        val sourceBitrate = estimateBitrate(video)
        val fps = if (video.fps > 0f) video.fps else 30f
        val infos = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
            .filter { it.isEncoder }
        val result = ArrayList<EncoderCandidate>()
        val seen = HashSet<String>()

        for (mime in mimes) {
            for (depth in depths) {
                for (info in infos) {
                    if (mime !in info.supportedTypes) continue
                    val caps = info.getCapabilitiesForType(mime)
                    if (CodecCapabilities.COLOR_FormatSurface !in caps.colorFormats) continue
                    val videoCaps = caps.videoCapabilities ?: continue
                    if (!videoCaps.isSizeSupported(video.width, video.height)) continue
                    val profile = chooseProfile(caps, mime, depth, mode)
                    if (profile == UNSUPPORTED_PROFILE) continue
                    val range = videoCaps.bitrateRange
                    val target = sourceBitrate.coerceIn(
                        range.lower.coerceAtLeast(1).toLong(),
                        range.upper.coerceAtLeast(range.lower).toLong(),
                    )
                    val hlg = caps.isFeatureSupported(CodecCapabilities.FEATURE_HlgEditing)
                    val cbrSupported = caps.encoderCapabilities
                        ?.isBitrateModeSupported(MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_CBR) == true
                    val modes = if (cbrSupported) {
                        listOf(
                            MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_CBR,
                            MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_VBR,
                        )
                    } else {
                        listOf(MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_VBR)
                    }
                    for (bitrateMode in modes) {
                        val key = "${info.name}|$mime|$depth|$bitrateMode"
                        if (!seen.add(key)) continue
                        result.add(
                            EncoderCandidate(
                                codecName = info.name,
                                mime = mime,
                                bitDepth = depth,
                                profile = profile,
                                label = label(mime, depth),
                                targetBitrate = target,
                                fps = fps,
                                hlGEditing = hlg,
                                bitrateMode = bitrateMode,
                                bitrateModeLabel = if (
                                    bitrateMode == MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_CBR
                                ) "CBR" else "VBR",
                            ),
                        )
                    }
                }
            }
        }
        if (mode == ExportMode.HDR) {
            // Prefer encoders that explicitly advertise HLG editing, but still
            // let configure() decide on devices whose capability list is loose.
            return result.sortedByDescending { it.hlGEditing }
        }
        return result
    }

    fun buildFormat(
        candidate: EncoderCandidate,
        width: Int,
        height: Int,
        mode: ExportMode,
    ): MediaFormat {
        val format = MediaFormat.createVideoFormat(candidate.mime, width, height)
        format.setInteger(MediaFormat.KEY_COLOR_FORMAT, CodecCapabilities.COLOR_FormatSurface)
        format.setInteger(MediaFormat.KEY_BIT_RATE, candidate.targetBitrate.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
        format.setFloat(MediaFormat.KEY_FRAME_RATE, candidate.fps)
        format.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        format.setInteger(MediaFormat.KEY_BITRATE_MODE, candidate.bitrateMode)
        candidate.profile?.let { format.setInteger(MediaFormat.KEY_PROFILE, it) }
        if (mode == ExportMode.HDR) {
            format.setInteger(MediaFormat.KEY_COLOR_STANDARD, MediaFormat.COLOR_STANDARD_BT2020)
            format.setInteger(MediaFormat.KEY_COLOR_RANGE, MediaFormat.COLOR_RANGE_LIMITED)
            format.setInteger(MediaFormat.KEY_COLOR_TRANSFER, MediaFormat.COLOR_TRANSFER_HLG)
            if (candidate.hlGEditing) {
                runCatching { format.setFeatureEnabled(CodecCapabilities.FEATURE_HdrEditing, true) }
                runCatching { format.setFeatureEnabled(CodecCapabilities.FEATURE_HlgEditing, true) }
            }
        } else {
            format.setInteger(MediaFormat.KEY_COLOR_STANDARD, MediaFormat.COLOR_STANDARD_BT709)
            format.setInteger(MediaFormat.KEY_COLOR_RANGE, MediaFormat.COLOR_RANGE_LIMITED)
            format.setInteger(MediaFormat.KEY_COLOR_TRANSFER, MediaFormat.COLOR_TRANSFER_SDR_VIDEO)
        }
        return format
    }

    private fun estimateBitrate(video: VideoInfo): Long {
        video.bitrate?.takeIf { it > 0 }?.let { return it }
        val durationSeconds = video.durationUs / 1_000_000.0
        val size = video.fileSize ?: 0L
        if (durationSeconds > 0.1 && size > 0) {
            // Container bytes include audio and metadata; this is only a fallback
            // when the MP4 sample table could not be read.
            return (size * 8.0 / durationSeconds).toLong().coerceAtLeast(1_000_000L)
        }
        return 8_000_000L
    }

    private fun chooseProfile(
        caps: CodecCapabilities,
        mime: String,
        depth: Int,
        mode: ExportMode,
    ): Int? {
        val profiles = caps.profileLevels.map { it.profile }.toSet()
        return when (mime) {
            MediaFormat.MIMETYPE_VIDEO_HEVC -> {
                if (depth >= 10) {
                    when {
                        CodecProfileLevel.HEVCProfileMain10 in profiles -> CodecProfileLevel.HEVCProfileMain10
                        CodecProfileLevel.HEVCProfileMain10HDR10 in profiles -> CodecProfileLevel.HEVCProfileMain10HDR10
                        CodecProfileLevel.HEVCProfileMain10HDR10Plus in profiles -> CodecProfileLevel.HEVCProfileMain10HDR10Plus
                        else -> UNSUPPORTED_PROFILE
                    }
                } else {
                    if (CodecProfileLevel.HEVCProfileMain in profiles) {
                        CodecProfileLevel.HEVCProfileMain
                    } else {
                        null
                    }
                }
            }
            MediaFormat.MIMETYPE_VIDEO_AVC -> {
                if (depth >= 10) {
                    when {
                        CodecProfileLevel.AVCProfileHigh10 in profiles -> CodecProfileLevel.AVCProfileHigh10
                        CodecProfileLevel.AVCProfileHigh422 in profiles -> CodecProfileLevel.AVCProfileHigh422
                        CodecProfileLevel.AVCProfileHigh444 in profiles -> CodecProfileLevel.AVCProfileHigh444
                        else -> UNSUPPORTED_PROFILE
                    }
                } else {
                    null
                }
            }
            else -> null
        }
    }

    private fun label(mime: String, depth: Int): String {
        return when (mime) {
            MediaFormat.MIMETYPE_VIDEO_HEVC -> if (depth >= 10) "HEVC Main10" else "HEVC"
            MediaFormat.MIMETYPE_VIDEO_AVC -> if (depth >= 10) "H.264 High10" else "H.264"
            else -> mime.substringAfter('/').uppercase()
        }
    }

    private const val UNSUPPORTED_PROFILE = Int.MIN_VALUE
}
