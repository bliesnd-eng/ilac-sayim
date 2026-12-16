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
