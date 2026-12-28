package com.oprec.capture

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * take.json, next to the audio: what the app knows about a take. It travels with the folder, so a
 * take can be copied to another computer or phone. Takes from before 0.3 have none and still work.
 */
object TakeInfo {
    const val FILE = "take.json"

    fun read(dir: File): JSONObject? =
        runCatching { JSONObject(File(dir, FILE).readText()) }.getOrNull()

    @Synchronized
    fun update(dir: File, change: (JSONObject) -> Unit) {
        val info = read(dir) ?: JSONObject().put("app", "OP-Rec").put("id", dir.name)
        change(info)
        // written beside it first, so a crash never leaves half a file
        val tmp = File(dir, "$FILE.tmp")
        tmp.writeText(info.toString(2) + "\n")
        tmp.renameTo(File(dir, FILE))
    }

    fun masters(info: JSONObject): List<JSONObject> {
        val a = info.optJSONArray("masters") ?: return emptyList()
        return (0 until a.length()).mapNotNull { a.optJSONObject(it) }
    }

    fun setMasters(info: JSONObject, masters: List<JSONObject>) {
        info.put("masters", JSONArray(masters))
    }
}
