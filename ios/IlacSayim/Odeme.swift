import StoreKit
import SwiftUI
import UIKit

/// App Store yıllık aboneliği (StoreKit 2). Sunucu ve şifre yoktur: Apple'ın imzaladığı abonelik kaydı telefonda
/// doğrulanır, ödeme bitince uygulama kendiliğinden açılır. Kayıt telefonda saklandığı için internetsiz de çalışır.
///
/// App Store Connect'te açılması gereken: `urun` kimlikli, otomatik yenilenen abonelik. Fiyat ve süre oradan okunur.
@MainActor
final class Odeme: ObservableObject {
    static let shared = Odeme()
    static let urun = "ilac_sayim_tam"

    /// Tam sürüm açık mı.
    @Published private(set) var aktif = false
    /// Açık sürenin kalan günü (kapalıysa 0).
    private(set) var kalanGun = 0
    /// Mağazadan gelen ürün (fiyat, süre); henüz gelmediyse nil.
    @Published private(set) var bilgi: Product?
    /// Satın alma ekranında gösterilen durum yazısı.
    @Published fileprivate(set) var mesaj = ""
    @Published private(set) var mesgul = false
    /// Durum değişince ekran yenilensin diye çağrılır.
    var degisti: (() -> Void)?

    private var dinleyici: Task<Void, Never>?

    /// Açılışta bir kez çağrılır.
    func basla() {
        guard dinleyici == nil else { return }
        // Yenileme, iade ve sonradan onaylanan ödemeler buradan gelir
        dinleyici = Task { [weak self] in
            for await r in Transaction.updates {
                if case .verified(let t) = r { await t.finish() }
                await self?.yenile()
            }
        }
        NotificationCenter.default.addObserver(forName: UIApplication.willEnterForegroundNotification, object: nil, queue: .main) { _ in
            Task { @MainActor in await Odeme.shared.yenile() }
        }
        Task { await yenile(); await fiyatSor() }
    }

    /// Aboneliği telefondaki imzalı kayıttan okur.
    func yenile() async {
        var bitis: Date?
        for await r in Transaction.currentEntitlements {
            guard case .verified(let t) = r, t.productID == Odeme.urun, t.revocationDate == nil else { continue }
            bitis = max(bitis ?? .distantPast, t.expirationDate ?? .distantFuture)
        }
        let yeni = bitis != nil
        let gun = bitis.map { max(1, Int(min($0.timeIntervalSinceNow / 86400, 36500).rounded(.up))) } ?? 0
        guard yeni != aktif || gun != kalanGun else { return }
        aktif = yeni; kalanGun = gun
        if yeni { mesaj = "" }
        degisti?()
    }

    func fiyatSor() async {
        if bilgi == nil { bilgi = try? await Product.products(for: [Odeme.urun]).first }
    }

    func satinAl() async {
        guard !mesgul else { return }
        mesgul = true; mesaj = ""
        defer { mesgul = false }
        await fiyatSor()
        guard let bilgi else { mesaj = Odeme.ulasilamadi; return }
        do {
            switch try await bilgi.purchase() {
            case .success(.verified(let t)): await t.finish(); await yenile()
            case .success(.unverified): mesaj = "Ödeme doğrulanamadı. \"Satın alımı geri yükle\" düğmesini deneyin."
            case .pending: mesaj = "Ödemeniz onay bekliyor. Onaylanınca uygulama kendiliğinden açılır."
            case .userCancelled: break
            @unknown default: break
            }
        } catch { mesaj = Odeme.ulasilamadi }
    }

    func geriYukle() async {
        guard !mesgul else { return }
        mesgul = true; mesaj = ""
        defer { mesgul = false }
        do { try await AppStore.sync() } catch StoreKitError.userCancelled { return } catch { mesaj = Odeme.ulasilamadi; return }
        await yenile()
        if !aktif { mesaj = "Bu Apple hesabında etkin abonelik bulunamadı. Satın aldığınız hesabın açık olduğunu kontrol edin." }
    }

    private static let ulasilamadi = "App Store'a ulaşılamadı ya da ödeme tamamlanmadı. İnternet bağlantınızı kontrol edip yeniden deneyin."

