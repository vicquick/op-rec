package com.oprec.ui

import com.oprec.capture.Root
import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Share a take's rendered master via FileProvider (root-copy into app cache first). */
object Sharer {
    suspend fun share(context: Context, srcPath: String, fmt: String, name: String) {
        // its own folder, so the other app gets the real file name
        val dir = File(context.cacheDir, "share").apply { deleteRecursively(); mkdirs() }
        val cache = File(dir, srcPath.substringAfterLast('/'))
        val ok = withContext(Dispatchers.IO) {
            runCatching {
                Root.ok("cp ${Root.q(srcPath)} ${Root.q(cache.absolutePath)} && chmod 0644 ${Root.q(cache.absolutePath)}")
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
