package com.wynsmart.looklab.media

import android.content.Context
import android.net.Uri
import android.system.Os
import android.system.OsConstants
import java.io.File
import java.io.FileDescriptor
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlin.math.roundToInt

internal data class Mp4TrackInfo(
    val handler: String,
    val codec: String?,
    val creationTimeSeconds: Long?,
    val modificationTimeSeconds: Long?,
    val matrix: ByteArray,
    val timescale: Long,
    val duration: Long,
    val sampleSizeSum: Long,
    val sampleCount: Long,
    val displayWidth: Double,
    val displayHeight: Double,
    val metadataBoxes: List<ByteArray>,
) {
    val bitrate: Long?
        get() {
            if (duration <= 0L || timescale <= 0L) return null
            return (sampleSizeSum * 8L * timescale / duration).takeIf { it > 0 }
        }
}

internal data class Mp4Metadata(
    val movieCreationTimeSeconds: Long?,
    val movieModificationTimeSeconds: Long?,
    val colorGamma: String?,
    val whiteBalanceKelvin: Int?,
    val whiteBalanceTintCc: Int?,
    val tracks: List<Mp4TrackInfo>,
    val primaryVideo: Mp4TrackInfo?,
    val primaryAudio: Mp4TrackInfo?,
    val moovMetadataBoxes: List<ByteArray>,
    val topLevelMetadataBoxes: List<ByteArray>,
) {
    val creationTimeMillis: Long?
        get() = movieCreationTimeSeconds?.let { seconds ->
            if (seconds <= 0L) null else (seconds - MP4_EPOCH_OFFSET_SECONDS) * 1000L
        }
}

private const val MP4_EPOCH_OFFSET_SECONDS = 2_082_844_800L

internal class RandomAccessSource(
    private val fd: FileDescriptor,
    val size: Long,
) {
    fun read(offset: Long, length: Int): ByteArray {
        val buffer = ByteArray(length)
        var read = 0
        while (read < length) {
            val n = Os.pread(fd, buffer, read, length - read, offset + read)
            if (n <= 0) break
            read += n
        }
        if (read != length) throw IllegalStateException("MP4 读取不完整")
        return buffer
    }
}

