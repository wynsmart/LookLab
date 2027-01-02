package com.wynsmart.looklab.export

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.view.Surface
import com.wynsmart.looklab.color.WhiteBalanceAdjustment
import com.wynsmart.looklab.color.WhiteBalanceMath
import com.wynsmart.looklab.color.WhiteBalancePolicy
import com.wynsmart.looklab.lut.Lut3D
import com.wynsmart.looklab.media.LogType
import com.wynsmart.looklab.media.Mp4MetadataPatcher
import com.wynsmart.looklab.media.Mp4MetadataReader
import com.wynsmart.looklab.media.VideoInfo
import com.wynsmart.looklab.settings.OutputDirectory
import java.io.File
import java.nio.ByteBuffer
import java.util.UUID

/**
 * Hardware video export path. A single decoder, one EGL/GL renderer, and one
 * encoder are used per file. The batch queue lives in WorkbenchViewModel.
 */
class VideoExportEngine(private val context: Context) {
    private val appContext = context.applicationContext

    fun export(
        video: VideoInfo,
        mode: ExportMode,
        lut: Lut3D?,
        lutName: String?,
        outputDirectory: OutputDirectory,
        whiteBalance: WhiteBalanceAdjustment = WhiteBalanceAdjustment(),
        onProgress: (Float) -> Unit,
        isCancelled: () -> Boolean,
    ): ExportResult {
        if (!video.supported) throw ExportException(video.unsupportedReason ?: "不支持的视频")
        if (mode == ExportMode.SDR && lut == null) throw ExportException("SDR 导出需要先选择一个 LUT")
        if (mode == ExportMode.HDR &&
            video.logType != LogType.D_LOG && video.logType != LogType.D_LOG2
        ) {
            throw ExportException("HDR 只支持 D-Log 与 D-Log2")
        }

        val sourceMetadata = Mp4MetadataReader.readFromUri(appContext, video.uri)
        val whiteBalanceGains = WhiteBalanceMath.gains(whiteBalance, video.logType)
        val candidates = EncoderSelector.candidates(video, mode)
        if (candidates.isEmpty()) {
            if (mode == ExportMode.HDR) {
                throw ExportException("当前设备不支持 HDR HLG 编码（需要 HEVC Main10 编码器）")
            }
            throw ExportException("当前设备没有可用的视频编码器")
        }

        val cacheDir = File(appContext.cacheDir, "looklab_export").apply { mkdirs() }
        val tempFile = File(cacheDir, "export_${UUID.randomUUID()}.mp4")
        var encoded: EncodedInfo? = null
        var lastError: Exception? = null
        for (candidate in candidates) {
            if (isCancelled()) throw ExportCancelledException()
            tempFile.delete()
            try {
                encoded = encode(
                    tempFile = tempFile,
                    video = video,
                    mode = mode,
                    lut = lut,
                    candidate = candidate,
                    whiteBalanceGains = whiteBalanceGains,
                    onProgress = onProgress,
                    isCancelled = isCancelled,
                )
                break
            } catch (e: ExportCancelledException) {
                tempFile.delete()
                throw e
            } catch (e: Exception) {
                tempFile.delete()
                lastError = e
                // Try the next hardware encoder candidate.
            }
        }
        val info = encoded
        if (info == null) {
            if (isCancelled()) throw ExportCancelledException()
            throw ExportException(lastError?.message ?: "视频导出失败")
        }

        try {
            val colorGamma = if (mode == ExportMode.HDR) "Rec.2100 HLG" else "Rec.709"
            val whiteBalanceMetadata = WhiteBalancePolicy.exportMetadata(
                adjustment = whiteBalance,
                sourceKelvin = video.whiteBalanceKelvin,
                sourceTintCc = video.whiteBalanceTintCc,
            )
            Mp4MetadataPatcher.patch(
                outputFile = tempFile,
                source = sourceMetadata,
                colorGammaValue = colorGamma,
                whiteBalanceKelvin = whiteBalanceMetadata.kelvin,
                whiteBalanceTintCc = whiteBalanceMetadata.tintCc,
                removeWhiteBalance = whiteBalanceMetadata.remove,
            )
            val published = OutputStore.publish(
                context = appContext,
                tempFile = tempFile,
                videoName = video.displayName,
                lutName = lutName,
                mode = mode,
                creationTimeMs = sourceMetadata?.creationTimeMillis,
                customTreeUri = outputDirectory.customTreeUri,
            )
            onProgress(1f)
            return ExportResult(
                outputUri = published.uri,
                outputName = published.displayName,
                locationLabel = published.locationLabel,
                mode = mode,
                codecLabel = info.codecLabel,
                bitDepth = info.bitDepth,
                targetBitrate = info.targetBitrate,
                actualBitrate = info.actualBitrate,
                bitrateModeLabel = info.bitrateModeLabel,
                audioPreserved = info.audioPreserved,
                sourceMetadataPreserved = sourceMetadata != null,
                hdrFormat = if (mode == ExportMode.HDR) "HLG" else null,
            )
        } catch (e: Exception) {
            throw if (e is ExportException) e else ExportException("写入成片或源元数据失败：${e.message ?: e.javaClass.simpleName}")
        } finally {
            tempFile.delete()
        }
    }

