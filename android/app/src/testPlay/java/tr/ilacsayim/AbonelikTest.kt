package tr.ilacsayim

import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import android.widget.TextView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import java.time.Duration

/** Mağaza sürümü: ödeme gelince uygulama kendiliğinden açılır, abonelik bitince kapanır. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w390dp-h844dp-xhdpi")
class AbonelikTest {
    private val lic get() = License(RuntimeEnvironment.getApplication())
    private val gun = License.DAY

    private fun ac(): ActivityController<MainActivity> = Robolectric.buildActivity(MainActivity::class.java).setup().also { bekle() }
    private fun bekle() = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(6))
    private fun gorunen(v: View): List<View> = listOf(v) + if (v is ViewGroup) (0 until v.childCount).flatMap { gorunen(v.getChildAt(it)) } else emptyList()
    private fun MainActivity.hepsi() = gorunen(window.decorView)
    private fun MainActivity.metin() = hepsi().filterIsInstance<TextView>().joinToString("\n") { it.text }
    private fun MainActivity.uygulamada() = hepsi().any { it is WebView }
    private fun MainActivity.bas(t: String) { hepsi().filterIsInstance<TextView>().first { it.text.toString() == t && it.isClickable }.performClick(); bekle() }
    private fun MainActivity.olay(o: Olay) {
        MainActivity::class.java.getDeclaredMethod("odemeOlayi", Olay::class.java).apply { isAccessible = true }.invoke(this, o); bekle()
    }

    @Test fun odemeGelinceKendiligindenAcilir() {
        val a = ac().get()
        assertTrue(a.metin().contains("Tam sürümü aç"))
        assertFalse(a.metin().contains("WhatsApp"))
        a.bas("Tam sürümü aç")
        assertTrue(a.metin(), a.metin().contains("Fiyat alınıyor"))
        a.olay(Olay.BEKLIYOR)
        assertTrue(a.metin().contains("onay bekliyor"))
        assertFalse(a.uygulamada())
        lic.magaza(true); a.olay(Olay.ACILDI)
        assertTrue(a.uygulamada())
        assertTrue(lic.valid())
    }

    @Test fun aboneBilgilendirmeGormeden_acar() {
        lic.magaza(true)
        assertTrue(ac().get().uygulamada())
    }

    @Test fun abonelikBitinceKapanir() {
        val l = lic
        l.magaza(true); assertTrue(l.store())
        l.magaza(false); assertTrue(l.valid()); assertEquals(1L, l.daysLeft())
        // Bir gün sonra (saat ileri alınmış gibi) kapanır
        RuntimeEnvironment.getApplication().getSharedPreferences("lic2", 0).edit().putLong("last", System.currentTimeMillis() + 2 * gun).apply()
        assertFalse(l.valid()); assertTrue(l.activated())
    }

    @Test fun mevcutSifreGecerliKalir() {
        val son = System.currentTimeMillis() + 200 * gun
        RuntimeEnvironment.getApplication().getSharedPreferences("lic2", 0).edit().putLong("exp", son).apply()
        val l = lic
        l.magaza(false)
        assertTrue(l.valid()); assertFalse(l.store()); assertEquals(son, l.expiry())
        l.magaza(true); l.magaza(false)
        assertEquals(son, l.expiry())
    }

    @Test fun eczaciIzniAbonelikVarkenYardimciSayilmaz() {
        RuntimeEnvironment.getApplication().getSharedPreferences("lic2", 0).edit().putLong("exp", System.currentTimeMillis() + gun).putBoolean("yr", true).apply()
        assertTrue(lic.helper()); lic.magaza(true); assertFalse(lic.helper())
    }
}