    /// "Tam sürüm" ekranını açar.
    func ekraniAc(_ vc: UIViewController) {
        mesaj = ""
        let h = UIHostingController(rootView: TamSurum(odeme: self, kapat: { [weak vc] in vc?.dismiss(animated: true) }))
        vc.present(h, animated: true)
        Task { await yenile(); await fiyatSor() }
    }

    /// "yıl", "6 ay" gibi.
    static func donem(_ p: Product.SubscriptionPeriod) -> String {
        let b: String
        switch p.unit {
        case .year: b = "yıl"
        case .month: b = "ay"
        case .week: b = "hafta"
        case .day: b = "gün"
        @unknown default: b = ""
        }
        return p.value == 1 ? b : "\(p.value) \(b)"
    }
}

/// Satın alma ekranı. Ödeme bitince kendiliğinden kapanır.
struct TamSurum: View {
    @ObservedObject var odeme: Odeme
    let kapat: () -> Void
    @State private var acikti = false
    private let kirmizi = Color(red: 0xC8 / 255, green: 0x10 / 255, blue: 0x2E / 255)

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 14) {
                Text(odeme.aktif ? "Tam sürüm açık" : "Tam sürüm").font(.largeTitle.bold()).foregroundColor(kirmizi)
                if odeme.aktif {
                    Text("Aboneliğiniz etkin. İptal etmek ya da değiştirmek için App Store'daki abonelik sayfasını açın.")
                    dugme("Aboneliği yönet") { yonet() }
                } else {
                    ForEach(["Karekod sınırı olmadan sayım ve paylaşım", "Yedek dosyası alma ve geri yükleme",
                             "Aynı Apple hesabını kullanan telefonlarınızda da açılır"], id: \.self) { Text("•  \($0)") }
                    if !odeme.mesaj.isEmpty { Text(odeme.mesaj).foregroundColor(kirmizi).bold() }
                    Button { Task { await odeme.satinAl() } } label: {
                        Text(fiyat).font(.headline).frame(maxWidth: .infinity, minHeight: 34)
                    }
                    .buttonStyle(.borderedProminent).tint(kirmizi).disabled(odeme.bilgi == nil || odeme.mesgul)
                    Text("İlaç Sayım yıllık abonelik. Ödeme Apple hesabınızdan alınır ve onaylanınca uygulama kendiliğinden açılır. Abonelik, dönem bitiminden en az 24 saat önce iptal etmezseniz aynı süre ve o günkü fiyatla yenilenir. Ayarlar > Apple hesabınız > Abonelikler bölümünden istediğiniz zaman iptal edebilirsiniz.")
                        .font(.footnote).foregroundColor(.secondary)
                    dugme("Satın alımı geri yükle") { Task { await odeme.geriYukle() } }.disabled(odeme.mesgul)
                }
                HStack {
                    Link("Kullanım Sözleşmesi", destination: URL(string: "https://ilacsayimi.github.io/#sozlesme")!)
                    Spacer()
                    Link("Gizlilik Politikası", destination: URL(string: "https://ilacsayimi.github.io/#gizlilik")!)
                }.font(.footnote)
                dugme("Kapat", kapat)
            }.padding(24)
        }
        .onAppear { acikti = odeme.aktif }
        .onChange(of: odeme.aktif) { yeni in if yeni && !acikti { kapat() } }
    }

    private var fiyat: String {
        guard let b = odeme.bilgi else { return "Fiyat alınıyor…" }
        return "Satın al: \(b.displayPrice)" + (b.subscription.map { " / " + Odeme.donem($0.subscriptionPeriod) } ?? "")
    }

    private func dugme(_ t: String, _ yap: @escaping () -> Void) -> some View {
        Button(action: yap) { Text(t).frame(maxWidth: .infinity, minHeight: 30) }.buttonStyle(.bordered).tint(kirmizi)
    }

    private func yonet() {
        guard let s = UIApplication.shared.connectedScenes.compactMap({ $0 as? UIWindowScene }).first else { return }
        Task { try? await AppStore.showManageSubscriptions(in: s) }
    }
}
