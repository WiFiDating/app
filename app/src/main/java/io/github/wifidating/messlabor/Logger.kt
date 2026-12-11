package io.github.wifidating.messlabor

import android.content.Context
import android.os.SystemClock
import org.json.JSONObject
import java.io.File

/** Schreibt Messereignisse als JSON-Zeilen in den lokalen App-Speicher. Nichts verlässt das Handy. */
object Logger {
    @Volatile var count = 0
    private var f: File? = null

    /**
     * Anonymisierung beim Schreiben: Namen fremder Geräte werden nie gespeichert, Adressen nur als Hash mit einem Zufallswert,
     * der pro Messlauf neu gewürfelt wird und nirgends gespeichert ist. Innerhalb eines Laufs bleibt ein Gerät wiedererkennbar,
     * über Läufe hinweg nicht, und die Adresse lässt sich aus dem Hash nicht zurückrechnen. Es gibt keinen Schalter dafür.
     */
    private val rnd = java.security.SecureRandom()
    @Volatile private var salt = ByteArray(16).also { rnd.nextBytes(it) }
    private fun h(a: String): String {
        val md = java.security.MessageDigest.getInstance("SHA-256")
        md.update(salt); md.update(a.toByteArray())
        return md.digest().take(5).joinToString("") { "%02x".format(it) }
    }
    private fun scrub(o: JSONObject) {
        when (o.optString("ev")) {
            "p2p" -> o.optJSONArray("devs")?.let { a -> for (i in 0 until a.length()) { val d = a.getJSONObject(i); d.put("name", ""); d.put("addr", h(d.optString("addr"))) } }
            "p2p_self" -> { val ad = o.optString("addr"); o.put("masked", ad == "02:00:00:00:00:00"); o.put("name", ""); o.put("addr", h(ad)) }
            "p2p_connect_try" -> { o.put("peer", ""); o.put("addr", h(o.optString("addr"))) }
            "ble" -> o.optJSONArray("peers")?.let { a -> for (i in 0 until a.length()) { val d = a.getJSONObject(i); d.put("a", h(d.optString("a"))) } }
        }
    }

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
        if (ev == "start") salt = ByteArray(16).also { rnd.nextBytes(it) }
        o.build()
        scrub(o)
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
