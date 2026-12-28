package com.oprec.capture

import org.json.JSONArray
import org.json.JSONObject

/**
 * take.json, next to the audio: what the app knows about a take. It travels with the folder, so a
 * take can be copied to another computer or phone. Takes from before 0.3 have none and still work.
 */
object TakeInfo {
    const val FILE = "take.json"

    fun read(dir: String): JSONObject? =
        runCatching { JSONObject(Root.read("$dir/$FILE")!!) }.getOrNull()

    /** False when nothing was written. */
    @Synchronized
    fun update(dir: String, change: (JSONObject) -> Unit): Boolean {
        val text = Root.read("$dir/$FILE")
        // unreadable is not the same as missing: starting over would lose the settings of all masters
        if (text == null && !Root.ok("[ -d ${Root.q(dir)} ] && [ ! -s ${Root.q("$dir/$FILE")} ]")) return false
        val info = text?.let { runCatching { JSONObject(it) }.getOrNull() }
            ?: JSONObject().put("app", "OP-Rec").put("id", dir.substringAfterLast('/'))
        change(info)
        return Root.write("$dir/$FILE", info.toString(2) + "\n")
    }

    fun masters(info: JSONObject): List<JSONObject> {
        val a = info.optJSONArray("masters") ?: return emptyList()
        return (0 until a.length()).mapNotNull { a.optJSONObject(it) }
    }

    fun setMasters(info: JSONObject, masters: List<JSONObject>) {
        info.put("masters", JSONArray(masters))
    }
}
