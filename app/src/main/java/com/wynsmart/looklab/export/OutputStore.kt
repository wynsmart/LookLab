package com.wynsmart.looklab.export

import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.DocumentsContract
import com.wynsmart.looklab.settings.OutputDirectory
import com.wynsmart.looklab.settings.OutputDirectorySettings
import java.io.File
import java.util.Locale

data class PublishedOutput(
    val uri: Uri,
    val displayName: String,
    val locationLabel: String,
)

object OutputStore {
    private const val FOLDER = "LookLab"

    fun publish(
        context: Context,
        tempFile: File,
        videoName: String,
        lutName: String?,
        mode: ExportMode,
        creationTimeMs: Long?,
        customTreeUri: Uri?,
    ): PublishedOutput {
        val resolver = context.contentResolver
        val usedNames = when {
            customTreeUri != null -> existingTreeNames(context, customTreeUri)
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q -> existingMediaStoreNames(context)
            else -> existingFileNames(context)
        }
        val base = buildBaseName(videoName, lutName, mode)
        val displayName = uniqueName(base, ".mp4", usedNames)

        if (customTreeUri != null) {
            return publishToTree(context, tempFile, customTreeUri, displayName)
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, displayName)
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                put(MediaStore.Video.Media.RELATIVE_PATH, OutputDirectory.DEFAULT_RELATIVE_PATH)
                put(MediaStore.Video.Media.IS_PENDING, 1)
                creationTimeMs?.let { put(MediaStore.Video.Media.DATE_TAKEN, it) }
            }
            var uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
            if (uri == null) {
                values.remove(MediaStore.Video.Media.DATE_TAKEN)
                uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
            }
            val target = uri ?: throw ExportException("无法创建媒体库输出文件")
            try {
                resolver.openOutputStream(target)?.use { output ->
                    tempFile.inputStream().use { input -> input.copyTo(output, DEFAULT_BUFFER_SIZE) }
                } ?: throw ExportException("无法写入媒体库输出文件")
                val doneValues = ContentValues().apply {
                    put(MediaStore.Video.Media.IS_PENDING, 0)
                }
                resolver.update(target, doneValues, null, null)
            } catch (e: Exception) {
                runCatching { resolver.delete(target, null, null) }
                throw e
            }
            return PublishedOutput(target, displayName, OutputDirectory.DEFAULT_LABEL)
        }

        val directory = File(
            context.getExternalFilesDir(Environment.DIRECTORY_DCIM) ?: context.filesDir,
            FOLDER,
        ).apply { mkdirs() }
        val target = File(directory, displayName)
        tempFile.inputStream().use { input ->
            target.outputStream().use { output -> input.copyTo(output, DEFAULT_BUFFER_SIZE) }
        }
        MediaScannerConnection.scanFile(context, arrayOf(target.absolutePath), arrayOf("video/mp4"), null)
        return PublishedOutput(Uri.fromFile(target), displayName, target.parent.orEmpty())
    }

    private fun publishToTree(
        context: Context,
        tempFile: File,
        treeUri: Uri,
        displayName: String,
    ): PublishedOutput {
        val resolver = context.contentResolver
        val treeDocumentId = DocumentsContract.getTreeDocumentId(treeUri)
        val parentDocumentUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, treeDocumentId)
        val target = DocumentsContract.createDocument(
            resolver,
            parentDocumentUri,
            "video/mp4",
            displayName,
        ) ?: throw ExportException("无法在自定义目录创建输出文件")
        val actualName = runCatching {
            resolver.query(
                target,
                arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME),
                null,
                null,
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        }.getOrNull() ?: displayName
        try {
            resolver.openOutputStream(target)?.use { output ->
                tempFile.inputStream().use { input -> input.copyTo(output, DEFAULT_BUFFER_SIZE) }
            } ?: throw ExportException("无法写入自定义目录")
        } catch (e: Exception) {
            runCatching { DocumentsContract.deleteDocument(resolver, target) }
            throw e
        }
        return PublishedOutput(
            uri = target,
            displayName = actualName,
            locationLabel = OutputDirectorySettings.describeTree(treeUri),
        )
    }

    private fun buildBaseName(videoName: String, lutName: String?, mode: ExportMode): String {
        val base = videoName.substringBeforeLast('.', videoName)
            .replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_")
            .trim()
            .ifBlank { "video" }
            .take(64)
        val lutPart = if (mode == ExportMode.SDR && lutName != null) {
            "_" + lutName.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_").trim().take(40)
        } else {
            ""
        }
        return (base + lutPart + "_" + mode.label).take(120)
    }

    private fun uniqueName(base: String, extension: String, usedNames: Set<String>): String {
        var candidate = base + extension
        var index = 2
        while (candidate.lowercase(Locale.ROOT) in usedNames) {
            candidate = "$base (${index})$extension"
            index++
        }
        return candidate
    }

    private fun existingMediaStoreNames(context: Context): Set<String> {
        val names = HashSet<String>()
        runCatching {
            context.contentResolver.query(
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                arrayOf(MediaStore.Video.Media.DISPLAY_NAME),
                "${MediaStore.Video.Media.RELATIVE_PATH} LIKE ?",
                arrayOf("${OutputDirectory.DEFAULT_RELATIVE_PATH}%"),
                null,
            )?.use { cursor ->
                while (cursor.moveToNext()) {
                    cursor.getString(0)?.lowercase(Locale.ROOT)?.let { names.add(it) }
                }
            }
        }
        return names
    }

    private fun existingFileNames(context: Context): Set<String> {
        val directory = File(
            context.getExternalFilesDir(Environment.DIRECTORY_DCIM) ?: context.filesDir,
            FOLDER,
        )
        return directory.listFiles()?.map { it.name.lowercase(Locale.ROOT) }?.toSet() ?: emptySet()
    }

    private fun existingTreeNames(context: Context, treeUri: Uri): Set<String> {
        val names = HashSet<String>()
        runCatching {
            val treeDocumentId = DocumentsContract.getTreeDocumentId(treeUri)
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, treeDocumentId)
            context.contentResolver.query(
                childrenUri,
                arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME),
                null,
                null,
                null,
            )?.use { cursor ->
                while (cursor.moveToNext()) {
                    cursor.getString(0)?.lowercase(Locale.ROOT)?.let { names.add(it) }
                }
            }
        }
        return names
    }
}
