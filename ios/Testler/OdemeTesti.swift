import StoreKit
import SwiftUI
import StoreKitTest
import XCTest
@testable import IlacSayim

/// Xcode'un yerel mağazasıyla (Deneme.storekit) gerçek satın alma akışı; para çekilmez. Fiyat yalnızca deneme içindir.
@MainActor
final class OdemeTesti: XCTestCase {
    private func bekle(_ ne: String, _ kosul: () -> Bool) async throws {
        for _ in 0..<100 { if kosul() { return }; try await Task.sleep(nanoseconds: 100_000_000) }
        XCTFail("beklenen olmadı: \(ne)")
    }

    func testOdemeGelinceAcilirIadeEdilinceKapanir() async throws {
        let m = try SKTestSession(configurationFileNamed: "Deneme")
        m.resetToDefaultState(); m.clearTransactions(); m.disableDialogs = true
        let o = Odeme.shared
        o.basla()
        var haber = 0
        let eski = o.degisti
        o.degisti = { haber += 1; eski?() }
        defer { o.degisti = eski }

        await o.yenile()
        XCTAssertFalse(o.aktif)
        // Yerel mağazanın hazır olması birkaç saniye sürebilir
        for _ in 0..<20 where o.bilgi == nil { await o.fiyatSor(); try await Task.sleep(nanoseconds: 500_000_000) }
        if o.bilgi == nil { let l = try await Product.products(for: [Odeme.urun]); XCTFail("mağaza \(l.count) ürün verdi") }
        let b = try XCTUnwrap(o.bilgi)
        XCTAssertEqual(b.subscription.map { Odeme.donem($0.subscriptionPeriod) }, "yıl")
        resim("satin-al", TamSurum(odeme: o, kapat: {}))

        await o.satinAl()
        XCTAssertTrue(o.aktif, o.mesaj)
        XCTAssertGreaterThan(o.kalanGun, 360)
        XCTAssertGreaterThan(haber, 0)
        resim("abone", TamSurum(odeme: o, kapat: {}))

        let t = try XCTUnwrap(m.allTransactions().first)
        try m.refundTransaction(identifier: t.identifier)
        try await bekle("iade sonrası kapanma") { !o.aktif }
        XCTAssertEqual(o.kalanGun, 0)

        // Uygulama dışından (başka telefon, sonradan onay) gelen abonelik de kendiliğinden açar
        try m.buyProduct(productIdentifier: Odeme.urun)
        try await bekle("dışarıdan gelen abonelik") { o.aktif }
        m.clearTransactions()
    }

    private func resim<V: View>(_ ad: String, _ v: V) {
        guard let d = ProcessInfo.processInfo.environment["RESIM"] else { return }
        let w = UIWindow(frame: CGRect(x: 0, y: 0, width: 390, height: 760))
        w.rootViewController = UIHostingController(rootView: v)
        w.windowScene = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.first
        w.isHidden = false; w.layoutIfNeeded()
        RunLoop.main.run(until: Date().addingTimeInterval(0.5))
        let g = UIGraphicsImageRenderer(bounds: w.bounds).image { _ in w.drawHierarchy(in: w.bounds, afterScreenUpdates: true) }
        w.isHidden = true
        try? g.pngData()?.write(to: URL(fileURLWithPath: d).appendingPathComponent("odeme-\(ad).png"))
    }
}