internal object Mp4MetadataReader {
    fun readFromUri(context: Context, uri: Uri): Mp4Metadata? {
        return runCatching {
            context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                if (pfd.statSize < 8L) return@use null
                read(RandomAccessSource(pfd.fileDescriptor, pfd.statSize))
            }
        }.getOrNull()
    }

    fun readFromFile(file: File): Mp4Metadata? {
        return runCatching {
            FileInputStream(file).use { stream ->
                read(RandomAccessSource(stream.fd, file.length()))
            }
        }.getOrNull()
    }

    internal fun read(source: RandomAccessSource): Mp4Metadata? {
        if (source.size < 8L) return null
        val topLevel = ArrayList<ByteArray>()
        var moovBytes: ByteArray? = null
        var position = 0L
        while (position + 8L <= source.size) {
            val header = readBoxHeader(source, position) ?: break
            val boxSize = header.size
            if (boxSize < 8L || boxSize > source.size - position) break
            when (header.type) {
                "moov" -> {
                    if (boxSize > 256L * 1024 * 1024) return null
                    moovBytes = source.read(position, boxSize.toInt())
                }
                "meta", "uuid", "udta" -> {
                    if (boxSize <= 64L * 1024 * 1024) {
                        topLevel.add(source.read(position, boxSize.toInt()))
                    }
                }
            }
            position += boxSize
        }
        val moov = moovBytes ?: return null
        return parse(moov, topLevel)
    }

    private fun parse(moov: ByteArray, topLevel: List<ByteArray>): Mp4Metadata? {
        if (moov.size < 16 || moov.readType(4) != "moov") return null
        val children = parseBoxes(moov, 8, moov.size)
        var movieCreation: Long? = null
        var movieModification: Long? = null
        val tracks = ArrayList<Mp4TrackInfo>()
        val moovMetadata = ArrayList<ByteArray>()
        for (box in children) {
            when (box.type) {
                "mvhd" -> {
                    val times = readMovieHeaderTimes(moov, box)
                    movieCreation = times.first
                    movieModification = times.second
                }
                "trak" -> parseTrack(moov, box)?.let { tracks.add(it) }
                "udta", "meta", "uuid" -> moovMetadata.add(moov.copyOfRange(box.offset, box.offset + box.size))
            }
        }

        var colorGamma: String? = null
        var whiteBalanceKelvin: Int? = null
        var whiteBalanceTintCc: Int? = null
        for (container in topLevel + moovMetadata) {
            for (meta in metadataLeafBoxes(container)) {
                colorGamma = colorGamma ?: readMetaString(meta, COLOR_GAMMA_KEY)
                whiteBalanceKelvin = whiteBalanceKelvin ?: readMetaInt(meta, WHITE_BALANCE_KELVIN_KEY)
                whiteBalanceTintCc = whiteBalanceTintCc ?: readMetaInt(meta, WHITE_BALANCE_TINT_CC_KEY)
            }
        }

        val primaryVideo = tracks
            .filter { it.handler == "vide" && it.codec in VIDEO_CODECS }
            .maxByOrNull { it.displayWidth * it.displayHeight }
            ?: tracks.filter { it.handler == "vide" && it.codec !in IMAGE_CODECS }
                .maxByOrNull { it.displayWidth * it.displayHeight }
        val primaryAudio = tracks.firstOrNull { it.handler == "soun" }
        return Mp4Metadata(
            movieCreationTimeSeconds = movieCreation,
            movieModificationTimeSeconds = movieModification,
            colorGamma = colorGamma,
            whiteBalanceKelvin = whiteBalanceKelvin,
            whiteBalanceTintCc = whiteBalanceTintCc,
            tracks = tracks,
            primaryVideo = primaryVideo,
            primaryAudio = primaryAudio,
            moovMetadataBoxes = moovMetadata,
            topLevelMetadataBoxes = topLevel,
        )
    }

    private fun parseTrack(moov: ByteArray, trak: RawBox): Mp4TrackInfo? {
        val trakChildren = parseBoxes(moov, trak.offset + trak.headerSize, trak.offset + trak.size)
        val tkhd = trakChildren.firstOrNull { it.type == "tkhd" } ?: return null
        val mdia = trakChildren.firstOrNull { it.type == "mdia" } ?: return null
        val tkhdInfo = readTrackHeader(moov, tkhd)
        val mdiaChildren = parseBoxes(moov, mdia.offset + mdia.headerSize, mdia.offset + mdia.size)
        val hdlr = mdiaChildren.firstOrNull { it.type == "hdlr" }
        val handler = hdlr?.let { moov.readType(it.offset + 16) } ?: "????"
        val mdhd = mdiaChildren.firstOrNull { it.type == "mdhd" }?.let { readMediaHeader(moov, it) }
        val minf = mdiaChildren.firstOrNull { it.type == "minf" }
        val stbl = minf?.let { minfBox ->
            parseBoxes(moov, minfBox.offset + minfBox.headerSize, minfBox.offset + minfBox.size)
                .firstOrNull { it.type == "stbl" }
        }
        val stsd = stbl?.let { stblBox ->
            parseBoxes(moov, stblBox.offset + stblBox.headerSize, stblBox.offset + stblBox.size)
                .firstOrNull { it.type == "stsd" }
        }
        val codec = stsd?.let { box ->
            if (box.size >= 24) moov.readType(box.offset + 20) else null
        }
        val stsz = stbl?.let { stblBox ->
            parseBoxes(moov, stblBox.offset + stblBox.headerSize, stblBox.offset + stblBox.size)
                .firstOrNull { it.type == "stsz" }
        }
        val sampleTable = stsz?.let { readSampleTable(moov, it) }
        val sampleSizeSum = sampleTable?.first ?: 0L
        val sampleCount = sampleTable?.second ?: 0L
        val metadata = trakChildren
            .filter { it.type == "udta" || it.type == "meta" || it.type == "uuid" }
            .map { moov.copyOfRange(it.offset, it.offset + it.size) }
        return Mp4TrackInfo(
            handler = handler,
            codec = codec?.trim(),
            creationTimeSeconds = tkhdInfo.creation,
            modificationTimeSeconds = tkhdInfo.modification,
            matrix = tkhdInfo.matrix,
            timescale = mdhd?.timescale ?: 0L,
            duration = mdhd?.duration ?: 0L,
            sampleSizeSum = sampleSizeSum,
            sampleCount = sampleCount,
            displayWidth = tkhdInfo.displayWidth,
            displayHeight = tkhdInfo.displayHeight,
            metadataBoxes = metadata,
        )
    }

    private fun readSampleTable(bytes: ByteArray, box: RawBox): Pair<Long, Long> {
        val data = box.offset + box.headerSize
        val fixedSize = bytes.u32(data + 4)
        val count = bytes.u32(data + 8)
        if (fixedSize != 0L) return (fixedSize * count) to count
        var sum = 0L
        var cursor = data + 12
        var i = 0L
        val maxCount = minOf(count, ((box.offset + box.size - cursor) / 4).toLong())
        while (i < maxCount) {
            sum += bytes.u32(cursor)
            cursor += 4
            i++
        }
        return sum to maxCount
    }

    private fun readBoxHeader(source: RandomAccessSource, position: Long): BoxHeader? {
        if (position + 8L > source.size) return null
        val head = source.read(position, 8)
        var size = head.u32(0)
        val type = head.readType(4)
        var headerSize = 8
        if (size == 1L) {
            if (position + 16L > source.size) return null
            size = source.read(position + 8, 8).u64(0)
            headerSize = 16
        } else if (size == 0L) {
            size = source.size - position
        }
        if (size < 8L || size > source.size - position) return null
        return BoxHeader(type, size, headerSize)
    }
}

