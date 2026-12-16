package tr.ilacsayim

import android.annotation.SuppressLint
import android.content.Context
import android.provider.Settings
import java.security.MessageDigest
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Kullanım süresi: ilk açılıştan itibaren 1 yıl. Süre dolunca telefona özel
 * cihaz kodu gösterilir; o koda ve yenileme sırasına göre üretilen 8 haneli
 * şifre girilince süre 1 yıl uzar.
 *
 * Şifre = HMAC-SHA256(anahtar, "CIHAZKODU|yenilemeNo") ilk 4 baytı, mod 10^8.
 */
class License(private val ctx: Context) {
    private val p = ctx.getSharedPreferences("lic", Context.MODE_PRIVATE)

    companion object {
        const val YEAR = 365L * 24 * 60 * 60 * 1000
        const val DAY = 24L * 60 * 60 * 1000
        private const val B32 = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"

        fun code(keyHex: String, device: String, n: Int): String {
            val key = keyHex.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
            val mac = Mac.getInstance("HmacSHA256")
            mac.init(SecretKeySpec(key, "HmacSHA256"))
            val h = mac.doFinal("$device|$n".toByteArray())
            val v = ((h[0].toLong() and 0x7f) shl 24) or ((h[1].toLong() and 0xff) shl 16) or
                ((h[2].toLong() and 0xff) shl 8) or (h[3].toLong() and 0xff)
            return (v % 100_000_000L).toString().padStart(8, '0')
        }
    }

    private fun key(): String = BuildConfig.LK.reversed()

    /** Saat geri alınırsa en son görülen zaman kullanılır. */
    fun now(): Long {
        val real = System.currentTimeMillis()
        val last = p.getLong("last", 0L)
        val n = maxOf(real, last)
        if (n > last) p.edit().putLong("last", n).apply()
        return n
    }

    fun expiry(): Long {
        var e = p.getLong("exp", 0L)
        if (e == 0L) {
            val start = now()
            e = start + YEAR
            p.edit().putLong("start", start).putLong("exp", e).apply()
        }
        return e
    }

    fun renewals(): Int = p.getInt("n", 0)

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

    /** Doğruysa süreyi 1 yıl uzatır. */
    fun tryUnlock(input: String): Boolean {
        val digits = input.filter { it.isDigit() }
        if (digits.length != 8) return false
        val n = renewals() + 1
        if (digits != code(key(), deviceCode(), n)) return false
        val e = maxOf(now(), expiry()) + YEAR
        p.edit().putLong("exp", e).putInt("n", n).apply()
        return true
    }
}
