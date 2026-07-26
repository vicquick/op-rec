package com.oprec.ui

import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract

/**
 * Open a take's folder in the system Files app (DocumentsUI). Shared storage is
 * exposed as documents under the external-storage provider, so a take dir maps to
 * the document id "primary:<relative path>".
 */
object FileOpener {
    private const val AUTHORITY = "com.android.externalstorage.documents"
    private const val DOCS_PKG = "com.android.documentsui"
    private const val DOCS_FILES_ACTIVITY = "com.android.documentsui.files.FilesActivity"

    /**
     * true if something handled the intent.
     *
     * An *implicit* ACTION_VIEW on a directory document throws
     * ActivityNotFoundException when it comes from an app, even though
     * DocumentsUI declares a filter for it (verified on this device: the same
     * intent launches fine from `am start` with an explicit component). So we
     * resolve the handler ourselves and target it directly, and only fall back to
     * the implicit form for ROMs where resolution differs.
     */
    fun openFolder(context: Context, absPath: String): Boolean {
        val rel = relativeToPrimary(absPath) ?: return false
        val docId = "primary:$rel"
        val candidates = listOf(
            // the folder itself…
            DocumentsContract.buildDocumentUri(AUTHORITY, docId),
            // …and as a tree, which some Files builds prefer
            DocumentsContract.buildTreeDocumentUri(AUTHORITY, docId),
        )
        for (uri in candidates) {
            val base = viewIntent(uri)
            // 1) whatever the system says can handle it, launched explicitly
            for (ri in runCatching { context.packageManager.queryIntentActivities(base, 0) }.getOrDefault(emptyList())) {
                val ai = ri.activityInfo ?: continue
                if (launch(context, viewIntent(uri).setComponent(ComponentName(ai.packageName, ai.name)))) return true
            }
            // 2) AOSP Files, named directly (package-visibility can hide it from the query)
            if (launch(context, viewIntent(uri).setComponent(ComponentName(DOCS_PKG, DOCS_FILES_ACTIVITY)))) return true
            // 3) plain implicit, for third-party file managers
            if (launch(context, base)) return true
        }
        return false
    }

    private fun viewIntent(uri: Uri) = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(uri, DocumentsContract.Document.MIME_TYPE_DIR)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    private fun launch(context: Context, intent: Intent): Boolean = try {
        context.startActivity(intent)
        true
    } catch (e: ActivityNotFoundException) {
        false
    } catch (e: Exception) {
        false
    }

    /** "/sdcard/OP-Rec/take_1" and "/storage/emulated/0/…" → "OP-Rec/take_1". */
    private fun relativeToPrimary(absPath: String): String? {
        val roots = listOf("/storage/emulated/0/", "/sdcard/", "/storage/self/primary/")
        for (r in roots) if (absPath.startsWith(r)) return absPath.removePrefix(r).trimEnd('/')
        return null
    }
}