internal data class BoxHeader(val type: String, val size: Long, val headerSize: Int)
internal data class RawBox(val type: String, val offset: Int, val size: Int, val headerSize: Int)
internal data class TrackHeaderInfo(
    val creation: Long?,
    val modification: Long?,
    val matrix: ByteArray,
    val displayWidth: Double,
    val displayHeight: Double,
)
internal data class MediaHeaderInfo(val timescale: Long, val duration: Long)

internal fun ByteArray.readType(offset: Int): String = String(this, offset, 4, Charsets.ISO_8859_1)
internal fun ByteArray.u32(offset: Int): Long {
    return ((this[offset].toLong() and 0xFF) shl 24) or
        ((this[offset + 1].toLong() and 0xFF) shl 16) or
        ((this[offset + 2].toLong() and 0xFF) shl 8) or
        (this[offset + 3].toLong() and 0xFF)
}
internal fun ByteArray.u64(offset: Int): Long {
    return (u32(offset) shl 32) or u32(offset + 4)
}
private fun ByteArray.putU32(offset: Int, value: Long) {
    this[offset] = (value ushr 24).toByte()
    this[offset + 1] = (value ushr 16).toByte()
    this[offset + 2] = (value ushr 8).toByte()
    this[offset + 3] = value.toByte()
}
private fun ByteArray.putU64(offset: Int, value: Long) {
    putU32(offset, value ushr 32)
    putU32(offset + 4, value)
}

internal fun parseBoxes(bytes: ByteArray, start: Int, end: Int): List<RawBox> {
    val boxes = ArrayList<RawBox>()
    var offset = start
    while (offset + 8 <= end) {
        var size = bytes.u32(offset).toInt()
        var headerSize = 8
        if (size == 1) {
            if (offset + 16 > end) break
            size = bytes.u64(offset + 8).toInt()
            headerSize = 16
        } else if (size == 0) {
            size = end - offset
        }
        if (size < 8 || offset + size > end) break
        val type = bytes.readType(offset + 4)
        boxes.add(RawBox(type, offset, size, headerSize))
        offset += size
    }
    return boxes
}

internal fun readMovieHeaderTimes(bytes: ByteArray, box: RawBox): Pair<Long?, Long?> {
    val data = box.offset + box.headerSize
    val version = bytes[data].toInt() and 0xFF
    return if (version == 1) {
        bytes.u64(data + 4) to bytes.u64(data + 12)
    } else {
        bytes.u32(data + 4) to bytes.u32(data + 8)
    }
}

