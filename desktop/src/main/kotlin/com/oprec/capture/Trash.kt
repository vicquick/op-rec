package com.oprec.capture

import java.io.File
import java.net.URI
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit

/** Moves files to the desktop's trash, from where the file manager can restore them. */
object Trash {
    /** False when it could not be moved; the file is then still in its place. */
    fun move(file: File): Boolean {
        if (!file.exists()) return true
        val gio = runCatching {
            ProcessBuilder("gio", "trash", "--", file.absolutePath)
                .redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD).start().waitFor() == 0
        }.getOrDefault(false)
        return (gio && !file.exists()) || toHomeTrash(file)
    }

    /** For systems without gio, following the freedesktop.org trash specification. */
    internal fun toHomeTrash(file: File): Boolean = runCatching {
        val data = System.getenv("XDG_DATA_HOME")?.takeIf { it.isNotBlank() } ?: (System.getProperty("user.home") + "/.local/share")
        val trash = File(data, "Trash")
        val files = File(trash, "files").apply { mkdirs() }
        val infos = File(trash, "info").apply { mkdirs() }
        var name = file.name
        var n = 2
        while (File(files, name).exists() || !File(infos, "$name.trashinfo").createNewFile()) name = "${file.name} ${n++}"
        val info = File(infos, "$name.trashinfo")
        val path = URI(null, null, file.absolutePath, null).rawPath
        info.writeText("[Trash Info]\nPath=$path\nDeletionDate=${LocalDateTime.now().truncatedTo(ChronoUnit.SECONDS)}\n")
        // a rename only: on another disk this fails, and the file stays where it is
        file.renameTo(File(files, name)).also { if (!it) info.delete() }
    }.getOrDefault(false)
}
