import CryptoKit
import Foundation
import Security

/// Deneme hakkı: ilk açılıştan sonraki `gun` gün içinde toplam `enCok` farklı karekod paylaşılabilir.
/// Android'deki Trial.kt ve limited() ile aynı kurallar. Kayıt Anahtar Zinciri'nde durur,
/// uygulama silinip yeniden kurulunca da kalır.
final class Deneme {
    static let enCok = 100
    static let gun = 7

    private struct Kayit: Codable { var bas: Date; var son: Date; var ozet: [String] }
    private let anahtar: String
    private var k: Kayit

    init(anahtar: String = "deneme") {
        self.anahtar = anahtar
        if let d = Zincir.oku(anahtar), let v = try? JSONDecoder().decode(Kayit.self, from: d) { k = v }
        else { k = Kayit(bas: Date(), son: Date(), ozet: []); yaz() }
    }

    private func yaz() { if let d = try? JSONEncoder().encode(k) { Zincir.yaz(anahtar, d) } }

    /// Saat geri alınırsa en son görülen zaman kullanılır.
    private func simdi() -> Date {
        let n = max(Date(), k.son)
        if n.timeIntervalSince(k.son) > 60 { k.son = n; yaz() }
        return n
    }

    private var bitis: Date { k.bas.addingTimeInterval(Double(Self.gun) * 86400) }
    var kalanGun: Int { max(0, Int((bitis.timeIntervalSince(simdi()) / 86400).rounded(.up))) }
    var kalan: Int { kalanGun == 0 ? 0 : max(0, Self.enCok - k.ozet.count) }
    var kullanilan: Int { k.ozet.count }

    static func ozet(_ satir: String) -> String {
        let s = satir.filter { $0.isLetter || $0.isNumber }.uppercased()
        return SHA256.hash(data: Data(s.utf8)).prefix(8).map { String(format: "%02x", $0) }.joined()
    }

    struct Sonuc { var metin: String; var toplam: Int; var gidecek: Int; var yeni: [String] }

    /// Metindeki karekod satırlarından yalnız hakkın yettiği kadarını bırakır. Hak, `isle` çağrılınca düşer.
    func sinirla(_ metin: String) -> Sonuc {
        var hak = kalan, yeni: [String] = [], cikan: [String] = [], toplam = 0, gidecek = 0
        let eski = Set(k.ozet), kapali = kalanGun == 0
        for l in metin.components(separatedBy: "\n") {
            guard l.range(of: #"\d{8,}"#, options: .regularExpression) != nil else { cikan.append(l); continue }
            toplam += 1
            if kapali { continue }
            let o = Self.ozet(l)
            if !eski.contains(o) && !yeni.contains(o) {
                if hak == 0 { continue }
                hak -= 1; yeni.append(o)
            }
            gidecek += 1; cikan.append(l)
        }
        return Sonuc(metin: cikan.joined(separator: "\n"), toplam: toplam, gidecek: gidecek, yeni: yeni)
    }

    func isle(_ yeni: [String]) {
        guard !yeni.isEmpty else { return }
        k.ozet.append(contentsOf: yeni); yaz()
    }
}

enum Zincir {
    private static func q(_ a: String) -> [String: Any] {
        [kSecClass as String: kSecClassGenericPassword, kSecAttrService as String: "tr.ilacsayim", kSecAttrAccount as String: a]
    }

    static func oku(_ a: String) -> Data? {
        var x = q(a); x[kSecReturnData as String] = true
        var r: CFTypeRef?
        return SecItemCopyMatching(x as CFDictionary, &r) == errSecSuccess ? r as? Data : nil
    }

    static func yaz(_ a: String, _ d: Data) {
        let v: [String: Any] = [kSecValueData as String: d]
        if SecItemUpdate(q(a) as CFDictionary, v as CFDictionary) == errSecItemNotFound {
            SecItemAdd(q(a).merging(v) { $1 } as CFDictionary, nil)
        }
    }

    static func sil(_ a: String) { SecItemDelete(q(a) as CFDictionary) }
}
