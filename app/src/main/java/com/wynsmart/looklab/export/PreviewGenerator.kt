package com.wynsmart.looklab.export

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.os.Build
import com.wynsmart.looklab.color.LookColorMath
import com.wynsmart.looklab.color.WhiteBalanceAdjustment
import com.wynsmart.looklab.color.WhiteBalanceMath
import com.wynsmart.looklab.lut.Lut3D
import com.wynsmart.looklab.media.VideoInfo
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class PreviewResult(
    val bitmap: Bitmap,
    val note: String,
)

object PreviewGenerator {
    fun generate(
        context: Context,
        video: VideoInfo,
        mode: ExportMode,
        lut: Lut3D?,
        timeUs: Long,
        whiteBalance: WhiteBalanceAdjustment = WhiteBalanceAdjustment(),
    ): PreviewResult {
        if (mode == ExportMode.SDR && lut == null) throw ExportException("SDR 预览需要先选择 LUT")
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, video.uri)
            val rotated = video.rotationDegrees == 90 || video.rotationDegrees == 270
            val displayWidth = if (rotated) video.height else video.width
            val displayHeight = if (rotated) video.width else video.height
            val longest = max(displayWidth, displayHeight).coerceAtLeast(1)
            val scale = min(1f, PREVIEW_MAX_SIDE.toFloat() / longest)
            val targetWidth = max(2, (displayWidth * scale).roundToInt())
            val targetHeight = max(2, (displayHeight * scale).roundToInt())

            var raw = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                retriever.getScaledFrameAtTime(
                    timeUs,
                    MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                    targetWidth,
                    targetHeight,
                )
            } else {
                null
            }
            val frameBitmap = raw ?: run {
                val frame = retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    ?: throw ExportException("无法读取视频画面")
                val scaled = Bitmap.createScaledBitmap(frame, targetWidth, targetHeight, true)
                if (scaled !== frame) frame.recycle()
                scaled
            }
            val bitmap = frameBitmap.copy(Bitmap.Config.ARGB_8888, true)
            if (bitmap !== frameBitmap) frameBitmap.recycle()

            val width = bitmap.width
            val height = bitmap.height
            val pixels = IntArray(width * height)
            bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
            val out = FloatArray(3)
            val hdrPreview = mode == ExportMode.HDR
            val whiteBalanceGains = WhiteBalanceMath.gains(whiteBalance, video.logType)
            val whiteBalanceActive = !WhiteBalanceMath.isIdentity(whiteBalanceGains)
            for (i in pixels.indices) {
                val pixel = pixels[i]
                val alpha = pixel ushr 24 and 0xFF
                val r = ((pixel shr 16) and 0xFF) / 255f
                val g = ((pixel shr 8) and 0xFF) / 255f
                val b = (pixel and 0xFF) / 255f
                if (hdrPreview) {
                    LookColorMath.fillHdrPreview(
                        r,
                        g,
                        b,
                        out,
                        video.logType,
                        if (whiteBalanceActive) whiteBalanceGains else null,
                    )
                } else if (whiteBalanceActive) {
                    LookColorMath.fillWhiteBalancedLog(r, g, b, out, video.logType, whiteBalanceGains)
                    lut!!.sample(out[0], out[1], out[2], out)
                } else {
                    lut!!.sample(r, g, b, out)
                }
                val rr = (out[0].coerceIn(0f, 1f) * 255f + 0.5f).toInt()
                val gg = (out[1].coerceIn(0f, 1f) * 255f + 0.5f).toInt()
                val bb = (out[2].coerceIn(0f, 1f) * 255f + 0.5f).toInt()
                pixels[i] = (alpha shl 24) or (rr shl 16) or (gg shl 8) or bb
            }
            bitmap.setPixels(pixels, 0, width, 0, 0, width, height)
            val note = if (hdrPreview) {
                "HDR 预览：内置 ${video.logType.label} → HLG 管线的 SDR 显示近似，不代表 HDR 成片的最终观感。"
            } else {
                "SDR 预览：套用 ${lut?.name.orEmpty()} 后的画面（约 ${"%.1f".format(timeUs / 1_000_000.0)} 秒处）。"
            }
            return PreviewResult(bitmap, note)
        } finally {
            runCatching { retriever.release() }
        }
    }

    private const val PREVIEW_MAX_SIDE = 1024
}
