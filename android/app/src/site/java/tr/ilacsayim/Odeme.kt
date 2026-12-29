package tr.ilacsayim

import android.app.Activity

/** Siteden indirilen APK'da mağaza ödemesi yoktur; uygulama şifreyle açılır. Play sürümü: src/play. */
@Suppress("UNUSED_PARAMETER")
class Odeme(act: Activity, lic: License, olay: (Olay) -> Unit) {
    companion object { const val VAR = false }

    val fiyat: String? = null
    fun yenile(elle: Boolean = false) {}
    fun satinAl() {}
    fun yonet() {}
    fun kapat() {}
}
