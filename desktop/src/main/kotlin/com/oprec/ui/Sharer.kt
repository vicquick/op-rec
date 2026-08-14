package com.oprec.ui

import java.awt.Toolkit
import java.awt.datatransfer.StringSelection

/** Desktop "share": no share-sheet, so copy the rendered master's absolute path
 *  to the system clipboard instead. */
object Sharer {
    suspend fun share(srcPath: String, fmt: String, name: String) {
        val selection = StringSelection(srcPath)
        Toolkit.getDefaultToolkit().systemClipboard.setContents(selection, selection)
    }
}
