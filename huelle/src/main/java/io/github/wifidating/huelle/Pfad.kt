package io.github.wifidating.huelle

import android.content.Context
import android.webkit.WebResourceResponse
import androidx.webkit.WebViewAssetLoader
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.InputStream

/** Liefert Dateien aus dem geladenen Paket, sonst aus dem eingebauten Notfall-Seitchen. */
class Pfad(private val dir: File, private val ctx: Context) : WebViewAssetLoader.PathHandler {
    override fun handle(path: String): WebResourceResponse? {
        var p = path; if (p.isEmpty() || p.endsWith("/")) p += "index.html"
        if (p.contains("..")) return null
        val f = File(dir, p)
        val s: InputStream = if (f.isFile && f.canonicalPath.startsWith(dir.canonicalPath)) FileInputStream(f)
        else try { ctx.assets.open("web/$p") } catch (e: IOException) { return null }
        val m = mime(p)
        return WebResourceResponse(m, if (m.startsWith("text/") || m.contains("javascript") || m.contains("json")) "utf-8" else null, s)
    }

    private fun mime(p: String) = when (p.substringAfterLast('.', "").lowercase()) {
        "html", "htm" -> "text/html"
        "js", "mjs" -> "text/javascript"
        "css" -> "text/css"
        "json" -> "application/json"
        "svg" -> "image/svg+xml"
        "png" -> "image/png"
        "jpg", "jpeg" -> "image/jpeg"
        "txt" -> "text/plain"
        else -> "application/octet-stream"
    }
}
