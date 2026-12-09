package io.github.wifidating.messlabor

import android.content.Context
import android.os.SystemClock
import org.json.JSONObject
import java.io.File

/** Schreibt Messereignisse als JSON-Zeilen in den lokalen App-Speicher. Nichts verlässt das Handy. */
object Logger {
    @Volatile var count = 0
    private var f: File? = null

    @Synchronized
    fun init(ctx: Context) {
        if (f == null) {
            val file = File(ctx.filesDir, "messlog.jsonl")
            f = file
            count = if (file.exists()) file.readLines().size else 0
        }
    }

    @Synchronized
    fun log(ev: String, build: JSONObject.() -> Unit = {}) {
        val o = JSONObject()
        o.put("t", System.currentTimeMillis())
        o.put("up", SystemClock.elapsedRealtime())
        o.put("ev", ev)
        o.build()
        f?.appendText(o.toString() + "\n")
        count++
    }

    fun file(): File? = f

    @Synchronized
    fun clear() {
        f?.writeText("")
        count = 0
    }
}
