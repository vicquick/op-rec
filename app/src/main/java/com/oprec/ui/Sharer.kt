package com.oprec.ui

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Share a take's rendered master via FileProvider (root-copy into app cache first). */
object Sharer {
    suspend fun share(context: Context, takeDir: String, fmt: String, name: String) {
        val cache = File(context.cacheDir, "share.$fmt")
        val ok = withContext(Dispatchers.IO) {
            runCatching {
                ProcessBuilder("su", "-c", "cp '$takeDir/05_master.$fmt' '${cache.absolutePath}' && chmod 0644 '${cache.absolutePath}'")
                    .start().waitFor()
                cache.exists() && cache.length() > 0
            }.getOrDefault(false)
        }
        if (!ok) return
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", cache)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = if (fmt == "flac") "audio/flac" else "audio/mpeg"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(send, "share ${name.ifBlank { "master" }}").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        })
    }
}