internal fun readTrackHeader(bytes: ByteArray, box: RawBox): TrackHeaderInfo {
    val data = box.offset + box.headerSize
    val version = bytes[data].toInt() and 0xFF
    val creation: Long?
    val modification: Long?
    val matrixOffset: Int
    val widthOffset: Int
    if (version == 1) {
        creation = bytes.u64(data + 4)
        modification = bytes.u64(data + 12)
        matrixOffset = data + 52
        widthOffset = data + 88
    } else {
        creation = bytes.u32(data + 4)
        modification = bytes.u32(data + 8)
        matrixOffset = data + 40
        widthOffset = data + 76
    }
    val matrix = bytes.copyOfRange(matrixOffset, matrixOffset + 36)
    val width = bytes.u32(widthOffset) / 65536.0
    val height = bytes.u32(widthOffset + 4) / 65536.0
    return TrackHeaderInfo(creation, modification, matrix, width, height)
}

internal fun readMediaHeader(bytes: ByteArray, box: RawBox): MediaHeaderInfo {
    val data = box.offset + box.headerSize
    val version = bytes[data].toInt() and 0xFF
    return if (version == 1) {
        MediaHeaderInfo(bytes.u32(data + 20), bytes.u64(data + 24))
    } else {
        MediaHeaderInfo(bytes.u32(data + 12), bytes.u32(data + 16))
    }
}

private data class MdtaItem(val keyIndex: Int, val offset: Int, val size: Int)

private fun metaChildrenStart(meta: ByteArray): Int {
    // QuickTime top-level mdta 'meta' boxes are plain containers; ISO 'meta'
    // boxes (inside udta) carry a full-box version/flags field first.
    return if (meta.size >= 12 && meta.u32(8) == 0L) 12 else 8
}

private fun metadataLeafBoxes(container: ByteArray): List<ByteArray> {
    return when (container.readType(4)) {
        "meta" -> listOf(container)
        "udta" -> parseBoxes(container, 8, container.size)
            .filter { it.type == "meta" }
            .map { container.copyOfRange(it.offset, it.offset + it.size) }
        else -> emptyList()
    }
}

private fun readMetaString(meta: ByteArray, key: String): String? {
    val start = metaChildrenStart(meta)
    val children = parseBoxes(meta, start, meta.size)
    val keysBox = children.firstOrNull { it.type == "keys" } ?: return null
    val ilstBox = children.firstOrNull { it.type == "ilst" } ?: return null
    val keys = readMdtaKeys(meta, keysBox)
    val index = keys.indexOf(key) + 1
    if (index == 0) return null
    val items = readMdtaItems(meta, ilstBox)
    val item = items.firstOrNull { it.keyIndex == index } ?: return null
    val dataBox = parseBoxes(meta, item.offset + 8, item.offset + item.size)
        .firstOrNull { it.type == "data" } ?: return null
    return String(meta, dataBox.offset + dataBox.headerSize + 8, dataBox.size - dataBox.headerSize - 8, Charsets.UTF_8)
}

private fun readMetaInt(meta: ByteArray, key: String): Int? {
    val raw = readMetaString(meta, key)?.trim() ?: return null
    return raw.toIntOrNull() ?: raw.toDoubleOrNull()?.roundToInt()
}

private fun readMdtaKeys(bytes: ByteArray, box: RawBox): List<String> {
    val data = box.offset + box.headerSize
    val count = bytes.u32(data + 4).toInt().coerceAtLeast(0)
    var cursor = data + 8
    val keys = ArrayList<String>(count)
    for (i in 0 until count) {
        if (cursor + 8 > box.offset + box.size) break
        val length = bytes.u32(cursor).toInt()
        if (length < 8 || cursor + length > box.offset + box.size) break
        keys.add(String(bytes, cursor + 8, length - 8, Charsets.UTF_8))
        cursor += length
    }
    return keys
}

private fun readMdtaItems(bytes: ByteArray, ilst: RawBox): List<MdtaItem> {
    val items = ArrayList<MdtaItem>()
    var cursor = ilst.offset + ilst.headerSize
    val end = ilst.offset + ilst.size
    while (cursor + 8 <= end) {
        val size = bytes.u32(cursor).toInt()
        if (size < 8 || cursor + size > end) break
        val keyIndex = bytes.u32(cursor + 4).toInt()
        items.add(MdtaItem(keyIndex, cursor, size))
        cursor += size
    }
    return items
}

