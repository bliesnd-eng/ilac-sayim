package tr.ilacsayim

import android.util.Base64
import java.math.BigInteger
import java.security.KeyFactory
import java.security.PublicKey
import java.security.Signature
import java.security.spec.ECPoint
import java.security.spec.ECPrivateKeySpec
import java.security.spec.ECPublicKeySpec

/**
 * Çalışan izni: şifreli eczacı, çalışanlarının telefonlarına kendi telefonundan süreli izin verir. Sunucu yoktur.
 * Sitedeki aynısı index.html'de LIC içindedir; biri değişirse öteki de değişmeli (site ve APK izinleri birbirinde geçer).
 *
 * Yetki, eczacının şifre linkinin sonundadır: ".Yn-d-p.AÇIK.SERT.GIZLI" (p günde en çok n cihaza d günlük izin).
 *   AÇIK/GIZLI o şifreye özel anahtar çiftidir. SERT, uygulama sahibinin
 *   "ilac-sayim|Y|ECZACIKODU|YYAA|n-d-p|AÇIK" metnine attığı imzadır.
 * İzin: "Z<başlangıç dakikası, 36 tabanı>.CALISANKODU.ECZACIKODU.YYAA.n-d-p.AÇIK.SERT.IMZA".
 *   IMZA, eczacının gizli anahtarıyla "ilac-sayim|Z|CALISANKODU|başlangıç|AÇIK" imzasıdır.
 * Süre uzatma: başlangıcı eski iznin bitişi olan yeni bir izindir ([Helpers.extend]); bu yüzden çalışanın telefonu
 *   başlangıcı en çok d gün ileride olan izni de kabul eder.
 * Eczane adı (isteğe bağlı) ikisinin de sonundadır: ".N<ad, base64url>.<imza>"; imza uygulama sahibinin
 *   "ilac-sayim|N|ECZACIKODU|YYAA|AÇIK|<ad, base64url>" imzasıdır.
 */
object Izin {
    private const val B = "[A-Za-z0-9_-]"
    private val YETKI = Regex("[AW](\\d{4})$B{86}\\.Y((\\d{1,3})-(\\d{1,3})-(\\d{1,3}))\\.($B{86})\\.($B{86})\\.($B{43})(?:\\.N($B{1,80})\\.($B{86}))?")
    private val IZIN = Regex("Z([0-9a-z]{1,8})\\.([A-Z2-9]{8})\\.([A-Z2-9]{8})\\.(\\d{4})\\.(\\d{1,3}-(\\d{1,3})-\\d{1,3})\\.($B{86})\\.($B{86})\\.($B{86})(?:\\.N($B{1,80})\\.($B{86}))?")

    class Yetki(val text: String, val yymm: String, val limits: String, val devices: Int, val days: Int, val period: Int,
                val pub: String, val cert: String, val prv: String, val name: String, val nameText: String)
    /** of: izni veren eczanenin adı, yoksa eczacının cihaz kodu. */
    class Sure(val start: Long, val end: Long, val days: Int, val of: String)

    private fun clean(t: String) = t.filterNot { it.isWhitespace() }
    private fun dash(d: String) = d.substring(0, 4) + "-" + d.substring(4)
    private fun dec(t: String): ByteArray = Base64.decode(t, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)
    private fun enc(b: ByteArray): String = Base64.encodeToString(b, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)

    private fun certOk(device: String, yymm: String, limits: String, pub: String, cert: String): Boolean = try {
        yymm.substring(2).toInt() in 1..12 &&
            License.verifyText(License.ownerKey(), "ilac-sayim|Y|$device|$yymm|$limits|$pub", dec(cert))
    } catch (e: Exception) { false }

    /** İmzası doğruysa eczane adı, değilse boş. */
    private fun name(device: String, yymm: String, pub: String, nm: String, sig: String): String = try {
        if (nm.isNotEmpty() && License.verifyText(License.ownerKey(), "ilac-sayim|N|$device|$yymm|$pub|$nm", dec(sig))) String(dec(nm)) else ""
    } catch (e: Exception) { "" }

    private fun publicKey(pub: String): PublicKey {
        val b = dec(pub)
        val pt = ECPoint(BigInteger(1, b.copyOfRange(0, 32)), BigInteger(1, b.copyOfRange(32, 64)))
        return KeyFactory.getInstance("EC").generatePublic(ECPublicKeySpec(pt, License.ownerKey().params))
    }

    /** Şifre linkindeki yetki; yoksa ya da bu telefona ait değilse null. */
    fun yetki(input: String, device: String): Yetki? {
        val m = YETKI.find(clean(input)) ?: return null
        val g = m.groupValues
        if (!certOk(device, g[1], g[2], g[6], g[7])) return null
        val nm = name(device, g[1], g[6], g[9], g[10])
        return Yetki(m.value, g[1], g[2], g[3].toInt(), g[4].toInt(), g[5].toInt(), g[6], g[7], g[8],
            nm, if (nm.isEmpty()) "" else ".N${g[9]}.${g[10]}")
    }

    fun isGrant(input: String) = IZIN.containsMatchIn(clean(input))

    /** İzni doğrular (iki imza ve cihaz kodu); geçersizse null. */
    fun oku(input: String, device: String): Sure? = try {
        val g = IZIN.find(clean(input))!!.groupValues
        val ok = dash(g[2]) == device && certOk(dash(g[3]), g[4], g[5], g[7], g[8]) &&
            License.verifyText(publicKey(g[7]), "ilac-sayim|Z|${g[2]}|${g[1]}|${g[7]}", dec(g[9]))
        val start = g[1].toLong(36) * 60_000L
        if (ok) Sure(start, minOf(start + g[6].toInt() * License.DAY, License.endOf(g[4])), g[6].toInt(),
            name(dash(g[3]), g[4], g[7], g[10], g[11]).ifEmpty { "Eczacı " + dash(g[3]) }) else null
    } catch (e: Exception) { null }

    /** DER imzayı r||s (64 bayt) biçimine çevirir. */
    private fun raw(der: ByteArray): ByteArray {
        val out = ByteArray(64)
        var i = 2 // P-256 imzasında uzunluk her zaman tek bayttır
        for (part in 0..1) {
            val len = der[i + 1].toInt()
            val v = der.copyOfRange(i + 2, i + 2 + len).dropWhile { it == 0.toByte() }.toByteArray()
            v.copyInto(out, part * 32 + 32 - v.size)
            i += 2 + len
        }
        return out
    }

    /** Yeni izin metni; start dakika başına yuvarlanmış olmalı. */
    fun uret(a: Yetki, master: String, helper: String, start: Long): String {
        val key = KeyFactory.getInstance("EC").generatePrivate(ECPrivateKeySpec(BigInteger(1, dec(a.prv)), License.ownerKey().params))
        val s = (start / 60_000L).toString(36)
        val h = helper.replace("-", "")
        val sig = Signature.getInstance("SHA256withECDSA").run {
            initSign(key); update("ilac-sayim|Z|$h|$s|${a.pub}".toByteArray()); sign()
        }
        return listOf("Z$s", h, master.replace("-", ""), a.yymm, a.limits, a.pub, a.cert, enc(raw(sig))).joinToString(".") + a.nameText
    }
}
