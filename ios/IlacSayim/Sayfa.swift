import Foundation
import WebKit

/// Paketin içindeki sayfayı WebView'e verir. Kod siteden gelmez (App Store kuralı);
/// yalnız ilaç adları listesi arka planda sitenin yeni hâliyle değiştirilir.
final class Sayfa: NSObject, WKURLSchemeHandler {
    static let sema = "ilacsayim-app"
    static let adres = URL(string: "\(sema)://app/index.html")!
    private static let liste = URL(string: "https://ilacsayimi.github.io/ilaclar.json")!

    /// Sayfa açılırken köprüye verilecek durum (JSON).
    var durum: () -> String = { "{}" }

    private static var yerelListe: URL {
        FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0].appendingPathComponent("ilaclar.json")
    }

    private static func paket(_ ad: String) -> String {
        let p = ad.split(separator: ".")
        guard let u = Bundle.main.url(forResource: String(p[0]), withExtension: String(p[1])),
              let s = try? String(contentsOf: u, encoding: .utf8) else { return "" }
        return s
    }

    static func html(durum: String) -> String {
        var s = paket("index.html")
        // Başka mağaza ve platform bağlantısı uygulamada görünmesin
        s = s.replacingOccurrences(of: #"<a class="btn apk"[\s\S]*?</a>"#, with: "", options: .regularExpression)
        let bas = "<script>window.__iosDurum=\(durum);\n\(paket("bridge-ios.js"))</script><script>\(paket("bridge-head.js"))</script>"
        if let r = s.range(of: "<head>") { s.insert(contentsOf: bas, at: r.upperBound) }
        if let r = s.range(of: "window.__test =", options: .backwards) {
            let ek = "\n" + paket("bridge-inner.js") + "\nwindow.__iosYenile = () => { try { lockUi(); } catch (e) {} };\n"
            s.insert(contentsOf: ek, at: r.lowerBound)
        }
        return s
    }

    func webView(_ w: WKWebView, start t: WKURLSchemeTask) {
        guard let u = t.request.url else { return }
        let (veri, tur): (Data?, String)
        switch u.path {
        case "/index.html", "/", "": (veri, tur) = (Data(Self.html(durum: durum()).utf8), "text/html; charset=utf-8")
        case "/ilaclar.json":
            let b = Bundle.main.url(forResource: "ilaclar", withExtension: "json")!
            (veri, tur) = ((try? Data(contentsOf: Self.yerelListe)) ?? (try? Data(contentsOf: b)), "application/json")
        default: (veri, tur) = (nil, "text/plain")
        }
        let r = HTTPURLResponse(url: u, statusCode: veri == nil ? 404 : 200, httpVersion: "HTTP/1.1",
                                headerFields: ["Content-Type": tur, "Cache-Control": "no-store"])!
        t.didReceive(r); t.didReceive(veri ?? Data()); t.didFinish()
    }

    func webView(_ w: WKWebView, stop t: WKURLSchemeTask) {}

    /// Uygulama güncellenince paketteki liste daha yeni olabilir: indirilen eski kopya bırakılır, sonra site denenir.
    static func listeyiYenile() {
        let v = Bundle.main.infoDictionary?["CFBundleVersion"] as? String ?? ""
        let iz = yerelListe.appendingPathExtension("surum")
        if (try? String(contentsOf: iz, encoding: .utf8)) != v { try? FileManager.default.removeItem(at: yerelListe) }
        URLSession.shared.dataTask(with: liste) { d, r, _ in
            guard let d, (r as? HTTPURLResponse)?.statusCode == 200, d.count > 10000,
                  let j = try? JSONSerialization.jsonObject(with: d) as? [String: Any], j["d"] is [String: Any] else { return }
            try? FileManager.default.createDirectory(at: yerelListe.deletingLastPathComponent(), withIntermediateDirectories: true)
            try? d.write(to: yerelListe, options: .atomic)
            try? v.write(to: iz, atomically: true, encoding: .utf8)
        }.resume()
    }
}
