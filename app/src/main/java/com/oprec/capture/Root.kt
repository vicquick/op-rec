package com.oprec.capture

import java.util.Base64

/** Runs shell commands as root. Paths go through [q], because take names can contain anything. */
object Root {
    /** Where scripts/stage-ffmpeg.sh puts ffmpeg, see MasterEngine. */
    private const val FF = "/data/data/com.oprec/files/ff"

    // replaced in tests, which run the same commands in an ordinary shell
    internal var shell = listOf("su", "-c")
    internal var tmp = "/data/local/tmp"
    internal var setup = "export PATH=$FF/bin:/system/bin LD_LIBRARY_PATH=$FF/lib; "

    internal var isRoot = "[ \"\$(id -u)\" = 0 ]"

    /** Whether commands really run as root. Asks more than once, because su can fail for a moment. */
    fun check(): Boolean {
        repeat(3) { n ->
            if (n > 0) Thread.sleep(250)
            if (ok(isRoot)) return true
        }
        return false
    }

    fun q(s: String) = "'" + s.replace("'", "'\\''") + "'"

    fun sh(cmd: String): List<String> = try {
        val p = ProcessBuilder(shell + (setup + cmd)).redirectErrorStream(true).start()
        p.outputStream.close()
        val out = p.inputStream.bufferedReader().readLines()
        p.waitFor()
        out
    } catch (e: Exception) {
        emptyList()
    }

    /** True when the command succeeded. */
    fun ok(cmd: String): Boolean = sh("{ $cmd ; } >/dev/null 2>&1 && echo oprec-ok").lastOrNull()?.trim() == "oprec-ok"

    fun isFile(path: String) = ok("[ -f ${q(path)} ]")

    fun read(path: String): String? {
        val out = sh("[ -f ${q(path)} ] && base64 < ${q(path)} 2>/dev/null").joinToString("") { it.trim() }
        return decode(out)?.takeIf { it.isNotEmpty() }
    }

    /** Written beside it first, so a crash never leaves half a file. */
    fun write(path: String, text: String): Boolean {
        val b64 = Base64.getEncoder().encodeToString(text.toByteArray())
        return ok("echo $b64 | base64 -d > ${q("$path.tmp")} && mv ${q("$path.tmp")} ${q(path)}")
    }

    fun decode(b64: String): String? = runCatching { String(Base64.getDecoder().decode(b64)) }.getOrNull()
}
