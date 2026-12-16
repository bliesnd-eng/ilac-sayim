package tr.ilacsayim

import android.annotation.SuppressLint
import android.content.Context
import android.provider.Settings
import java.security.MessageDigest
import java.util.Calendar
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Uygulama ilk açılışta kilitlidir. Telefona özel cihaz kodu gösterilir.
 * Şifre 10 hanedir: YYAA (bitiş yılı ve ayı) + 6 haneli doğrulama.
 * Doğrulama = HMAC-SHA256(anahtar, "CIHAZKODU|YYAA") ilk 4 baytı & 0x7fffffff, mod 10^6.
 * Uygulama o ayın son günü bitene kadar açılır. Silinip yeniden kurulsa da
 * aynı şifre aynı tarihte biter, süre uzamaz.
 */
class License(private val ctx: Context) {
    private val p = ctx.getSharedPreferences("lic2", Context.MODE_PRIVATE)

    companion object {
        const val DAY = 24L * 60 * 60 * 1000
        private const val B32 = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"

        fun check(keyHex: String, device: String, yymm: String): String {
            val key = keyHex.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
            val mac = Mac.getInstance("HmacSHA256")
            mac.init(SecretKeySpec(key, "HmacSHA256"))
            val h = mac.doFinal("$device|$yymm".toByteArray())
            val v = ((h[0].toLong() and 0x7f) shl 24) or ((h[1].toLong() and 0xff) shl 16) or
                ((h[2].toLong() and 0xff) shl 8) or (h[3].toLong() and 0xff)
            return (v % 1_000_000L).toString().padStart(6, '0')
        }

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

    private fun key(): String = BuildConfig.LK.reversed()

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

    /** 0: tamam, 1: şifre yanlış, 2: şifrenin süresi geçmiş. */
    fun tryUnlock(input: String): Int {
        val d = input.filter { it.isDigit() }
        if (d.length != 10) return 1
        val yymm = d.substring(0, 4)
        val m = yymm.substring(2).toInt()
        if (m !in 1..12) return 1
        if (d.substring(4) != check(key(), deviceCode(), yymm)) return 1
        val e = endOf(yymm)
        if (e <= now()) return 2
        if (e > expiry()) p.edit().putLong("exp", e).apply()
        return 0
    }
}