    private data class EncodedInfo(
        val codecLabel: String,
        val bitDepth: Int,
        val targetBitrate: Long,
        val actualBitrate: Long,
        val bitrateModeLabel: String,
        val audioPreserved: Boolean,
    )

    private fun encode(
        tempFile: File,
        video: VideoInfo,
        mode: ExportMode,
        lut: Lut3D?,
        candidate: EncoderCandidate,
        whiteBalanceGains: FloatArray,
        onProgress: (Float) -> Unit,
        isCancelled: () -> Boolean,
    ): EncodedInfo {
        val videoExtractor = MediaExtractor()
        val audioExtractor = MediaExtractor()
        var decoder: MediaCodec? = null
        var encoder: MediaCodec? = null
        var encoderInputSurface: Surface? = null
        var renderer: VideoColorRenderer? = null
        var muxer: MediaMuxer? = null
        var muxerStarted = false
        try {
            videoExtractor.setDataSource(appContext, video.uri, null)
            val videoTrack = findVideoTrack(videoExtractor, video)
            videoExtractor.selectTrack(videoTrack)
            val decoderFormat = videoExtractor.getTrackFormat(videoTrack)
            // MediaCodec applies KEY_ROTATION itself when rendering to a Surface
            // (API 23+), while the renderer still draws into the coded width/height
            // and Mp4MetadataPatcher copies the source rotation matrix to the
            // output track. Let the decoder deliver unrotated frames so the
            // rotation is represented once, by the output container metadata;
            // otherwise rotated phone/DJI clips are rotated twice and end up
            // upright-shaped with sideways content.
            decoderFormat.setInteger(MediaFormat.KEY_ROTATION, 0)

            audioExtractor.setDataSource(appContext, video.uri, null)
            val audioTrack = findFirstAudioTrack(audioExtractor)
            val audioFormat = if (audioTrack >= 0) {
                audioExtractor.selectTrack(audioTrack)
                audioExtractor.getTrackFormat(audioTrack)
            } else {
                null
            }

            val encoderFormat = EncoderSelector.buildFormat(candidate, video.width, video.height, mode)
            encoder = MediaCodec.createByCodecName(candidate.codecName)
            encoder.configure(encoderFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            encoderInputSurface = encoder.createInputSurface()
            encoder.start()

            renderer = VideoColorRenderer(
                encoderInputSurface = encoderInputSurface,
                width = video.width,
                height = video.height,
                outputBitDepth = candidate.bitDepth,
                mode = mode,
                lut = if (mode == ExportMode.SDR) lut else null,
                logType = video.logType,
                whiteBalanceGains = whiteBalanceGains,
            )

            decoder = MediaCodec.createDecoderByType(video.videoMime)
            decoder.configure(decoderFormat, renderer.decoderSurface, null, 0)
            decoder.start()

            muxer = MediaMuxer(tempFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            var videoMuxTrack = -1
            var audioMuxTrack = -1
            var audioCopied = false

            val decoderInfo = MediaCodec.BufferInfo()
            val encoderInfo = MediaCodec.BufferInfo()
            var feedDone = false
            var decoderDone = false
            var eosSent = false
            var encoderDone = false
            var lastProgress = -1f
            var videoBytesWritten = 0L
            val audioBuffer = ByteBuffer.allocate(AUDIO_BUFFER_SIZE)

            while (!encoderDone) {
                if (isCancelled()) throw ExportCancelledException()
                var didWork = false

                if (!feedDone) {
                    val inputIndex = decoder.dequeueInputBuffer(0)
                    if (inputIndex >= 0) {
                        didWork = true
                        val inputBuffer = decoder.getInputBuffer(inputIndex)
                            ?: throw ExportException("解码器输入缓冲不可用")
                        val sampleSize = videoExtractor.readSampleData(inputBuffer, 0)
                        if (sampleSize < 0) {
                            decoder.queueInputBuffer(
                                inputIndex,
                                0,
                                0,
                                0,
                                MediaCodec.BUFFER_FLAG_END_OF_STREAM,
                            )
                            feedDone = true
                        } else {
                            val presentationTimeUs = videoExtractor.sampleTime
                            decoder.queueInputBuffer(inputIndex, 0, sampleSize, presentationTimeUs, 0)
                            videoExtractor.advance()
                        }
                    }
                }

                val outputIndex = decoder.dequeueOutputBuffer(decoderInfo, 0)
                if (outputIndex >= 0) {
                    didWork = true
                    val eos = decoderInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                    val hasFrame = decoderInfo.size > 0
                    decoder.releaseOutputBuffer(outputIndex, hasFrame)
                    if (hasFrame) {
                        val rendered = renderer.awaitAndRender(decoderInfo.presentationTimeUs)
                        if (!rendered) throw ExportException("等待解码帧超时")
                        if (video.durationUs > 0) {
                            val progress = (decoderInfo.presentationTimeUs.toFloat() / video.durationUs)
                                .coerceIn(0f, 1f)
                            if (progress >= lastProgress + 0.005f || progress >= 0.999f) {
                                lastProgress = progress
                                onProgress(progress)
                            }
                        }
                    }
                    if (eos) decoderDone = true
                } else if (outputIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    didWork = true
                }

                if (decoderDone && !eosSent) {
                    encoder.signalEndOfInputStream()
                    eosSent = true
                    didWork = true
                }

                var encoderIndex = encoder.dequeueOutputBuffer(encoderInfo, 0)
                while (true) {
                    if (encoderIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        didWork = true
                        if (muxerStarted) throw ExportException("编码器输出格式重复变化")
                        videoMuxTrack = muxer.addTrack(encoder.outputFormat)
                        if (audioFormat != null) {
                            audioMuxTrack = muxer.addTrack(audioFormat)
                        }
                        muxer.start()
                        muxerStarted = true
                    } else if (encoderIndex >= 0) {
                        didWork = true
                        val codecConfig =
                            encoderInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0
                        if (codecConfig) encoderInfo.size = 0
                        if (encoderInfo.size > 0) {
                            if (!muxerStarted) throw ExportException("编码器输出早于 Muxer 启动")
                            val outputBuffer = encoder.getOutputBuffer(encoderIndex)
                                ?: throw ExportException("编码器输出缓冲不可用")
                            muxer.writeSampleData(videoMuxTrack, outputBuffer, encoderInfo)
                            videoBytesWritten += encoderInfo.size
                        }
                        val eos =
                            encoderInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                        encoder.releaseOutputBuffer(encoderIndex, false)
                        if (eos) {
                            encoderDone = true
                            break
                        }
                    } else {
                        break
                    }
                    encoderIndex = encoder.dequeueOutputBuffer(encoderInfo, 0)
                }

                if (!didWork) {
                    Thread.sleep(0, 200_000)
                }
            }

            if (!muxerStarted) throw ExportException("编码器没有输出可用的视频格式")
            if (audioMuxTrack >= 0) {
                while (true) {
                    if (isCancelled()) throw ExportCancelledException()
                    audioBuffer.clear()
                    val size = audioExtractor.readSampleData(audioBuffer, 0)
                    if (size < 0) break
                    audioBuffer.position(0)
                    audioBuffer.limit(size)
                    val sampleFlags = audioExtractor.sampleFlags
                    val codecFlags = if (
                        sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0
                    ) {
                        MediaCodec.BUFFER_FLAG_KEY_FRAME
                    } else {
                        0
                    }
                    val info = MediaCodec.BufferInfo().apply {
                        set(0, size, audioExtractor.sampleTime, codecFlags)
                    }
                    muxer.writeSampleData(audioMuxTrack, audioBuffer, info)
                    audioExtractor.advance()
                }
                audioCopied = true
            }

            muxer.stop()
            muxerStarted = false
            onProgress(1f)
            val actualBitrate = if (video.durationUs > 0L) {
                videoBytesWritten * 8L * 1_000_000L / video.durationUs
            } else {
                0L
            }
            return EncodedInfo(
                codecLabel = candidate.label,
                bitDepth = candidate.bitDepth,
                targetBitrate = candidate.targetBitrate,
                actualBitrate = actualBitrate,
                bitrateModeLabel = candidate.bitrateModeLabel,
                audioPreserved = audioFormat == null || audioCopied,
            )
        } finally {
            runCatching { decoder?.stop() }
            runCatching { encoder?.stop() }
            runCatching { renderer?.release() }
            runCatching { decoder?.release() }
            runCatching { encoder?.release() }
            runCatching { encoderInputSurface?.release() }
            runCatching { if (muxerStarted) muxer?.stop() }
            runCatching { muxer?.release() }
            runCatching { videoExtractor.release() }
            runCatching { audioExtractor.release() }
        }
    }

    private fun findVideoTrack(extractor: MediaExtractor, video: VideoInfo): Int {
        var best = -1
        var bestArea = -1L
        for (i in 0 until extractor.trackCount) {
            val format = extractor.getTrackFormat(i)
            val mime = format.getString(MediaFormat.KEY_MIME) ?: continue
            if (mime != video.videoMime) continue
            val width = format.getIntegerOrNull(MediaFormat.KEY_WIDTH) ?: 0
            val height = format.getIntegerOrNull(MediaFormat.KEY_HEIGHT) ?: 0
            val area = width.toLong() * height.toLong()
            if (area > bestArea) {
                bestArea = area
                best = i
            }
        }
        if (best < 0) throw ExportException("找不到可解码的视频轨道")
        return best
    }

    private fun findFirstAudioTrack(extractor: MediaExtractor): Int {
        for (i in 0 until extractor.trackCount) {
            val mime = extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME) ?: continue
            if (mime.startsWith("audio/")) return i
        }
        return -1
    }

    private fun MediaFormat.getIntegerOrNull(key: String): Int? =
        if (containsKey(key)) runCatching { getInteger(key) }.getOrNull() else null

    private companion object {
        const val AUDIO_BUFFER_SIZE = 2 * 1024 * 1024
    }
}
