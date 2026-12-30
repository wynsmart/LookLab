package com.wynsmart.looklab.settings

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract

data class OutputDirectory(
    val customTreeUri: Uri? = null,
    val label: String = DEFAULT_LABEL,
) {
    val isCustom: Boolean get() = customTreeUri != null

    companion object {
        const val DEFAULT_LABEL = "DCIM/LookLab"
        const val DEFAULT_RELATIVE_PATH = DEFAULT_LABEL
    }
}

class OutputDirectorySettings(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun current(): OutputDirectory {
        val treeUri = prefs.getString(KEY_TREE_URI, null)?.let(Uri::parse) ?: return OutputDirectory()
        val label = prefs.getString(KEY_LABEL, null) ?: describeTree(treeUri)
        return OutputDirectory(treeUri, label)
    }

    fun setCustom(treeUri: Uri): OutputDirectory {
        val label = describeTree(treeUri)
        prefs.edit()
            .putString(KEY_TREE_URI, treeUri.toString())
            .putString(KEY_LABEL, label)
            .apply()
        return OutputDirectory(treeUri, label)
    }

    /** Returns the previously selected tree URI so the caller can release its permission. */
    fun reset(): Uri? {
        val old = prefs.getString(KEY_TREE_URI, null)?.let(Uri::parse)
        prefs.edit().remove(KEY_TREE_URI).remove(KEY_LABEL).apply()
        return old
    }

    companion object {
        private const val PREFS = "looklab_settings"
        private const val KEY_TREE_URI = "custom_output_tree_uri"
        private const val KEY_LABEL = "custom_output_label"

        /** Creates a readable path for a SAF tree URI, e.g. "内部存储/DCIM/MyFolder". */
        fun describeTree(treeUri: Uri): String {
            val documentId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull()
                ?: return "自定义文件夹"
            val separator = documentId.indexOf(':')
            val volume = if (separator >= 0) documentId.substring(0, separator) else ""
            val path = (if (separator >= 0) documentId.substring(separator + 1) else documentId)
                .trim('/')
            return when {
                volume.isEmpty() || volume == "primary" -> {
                    if (path.isEmpty()) "内部存储根目录" else "内部存储/$path"
                }
                path.isEmpty() -> volume
                else -> "$volume/$path"
            }
        }
    }
}
