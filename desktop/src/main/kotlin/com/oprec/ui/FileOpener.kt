package com.oprec.ui

import java.io.File

/** Open a take's folder in the desktop file manager via xdg-open. */
object FileOpener {
    fun openFolder(absPath: String): Boolean {
        val dir = File(absPath)
        if (!dir.exists()) return false
        return try {
            ProcessBuilder("xdg-open", dir.absolutePath).start()
            true
        } catch (e: Exception) {
            false
        }
    }
}
