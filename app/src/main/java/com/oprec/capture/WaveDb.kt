package com.oprec.capture

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Tiny SQLite cache: peak envelopes (id → float[] BLOB) for instant waveform loads,
 * plus loudness analysis per take so opening a take never re-runs ffmpeg (a 6-minute
 * take costs ~11s to measure). Analysis rows carry the raw file size — if the audio
 * is replaced, the size changes and the row is ignored, so it self-invalidates.
 */
class WaveDb(private val context: Context) : SQLiteOpenHelper(context.applicationContext, "oprec.db", null, 2) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE waves(id TEXT PRIMARY KEY, env BLOB)")
        createAnalysis(db)
    }

    private fun createAnalysis(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS analysis(" +
                "id TEXT PRIMARY KEY, size INTEGER, i REAL, tp REAL, lra REAL, thresh REAL)",
        )
    }

    // additive — never drop `waves`, the envelopes are expensive to rebuild
    override fun onUpgrade(db: SQLiteDatabase, oldV: Int, newV: Int) {
        if (oldV < 2) createAnalysis(db)
    }

    /** Cached analysis for a take, valid only while the raw file size matches. */
    fun getAnalysis(id: String, size: Long): MasterEngine.Analysis? = try {
        readableDatabase.rawQuery(
            "SELECT i,tp,lra,thresh FROM analysis WHERE id=? AND size=?",
            arrayOf(id, size.toString()),
        ).use { c ->
            if (c.moveToFirst()) {
                MasterEngine.Analysis(c.getFloat(0), c.getFloat(1), c.getFloat(2), c.getFloat(3))
            } else {
                null
            }
        }
    } catch (e: Exception) {
        null
    }

    fun putAnalysis(id: String, size: Long, a: MasterEngine.Analysis) {
        try {
            writableDatabase.execSQL(
                "INSERT OR REPLACE INTO analysis(id,size,i,tp,lra,thresh) VALUES(?,?,?,?,?,?)",
                arrayOf<Any>(id, size, a.i, a.tp, a.lra, a.thresh),
            )
        } catch (_: Exception) {
        }
    }

    /** The waveform of a raw take, made from the file when it is not known yet, as for copied takes. */
    fun rawEnvelope(take: TakeFile): FloatArray? {
        val key = rawKey(take.id, take.sizeBytes)
        get(key)?.let { return it }
        val tmp = File.createTempFile("wave", ".wav", context.cacheDir)
        try {
            if (!TakesRepo.copyAsWav(take.rawPath, tmp.absolutePath)) return null
            return WavUtil.envelope(tmp).takeIf { e -> e.any { it > 0f } }?.also { put(key, it) }
        } finally {
            tmp.delete()
        }
    }

    fun get(id: String): FloatArray? = try {
        readableDatabase.rawQuery("SELECT env FROM waves WHERE id=?", arrayOf(id)).use { c ->
            if (c.moveToFirst()) bytesToFloats(c.getBlob(0)) else null
        }
    } catch (e: Exception) {
        null
    }

    /** Any cached master-version envelope for a take (keys look like "id__mN"). */
    fun getMasterEnv(id: String): FloatArray? = try {
        readableDatabase.rawQuery(
            "SELECT env FROM waves WHERE id LIKE ? ORDER BY LENGTH(id) DESC, id DESC LIMIT 1",
            arrayOf("${id}__m%"),
        ).use { c -> if (c.moveToFirst()) bytesToFloats(c.getBlob(0)) else null }
    } catch (e: Exception) {
        null
    }

    fun put(id: String, env: FloatArray) {
        try {
            writableDatabase.execSQL("INSERT OR REPLACE INTO waves(id,env) VALUES(?,?)", arrayOf<Any>(id, floatsToBytes(env)))
        } catch (_: Exception) {
        }
    }

    /** Delete every envelope belonging to a take: bare id, raw "id:size", masters "id__mN". */
    fun deleteTake(id: String) {
        try {
            writableDatabase.execSQL(
                "DELETE FROM waves WHERE id=? OR id LIKE ? OR id LIKE ?",
                arrayOf<Any>(id, "$id:%", "${id}__%"),
            )
        } catch (_: Exception) {
        }
    }

    companion object {
        /**
         * Cache key for a take's RAW envelope, size-scoped so a replaced raw (different
         * byte count) invalidates automatically instead of serving a stale waveform.
         */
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
