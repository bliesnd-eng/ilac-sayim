import UIKit

/// Satın alma ve abonelik durumu. Şimdilik boş: ürünler App Store'da açılınca StoreKit 2 ile doldurulacak.
/// Uygulamanın geri kalanı yalnız buradaki üyeleri kullanır.
@MainActor
final class Odeme {
    static let shared = Odeme()

    /// Tam sürüm açık mı.
    private(set) var aktif = false
    /// Açık sürenin kalan günü (kapalıysa 0).
    private(set) var kalanGun = 0
    /// Durum değişince ekran yenilensin diye çağrılır.
    var degisti: (() -> Void)?

    /// Açılışta bir kez çağrılır.
    func basla() {}

    /// "Tam sürüm" ekranını açar.
    func ekraniAc(_ vc: UIViewController) {
        let a = UIAlertController(title: "Tam sürüm", message: "Satın alma henüz açılmadı.", preferredStyle: .alert)
        a.addAction(UIAlertAction(title: "Tamam", style: .default))
        vc.present(a, animated: true)
    }
}
