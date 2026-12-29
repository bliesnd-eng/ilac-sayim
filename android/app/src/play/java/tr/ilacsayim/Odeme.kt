package tr.ilacsayim

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.util.Log
import com.android.billingclient.api.AcknowledgePurchaseParams
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClient.BillingResponseCode
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.PendingPurchasesParams
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryPurchasesParams

/**
 * Google Play aboneliği. Sunucu yoktur: her açılışta Play'e bu Google hesabının aboneliği sorulur,
 * kayıt Play'in imzasıyla doğrulanır ve sonuç [License.magaza] ile saklanır.
 * Aynı Google hesabının açık olduğu bütün telefonlar açılır; şifre gerekmez.
 *
 * Play Console'da açılması gerekenler: [URUN] kimlikli abonelik ve içinde otomatik yenilenen bir temel plan.
 * Fiyat ve süre oradan okunur, değişince uygulamayı güncellemek gerekmez.
 */
class Odeme(private val act: Activity, private val lic: License, private val olay: (Olay) -> Unit) {
    companion object {
        const val VAR = true
        const val URUN = "ilac_sayim_tam"
        /**
         * Play Console > Para kazanma kurulumu > Lisanslama anahtarı (Base64). Gizli değildir.
         * Boşken satın alma kapalıdır: doğrulanamayan bir ödeme alınmaz.
         */
        const val ANAHTAR = ""
        private const val TAG = "Odeme"
    }

    /** "₺… / yıl" gibi; mağazadan henüz gelmediyse null. */
    var fiyat: String? = null
        private set

    private val main = Handler(Looper.getMainLooper())
    private var urun: ProductDetails? = null
    private var teklif: String? = null
    private var kapandi = false

    private val client = BillingClient.newBuilder(act.applicationContext)
        .setListener { r, list -> satinAlindi(r, list) }
        .enablePendingPurchases(PendingPurchasesParams.newBuilder().enableOneTimeProducts().build())
        .enableAutoServiceReconnection()
        .build()

    private fun bildir(o: Olay) { main.post { if (!kapandi) olay(o) } }

    private fun bagli(hata: () -> Unit, is_: () -> Unit) {
        if (client.isReady) { is_(); return }
        client.startConnection(object : BillingClientStateListener {
            override fun onBillingSetupFinished(r: BillingResult) {
                if (r.responseCode == BillingResponseCode.OK) is_()
                else { Log.w(TAG, "bağlanamadı: ${r.responseCode} ${r.debugMessage}"); hata() }
            }
            override fun onBillingServiceDisconnected() {}
        })
    }

    /** Aboneliği ve fiyatı yeniden sorar. elle: kullanıcı "geri yükle" dedi, sonuç mutlaka bildirilir. */
    fun yenile(elle: Boolean = false) = bagli({ if (elle) bildir(Olay.HATA) }) {
        client.queryPurchasesAsync(QueryPurchasesParams.newBuilder().setProductType(BillingClient.ProductType.SUBS).build()) { r, list ->
            // Yanıt alınamadıysa eldeki süre olduğu gibi kalır
            if (r.responseCode == BillingResponseCode.OK) isle(list, elle)
            else { Log.w(TAG, "abonelik sorulamadı: ${r.responseCode} ${r.debugMessage}"); if (elle) bildir(Olay.HATA) }
        }
        if (urun == null) fiyatSor()
    }

    private fun fiyatSor() {
        val p = QueryProductDetailsParams.Product.newBuilder().setProductId(URUN).setProductType(BillingClient.ProductType.SUBS).build()
        client.queryProductDetailsAsync(QueryProductDetailsParams.newBuilder().setProductList(listOf(p)).build()) { r, res ->
            val d = res.productDetailsList.firstOrNull()
            // offerId'si olmayan teklif temel planın kendisidir
            val t = d?.subscriptionOfferDetails?.let { l -> l.firstOrNull { it.offerId == null } ?: l.firstOrNull() }
            val f = t?.pricingPhases?.pricingPhaseList?.lastOrNull()
            if (d == null || f == null) {
                Log.w(TAG, "ürün bulunamadı: ${r.responseCode} ${r.debugMessage}")
                return@queryProductDetailsAsync
            }
            main.post {
                urun = d; teklif = t.offerToken
                fiyat = f.formattedPrice + " / " + Magaza.donem(f.billingPeriod)
                bildir(Olay.FIYAT)
            }
        }
    }

    /** Play'in ödeme penceresini açar. */
    fun satinAl() {
        val d = urun; val t = teklif
        if (ANAHTAR.isEmpty() || d == null || t == null) { yenile(); bildir(Olay.HATA); return }
        val p = BillingFlowParams.ProductDetailsParams.newBuilder().setProductDetails(d).setOfferToken(t).build()
        val r = client.launchBillingFlow(act, BillingFlowParams.newBuilder().setProductDetailsParamsList(listOf(p)).build())
        if (r.responseCode == BillingResponseCode.ITEM_ALREADY_OWNED) yenile(true)
        else if (r.responseCode != BillingResponseCode.OK) bildir(Olay.HATA)
    }

    private fun satinAlindi(r: BillingResult, list: List<Purchase>?) {
        when (r.responseCode) {
            BillingResponseCode.OK -> isle(list ?: emptyList(), true)
            BillingResponseCode.USER_CANCELED -> bildir(Olay.VAZGECTI)
            BillingResponseCode.ITEM_ALREADY_OWNED -> yenile(true)
            else -> { Log.w(TAG, "ödeme: ${r.responseCode} ${r.debugMessage}"); bildir(Olay.HATA) }
        }
    }

    private fun gecerli(p: Purchase): Boolean = URUN in p.products && p.packageName == act.packageName && ANAHTAR.isNotEmpty() &&
        Magaza.imzaDogru(Base64.decode(ANAHTAR, Base64.DEFAULT), p.originalJson, Base64.decode(p.signature, Base64.DEFAULT))

    private fun isle(list: List<Purchase>, elle: Boolean) {
        val bizim = list.filter(::gecerli)
        val alinan = bizim.filter { it.purchaseState == Purchase.PurchaseState.PURCHASED }
        lic.magaza(alinan.isNotEmpty())
        // Onaylanmayan satın almayı Play üç gün sonra iade eder; başarısız olursa sonraki açılışta yeniden denenir
        alinan.filter { !it.isAcknowledged }.forEach {
            client.acknowledgePurchase(AcknowledgePurchaseParams.newBuilder().setPurchaseToken(it.purchaseToken).build()) { r ->
                if (r.responseCode != BillingResponseCode.OK) Log.w(TAG, "onaylanamadı: ${r.responseCode} ${r.debugMessage}")
            }
        }
        when {
            alinan.isNotEmpty() -> bildir(Olay.ACILDI)
            !elle -> {}
            bizim.any { it.purchaseState == Purchase.PurchaseState.PENDING } -> bildir(Olay.BEKLIYOR)
            else -> bildir(Olay.YOK)
        }
    }

    /** Play'in abonelik sayfası (iptal, kart değiştirme). */
    fun yonet() {
        val u = Uri.parse("https://play.google.com/store/account/subscriptions?sku=$URUN&package=${act.packageName}")
        try { act.startActivity(Intent(Intent.ACTION_VIEW, u)) } catch (_: Exception) {}
    }

    fun kapat() { kapandi = true; client.endConnection() }
}
