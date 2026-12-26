package tr.ilacsayim

import android.content.Context
import com.google.android.gms.auth.blockstore.Blockstore
import com.google.android.gms.auth.blockstore.RetrieveBytesRequest
import com.google.android.gms.auth.blockstore.StoreBytesData
import org.json.JSONArray
import org.json.JSONObject

/**
 * Eczacının verdiği çalışan izinlerinin listesi ve dönemlik hak hesabı. Liste [Trial] gibi Block Store'a da yazılır;
 * Google yedeklemesi açıksa uygulama silinip yeniden kurulunca hak yenilenmez.
 */
class Helpers(private val ctx: Context, private val lic: License) {
    companion object {
        private const val BS_KEY = "tr.ilacsayim.izinler"
        private const val KEEP = 30
    }

    private val p = ctx.getSharedPreferences("izinler", Context.MODE_PRIVATE)
    private var list: List<JSONObject> = parse(p.getString("l", "[]")!!)

    init { restore() }

    private fun parse(t: String): List<JSONObject> = try {
        val a = JSONArray(t); List(a.length()) { a.getJSONObject(it) }
    } catch (e: Exception) { emptyList() }

    /** Sayfadaki "Çalışanlar" ekranının verisi; yetki yoksa "null". */
    @Synchronized fun info(): String {
        val a = lic.authority() ?: return "null"
        return JSONObject().put("n", a.devices).put("d", a.days).put("p", a.period).put("name", a.name)
            .put("end", License.endOf(a.yymm)).put("now", lic.now()).put("list", JSONArray(list)).toString()
    }

    /** İzin verir. Cihazın süren izni varsa aynısını döndürür, hak harcamaz. */
    @Synchronized fun grant(dev: String, name: String): String {
        fun err(e: String) = JSONObject().put("err", e).toString()
        val a = lic.authority() ?: return err("yetki")
        if (!Regex("[A-Z2-9]{4}-[A-Z2-9]{4}").matches(dev)) return err("kod")
        if (dev == lic.deviceCode()) return err("kendi")
        val now = lic.now()
        list.find { it.optString("dev") == dev && it.optLong("e") > now }?.let {
            if (name.isNotEmpty() && name != it.optString("name")) { it.put("name", name); save() }
            return it.toString()
        }
        if (list.count { it.optLong("t") > now - a.period * License.DAY } >= a.devices) return err("hak")
        val t = now / 60_000L * 60_000L
        val g = JSONObject().put("dev", dev).put("name", name.take(30)).put("t", t)
            .put("e", minOf(t + a.days * License.DAY, License.endOf(a.yymm)))
            .put("code", Izin.uret(a, lic.deviceCode(), dev, t))
        list = list.filter { it.optLong("t") > now - 400 * License.DAY } + g
        save()
        return g.toString()
    }

    /** Süreyi bir kez uzatır (x: 1): eski bitişten başlayan yeni izin. Verildiği tarih (t) değişmez, hak harcanmaz. */
    @Synchronized fun extend(dev: String): String {
        fun err(e: String) = JSONObject().put("err", e).toString()
        val a = lic.authority() ?: return err("yetki")
        val now = lic.now()
        val g = list.lastOrNull { it.optString("dev") == dev }
        if (g == null || g.optInt("x") == 1 || g.optString("code").isEmpty() || g.optLong("t") <= now - a.period * License.DAY) return err("uzat")
        val t = maxOf(now, g.optLong("e")) / 60_000L * 60_000L
        val e = minOf(t + a.days * License.DAY, License.endOf(a.yymm))
        if (e <= maxOf(now, g.optLong("e"))) return err("son")
        g.put("e", e).put("code", Izin.uret(a, lic.deviceCode(), dev, t)).put("x", 1)
        save()
        return g.toString()
    }

    private fun save() {
        p.edit().putString("l", JSONArray(list).toString()).apply()
        backup()
    }

    /** Block Store kaydı 4 KB ile sınırlı: yalnızca hak hesabına yeten alanlar yedeklenir. */
    private fun backup() {
        try {
            val a = JSONArray(list.takeLast(KEEP).map { JSONObject().put("dev", it.optString("dev")).put("t", it.optLong("t")).put("x", it.optInt("x")) })
            val c = Blockstore.getClient(ctx)
            val b = StoreBytesData.Builder().setKey(BS_KEY).setBytes((lic.deviceCode() + "|" + a).toByteArray())
            c.isEndToEndEncryptionAvailable()
                .addOnSuccessListener { e2e -> if (e2e) b.setShouldBackupToCloud(true); c.storeBytes(b.build()) }
                .addOnFailureListener { c.storeBytes(b.build()) }
        } catch (_: Throwable) {
        }
    }

    private fun restore() {
        try {
            Blockstore.getClient(ctx).retrieveBytes(RetrieveBytesRequest.Builder().setKeys(listOf(BS_KEY)).build())
                .addOnSuccessListener { r ->
                    val v = r.blockstoreDataMap[BS_KEY]?.bytes?.let { String(it) } ?: return@addOnSuccessListener
                    if (v.substringBefore('|') != lic.deviceCode()) return@addOnSuccessListener
                    synchronized(this) {
                        val have = list.map { it.optString("dev") + it.optLong("t") }.toSet()
                        // Yedekten gelende izin metni yoktur; hak hesabında sayılır, yeniden gösterilemez
                        val add = parse(v.substringAfter('|')).filter { it.optString("dev") + it.optLong("t") !in have }
                        if (add.isNotEmpty()) {
                            list = (add.map { it.put("name", "").put("e", 0L).put("code", "") } + list).sortedBy { it.optLong("t") }
                            p.edit().putString("l", JSONArray(list).toString()).apply()
                        }
                    }
                }
        } catch (_: Throwable) {
        }
    }
}