internal fun updateMetaColorGamma(meta: ByteArray, newValue: String): ByteArray =
    updateMetaTags(meta, mapOf(COLOR_GAMMA_KEY to newValue))

/**
 * Updates or removes mdta string items by key. A null value removes the item
 * from ilst; keys that are not present are left untouched. Removing an item
 * leaves its key declaration in the keys box, which is valid for mdta.
 */
internal fun updateMetaTags(meta: ByteArray, updates: Map<String, String?>): ByteArray {
    if (updates.isEmpty()) return meta
    val start = metaChildrenStart(meta)
    val children = parseBoxes(meta, start, meta.size)
    val keysBox = children.firstOrNull { it.type == "keys" } ?: return meta
    val ilstBox = children.firstOrNull { it.type == "ilst" } ?: return meta
    val keys = readMdtaKeys(meta, keysBox)
    val keyByIndex = keys.withIndex().associate { (index, key) -> index + 1 to key }
    val items = readMdtaItems(meta, ilstBox)

    val newItems = ArrayList<ByteArray>()
    for (item in items) {
        val original = meta.copyOfRange(item.offset, item.offset + item.size)
        val key = keyByIndex[item.keyIndex]
        if (key == null || !updates.containsKey(key)) {
            newItems.add(original)
            continue
        }
        val newValue = updates[key] ?: continue
        val childrenStart = item.offset + 8
        val itemChildren = parseBoxes(meta, childrenStart, item.offset + item.size)
        val rebuiltChildren = ArrayList<ByteArray>()
        var replaced = false
        for (child in itemChildren) {
            if (child.type == "data") {
                replaced = true
                val dataTypeAndLocale = meta.copyOfRange(child.offset + 8, child.offset + 16)
                val value = newValue.toByteArray(Charsets.UTF_8)
                rebuiltChildren.add(buildBox("data", dataTypeAndLocale + value))
            } else {
                rebuiltChildren.add(meta.copyOfRange(child.offset, child.offset + child.size))
            }
        }
        if (!replaced) {
            val originalData = parseBoxes(meta, childrenStart, item.offset + item.size)
                .firstOrNull { it.type == "data" }
                ?: return meta
            val dataTypeAndLocale = meta.copyOfRange(originalData.offset + 8, originalData.offset + 16)
            rebuiltChildren.add(buildBox("data", dataTypeAndLocale + newValue.toByteArray(Charsets.UTF_8)))
        }
        val itemPayload = rebuiltChildren.fold(ByteArray(0)) { acc, child -> acc + child }
        val rebuiltItem = ByteArray(8 + itemPayload.size)
        rebuiltItem.putU32(0, rebuiltItem.size.toLong())
        rebuiltItem[4] = (item.keyIndex ushr 24).toByte()
        rebuiltItem[5] = (item.keyIndex ushr 16).toByte()
        rebuiltItem[6] = (item.keyIndex ushr 8).toByte()
        rebuiltItem[7] = item.keyIndex.toByte()
        itemPayload.copyInto(rebuiltItem, 8)
        newItems.add(rebuiltItem)
    }

    val newIlst = buildBox("ilst", newItems.fold(ByteArray(0)) { acc, item -> acc + item })
    val newChildren = children.map { child ->
        if (child.type == "ilst") newIlst else meta.copyOfRange(child.offset, child.offset + child.size)
    }.fold(ByteArray(0)) { acc, child -> acc + child }
    val prefix = meta.copyOfRange(0, start)
    val body = prefix + newChildren
    body.putU32(0, body.size.toLong())
    return body
}

/**
 * Applies mdta updates to a direct meta box or to meta boxes nested inside a
 * udta container (QuickTime-style metadata). Other boxes are returned as-is.
 */
