package tr.ilacsayim

import android.annotation.SuppressLint
import android.content.Context
import android.provider.Settings
import android.util.Base64
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.util.Calendar

/**
 * Uygulama ilk açılışta kilitlidir. Telefona özel cihaz kodu gösterilir.
 * Şifre imzalıdır: "A" + YYAA (bitiş yılı ve ayı) + 86 karakter ECDSA P-256 imzası (base64url, r||s).
 * İmzalanan metin: "ilac-sayim|A|CIHAZKODU|YYAA". Uygulamada yalnızca açık anahtar vardır;
 * şifreyi yalnızca gizli anahtarı bilen (uygulama sahibi) üretebilir.
 * Şifre genelde link olarak gelir (https://ilacsayimi.github.io/ac.html#A...), elle yapıştırılabilir de.
 * Uygulama o ayın son günü bitene kadar açılır. Silinip yeniden kurulsa da
 * aynı şifre aynı tarihte biter, süre uzamaz.
 */
class License(private val ctx: Context) {
    private val p = ctx.getSharedPreferences("lic2", Context.MODE_PRIVATE)

    companion object {
        const val DAY = 24L * 60 * 60 * 1000
        private const val B32 = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"

        /** Doğrulama için açık anahtar (gizli değildir). */
        private const val PUB = "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAE3p3FxUCHgj2O/q5t26jPXZ+A6uwADLK6IA5+hhkxeCwk2xnUug5cxidaEgfYgzKkrwoMcmKJwYsjuPzhR0uZoA=="
        private val CODE = Regex("A(\\d{4})([A-Za-z0-9_-]{86})")

        /** Metnin (link ya da kod) içindeki imzalı şifreyi bulur: (YYAA, imza) ya da null. */
        fun parse(input: String): Pair<String, ByteArray>? {
            val m = CODE.find(input.filterNot { it.isWhitespace() }) ?: return null
            val sig = try { Base64.decode(m.groupValues[2], Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP) } catch (e: Exception) { return null }
            return if (sig.size == 64) m.groupValues[1] to sig else null
        }

        /** r||s (64 bayt) imzayı Java'nın beklediği DER biçimine çevirir. */
        private fun der(raw: ByteArray): ByteArray {
            fun part(b: ByteArray): ByteArray {
                var i = 0
                while (i < b.size - 1 && b[i] == 0.toByte()) i++
                val t = b.copyOfRange(i, b.size)
                return if ((t[0].toInt() and 0x80) != 0) byteArrayOf(0) + t else t
            }
            val r = part(raw.copyOfRange(0, 32)); val s = part(raw.copyOfRange(32, 64))
            val body = byteArrayOf(2, r.size.toByte()) + r + byteArrayOf(2, s.size.toByte()) + s
            return byteArrayOf(0x30, body.size.toByte()) + body
        }

        fun verify(device: String, yymm: String, sig: ByteArray): Boolean = try {
            val key = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(Base64.decode(PUB, Base64.DEFAULT)))
            Signature.getInstance("SHA256withECDSA").run {
                initVerify(key); update("ilac-sayim|A|$device|$yymm".toByteArray()); verify(der(sig))
            }
        } catch (e: Exception) { false }

        /** YYAA ayının son gününün bitişi (yerel saat). */
        fun endOf(yymm: String): Long {
            val y = 2000 + yymm.substring(0, 2).toInt()
            val m = yymm.substring(2, 4).toInt()
            val c = Calendar.getInstance()
            c.clear(); c.set(y, m - 1, 1, 0, 0, 0)
            c.add(Calendar.MONTH, 1)
            return c.timeInMillis
        }
    }

    /** Saat geri alınırsa en son görülen zaman kullanılır. */
    fun now(): Long {
        val real = System.currentTimeMillis()
        val last = p.getLong("last", 0L)
        val n = maxOf(real, last)
        if (n > last) p.edit().putLong("last", n).apply()
        return n
    }

    fun expiry(): Long = p.getLong("exp", 0L)

    fun activated(): Boolean = expiry() > 0L

    fun valid(): Boolean = now() < expiry()

    fun daysLeft(): Long = maxOf(0L, (expiry() - now() + DAY - 1) / DAY)

    @SuppressLint("HardwareIds")
    fun deviceCode(): String {
        val id = Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ANDROID_ID) ?: "x"
        val h = MessageDigest.getInstance("SHA-256").digest(("ilac-sayim:" + id).toByteArray())
        val sb = StringBuilder()
        for (i in 0 until 8) sb.append(B32[(h[i].toInt() and 0xff) % 32])
        return sb.substring(0, 4) + "-" + sb.substring(4)
    }

    /** 0: tamam, 1: şifre yanlış, 2: şifrenin süresi geçmiş, 3: eski tip (10 haneli) şifre. */
    fun tryUnlock(input: String): Int {
        val c = parse(input) ?: return if (input.filter { it.isDigit() }.length == 10 && input.none { it.isLetter() }) 3 else 1
        val yymm = c.first
        val m = yymm.substring(2).toInt()
        if (m !in 1..12) return 1
        if (!verify(deviceCode(), yymm, c.second)) return 1
        val e = endOf(yymm)
        if (e <= now()) return 2
        if (e > expiry()) p.edit().putLong("exp", e).apply()
        return 0
    }
}
