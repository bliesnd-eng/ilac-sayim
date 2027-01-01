package tr.ilacsayim

import android.content.Context
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Uygulamanın web sayfası. Açılışta yayındaki sürüm denenir; olmazsa telefondaki
 * kopya açılır ve arka planda yeniden denenir.
 * Sayfaya Android köprüsü eklenir.
 */
object Page {
    const val LIVE = "https://ilacsayimi.github.io/index.html"
    private val PLAY = BuildConfig.KANAL == "play"
    private const val ANCHOR = "window.__test ="

    private fun cache(ctx: Context) = File(ctx.filesDir, "live.html")

    /**
     * Açılışta önce yayındaki sürüm kısa bir süre denenir (değişmediyse sunucu
     * hemen "aynı" der). İnternet yoksa telefondaki kopya, o da APK'dan eskiyse
     * APK'daki kopya açılır.
     */
    /** Açılıştaki hızlı deneme başarısız olduysa true (arka planda yeniden denenir). */
    @Volatile var needRetry = false

    fun html(ctx: Context): String {
        // Google Play sürümü yalnız paketin içindeki sayfayı kullanır; güncelleme Play'den gelir.
        if (PLAY) return patch(ctx, ctx.assets.open("www/index.html").bufferedReader().use { it.readText() })
        needRetry = refresh(ctx, 4000, 10000) == FAIL
        val c = cache(ctx)
        val prefs = ctx.getSharedPreferences("page", Context.MODE_PRIVATE)
        val cacheOk = c.exists() && c.length() > 10000 && prefs.getInt("ver", 0) >= BuildConfig.VERSION_CODE
        val base = if (cacheOk) c.readText() else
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

    private const val BASE = "https://ilacsayimi.github.io/"

    /**
     * Sitenin index.html dışındaki dosyaları (örn. ilaclar.json): önce yayındaki
     * sürüm indirilip saklanır; internet yoksa saklanan ya da APK'daki kopya verilir.
     */
    fun file(ctx: Context, path: String): ByteArray? {
        val rel = path.trimStart('/')
        if (rel.isEmpty() || rel.contains("..")) return null
        // Play sürümünde siteden yalnız veri (ilaç adları) gelir, kod gelmez
        if (PLAY && !rel.endsWith(".json")) return try { ctx.assets.open("www/$rel").use { it.readBytes() } } catch (_: Exception) { null }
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

    const val FAIL = 0
    const val SAME = 1
    const val NEW = 2

    /** Yayındaki sayfayı indirir. FAIL / SAME (değişmemiş) / NEW (yeni kopya kaydedildi). */
    fun refresh(ctx: Context, connectMs: Int = 8000, readMs: Int = 30000): Int {
        if (PLAY) return SAME
        var res = FAIL
        try {
            val prefs = ctx.getSharedPreferences("page", Context.MODE_PRIVATE)
            // Sorgu eki, sunucu önbelleğinin en fazla 1 dakikalık eski kopya vermesini sağlar
            val con = URL(LIVE + "?v=" + System.currentTimeMillis() / 60000).openConnection() as HttpURLConnection
            con.connectTimeout = connectMs; con.readTimeout = readMs
            con.useCaches = false
            val et = prefs.getString("etag", null)
            val fresh = cache(ctx).exists() && prefs.getInt("ver", 0) >= BuildConfig.VERSION_CODE
            if (et != null && fresh) con.setRequestProperty("If-None-Match", et)
            val rc = con.responseCode
            if (rc == 304) { prefs.edit().putInt("ver", BuildConfig.VERSION_CODE).apply(); res = SAME }
            if (rc == 200) {
                val body = con.inputStream.bufferedReader().use { it.readText() }
                if (body.length > 10000 && body.contains("</html>")) {
                    val tmp = File(ctx.filesDir, "live.tmp")
                    tmp.writeText(body)
                    tmp.renameTo(cache(ctx))
                    val old = prefs.getString("etag", null)
                    val et = con.getHeaderField("ETag")
                    prefs.edit().putString("etag", et).putInt("ver", BuildConfig.VERSION_CODE).apply()
                    res = if (old != null && old == et) SAME else NEW
                }
            }
            con.disconnect()
        } catch (_: Exception) {
        }
        return res
    }
}