internal fun updateMetaContainers(container: ByteArray, updates: Map<String, String?>): ByteArray {
    return when (container.readType(4)) {
        "meta" -> updateMetaTags(container, updates)
        "udta" -> {
            val children = parseBoxes(container, 8, container.size)
            if (children.none { it.type == "meta" }) {
                container
            } else {
                val parts = children.map { child ->
                    val raw = container.copyOfRange(child.offset, child.offset + child.size)
                    if (child.type == "meta") updateMetaTags(raw, updates) else raw
                }
                buildBox("udta", parts.fold(ByteArray(0)) { acc, part -> acc + part })
            }
        }
        else -> container
    }
}

private fun buildBox(type: String, payload: ByteArray): ByteArray {
    val result = ByteArray(8 + payload.size)
    result.putU32(0, result.size.toLong())
    type.toByteArray(Charsets.ISO_8859_1).copyInto(result, 4)
    payload.copyInto(result, 8)
    return result
}

internal object Mp4MetadataPatcher {
    /**
     * Rewrites a MediaMuxer output file in place: adds the source file's
     * movie/track timestamps and rotation matrices, source udta/iTunes metadata,
     * and a modified copy of the source's mdta metadata (ColorGammaSxS is
     * updated to the output color space).
     */
    fun patch(
        outputFile: File,
        source: Mp4Metadata?,
        colorGammaValue: String,
        whiteBalanceKelvin: Int? = null,
        whiteBalanceTintCc: Int? = null,
        removeWhiteBalance: Boolean = false,
    ) {
        if (source == null) return
        val tagUpdates = LinkedHashMap<String, String?>()
        tagUpdates[COLOR_GAMMA_KEY] = colorGammaValue
        if (removeWhiteBalance) {
            tagUpdates[WHITE_BALANCE_KELVIN_KEY] = null
            tagUpdates[WHITE_BALANCE_TINT_CC_KEY] = null
        } else {
            whiteBalanceKelvin?.let { tagUpdates[WHITE_BALANCE_KELVIN_KEY] = it.toString() }
            whiteBalanceTintCc?.let { tagUpdates[WHITE_BALANCE_TINT_CC_KEY] = it.toString() }
        }
        val temp = File(outputFile.parentFile, ".${outputFile.name}.meta.tmp")
        var input: RandomAccessFile? = null
        try {
            input = RandomAccessFile(outputFile, "r")
            val boxes = readFileBoxes(input)
            val moovBox = boxes.firstOrNull { it.type == "moov" }
                ?: throw IllegalStateException("输出文件缺少 moov")
            val moovBytes = ByteArray(moovBox.size.toInt())
            input.seek(moovBox.offset)
            input.readFully(moovBytes)
            val patchedMoov = patchMoov(moovBytes, source, tagUpdates)
            // MediaMuxer on recent Android writes moov before mdat. We always
            // move moov to the end while patching; chunks in mdat then move
            // earlier by the size of every removed box that preceded it.
            val firstMdat = boxes.filter { it.type == "mdat" }.minOfOrNull { it.offset }
            val removedBeforeMdat = if (firstMdat != null) {
                boxes.filter {
                    (it.type == "moov" || it.type == "meta") && it.offset < firstMdat
                }.sumOf { it.size }
            } else {
                0L
            }
            if (removedBeforeMdat > 0L) {
                shiftChunkOffsets(patchedMoov, -removedBeforeMdat)
            }

            FileOutputStream(temp).use { output ->
                for (box in boxes) {
                    if (box.type == "moov" || box.type == "meta") continue
                    copyRange(input, box, output)
                }
                output.write(patchedMoov)
                for (box in source.topLevelMetadataBoxes) {
                    output.write(updateMetaContainers(box, tagUpdates))
                }
            }
            input.close()
            input = null
            Files.move(
                temp.toPath(),
                outputFile.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE,
            )
        } finally {
            input?.close()
            if (temp.exists()) temp.delete()
        }
    }

