package tr.ilacsayim

import android.content.Context
import com.google.android.gms.auth.blockstore.Blockstore
import com.google.android.gms.auth.blockstore.RetrieveBytesRequest
import com.google.android.gms.auth.blockstore.StoreBytesData
import java.security.MessageDigest

/**
 * Deneme sürümü hakkı: telefon başına TOPLAM [MAX] farklı karekod paylaşılabilir (bir kerelik),
 * ve bu hak ilk açılıştan sonraki [DAYS] gün boyunca geçerlidir.
 * Daha önce paylaşılan karekodlar yeniden paylaşılabilir, hak harcamaz.
 *
 * Başlangıç zamanı ve paylaşılan karekodların kısa özetleri iki yerde tutulur:
 *  1. Uygulamanın kendi ayarları (uygulama silinince gider),
 *  2. Google Play hizmetlerinin Block Store'u: telefonda Google yedeklemesi açıksa
 *     uygulama silinip yeniden kurulsa da geri gelir.
 * Kayıt cihaz koduna bağlıdır; başka telefondan kopyalanan kayıt işe yaramaz.
 */
class Trial(private val ctx: Context, private val device: String) {
    companion object {
        const val MAX = 100
        const val DAYS = 7
        private const val DAY = 24L * 60 * 60 * 1000
        private const val BS_KEY = "tr.ilacsayim.deneme"
        private const val HL = 8 // bir karekod özeti 8 bayt
    }

    private val p = ctx.getSharedPreferences("deneme", Context.MODE_PRIVATE)
    private val used = LinkedHashSet<String>()
    private var start = 0L

    init {
        start = p.getLong("s", 0L)
        if (start <= 0L) { start = System.currentTimeMillis(); p.edit().putLong("s", start).apply() }
        p.getString("u", "")!!.split(',').filter { it.length == HL * 2 }.forEach { used.add(it) }
        if (used.size > MAX) { val keep = used.take(MAX); used.clear(); used.addAll(keep) }
        restore()
    }

    /** Saat geri alınırsa en son görülen zaman kullanılır. */
    private fun now(): Long {
        val real = System.currentTimeMillis()
        val last = p.getLong("t", 0L)
        val n = maxOf(real, last)
        if (n > last + 60_000) p.edit().putLong("t", n).apply()
        return n
    }

    fun end(): Long = start + DAYS * DAY
    fun expired(): Boolean = now() >= end()
    /** Kalan gün (bugün dahil); süre dolduysa 0. */
    fun daysLeft(): Int = if (expired()) 0 else ((end() - now() + DAY - 1) / DAY).toInt()
    fun usedCount(): Int = used.size
    fun left(): Int = if (expired()) 0 else maxOf(0, MAX - used.size)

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
        val sb = StringBuilder(device).append('|').append(start).append('|')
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
                    val v = r.blockstoreDataMap[BS_KEY]?.bytes ?: run { save(); return@addOnSuccessListener }
                    val parts = String(v).split('|')
                    if (parts.size < 2 || parts[0] != device) return@addOnSuccessListener
                    // Eski biçim: cihaz|özetler; yeni biçim: cihaz|başlangıç|özetler
                    val bsStart = if (parts.size >= 3) parts[1].toLongOrNull() ?: 0L else 0L
                    val list = (if (parts.size >= 3) parts[2] else parts[1]).split(',').filter { it.length == HL * 2 }
                    var dirty = false
                    if (bsStart in 1 until start) { start = bsStart; p.edit().putLong("s", start).apply() } else if (bsStart != start) dirty = true
                    val before = used.size
                    list.forEach { if (used.size < MAX) used.add(it) }
                    if (used.size != before) p.edit().putString("u", used.joinToString(",")).apply()
                    if (dirty || list.size < used.size) save()
                }
        } catch (_: Throwable) {
        }
    }
}
