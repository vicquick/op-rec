package com.oprec.capture

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Tiny SQLite cache of peak envelopes (id → float[] BLOB) for instant waveform loads. */
class WaveDb(context: Context) : SQLiteOpenHelper(context.applicationContext, "oprec.db", null, 1) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE waves(id TEXT PRIMARY KEY, env BLOB)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldV: Int, newV: Int) {
        db.execSQL("DROP TABLE IF EXISTS waves")
        onCreate(db)
    }

    fun get(id: String): FloatArray? = try {
        readableDatabase.rawQuery("SELECT env FROM waves WHERE id=?", arrayOf(id)).use { c ->
            if (c.moveToFirst()) bytesToFloats(c.getBlob(0)) else null
        }
    } catch (e: Exception) {
        null
    }

    fun put(id: String, env: FloatArray) {
        try {
            writableDatabase.execSQL("INSERT OR REPLACE INTO waves(id,env) VALUES(?,?)", arrayOf<Any>(id, floatsToBytes(env)))
        } catch (_: Exception) {
        }
    }

    fun delete(id: String) {
        try {
            writableDatabase.execSQL("DELETE FROM waves WHERE id=?", arrayOf<Any>(id))
        } catch (_: Exception) {
        }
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