    private fun patchMoov(moov: ByteArray, source: Mp4Metadata, tagUpdates: Map<String, String?>): ByteArray {
        val children = parseBoxes(moov, 8, moov.size)
        val parts = ArrayList<ByteArray>()
        for (box in children) {
            val raw = moov.copyOfRange(box.offset, box.offset + box.size)
            when (box.type) {
                "mvhd" -> parts.add(patchMovieHeader(raw, source))
                "trak" -> parts.add(patchTrack(raw, source))
                "udta", "meta", "uuid" -> Unit
                else -> parts.add(raw)
            }
        }
        for (box in source.moovMetadataBoxes) {
            parts.add(updateMetaContainers(box, tagUpdates))
        }
        return buildBox("moov", parts.fold(ByteArray(0)) { acc, part -> acc + part })
    }

    private fun patchMovieHeader(mvhd: ByteArray, source: Mp4Metadata): ByteArray {
        val result = mvhd.copyOf()
        val version = result[8].toInt() and 0xFF
        if (version == 1) {
            source.movieCreationTimeSeconds?.let { result.putU64(12, it) }
            source.movieModificationTimeSeconds?.let { result.putU64(20, it) }
        } else {
            source.movieCreationTimeSeconds?.takeIf { it <= 0xFFFFFFFFL }?.let { result.putU32(12, it) }
            source.movieModificationTimeSeconds?.takeIf { it <= 0xFFFFFFFFL }?.let { result.putU32(16, it) }
        }
        return result
    }

    private fun patchTrack(trak: ByteArray, source: Mp4Metadata): ByteArray {
        val children = parseBoxes(trak, 8, trak.size)
        val mdia = children.firstOrNull { it.type == "mdia" }
        val handler = mdia?.let { findHandler(trak, it) }
        val sourceTrack = when (handler) {
            "vide" -> source.primaryVideo
            "soun" -> source.primaryAudio
            else -> null
        }
        val parts = ArrayList<ByteArray>()
        for (box in children) {
            val raw = trak.copyOfRange(box.offset, box.offset + box.size)
            when (box.type) {
                "tkhd" -> parts.add(if (sourceTrack != null) patchTrackHeader(raw, sourceTrack) else raw)
                "mdia" -> parts.add(if (sourceTrack != null) patchMdia(raw, sourceTrack) else raw)
                "udta", "meta", "uuid" -> Unit
                else -> parts.add(raw)
            }
        }
        sourceTrack?.metadataBoxes?.forEach { parts.add(it) }
        return buildBox("trak", parts.fold(ByteArray(0)) { acc, part -> acc + part })
    }

    private fun findHandler(trak: ByteArray, mdia: RawBox): String? {
        val mdiaChildren = parseBoxes(trak, mdia.offset + mdia.headerSize, mdia.offset + mdia.size)
        val hdlr = mdiaChildren.firstOrNull { it.type == "hdlr" } ?: return null
        return trak.readType(hdlr.offset + 16)
    }

    private fun patchMdia(mdia: ByteArray, sourceTrack: Mp4TrackInfo): ByteArray {
        val children = parseBoxes(mdia, 8, mdia.size)
        val parts = ArrayList<ByteArray>()
        for (box in children) {
            val raw = mdia.copyOfRange(box.offset, box.offset + box.size)
            if (box.type == "mdhd") {
                val patched = raw.copyOf()
                val version = patched[8].toInt() and 0xFF
                val data = 8
                val creationOffset = data + 4
                val modificationOffset = if (version == 1) data + 12 else data + 8
                if (version == 1) {
                    sourceTrack.creationTimeSeconds?.let { patched.putU64(creationOffset, it) }
                    sourceTrack.modificationTimeSeconds?.let { patched.putU64(modificationOffset, it) }
                } else {
                    sourceTrack.creationTimeSeconds?.takeIf { it <= 0xFFFFFFFFL }
                        ?.let { patched.putU32(creationOffset, it) }
                    sourceTrack.modificationTimeSeconds?.takeIf { it <= 0xFFFFFFFFL }
                        ?.let { patched.putU32(modificationOffset, it) }
                }
                parts.add(patched)
            } else {
                parts.add(raw)
            }
        }
        return buildBox("mdia", parts.fold(ByteArray(0)) { acc, part -> acc + part })
    }

