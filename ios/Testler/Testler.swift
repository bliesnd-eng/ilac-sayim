import WebKit
import XCTest
@testable import IlacSayim

final class OkuyucuTest: XCTestCase {
    static func kodlar() throws -> [Kod] {
        let u = try XCTUnwrap(Bundle(for: OkuyucuTest.self).url(forResource: "karekodlar", withExtension: "png"))
        let g = try XCTUnwrap(UIImage(contentsOfFile: u.path)?.cgImage)
        return Okuyucu(cizgi: false).oku(g)
    }

    /// Dört kodun ikisi siyah zeminde; ayraç (GS) korunmalı, yoksa seri numarası karışır.
    func testNormalVeTersRenkliKodlarOkunur() throws {
        let k = try Self.kodlar()
        XCTAssertEqual(k.count, 4)
        XCTAssertTrue(k.allSatisfy { $0.metin.contains("\u{1D}17300630") && $0.tur == "DataMatrix" })
    }
}

final class DenemeTest: XCTestCase {
    override func setUp() { Zincir.sil("test") }
    override func tearDown() { Zincir.sil("test") }

    func testHakAsilamazVeTekrarHakDusurmez() {
        let satir = { (i: Int) in "010869950901000721SERI\(i)" }
        let d = Deneme(anahtar: "test")
        let ilk = d.sinirla((0..<60).map(satir).joined(separator: "\n"))
        XCTAssertEqual(ilk.gidecek, 60)
        XCTAssertEqual(d.kalan, 100, "Paylaşmadan hak düşmemeli")
        d.isle(ilk.yeni)
        let iki = d.sinirla((0..<150).map(satir).joined(separator: "\n"))
        XCTAssertEqual(iki.gidecek, 100); XCTAssertEqual(iki.toplam, 150); XCTAssertEqual(iki.yeni.count, 40)
        d.isle(iki.yeni)
        XCTAssertEqual(Deneme(anahtar: "test").kalan, 0, "Kayıt kalıcı olmalı")
    }
}

@MainActor
final class SayfaTest: XCTestCase {
    private func ekran() throws -> AnaEkran {
        func bul(_ v: UIViewController?) -> AnaEkran? {
            if let a = v as? AnaEkran { return a }
            for c in v?.children ?? [] { if let a = bul(c) { return a } }
            return nil
        }
        let s = try XCTUnwrap(UIApplication.shared.connectedScenes.first as? UIWindowScene)
        return try XCTUnwrap(bul(s.windows.first?.rootViewController))
    }

    private func js(_ a: AnaEkran, _ s: String) async throws -> Any? {
        try await a.web.callAsyncJavaScript(s, arguments: [:], in: nil, contentWorld: .page)
    }

    private func resim(_ a: AnaEkran, _ ad: String) async throws {
        try await Task.sleep(nanoseconds: 1_200_000_000)
        guard let k = ProcessInfo.processInfo.environment["RESIM"] else { return }
        let w = try XCTUnwrap(a.view.window)
        let i = UIGraphicsImageRenderer(bounds: w.bounds).image { _ in w.drawHierarchy(in: w.bounds, afterScreenUpdates: true) }
        try i.pngData()?.write(to: URL(fileURLWithPath: k).appendingPathComponent(ad + ".png"))
    }

    /// Paketteki sayfa açılır, yerel okuyucunun bulduğu kutular sayılır, aynı kutu ikinci kez sayılmaz.
    func testSayimUctanUca() async throws {
        let a = try ekran()
        for _ in 0..<60 {
            if (try? await js(a, "return !!(window.__nCodes && window.__iosYenile)")) as? Bool == true { break }
            try await Task.sleep(nanoseconds: 500_000_000)
        }
        let guvenli = try await js(a, "return window.isSecureContext && !!(crypto && crypto.subtle)")
        XCTAssertEqual(guvenli as? Bool, true)
        let dis = try await js(a, "return document.querySelectorAll('a.apk').length")
        XCTAssertEqual(dis as? Int, 0, "APK bağlantısı iPhone uygulamasında olmamalı")
        _ = try await js(a, "const w = document.getElementById('whoIn'); w.value = 'Ayşe'; w.dispatchEvent(new Event('input', { bubbles: true })); document.getElementById('whoOk').click(); window.__nOpen()")
        let adEkrani = try await js(a, "return document.getElementById('whoAsk').hidden")
        XCTAssertEqual(adEkrani as? Bool, true)
        let kodlar = try OkuyucuTest.kodlar()
        for (beklenen, n) in [("new", 4), ("dup", 4)] {
            // Sayfa yeni sayılan kutuyu 4 saniye "yeni" gösterir; sonra "önceden sayılmış" olur
            if beklenen == "dup" { try await Task.sleep(nanoseconds: 4_500_000_000) }
            let r = await withCheckedContinuation { c in a.isle(kodlar) { c.resume(returning: $0) } }
            XCTAssertEqual(r?.s, Array(repeating: beklenen, count: 4)); XCTAssertEqual(r?.n, n); XCTAssertEqual(r?.tot, 4)
        }
        _ = try await js(a, "window.__nClose()")
        try await resim(a, "1-okunanlar")
        _ = try await js(a, "document.getElementById('tSum').click()")
        try await resim(a, "2-ozet")
        _ = try await js(a, "document.getElementById('tList').click(); document.getElementById('doneBtn').click()")
        try await resim(a, "3-paylas")
    }
}
