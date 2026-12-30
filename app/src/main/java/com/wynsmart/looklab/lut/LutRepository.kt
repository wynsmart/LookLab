package com.wynsmart.looklab.lut

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.wynsmart.looklab.media.LogType
import java.io.File

data class LutMeta(
    val fileName: String,
    val displayName: String,
    val size: Int,
    val inputLogType: LogType,
    val inputExplicit: Boolean,
) {
    /** Label shown in the UI; legacy unmarked files are treated as D-Log. */
    val inputLabel: String
        get() = if (!inputExplicit && inputLogType == LogType.D_LOG) "D-Log（未标注）" else inputLogType.label
}

/**
 * Infers the input Log type from a LUT display name. The official DJI files
 * include the input Log in their name. Files that do not declare a type keep
 * the v0.2 behavior and are used as D-Log LUTs, marked as unlabelled in the UI.
 */
internal fun inferLutInputType(name: String): Pair<LogType, Boolean> {
    val normalized = name.lowercase()
    return when {
        normalized.contains("d-log m") || normalized.contains("dlog m") ||
            normalized.contains("d-log-m") -> LogType.OTHER to true
        normalized.contains("d-log2") || normalized.contains("dlog2") ||
            normalized.contains("d-log 2") -> LogType.D_LOG2 to true
        normalized.contains("d-log") || normalized.contains("dlog") -> LogType.D_LOG to true
        else -> LogType.D_LOG to false
    }
}

class LutRepository(context: Context) {
    private val appContext = context.applicationContext
    private val directory = File(appContext.filesDir, "luts").apply { mkdirs() }
    private val prefs = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun list(): List<LutMeta> {
        return directory.listFiles()
            ?.filter { it.isFile && it.name.endsWith(".cube", ignoreCase = true) }
            ?.mapNotNull { file ->
                runCatching {
                    val (inputType, explicit) = inferLutInputType(file.name)
                    LutMeta(
                        fileName = file.name,
                        displayName = file.name.removeSuffix(".cube"),
                        size = readSize(file),
                        inputLogType = inputType,
                        inputExplicit = explicit,
                    )
                }.getOrNull()
            }
            ?.sortedBy { it.displayName.lowercase() }
            .orEmpty()
    }

    fun load(fileName: String): Lut3D {
        val file = File(directory, fileName)
        if (!file.isFile) throw LutParseException("LUT 文件不存在")
        return CubeLutParser.parse(file.name.removeSuffix(".cube"), file.readText(Charsets.UTF_8))
    }

    fun selectedFile(): String? {
        val name = prefs.getString(KEY_SELECTED, null) ?: return null
        return name.takeIf { File(directory, it).isFile }
    }

    fun select(fileName: String?) {
        prefs.edit().apply {
            if (fileName == null) remove(KEY_SELECTED) else putString(KEY_SELECTED, fileName)
        }.apply()
    }

    fun delete(fileName: String) {
        File(directory, fileName).delete()
        if (selectedFile() == null) prefs.edit().remove(KEY_SELECTED).apply()
    }

    /**
     * Reads a .cube from a content URI, validates it, and stores a private copy.
     * v0.3.0 accepts D-Log / D-Log2 -> Rec.709 SDR LUTs of size 33 or 65.
     */
    fun importFromUri(uri: Uri): LutMeta {
        val displayName = queryDisplayName(uri) ?: "look.cube"
        val normalized = displayName.lowercase()
        if (!normalized.endsWith(".cube")) {
            throw LutParseException("请选择 .cube 文件")
        }
        val (inputType, explicit) = inferLutInputType(normalized)
        if (inputType == LogType.OTHER) {
            throw LutParseException("暂不支持 D-Log M 的 LUT，目前支持 D-Log 与 D-Log2 → Rec.709 SDR")
        }
        val bytes = appContext.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            ?: throw LutParseException("无法读取 LUT 文件")
        if (bytes.size > MAX_LUT_BYTES) throw LutParseException("LUT 文件过大")
        val name = displayName.removeSuffix(".cube").removeSuffix(".CUBE").ifBlank { "look" }
        val safeFileName = sanitizeFileName(name) + ".cube"
        if (File(directory, safeFileName).exists()) {
            throw LutParseException("已存在同名 LUT「$name」，请先删除后再导入")
        }
        val lut = CubeLutParser.parse(name, bytes)
        if (lut.size != 33 && lut.size != 65) {
            throw LutParseException(
                "仅支持 33×33×33 或 65×65×65 的 3D LUT，当前为 ${lut.size}×${lut.size}×${lut.size}",
            )
        }
        val target = File(directory, safeFileName)
        val temp = File(directory, "$safeFileName.tmp")
        temp.writeBytes(bytes)
        if (!temp.renameTo(target)) {
            temp.delete()
            throw LutParseException("保存 LUT 失败")
        }
        return LutMeta(
            fileName = target.name,
            displayName = name,
            size = lut.size,
            inputLogType = inputType,
            inputExplicit = explicit,
        )
    }

    private fun queryDisplayName(uri: Uri): String? {
        var result: String? = null
        appContext.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (index >= 0) result = cursor.getString(index)
                }
            }
        return result ?: uri.lastPathSegment?.substringAfterLast('/')
    }

    private fun readSize(file: File): Int {
        file.bufferedReader().use { reader ->
            var lines = 0
            while (lines++ < 200) {
                val line = reader.readLine() ?: break
                val trimmed = line.substringBefore('#').trim()
                if (trimmed.startsWith("LUT_3D_SIZE", ignoreCase = true)) {
                    return trimmed.split(Regex("\\s+")).getOrNull(1)?.toIntOrNull()
                        ?: throw LutParseException("LUT_3D_SIZE 格式错误")
                }
                if (trimmed.startsWith("LUT_1D_SIZE", ignoreCase = true)) {
                    throw LutParseException("不支持 1D LUT")
                }
            }
        }
        throw LutParseException("缺少 LUT_3D_SIZE")
    }

    private fun sanitizeFileName(name: String): String {
        val cleaned = name.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_").trim()
        return cleaned.ifBlank { "look" }.take(80)
    }

    private companion object {
        const val PREFS = "looklab_luts"
        const val KEY_SELECTED = "selected_lut"
        const val MAX_LUT_BYTES = 16 * 1024 * 1024
    }
}
