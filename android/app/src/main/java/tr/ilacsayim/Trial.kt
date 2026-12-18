package tr.ilacsayim

import android.content.Context
import com.google.android.gms.auth.blockstore.Blockstore
import com.google.android.gms.auth.blockstore.RetrieveBytesRequest
import com.google.android.gms.auth.blockstore.StoreBytesData
import java.security.MessageDigest

/**
 * Deneme sürümü hakkı: telefon başına TOPLAM [MAX] farklı karekod paylaşılabilir (bir kerelik).
 * Daha önce paylaşılan karekodlar yeniden paylaşılabilir, hak harcamaz.
 *
 * Paylaşılan karekodların kısa özetleri iki yerde tutulur:
 *  1. Uygulamanın kendi ayarları (uygulama silinince gider),
 *  2. Google Play hizmetlerinin Block Store'u: telefonda Google yedeklemesi açıksa
 *     uygulama silinip yeniden kurulsa da geri gelir.
 * Kayıt cihaz koduna bağlıdır; başka telefondan kopyalanan kayıt işe yaramaz.
 */
class Trial(private val ctx: Context, private val device: String) {
    companion object {
        const val MAX = 50
        private const val BS_KEY = "tr.ilacsayim.deneme"
        private const val HL = 8 // bir karekod özeti 8 bayt
    }

    private val p = ctx.getSharedPreferences("deneme", Context.MODE_PRIVATE)
    private val used = LinkedHashSet<String>()

    init {
        p.getString("u", "")!!.split(',').filter { it.length == HL * 2 }.forEach { used.add(it) }
        if (used.size > MAX) { val keep = used.take(MAX); used.clear(); used.addAll(keep) }
        restore()
    }

    fun usedCount(): Int = used.size
    fun left(): Int = maxOf(0, MAX - used.size)

    /** Bir satırdaki karekodun anahtarı (ad ve ayraçlar atılır), cihaza bağlı özet. */
    fun keyOf(line: String): String {
        var l = line.trim()
        val i = l.lastIndexOf(" : ")
        if (i >= 0) l = l.substring(i + 3)
        val norm = l.filter { it.isLetterOrDigit() }.uppercase()
        val h = MessageDigest.getInstance("SHA-256").digest("$device|$norm".toByteArray())
        return h.take(HL).joinToString("") { "%02x".format(it) }
    }

    fun isUsed(key: String) = key in used

    /** Paylaşılan karekodları hakka işler. */
    fun mark(keys: Collection<String>) {
        var changed = false
        for (k in keys) if (used.size < MAX && used.add(k)) changed = true
        if (!changed) return
        p.edit().putString("u", used.joinToString(",")).apply()
        save()
    }

    // ---------- Block Store ----------

    private fun pack(): ByteArray {
        val sb = StringBuilder(device).append('|')
        used.joinTo(sb, ",")
        return sb.toString().toByteArray()
    }

    private fun save() {
        try {
            val c = Blockstore.getClient(ctx)
            val b = StoreBytesData.Builder().setKey(BS_KEY).setBytes(pack())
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
                    val v = r.blockstoreDataMap[BS_KEY]?.bytes ?: run { if (used.isNotEmpty()) save(); return@addOnSuccessListener }
                    val s = String(v)
                    val bar = s.indexOf('|')
                    if (bar < 0 || s.substring(0, bar) != device) return@addOnSuccessListener
                    val before = used.size
                    s.substring(bar + 1).split(',').filter { it.length == HL * 2 }.forEach { if (used.size < MAX) used.add(it) }
                    if (used.size != before) p.edit().putString("u", used.joinToString(",")).apply()
                    if (used.size > before || s.substring(bar + 1).split(',').size < used.size) save()
                }
        } catch (_: Throwable) {
        }
    }
}
