package tr.ilacsayim

import android.Manifest
import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.VibrationEffect
import android.os.Vibrator
import android.provider.MediaStore
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.webkit.JavascriptInterface
import android.webkit.PermissionRequest
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import org.json.JSONArray
import org.json.JSONTokener
import java.io.ByteArrayInputStream
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : AppCompatActivity() {
    companion object {
        const val HOST = "appassets.androidplatform.net"
        const val START = "https://$HOST/index.html"
        const val OWNER_WA = "bliestz"
        const val RELEASES = "https://api.github.com/repos/bliesnd-eng/ilac-sayim/releases/latest"
        /** Deneme sürümünde (şifre yok ya da süresi dolmuş) telefon başına toplam paylaşılabilecek karekod. */
        const val TRIAL_MAX = Trial.MAX
        private const val CLOCK = "İki telefonun saati farklı. Tarih ve saati otomatiğe alıp yeniden deneyin."
    }

    private lateinit var lic: License
    private lateinit var trial: Trial
    private lateinit var helpers: Helpers
    private lateinit var odeme: Odeme
    private var ekran = ""
    /** Satın alma ekranındaki durum yazısı ve düğme; ekran kapalıyken null. */
    private var magazaDurum: TextView? = null
    private var magazaDugme: Button? = null
    private var web: WebView? = null
    private var scanner: Scanner? = null
    private var pendingLinear = false
    private var fileCb: ValueCallback<Array<Uri>>? = null
    private var photoUri: Uri? = null
    private var webPerm: PermissionRequest? = null

    private val camPerm = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) scanner?.open(pendingLinear)
        else Toast.makeText(this, "Kamera izni verilmedi.", Toast.LENGTH_LONG).show()
    }
    private val webCamPerm = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        val r = webPerm; webPerm = null
        if (r != null) { if (ok) r.grant(r.resources) else r.deny() }
    }
    private val photoCamPerm = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) launchCapture() else { fileCb?.onReceiveValue(null); fileCb = null }
    }
    private val takePic = registerForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val u = photoUri
        fileCb?.onReceiveValue(if (ok && u != null) arrayOf(u) else null); fileCb = null
    }
    private val pickFiles = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        val data = res.data
        val uris: Array<Uri>? = if (res.resultCode != RESULT_OK || data == null) null else {
            val cd = data.clipData
            if (cd != null) Array(cd.itemCount) { cd.getItemAt(it).uri } else data.data?.let { arrayOf(it) }
        }
        fileCb?.onReceiveValue(uris); fileCb = null
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        lic = License(this)
        trial = Trial(this, lic.deviceCode())
        helpers = Helpers(this, lic)
        handleLink(intent)
        odeme = Odeme(this, lic, ::odemeOlayi)
        odeme.yenile()
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                val s = scanner; val w = web
                when {
                    s != null && s.isOpen -> s.close()
                    ekran == "magaza" || ekran == "sifre" && Odeme.VAR -> startApp()
                    w != null && w.canGoBack() -> w.goBack()
                    w != null -> w.evaluateJavascript("window.__nBack ? window.__nBack() : false") { r -> if (r != "true") finish() }
                    else -> finish()
                }
            }
        })
        // Açılış: logo animasyonu → (deneme sürümündeyse) bilgilendirme → uygulama
        if (savedInstanceState == null) showSplash() else startApp()
    }

    // ---------------- lisans ekranı ----------------

    /** Android 15 uygulamayı ekranın kenarlarına kadar çizer: durum çubuğu, alt çubuk ve klavye kadar boşluk bırak. */
    private fun insets(v: View, bg: Int): View {
        v.setBackgroundColor(bg)
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(v) { view, wi ->
            val bars = wi.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars() or androidx.core.view.WindowInsetsCompat.Type.displayCutout())
            val ime = wi.getInsets(androidx.core.view.WindowInsetsCompat.Type.ime())
            view.setPadding(bars.left, bars.top, bars.right, maxOf(bars.bottom, ime.bottom))
            androidx.core.view.WindowInsetsCompat.CONSUMED
        }
        return v
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    /** Şifre linki (https://ilacsayimi.github.io/ac.html#A... ya da ilacsayim://ac#A...) ile açılış. true: kilit açıldı. */
    private fun handleLink(i: Intent?): Boolean {
        val d = i?.data ?: return false
        val text = d.toString()
        i.data = null
        if (License.parse(text) == null && !Izin.isGrant(text)) return false
        return when (lic.tryUnlock(text)) {
            0 -> { unlockedToast(); true }
            4 -> { Toast.makeText(this, CLOCK, Toast.LENGTH_LONG).show(); false }
            2 -> { Toast.makeText(this, "Bu şifrenin süresi geçmiş. Yeni şifre isteyin.", Toast.LENGTH_LONG).show(); false }
            else -> { Toast.makeText(this, "Bu şifre bu telefona ait değil. Cihaz kodunu kontrol edin.", Toast.LENGTH_LONG).show(); false }
        }
    }

    private fun unlockedToast() {
        if (lic.store()) { Toast.makeText(this, "Tam sürüm açık.", Toast.LENGTH_LONG).show(); return }
        val until = if (lic.helper()) helperUntil() + " saatine" else SimpleDateFormat("d MMMM yyyy", Locale("tr")).format(Date(lic.expiry() - 1000)) + " tarihine"
        Toast.makeText(this, "Uygulama açıldı: $until kadar", Toast.LENGTH_LONG).show()
    }

    private fun helperUntil(): String = SimpleDateFormat("d MMMM HH:mm", Locale("tr")).format(Date(lic.expiry()))

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (handleLink(intent)) recreate()
    }

    /** Kilidi açma ekranı: mağaza sürümünde satın alma, siteden indirilen APK'da şifre. */
    private fun showUnlock() { if (Odeme.VAR) showStore() else showLock() }

    private fun kapatWeb() {
        web?.let { (it.parent as? FrameLayout)?.removeAllViews(); it.destroy() }
        web = null; scanner = null
    }

    /** Mağaza sürümünde satın alma ekranı. Ödeme bitince [odemeOlayi] uygulamayı kendiliğinden açar. */
    private fun showStore() {
        ekran = "magaza"
        val red = 0xFFC8102E.toInt(); val gray = 0xFF5D5D5D.toInt()
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(32), dp(24), dp(24)); setBackgroundColor(Color.WHITE)
        }
        fun t(s: String, size: Float, bold: Boolean = false, color: Int = 0xFF151515.toInt()) = TextView(this).apply {
            text = s; textSize = size; setTextColor(color); if (bold) typeface = Typeface.DEFAULT_BOLD
            setPadding(0, dp(6), 0, dp(6))
        }
        fun b(s: String, go: () -> Unit) = Button(this).apply { text = s; setOnClickListener { go() } }
        fun add(v: View, h: Int = 52) = col.addView(v, LinearLayout.LayoutParams(-1, dp(h)).apply { topMargin = dp(10) })
        val abone = lic.store()
        col.addView(t(if (abone) "Tam sürüm açık" else "Tam sürüm", 28f, true, red))
        if (abone) {
            col.addView(t("Aboneliğiniz etkin. Kartınızı değiştirmek ya da aboneliği iptal etmek için Google Play'deki abonelik sayfasını açın.", 17f))
            add(b("Aboneliği yönet") { odeme.yonet() })
        } else {
            listOf("Karekod sınırı olmadan sayım ve paylaşım", "Yedek dosyası alma ve geri yükleme",
                "Aynı Google hesabını kullanan telefonlarınızda da açılır").forEach { col.addView(t("•  $it", 17f)) }
            magazaDurum = t("", 16f, true, red).also { col.addView(it) }
            magazaDugme = b("Satın al") { magazaDurum?.text = ""; odeme.satinAl() }.apply {
                textSize = 18f; setBackgroundColor(red); setTextColor(Color.WHITE)
            }.also { add(it, 56) }
            col.addView(t("Ödeme Google Play üzerinden alınır ve onaylanınca uygulama kendiliğinden açılır. Abonelik, iptal etmedikçe her dönem sonunda aynı süre için yenilenir. İstediğiniz zaman Google Play > Abonelikler bölümünden iptal edebilirsiniz; ödediğiniz dönemin sonuna kadar açık kalır.", 14f, false, gray))
            add(b("Satın alımı geri yükle") { magazaDurum?.text = "Kontrol ediliyor…"; odeme.yenile(true) })
            add(b("Şifrem ya da eczacı iznim var") { showLock() })
        }
        add(b("Kullanım Sözleşmesi") { ac("https://ilacsayimi.github.io/#sozlesme") })
        add(b("Gizlilik Politikası") { ac("https://ilacsayimi.github.io/#gizlilik") })
        add(b(if (lic.valid()) "Uygulamaya dön" else "Deneme sürümüyle devam et") { startApp() })
        kapatWeb()
        setContentView(insets(ScrollView(this).apply { addView(col) }, Color.WHITE))
        androidx.core.view.WindowCompat.getInsetsController(window, window.decorView).apply { isAppearanceLightStatusBars = true; isAppearanceLightNavigationBars = true }
        if (!abone) { fiyatYaz(); odeme.yenile() }
    }

    private fun ac(url: String) { try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } catch (_: Exception) {} }

    private fun fiyatYaz() {
        val f = odeme.fiyat
        magazaDugme?.apply { text = if (f == null) "Fiyat alınıyor…" else "Satın al: $f"; isEnabled = f != null }
    }

    private fun odemeOlayi(o: Olay) {
        if (isFinishing) return
        when (o) {
            Olay.FIYAT -> fiyatYaz()
            Olay.ACILDI -> when (ekran) {
                "bilgi", "magaza", "sifre" -> { unlockedToast(); startApp() }
                "uygulama" -> if (!validAtStart) {
                    // Sayım sürüyor olabilir: sayfayı yenilemeden yalnızca deneme uyarılarını kaldır
                    validAtStart = true; unlockedToast()
                    web?.evaluateJavascript("window.__nLic && window.__nLic()", null)
                }
            }
            Olay.BEKLIYOR -> magazaDurum?.text = "Ödemeniz onay bekliyor. Onaylanınca uygulama kendiliğinden açılır."
            Olay.YOK -> magazaDurum?.text = "Bu Google hesabında etkin abonelik bulunamadı. Play Store'da satın aldığınız hesabın açık olduğunu kontrol edin."
            Olay.VAZGECTI -> magazaDurum?.text = ""
            Olay.HATA -> magazaDurum?.text = "Google Play'e ulaşılamadı ya da ödeme tamamlanmadı. İnternet bağlantınızı ve Play Store'da oturum açık olduğunu kontrol edip yeniden deneyin."
        }
    }

    override fun onDestroy() { odeme.kapat(); super.onDestroy() }

    private fun showLock() {
        ekran = "sifre"
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(40), dp(24), dp(24))
            setBackgroundColor(Color.WHITE)
        }
        fun t(s: String, size: Float, bold: Boolean = false, color: Int = 0xFF151515.toInt()) = TextView(this).apply {
            text = s; textSize = size; setTextColor(color); if (bold) typeface = Typeface.DEFAULT_BOLD
            setPadding(0, dp(6), 0, dp(6)); setTextIsSelectable(true)
        }
        val first = !lic.activated()
        val inTrial = !lic.valid()
        col.addView(t(when { !inTrial -> "Kullanım süresini uzat"; first -> "Şifre girin"; else -> "Kullanım süresi doldu" }, 24f, true, 0xFFC8102E.toInt()))
        col.addView(t(when {
            Odeme.VAR -> "Eczacınız size izin verecekse aşağıdaki cihaz kodunu ona gönderin. Size gelen linke dokunun ya da linki buraya yapıştırın. Daha önce aldığınız şifre de geçerlidir."
            !inTrial -> "Yeni şifreyi girerseniz süre şifredeki tarihe kadar uzar."
            first -> "Şu an deneme sürümünü kullanıyorsunuz: bütün özellikler açık. " + (if (trial.expired()) "${Trial.DAYS} günlük deneme süresi doldu." else "${Trial.DAYS} gün içinde bu telefondan toplam $TRIAL_MAX karekod paylaşabilirsiniz (kalan ${trial.left()} karekod, ${trial.daysLeft()} gün).") + " Sınırsız kullanım için aşağıdaki cihaz kodunu uygulama sahibine iletin, size bu telefona özel bir şifre verilecek."
            else -> "Okutmaya devam edebilirsiniz, ancak paylaşmak için yeni şifre gerekir. Aşağıdaki cihaz kodunu uygulama sahibine iletin."
        }, 16f))
        col.addView(t("Cihaz kodu", 14f, false, 0xFF5D5D5D.toInt()))
        col.addView(t(lic.deviceCode(), 34f, true))
        val wa = Button(this).apply {
            text = "WhatsApp ile uygulama sahibine gönder"
            setBackgroundColor(0xFF25D366.toInt()); setTextColor(Color.WHITE)
            setOnClickListener { contactOwner() }
        }
        if (!Odeme.VAR) col.addView(wa)
        val share = Button(this).apply {
            text = if (Odeme.VAR) "Cihaz kodunu gönder" else "Başka bir yolla gönder"
            setOnClickListener {
                val msg = "İlaç Sayım cihaz kodu: ${lic.deviceCode()}"
                startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, msg), "Cihaz kodunu gönder"))
            }
        }
        col.addView(share)
        val input = EditText(this).apply {
            hint = "Şifreyi ya da linki yapıştırın"; textSize = 15f
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            minLines = 2; maxLines = 4
            gravity = Gravity.CENTER
            setTextColor(0xFF151515.toInt()); setHintTextColor(0xFF8A8A8A.toInt())
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(0xFFF3F3F1.toInt()); cornerRadius = dp(10).toFloat()
                setStroke(dp(2), 0xFFC8102E.toInt())
            }
            setPadding(dp(12), dp(14), dp(12), dp(14))
        }
        col.addView(t("Şifre", 14f, false, 0xFF5D5D5D.toInt()))
        col.addView(t("Şifre size link olarak gelir: linke dokunmanız yeterli. Açılmazsa linki kopyalayıp buraya yapıştırın.", 14f, false, 0xFF5D5D5D.toInt()))
        col.addView(input, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
        col.addView(Button(this).apply {
            text = "Panodan yapıştır"
            setOnClickListener {
                val cm = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
                val clip = cm.primaryClip
                if (clip != null && clip.itemCount > 0) input.setText(clip.getItemAt(0).coerceToText(this@MainActivity))
            }
        })
        val err = t("", 15f, false, 0xFFC8102E.toInt())
        val ok = Button(this).apply {
            text = "Aç"
            setBackgroundColor(0xFFC8102E.toInt()); setTextColor(Color.WHITE)
            setOnClickListener {
                when (lic.tryUnlock(input.text.toString())) {
                    0 -> { unlockedToast(); startApp() }
                    2 -> err.text = "Bu şifrenin süresi geçmiş. Yeni şifre isteyin."
                    4 -> err.text = CLOCK
                    3 -> err.text = "10 haneli eski şifreler artık geçmiyor. Uygulama sahibinden yeni şifre (link) isteyin."
                    else -> err.text = "Şifre yanlış. Cihaz kodunu kontrol edin."
                }
            }
        }
        col.addView(ok)
        col.addView(err)
        col.addView(Button(this).apply { text = if (inTrial) "Deneme sürümüyle devam et" else "Vazgeç"; setOnClickListener { startApp() } })
        col.addView(t("Bu uygulama İsmail Emre SÜRMELİ tarafından hazırlanmıştır.", 13f, false, 0xFF5D5D5D.toInt()))
        kapatWeb()
        setContentView(insets(ScrollView(this).apply { addView(col) }, Color.WHITE))
        androidx.core.view.WindowCompat.getInsetsController(window, window.decorView).apply { isAppearanceLightStatusBars = true; isAppearanceLightNavigationBars = true }
    }

    // ---------------- açılış animasyonu ve bilgilendirme ----------------

    private fun showSplash() {
        val red = 0xFFC8102E.toInt()
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
            setBackgroundColor(red)
        }
        val logo = android.widget.ImageView(this).apply {
            setImageResource(R.drawable.logo)
            alpha = 0f; scaleX = 0.4f; scaleY = 0.4f
        }
        col.addView(logo, LinearLayout.LayoutParams(dp(120), dp(120)))
        val title = TextView(this).apply {
            text = "Eczane İlaç Sayım"; textSize = 30f; setTextColor(Color.WHITE); typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER; alpha = 0f; translationY = dp(24).toFloat()
            setPadding(dp(16), dp(20), dp(16), dp(6))
        }
        col.addView(title, LinearLayout.LayoutParams(-1, -2))
        val sub = TextView(this).apply {
            text = "Karekod ile hızlı ilaç sayımı"; textSize = 16f; setTextColor(0xE6FFFFFF.toInt())
            gravity = Gravity.CENTER; alpha = 0f
        }
        col.addView(sub, LinearLayout.LayoutParams(-1, -2))
        setContentView(insets(col, red))
        androidx.core.view.WindowCompat.getInsetsController(window, window.decorView).apply { isAppearanceLightStatusBars = false; isAppearanceLightNavigationBars = false }
        val ease = android.view.animation.OvershootInterpolator(1.4f)
        logo.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(1000).setInterpolator(ease).start()
        title.animate().alpha(1f).translationY(0f).setStartDelay(700).setDuration(800).start()
        sub.animate().alpha(1f).setStartDelay(1300).setDuration(700).start()
        col.postDelayed({
            if (isFinishing) return@postDelayed
            col.animate().alpha(0f).setDuration(400).withEndAction {
                if (!lic.valid()) { introShown = true; showIntro() } else startApp()
            }.start()
        }, 3500)
    }

    /** Deneme sürümü bilgilendirmesi: okuyup "Anladım"a basınca uygulama açılır. */
    private fun showIntro() {
        ekran = "bilgi"
        val red = 0xFFC8102E.toInt()
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(32), dp(24), dp(24))
            setBackgroundColor(Color.WHITE)
        }
        fun t(s: String, size: Float, bold: Boolean = false, color: Int = 0xFF151515.toInt()) = TextView(this).apply {
            text = s; textSize = size; setTextColor(color); if (bold) typeface = Typeface.DEFAULT_BOLD
            setPadding(0, dp(6), 0, dp(6))
        }
        val expiredLic = lic.activated()
        val left = trialLeft()
        col.addView(t(if (expiredLic) "Kullanım süresi doldu" else "Deneme sürümü", 28f, true, red))
        if (expiredLic) {
            col.addView(t(if (lic.helper()) "Eczacının verdiği süre doldu. Uygulamayı açıp okutmaya devam edebilirsiniz, ancak dosya paylaşmak için eczacınızdan yeni izin isteyin."
                else (if (Odeme.VAR) "Tam sürüm süreniz doldu." else "Şifrenizin süresi doldu.") + " Uygulamayı açıp okutmaya devam edebilirsiniz, ancak dosya paylaşmak için ${if (Odeme.VAR) "tam sürüm" else "yeni şifre"} gerekir.", 17f))
        } else {
            col.addView(t("Hoş geldiniz! Uygulamayı ücretsiz deneyebilirsiniz.", 17f))
            val items = listOf(
                "Kamera ile okutma ve bütün özellikler açıktır.",
                "Deneme süresi ilk açılıştan itibaren ${Trial.DAYS} gündür.",
                "Bu süre içinde toplam ${Trial.MAX} karekod paylaşabilirsiniz (.txt dosyası, indirme ya da kopyalama).",
                "Daha önce paylaştığınız karekodları tekrar paylaşmak hakkınızdan düşmez.",
                "Deneme hakkı bir kerelik: uygulamayı silip yeniden kurmak hakkı yenilemez.",
                "Deneme sürümünde yedek dosyası alınamaz."
            )
            items.forEach { col.addView(t("•  $it", 16f)) }
            val box = t(if (trial.expired()) "Deneme süreniz doldu. Paylaşmak için $gerek gerekir."
                else "Kalan hakkınız: $left karekod · ${trial.daysLeft()} gün", 17f, true, red).apply {
                background = android.graphics.drawable.GradientDrawable().apply { setColor(0xFFFDECEE.toInt()); cornerRadius = dp(10).toFloat() }
                setPadding(dp(14), dp(12), dp(14), dp(12))
            }
            col.addView(box, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10); bottomMargin = dp(6) })
        }
        if (!Odeme.VAR) col.addView(t("Sınırsız kullanım için aşağıdaki cihaz kodunu uygulama sahibine iletin, size bu telefona özel şifre verilecek.", 15f, false, 0xFF5D5D5D.toInt()))
        col.addView(t("Cihaz kodu: ${lic.deviceCode()}", 18f, true).apply { setTextIsSelectable(true) })
        col.addView(t("Eczanede çalışıyorsanız bu kodu eczacınıza söyleyin: kendi telefonundan size süreli izin verebilir.", 15f, false, 0xFF5D5D5D.toInt()))
        val ok = Button(this).apply {
            text = "Anladım"; textSize = 18f
            setBackgroundColor(red); setTextColor(Color.WHITE)
            setOnClickListener { startApp() }
        }
        col.addView(ok, LinearLayout.LayoutParams(-1, dp(56)).apply { topMargin = dp(16) })
        col.addView(Button(this).apply {
            text = if (Odeme.VAR) "Tam sürümü aç" else "WhatsApp ile iletişime geç"
            setBackgroundColor(if (Odeme.VAR) 0xFF1B7F3B.toInt() else 0xFF25D366.toInt()); setTextColor(Color.WHITE)
            setOnClickListener { if (Odeme.VAR) showStore() else contactOwner() }
        }, LinearLayout.LayoutParams(-1, dp(52)).apply { topMargin = dp(10) })
        col.addView(Button(this).apply { text = if (Odeme.VAR) "Şifrem ya da eczacı iznim var" else "Şifrem var"; setOnClickListener { showLock() } },
            LinearLayout.LayoutParams(-1, dp(52)).apply { topMargin = dp(10) })
        col.addView(t("Bu uygulama İsmail Emre SÜRMELİ tarafından hazırlanmıştır.", 13f, false, 0xFF5D5D5D.toInt()).apply { gravity = Gravity.CENTER; setPadding(0, dp(16), 0, 0) })
        col.alpha = 0f
        setContentView(insets(ScrollView(this).apply { addView(col) }, Color.WHITE))
        androidx.core.view.WindowCompat.getInsetsController(window, window.decorView).apply { isAppearanceLightStatusBars = true; isAppearanceLightNavigationBars = true }
        col.animate().alpha(1f).setDuration(300).start()
    }

    // ---------------- uygulama ----------------

    @SuppressLint("SetJavaScriptEnabled")
    private fun startApp() {
        ekran = "uygulama"; magazaDurum = null; magazaDugme = null
        val root = FrameLayout(this)
        val w = WebView(this)
        web = w
        w.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = false
            allowFileAccess = false
            databaseEnabled = true
        }
        w.addJavascriptInterface(Bridge(), "AndroidBridge")
        w.addJavascriptInterface(ScanBridge(), "AndroidScanner")
        w.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView, req: WebResourceRequest): WebResourceResponse? {
                val u = req.url
                if (u.host == HOST && (u.path == "/index.html" || u.path == "/" || u.path.isNullOrEmpty())) {
                    val html = Page.html(applicationContext)
                    lastCheck = System.currentTimeMillis()
                    if (Page.needRetry) checkPage()
                    return WebResourceResponse("text/html", "utf-8", ByteArrayInputStream(html.toByteArray(Charsets.UTF_8)))
                }
                if (u.host == HOST) {
                    val path = u.path ?: return null
                    val b = Page.file(applicationContext, path)
                        ?: return WebResourceResponse("text/plain", "utf-8", 404, "Yok", null, ByteArrayInputStream(ByteArray(0)))
                    return WebResourceResponse(Page.mime(path), "utf-8", ByteArrayInputStream(b))
                }
                return null
            }

            override fun shouldOverrideUrlLoading(view: WebView, req: WebResourceRequest): Boolean {
                val u = req.url
                if (u.host == HOST) return false
                try { startActivity(Intent(Intent.ACTION_VIEW, u)) } catch (_: Exception) {}
                return true
            }
        }
        w.webChromeClient = object : WebChromeClient() {
            override fun onPermissionRequest(request: PermissionRequest) {
                runOnUiThread {
                    if (request.resources.contains(PermissionRequest.RESOURCE_VIDEO_CAPTURE)) {
                        if (ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
                            request.grant(request.resources)
                        else { webPerm = request; webCamPerm.launch(Manifest.permission.CAMERA) }
                    } else request.deny()
                }
            }

            override fun onShowFileChooser(view: WebView, cb: ValueCallback<Array<Uri>>, params: FileChooserParams): Boolean {
                fileCb?.onReceiveValue(null)
                fileCb = cb
                val accept = params.acceptTypes.joinToString(",")
                if (params.isCaptureEnabled && accept.contains("image")) {
                    if (ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) launchCapture()
                    else photoCamPerm.launch(Manifest.permission.CAMERA)
                    return true
                }
                val i = Intent(Intent.ACTION_GET_CONTENT).addCategory(Intent.CATEGORY_OPENABLE)
                val mimes = params.acceptTypes.filter { it.contains("/") }.toTypedArray()
                i.type = if (mimes.size == 1) mimes[0] else "*/*"
                if (mimes.size > 1) i.putExtra(Intent.EXTRA_MIME_TYPES, mimes)
                if (params.mode == FileChooserParams.MODE_OPEN_MULTIPLE) i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                try { pickFiles.launch(i) } catch (e: Exception) { fileCb = null; return false }
                return true
            }
        }
        root.addView(w, FrameLayout.LayoutParams(-1, -1))
        val sc = Scanner(this, this,
            send = { arr, cb ->
                w.evaluateJavascript("window.__nCodes ? window.__nCodes(" + arr.toString() + ") : null") { r ->
                    cb(try { JSONTokener(r).nextValue() as? String } catch (_: Exception) { null })
                }
            },
            onClose = { w.evaluateJavascript("window.__nClose && window.__nClose()", null) },
            onNew = { vibrate(60) })
        scanner = sc
        root.addView(sc, FrameLayout.LayoutParams(-1, -1))
        setContentView(insets(root, 0xFFC8102E.toInt()))
        androidx.core.view.WindowCompat.getInsetsController(window, window.decorView).apply { isAppearanceLightStatusBars = false; isAppearanceLightNavigationBars = false }
        // Sayım sırasında ekran kararmasın
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        w.loadUrl(START)
        if (!Odeme.VAR) checkUpdate()

        validAtStart = lic.valid()
        if (!validAtStart) {
            if (introShown) return
            if (lic.activated()) trialDialog("Kullanım süresi doldu",
                "Okutmaya devam edebilirsiniz, ancak paylaşmak için $gerekYeni", null)
            else Toast.makeText(this, when {
                trial.expired() -> "Deneme süresi doldu. Paylaşmak için $gerek gerekir."
                trial.left() > 0 -> "Deneme sürümü: kalan ${trial.left()} karekod, ${trial.daysLeft()} gün."
                else -> "Deneme hakkınız doldu. Paylaşmak için $gerek gerekir."
            }, Toast.LENGTH_LONG).show()
            return
        }
        if (lic.helper()) {
            Toast.makeText(this, "${lic.helperOf().ifEmpty { "Eczacı" }}: izniniz ${helperUntil()} saatine kadar geçerli.", Toast.LENGTH_LONG).show()
            return
        }
        if (lic.store()) return
        val left = lic.daysLeft()
        if (left <= 30) {
            AlertDialog.Builder(this)
                .setTitle("Kullanım süresi azaldı")
                .setMessage("Uygulamanın kullanım süresinin dolmasına $left gün kaldı. ${if (Odeme.VAR) "Sonrasında abonelikle devam edebilirsiniz." else "Süreyi uzatmak için şifre girebilirsiniz."}")
                .setPositiveButton(if (Odeme.VAR) "Tam sürüm" else "Şifre gir") { _, _ -> showUnlock() }
                .setNegativeButton("Sonra", null)
                .show()
        }
    }

    /** Günde bir kez GitHub'da yeni APK sürümü var mı diye bakar. */
    private fun checkUpdate() {
        val prefs = getSharedPreferences("upd", MODE_PRIVATE)
        val now = System.currentTimeMillis()
        if (now - prefs.getLong("t", 0L) < License.DAY) return
        Thread {
            try {
                val con = java.net.URL(RELEASES).openConnection() as java.net.HttpURLConnection
                con.connectTimeout = 8000; con.readTimeout = 15000
                con.setRequestProperty("Accept", "application/vnd.github+json")
                if (con.responseCode != 200) return@Thread
                val j = org.json.JSONObject(con.inputStream.bufferedReader().use { it.readText() })
                con.disconnect()
                prefs.edit().putLong("t", now).apply()
                val tag = j.optString("tag_name")
                val m = Regex("""^apk-v1\.(\d+)$""").find(tag) ?: return@Thread
                val code = m.groupValues[1].toInt()
                if (code <= BuildConfig.VERSION_CODE) return@Thread
                if (prefs.getInt("skip", 0) == code) return@Thread
                val assets = j.optJSONArray("assets")
                var url = j.optString("html_url")
                if (assets != null) for (i in 0 until assets.length()) {
                    val a = assets.getJSONObject(i)
                    if (a.optString("name").endsWith(".apk")) url = a.optString("browser_download_url")
                }
                runOnUiThread {
                    if (isFinishing) return@runOnUiThread
                    AlertDialog.Builder(this)
                        .setTitle("Yeni sürüm var")
                        .setMessage("İlaç Sayım 1.$code yayımlandı (sizdeki 1.${BuildConfig.VERSION_CODE}). İndirip kurduğunuzda sayımlarınız ve şifreniz korunur.")
                        .setPositiveButton("İndir") { _, _ -> try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } catch (_: Exception) {} }
                        .setNeutralButton("Bu sürümü atla") { _, _ -> prefs.edit().putInt("skip", code).apply() }
                        .setNegativeButton("Sonra", null)
                        .show()
                }
            } catch (_: Exception) {
            }
        }.start()
    }

    private fun launchCapture() {
        val f = File(cacheDir, "foto_${System.currentTimeMillis()}.jpg")
        val u = FileProvider.getUriForFile(this, "tr.ilacsayim.files", f)
        photoUri = u
        try { takePic.launch(u) } catch (e: Exception) { fileCb?.onReceiveValue(null); fileCb = null }
    }

    @Volatile private var lastCheck = 0L
    private var askOpen = false

    /** Arka planda sitenin yeni hâline bakar; varsa yenilemeyi önerir. */
    private fun checkPage() {
        if (Odeme.VAR) return // mağaza sürümü yalnızca içindeki sayfayı kullanır
        lastCheck = System.currentTimeMillis()
        Thread {
            if (Page.refresh(applicationContext) == Page.NEW) runOnUiThread {
                val w = web ?: return@runOnUiThread
                if (askOpen || isFinishing) return@runOnUiThread
                if (scanner?.isOpen == true) { w.postDelayed({ checkPageAsk() }, 5000); return@runOnUiThread }
                checkPageAsk()
            }
        }.start()
    }

    private fun checkPageAsk() {
        val w = web ?: return
        if (askOpen || isFinishing) return
        if (scanner?.isOpen == true) { w.postDelayed({ checkPageAsk() }, 5000); return }
        askOpen = true
        AlertDialog.Builder(this)
            .setTitle("Uygulama güncellendi")
            .setMessage("Uygulamanın yeni hâli indirildi. Şimdi yenilensin mi? Sayımlarınız kaybolmaz.")
            .setPositiveButton("Yenile") { _, _ -> web?.reload() }
            .setNegativeButton("Sonra", null)
            .setOnDismissListener { askOpen = false }
            .show()
    }

    override fun onResume() {
        super.onResume()
        // Ödeme başka yerde onaylanmış ya da abonelik değişmiş olabilir
        if (ekran.isNotEmpty()) odeme.yenile()
        // Uygulamaya 5 dakikadan uzun süre sonra dönülürse yeni hâline bak
        if (web != null && lastCheck > 0 && System.currentTimeMillis() - lastCheck > 5 * 60 * 1000) checkPage()
        // Uygulama açıkken süre dolarsa deneme sürümüne geç
        if (web != null && validAtStart && !lic.valid()) {
            validAtStart = false
            web?.reload()
            trialDialog("Kullanım süresi doldu",
                "Okutmaya devam edebilirsiniz, ancak paylaşmak için ${if (Odeme.VAR) "tam sürüm" else "yeni şifre"} gerekir.", null)
        }
    }

    private fun vibrate(ms: Long) {
        if (ms <= 0) return
        try {
            val v = getSystemService(VIBRATOR_SERVICE) as Vibrator
            if (Build.VERSION.SDK_INT >= 26) v.vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE))
            else @Suppress("DEPRECATION") v.vibrate(ms)
        } catch (_: Exception) {}
    }

    private var validAtStart = false
    private var introShown = false

    private val gerek = if (Odeme.VAR) "tam sürüm" else "şifre"
    private val gerekUzun = if (Odeme.VAR) "tam sürüm gerekir." else "şifre gerekir. Şifre için uygulama sahibiyle iletişime geçin."
    private val gerekYeni = if (Odeme.VAR) "tam sürüm gerekir." else "yeni şifre gerekir. Şifre için uygulama sahibiyle iletişime geçin."

    private fun contactOwner() {
        val msg = "Merhaba, İlaç Sayım uygulaması ${if (Odeme.VAR) "hakkında yazıyorum" else "için şifre istiyorum"}. Cihaz kodum: ${lic.deviceCode()}"
        val u = Uri.parse("https://wa.me/$OWNER_WA?text=" + Uri.encode(msg))
        try { startActivity(Intent(Intent.ACTION_VIEW, u)) } catch (_: Exception) {
            Toast.makeText(this, "WhatsApp açılamadı. WhatsApp'ta @bliestz kullanıcısına cihaz kodunuzu iletin.", Toast.LENGTH_LONG).show()
        }
    }

    /** Deneme sürümü uyarısı. go verilirse "devam" düğmesi de çıkar. */
    private fun trialDialog(title: String, msg: String, goText: String?, go: (() -> Unit)? = null) {
        if (isFinishing) return
        val b = AlertDialog.Builder(this).setTitle(title).setMessage(msg)
        if (Odeme.VAR) { if (go != null) b.setNeutralButton("Tam sürümü aç") { _, _ -> showStore() } }
        else b.setNeutralButton("İletişime geç") { _, _ -> contactOwner() }
        if (go != null) b.setPositiveButton(goText ?: "Devam") { _, _ -> go() }.setNegativeButton("Vazgeç", null)
        else b.setPositiveButton(if (Odeme.VAR) "Tam sürümü aç" else "Şifre gir") { _, _ -> showUnlock() }.setNegativeButton("Kapat", null)
        b.show()
    }

    private val codeLine = Regex("""\d{8,}""")

    /**
     * Deneme sürümünde uygulamadan çıkan her metin buradan geçer (paylaş, indir, kopyala).
     * Telefon başına toplam TRIAL_MAX farklı karekod, ilk açılıştan sonraki Trial.DAYS gün içinde çıkabilir (bir kerelik hak; daha önce paylaşılanlar
     * yeniden paylaşılabilir). Yedek (.json) deneme sürümünde verilmez.
     */
    private fun limited(name: String, text: String, out: (String) -> Unit) {
        if (lic.valid()) { out(text); return }
        if (name.lowercase(Locale.ROOT).endsWith(".json") || text.trimStart().startsWith("{")) {
            val n = try { org.json.JSONObject(text).optJSONArray("items")?.length() ?: 0 } catch (_: Exception) { -1 }
            if (n == 0) { out(text); return }
            if (n > 0) {
                trialDialog("Deneme sürümü",
                    "Yedek dosyası bütün karekodları içerdiği için deneme sürümünde yedek alınamaz.${if (Odeme.VAR) "" else " Şifre için uygulama sahibiyle iletişime geçin."}", null)
                return
            }
        }
        val lines = text.split("\n")
        var total = 0
        val fresh = LinkedHashSet<String>()
        val dropped = HashSet<Int>()
        var left = trialLeft()
        // Süre dolduysa (deneme ya da şifre) daha önce paylaşılanlar dahil hiçbir karekod çıkmaz
        val closed = lic.activated() || trial.expired()
        lines.forEachIndexed { i, l ->
            if (!codeLine.containsMatchIn(l)) return@forEachIndexed
            total++
            val k = trial.keyOf(l)
            if (closed) { dropped.add(i); return@forEachIndexed }
            if (trial.isUsed(k) || k in fresh) return@forEachIndexed
            if (left > 0) { fresh.add(k); left-- } else dropped.add(i)
        }
        val go: (String) -> Unit = { t ->
            trial.mark(fresh)
            out(t)
            Toast.makeText(this, if (trialLeft() > 0) "Deneme sürümü: kalan ${trial.left()} karekod, ${trial.daysLeft()} gün." else "Deneme hakkınız doldu.", Toast.LENGTH_LONG).show()
        }
        if (dropped.isEmpty()) { go(text); return }
        val sendable = total - dropped.size
        if (sendable == 0 && lic.activated()) {
            trialDialog("Kullanım süresi doldu", "Okutmaya devam edebilirsiniz, ancak paylaşmak için $gerekYeni", null)
            return
        }
        if (sendable == 0 && trial.expired()) {
            trialDialog("Deneme süresi doldu",
                "Deneme sürümü ilk açılıştan sonra ${Trial.DAYS} gün geçerlidir ve bu süre doldu. Okutmaya devam edebilirsiniz; paylaşmak için $gerekUzun", null)
            return
        }
        if (sendable == 0) {
            trialDialog("Deneme hakkınız doldu",
                "Deneme sürümünde bu telefondan toplam $TRIAL_MAX karekod paylaşılabilir ve bu hak kullanıldı. Okutmaya devam edebilirsiniz; paylaşmak için $gerekUzun", null)
            return
        }
        val shortText = lines.filterIndexed { i, _ -> i !in dropped }.joinToString("\n")
        trialDialog("Deneme sürümü",
            "Deneme sürümünde bu telefondan toplam $TRIAL_MAX karekod paylaşılabilir. Bu listede $total karekod var; yalnızca $sendable tanesi gönderilecek, gerisi için hakkınız kalmadı. Fazlası için ${if (Odeme.VAR) "tam sürüm gerekir." else "uygulama sahibiyle iletişime geçin."}",
            "$sendable karekodu gönder") { go(shortText) }
    }

    /** Şifresi olup süresi dolan telefonda deneme hakkı yoktur. */
    private fun trialLeft(): Int = if (lic.activated()) 0 else trial.left()

    private fun shareTxtFile(name: String, text: String) {
        val dir = File(cacheDir, "paylas").apply { mkdirs() }
        val safe = name.replace(Regex("[\\\\/:*?\"<>|\\s]"), "_")
        val f = File(dir, safe); f.writeText(text)
        val u = FileProvider.getUriForFile(this, "tr.ilacsayim.files", f)
        val i = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_STREAM, u)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        i.clipData = ClipData.newRawUri(safe, u)
        startActivity(Intent.createChooser(i, "Paylaş"))
    }

    private fun saveToDownloads(name: String, text: String): Boolean = try {
        if (Build.VERSION.SDK_INT >= 29) {
            val cv = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, name)
                put(MediaStore.Downloads.MIME_TYPE, Page.mime(name).let { if (it == "application/octet-stream") "text/plain" else it })
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
            }
            val u = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv)!!
            contentResolver.openOutputStream(u)!!.use { it.write(text.toByteArray()) }
            true
        } else {
            val d = getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)!!
            File(d, name).writeText(text); true
        }
    } catch (e: Exception) { false }

    inner class Bridge {
        @JavascriptInterface fun shareFile(name: String, text: String) = runOnUiThread { limited(name, text) { shareTxtFile(name, it) } }
        @JavascriptInterface fun shareText(title: String, text: String) = runOnUiThread {
            limited(title, text) { t ->
                startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_SUBJECT, title).putExtra(Intent.EXTRA_TEXT, t), "Paylaş"))
            }
        }
        @JavascriptInterface fun saveFile(name: String, text: String) = runOnUiThread {
            limited(name, text) { t ->
                val ok = saveToDownloads(name.replace(Regex("[\\\\/:*?\"<>|]"), "_"), t)
                Toast.makeText(this@MainActivity, if (ok) "İndirilenler klasörüne kaydedildi: $name" else "Kaydedilemedi", Toast.LENGTH_LONG).show()
            }
        }
        @JavascriptInterface fun copy(text: String) = runOnUiThread {
            limited("liste.txt", text) { t ->
                (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("liste", t))
            }
        }
        @JavascriptInterface fun isTrial(): Boolean = !lic.valid()
        @JavascriptInterface fun trialMax(): Int = TRIAL_MAX
        @JavascriptInterface fun trialLeft(): Int = this@MainActivity.trialLeft()
        @JavascriptInterface fun trialUsed(): Int = trial.usedCount()
        @JavascriptInterface fun trialDays(): Int = if (lic.activated()) 0 else trial.daysLeft()
        @JavascriptInterface fun isHelper(): Boolean = lic.helper()
        @JavascriptInterface fun helperOf(): String = lic.helperOf()
        @JavascriptInterface fun helpers(): String = this@MainActivity.helpers.info()
        @JavascriptInterface fun grant(dev: String, name: String): String = this@MainActivity.helpers.grant(dev, name)
        @JavascriptInterface fun extend(dev: String): String = this@MainActivity.helpers.extend(dev)
        @JavascriptInterface fun deviceCode(): String = lic.deviceCode()
        @JavascriptInterface fun contact() = runOnUiThread { contactOwner() }
        @JavascriptInterface fun vibrate(ms: Int) = runOnUiThread { this@MainActivity.vibrate(ms.toLong()) }
        @JavascriptInterface fun daysLeft(): Int = lic.daysLeft().toInt()
        @JavascriptInterface fun renew() = runOnUiThread { showUnlock() }
        /** Sayfa: mağaza sürümünde "şifre isteyin" yerine satın alma yazıları gösterilir. */
        @JavascriptInterface fun store(): Boolean = Odeme.VAR
        @JavascriptInterface fun subscribed(): Boolean = lic.store()
    }

    inner class ScanBridge {
        @JavascriptInterface fun open(linear: Boolean) = runOnUiThread {
            pendingLinear = linear
            web?.evaluateJavascript("window.__nOpen && window.__nOpen()", null)
            if (ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
                scanner?.open(linear)
            else camPerm.launch(Manifest.permission.CAMERA)
        }
    }
}