    private fun patchTrackHeader(tkhd: ByteArray, sourceTrack: Mp4TrackInfo): ByteArray {
        val result = tkhd.copyOf()
        val version = result[8].toInt() and 0xFF
        if (version == 1) {
            sourceTrack.creationTimeSeconds?.let { result.putU64(12, it) }
            sourceTrack.modificationTimeSeconds?.let { result.putU64(20, it) }
            sourceTrack.matrix.copyInto(result, 60, 0, 36)
        } else {
            sourceTrack.creationTimeSeconds?.takeIf { it <= 0xFFFFFFFFL }?.let { result.putU32(12, it) }
            sourceTrack.modificationTimeSeconds?.takeIf { it <= 0xFFFFFFFFL }?.let { result.putU32(16, it) }
            sourceTrack.matrix.copyInto(result, 48, 0, 36)
        }
        return result
    }

    private data class FileBox(val type: String, val offset: Long, val size: Long, val headerSize: Int)

    private fun shiftChunkOffsets(moov: ByteArray, delta: Long) {
        fun visit(start: Int, end: Int) {
            var offset = start
            while (offset + 8 <= end) {
                var size = moov.u32(offset).toInt()
                var headerSize = 8
                if (size == 1) {
                    if (offset + 16 > end) return
                    size = moov.u64(offset + 8).toInt()
                    headerSize = 16
                } else if (size == 0) {
                    size = end - offset
                }
                if (size < 8 || offset + size > end) return
                val type = moov.readType(offset + 4)
                when (type) {
                    "moov", "trak", "mdia", "minf", "stbl" -> visit(offset + headerSize, offset + size)
                    "stco" -> {
                        val data = offset + headerSize
                        val count = moov.u32(data + 4).toInt()
                        var entry = data + 8
                        repeat(count) {
                            if (entry + 4 > offset + size) return@repeat
                            val shifted = moov.u32(entry) + delta
                            if (shifted < 0L) throw IllegalStateException("chunk offset 计算错误")
                            moov.putU32(entry, shifted)
                            entry += 4
                        }
                    }
                    "co64" -> {
                        val data = offset + headerSize
                        val count = moov.u32(data + 4).toInt()
                        var entry = data + 8
                        repeat(count) {
                            if (entry + 8 > offset + size) return@repeat
                            val shifted = moov.u64(entry) + delta
                            if (shifted < 0L) throw IllegalStateException("chunk offset 计算错误")
                            moov.putU64(entry, shifted)
                            entry += 8
                        }
                    }
                }
                offset += size
            }
        }
        visit(8, moov.size)
    }

    private fun readFileBoxes(input: RandomAccessFile): List<FileBox> {
        val result = ArrayList<FileBox>()
        var position = 0L
        val length = input.length()
        val header = ByteArray(16)
        while (position + 8 <= length) {
            input.seek(position)
            input.readFully(header, 0, 8)
            var size = header.copyOfRange(0, 8).u32(0)
            val type = header.copyOfRange(0, 8).readType(4)
            var headerSize = 8
            if (size == 1L) {
                input.readFully(header, 8, 8)
                size = header.copyOfRange(8, 16).u64(0)
                headerSize = 16
            } else if (size == 0L) {
                size = length - position
            }
            if (size < 8 || size > length - position) break
            result.add(FileBox(type, position, size, headerSize))
            position += size
        }
        return result
    }

    private fun copyRange(input: RandomAccessFile, box: FileBox, output: FileOutputStream) {
        input.seek(box.offset)
        val buffer = ByteArray(1 shl 20)
        var remaining = box.size
        while (remaining > 0) {
            val wanted = minOf(buffer.size.toLong(), remaining).toInt()
            val read = input.read(buffer, 0, wanted)
            if (read <= 0) break
            output.write(buffer, 0, read)
            remaining -= read
        }
    }
}

internal val VIDEO_CODECS = setOf("hvc1", "hev1", "avc1", "avc3", "vp09", "av01", "mp4v")
internal val IMAGE_CODECS = setOf("mjpa", "mjpb", "jpeg", "png", "raw")
internal const val COLOR_GAMMA_KEY = "com.dji.camera.ColorGammaSxS"
internal const val WHITE_BALANCE_KELVIN_KEY = "com.dji.camera.WhiteBalanceKelvin"
internal const val WHITE_BALANCE_TINT_CC_KEY = "com.dji.camera.WhiteBalanceTintCc"
