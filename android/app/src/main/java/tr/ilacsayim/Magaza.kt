package tr.ilacsayim

import java.security.KeyFactory
import java.security.Signature
import java.security.spec.X509EncodedKeySpec

/** Mağaza aboneliğiyle ilgili, Android'e bağlı olmayan kurallar (birim testleri MagazaTest'te). */
object Magaza {
    private const val DAY = 24L * 60 * 60 * 1000

    /** Abonelik en son doğrulandıktan sonra internetsiz kullanılabilecek süre. */
    const val CEVRIMDISI = 14 * DAY

    /**
     * Mağazaya sorulduktan sonra aboneliğin yeni bitiş zamanı.
     * Abonelik varsa bugünden [CEVRIMDISI] kadar ileri alınır. Yoksa en çok bir gün daha açık kalır:
     * Play'in geçici olarak boş yanıt vermesi sayım ortasında uygulamayı kapatmasın.
     */
    fun bitis(eski: Long, simdi: Long, abone: Boolean): Long =
        if (abone) simdi + CEVRIMDISI else minOf(eski, simdi + DAY)

    /** Satın alma kaydını Play Console'daki lisans anahtarıyla (RSA, X.509) doğrular. */
    fun imzaDogru(anahtar: ByteArray, veri: String, imza: ByteArray): Boolean = try {
        Signature.getInstance("SHA1withRSA").run {
            initVerify(KeyFactory.getInstance("RSA").generatePublic(X509EncodedKeySpec(anahtar)))
            update(veri.toByteArray()); verify(imza)
        }
    } catch (e: Exception) { false }

    /** ISO 8601 süresini Türkçe yazar: P1Y → "yıl", P6M → "6 ay". */
    fun donem(iso: String): String {
        val m = Regex("""P(\d+)([YMWD])""").matchEntire(iso) ?: return ""
        val n = m.groupValues[1].toInt()
        val b = when (m.groupValues[2]) { "Y" -> "yıl"; "M" -> "ay"; "W" -> "hafta"; else -> "gün" }
        return if (n == 1) b else "$n $b"
    }
}

/** [Odeme]'nin ekrana bildirdiği olaylar. */
enum class Olay {
    /** Fiyat geldi ya da değişti. */ FIYAT,
    /** Abonelik var, uygulama açık. */ ACILDI,
    /** Kullanıcı "geri yükle" dedi ama bu hesapta abonelik yok. */ YOK,
    /** Ödeme alındı ama henüz onaylanmadı. */ BEKLIYOR,
    /** Satın alma penceresi kapatıldı. */ VAZGECTI,
    /** Mağazaya ulaşılamadı ya da ödeme tamamlanmadı. */ HATA
}
