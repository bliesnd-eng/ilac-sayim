package tr.ilacsayim

import android.content.Context
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Uygulamanın web sayfası. Önce telefondaki son kopya açılır (internet gerekmez),
 * arka planda yayındaki sitenin yenisi indirilir ve bir sonraki açılışta kullanılır.
 * Sayfaya Android köprüsü eklenir.
 */
object Page {
    const val LIVE = "https://bliesnd-eng.github.io/ilac-sayim/index.html"
    private const val ANCHOR = "window.__test ="

    private fun cache(ctx: Context) = File(ctx.filesDir, "live.html")

    fun html(ctx: Context): String {
        val c = cache(ctx)
        val base = if (c.exists() && c.length() > 10000) c.readText() else
            ctx.assets.open("www/index.html").bufferedReader().use { it.readText() }
        return patch(ctx, base)
    }

    fun patch(ctx: Context, src: String): String {
        val head = ctx.assets.open("bridge-head.js").bufferedReader().use { it.readText() }
        val inner = ctx.assets.open("bridge-inner.js").bufferedReader().use { it.readText() }
        var s = src
        val h = s.indexOf("<head>")
        if (h >= 0) s = s.substring(0, h + 6) + "<script>" + head + "</script>" + s.substring(h + 6)
        val a = s.lastIndexOf(ANCHOR)
        if (a >= 0) s = s.substring(0, a) + "\n" + inner + "\n" + s.substring(a)
        return s
    }

    private const val BASE = "https://bliesnd-eng.github.io/ilac-sayim/"

    /**
     * Sitenin index.html dışındaki dosyaları (örn. ilaclar.json): önce yayındaki
     * sürüm indirilip saklanır; internet yoksa saklanan ya da APK'daki kopya verilir.
     */
    fun file(ctx: Context, path: String): ByteArray? {
        val rel = path.trimStart('/')
        if (rel.isEmpty() || rel.contains("..")) return null
        val c = File(File(ctx.filesDir, "web"), rel)
        try {
            val con = URL(BASE + rel).openConnection() as HttpURLConnection
            con.connectTimeout = 5000; con.readTimeout = 30000
            val prefs = ctx.getSharedPreferences("page", Context.MODE_PRIVATE)
            val et = prefs.getString("etag:$rel", null)
            if (et != null && c.exists()) con.setRequestProperty("If-None-Match", et)
            val code = con.responseCode
            if (code == 200) {
                val b = con.inputStream.use { it.readBytes() }
                c.parentFile?.mkdirs()
                val tmp = File(c.path + ".tmp"); tmp.writeBytes(b); tmp.renameTo(c)
                prefs.edit().putString("etag:$rel", con.getHeaderField("ETag")).apply()
                con.disconnect()
                return b
            }
            con.disconnect()
        } catch (_: Exception) {
        }
        if (c.exists()) return c.readBytes()
        return try { ctx.assets.open("www/$rel").use { it.readBytes() } } catch (_: Exception) { null }
    }

    fun mime(path: String): String = when (path.substringAfterLast('.', "").lowercase()) {
        "json" -> "application/json"
        "js" -> "text/javascript"
        "css" -> "text/css"
        "png" -> "image/png"
        "jpg", "jpeg" -> "image/jpeg"
        "svg" -> "image/svg+xml"
        "wasm" -> "application/wasm"
        "txt", "csv" -> "text/plain"
        "html" -> "text/html"
        else -> "application/octet-stream"
    }

    /** Arka planda çağrılır. */
    fun refresh(ctx: Context) {
        try {
            val prefs = ctx.getSharedPreferences("page", Context.MODE_PRIVATE)
            val con = URL(LIVE).openConnection() as HttpURLConnection
            con.connectTimeout = 8000; con.readTimeout = 30000
            con.useCaches = false
            val et = prefs.getString("etag", null)
            if (et != null && cache(ctx).exists()) con.setRequestProperty("If-None-Match", et)
            if (con.responseCode == 200) {
                val body = con.inputStream.bufferedReader().use { it.readText() }
                if (body.length > 10000 && body.contains("</html>")) {
                    val tmp = File(ctx.filesDir, "live.tmp")
                    tmp.writeText(body)
                    tmp.renameTo(cache(ctx))
                    prefs.edit().putString("etag", con.getHeaderField("ETag")).apply()
                }
            }
            con.disconnect()
        } catch (_: Exception) {
        }
    }
}
