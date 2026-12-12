package io.github.wifidating.huelle

import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/** Holt das Paket (Funktionen als Webdateien) von GitHub. Einzige Stelle der Hülle, die ins Netz geht. */
object Updater {
    const val HOST = "raw.githubusercontent.com"
    private const val BASE = "https://$HOST/WiFiDating/labor/"
    private const val MAX_TOTAL = 20L * 1024 * 1024

    class Datei(val p: String, val sha: String, val n: Long)
    class Manifest(val version: String, val stand: String, val notiz: String, val files: List<Datei>, val sig: String)

    fun refOk(ref: String) = Regex("^[A-Za-z0-9._/-]{1,60}$").matches(ref) && !ref.contains("..") && !ref.startsWith("/")

    private fun open(url: String): HttpURLConnection {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 10000; c.readTimeout = 20000; c.useCaches = false
        c.setRequestProperty("User-Agent", "WiFiDating-Huelle"); c.setRequestProperty("Cache-Control", "no-cache")
        return c
    }

    private fun get(url: String): ByteArray {
        val c = open(url)
        try {
            if (c.responseCode != 200) throw RuntimeException("HTTP ${c.responseCode}")
            return c.inputStream.use { it.readBytes() }
        } finally { c.disconnect() }
    }

    private fun sha(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }

    fun fetchManifest(ref: String): Manifest {
        require(refOk(ref)) { "Kanal ungültig" }
        val raw = get("$BASE$ref/paket/manifest.json")
        val j = JSONObject(String(raw, Charsets.UTF_8))
        val arr = j.getJSONArray("files"); val list = ArrayList<Datei>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i); val p = o.getString("p")
            require(p.isNotEmpty() && !p.contains("..") && !p.startsWith("/") && !p.contains("\\")) { "Pfad ungültig: $p" }
            list.add(Datei(p, o.getString("sha"), o.getLong("n")))
        }
        require(list.sumOf { it.n } <= MAX_TOTAL) { "Paket zu groß" }
        return Manifest(j.getString("version"), j.optString("stand"), j.optString("notiz"), list, sha(raw))
    }

    /** Lädt alle Dateien in ein Temp-Verzeichnis, prüft jede Prüfsumme und tauscht erst dann aus. */
    fun install(ref: String, m: Manifest, web: File, tmp: File, old: File) {
        tmp.deleteRecursively(); tmp.mkdirs()
        for (d in m.files) {
            val b = get("$BASE$ref/paket/${d.p}")
            if (sha(b) != d.sha) throw RuntimeException("Prüfsumme falsch: ${d.p}")
            val f = File(tmp, d.p); f.parentFile?.mkdirs(); f.writeBytes(b)
        }
        old.deleteRecursively()
        if (web.exists()) web.renameTo(old)
        if (!tmp.renameTo(web)) { old.renameTo(web); throw RuntimeException("Austausch fehlgeschlagen") }
        old.deleteRecursively()
    }
}
