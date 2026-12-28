package com.oprec.capture

import com.oprec.desktop.ConfigDir
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.sql.Connection
import java.sql.DriverManager

/**
 * Desktop equivalent of the Android SQLiteOpenHelper cache: peak envelopes + loudness
 * analysis, backed by sqlite-jdbc so the schema/behaviour mirrors the phone build.
 */
class WaveDb {
    private val conn: Connection by lazy {
        Class.forName("org.sqlite.JDBC")
        val f = File(ConfigDir.dir, "oprec.db")
        DriverManager.getConnection("jdbc:sqlite:${f.absolutePath}").also { c ->
            c.createStatement().use { st ->
                st.execute("CREATE TABLE IF NOT EXISTS waves(id TEXT PRIMARY KEY, env BLOB)")
                st.execute(
                    "CREATE TABLE IF NOT EXISTS analysis(" +
                        "id TEXT PRIMARY KEY, size INTEGER, i REAL, tp REAL, lra REAL, thresh REAL)",
                )
            }
        }
    }

    fun getAnalysis(id: String, size: Long): MasterEngine.Analysis? = try {
        conn.prepareStatement("SELECT i,tp,lra,thresh FROM analysis WHERE id=? AND size=?").use { ps ->
            ps.setString(1, id); ps.setLong(2, size)
            ps.executeQuery().use { rs ->
                if (rs.next()) MasterEngine.Analysis(rs.getFloat(1), rs.getFloat(2), rs.getFloat(3), rs.getFloat(4)) else null
            }
        }
    } catch (e: Exception) {
        null
    }

    fun putAnalysis(id: String, size: Long, a: MasterEngine.Analysis) {
        try {
            conn.prepareStatement("INSERT OR REPLACE INTO analysis(id,size,i,tp,lra,thresh) VALUES(?,?,?,?,?,?)").use { ps ->
                ps.setString(1, id); ps.setLong(2, size)
                ps.setFloat(3, a.i); ps.setFloat(4, a.tp); ps.setFloat(5, a.lra); ps.setFloat(6, a.thresh)
                ps.executeUpdate()
            }
        } catch (_: Exception) {
        }
    }

    fun get(id: String): FloatArray? = try {
        conn.prepareStatement("SELECT env FROM waves WHERE id=?").use { ps ->
            ps.setString(1, id)
            ps.executeQuery().use { rs -> if (rs.next()) bytesToFloats(rs.getBytes(1)) else null }
        }
    } catch (e: Exception) {
        null
    }

    /** The waveform of a raw take, made from the file when it is not known yet, as for copied takes. */
    fun rawEnvelope(id: String, size: Long, raw: File): FloatArray? {
        val key = rawKey(id, size)
        get(key)?.let { return it }
        if (!raw.isFile) return null
        val wav = if (raw.extension == "wav") raw else File.createTempFile("oprec_wave", ".wav")
        try {
            if (wav != raw && !MasterEngine.toWav(raw, wav)) return null
            return WavUtil.envelope(wav).takeIf { it.any { v -> v > 0f } }?.also { put(key, it) }
        } finally {
            if (wav != raw) wav.delete()
        }
    }

    fun getMasterEnv(id: String): FloatArray? = try {
        conn.prepareStatement("SELECT env FROM waves WHERE id LIKE ? ORDER BY LENGTH(id) DESC, id DESC LIMIT 1").use { ps ->
            ps.setString(1, "${id}__m%")
            ps.executeQuery().use { rs -> if (rs.next()) bytesToFloats(rs.getBytes(1)) else null }
        }
    } catch (e: Exception) {
        null
    }

    fun put(id: String, env: FloatArray) {
        try {
            conn.prepareStatement("INSERT OR REPLACE INTO waves(id,env) VALUES(?,?)").use { ps ->
                ps.setString(1, id); ps.setBytes(2, floatsToBytes(env))
                ps.executeUpdate()
            }
        } catch (_: Exception) {
        }
    }

    fun deleteTake(id: String) {
        try {
            conn.prepareStatement("DELETE FROM waves WHERE id=? OR id LIKE ? OR id LIKE ?").use { ps ->
                ps.setString(1, id); ps.setString(2, "$id:%"); ps.setString(3, "${id}__%")
                ps.executeUpdate()
            }
        } catch (_: Exception) {
        }
    }

    companion object {
        fun rawKey(id: String, size: Long) = "$id:$size"
    }

    private fun floatsToBytes(f: FloatArray): ByteArray {
        val bb = ByteBuffer.allocate(f.size * 4).order(ByteOrder.LITTLE_ENDIAN)
        for (x in f) bb.putFloat(x)
        return bb.array()
    }

    private fun bytesToFloats(b: ByteArray): FloatArray {
        val bb = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN)
        val out = FloatArray(b.size / 4)
        for (i in out.indices) out[i] = bb.float
        return out
    }
}
