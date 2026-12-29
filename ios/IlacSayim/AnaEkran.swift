import AVFoundation
import UIKit
import WebKit

final class AnaEkran: UIViewController, WKScriptMessageHandler, WKNavigationDelegate, WKUIDelegate {
    private let kirmizi = UIColor(red: 0xC8 / 255, green: 0x10 / 255, blue: 0x2E / 255, alpha: 1)
    private(set) var web: WKWebView!
    private let sayfa = Sayfa()
    let deneme = Deneme()
    private weak var tarayici: Tarayici?

    override var preferredStatusBarStyle: UIStatusBarStyle { .lightContent }

    override func viewDidLoad() {
        super.viewDidLoad()
        view.backgroundColor = kirmizi
        sayfa.durum = { [weak self] in self?.durum() ?? "{}" }
        let c = WKWebViewConfiguration()
        c.setURLSchemeHandler(sayfa, forURLScheme: Sayfa.sema)
        c.userContentController.add(self, name: "ios")
        c.allowsInlineMediaPlayback = true
        c.mediaTypesRequiringUserActionForPlayback = []
        web = WKWebView(frame: .zero, configuration: c)
        web.navigationDelegate = self
        web.uiDelegate = self
        web.isOpaque = false
        web.backgroundColor = kirmizi
        web.scrollView.contentInsetAdjustmentBehavior = .never
        web.translatesAutoresizingMaskIntoConstraints = false
        view.addSubview(web)
        // Sayfanın alt çubuğu beyaz: ekranın alt boşluğu da beyaz olsun
        let alt = UIView(); alt.backgroundColor = .white; alt.translatesAutoresizingMaskIntoConstraints = false
        view.addSubview(alt)
        let g = view.safeAreaLayoutGuide
        NSLayoutConstraint.activate([
            alt.topAnchor.constraint(equalTo: g.bottomAnchor), alt.bottomAnchor.constraint(equalTo: view.bottomAnchor),
            alt.leadingAnchor.constraint(equalTo: view.leadingAnchor), alt.trailingAnchor.constraint(equalTo: view.trailingAnchor),
            web.topAnchor.constraint(equalTo: g.topAnchor), web.bottomAnchor.constraint(equalTo: g.bottomAnchor),
            web.leadingAnchor.constraint(equalTo: g.leadingAnchor), web.trailingAnchor.constraint(equalTo: g.trailingAnchor),
        ])
        web.load(URLRequest(url: Sayfa.adres))
        UIApplication.shared.isIdleTimerDisabled = true // sayım sırasında ekran kararmasın
        Sayfa.listeyiYenile()
        Odeme.shared.degisti = { [weak self] in self?.yenile() }
        Odeme.shared.basla()
        NotificationCenter.default.addObserver(forName: UIApplication.willEnterForegroundNotification, object: nil, queue: .main) { [weak self] _ in
            MainActor.assumeIsolated { self?.yenile() }
        }
    }

    // MARK: durum

    private func durum() -> String {
        let o = Odeme.shared
        let d: [String: Any] = ["deneme": !o.aktif, "enCok": Deneme.enCok, "kalan": deneme.kalan, "kullanilan": deneme.kullanilan,
                                "gun": deneme.kalanGun, "sureGun": o.kalanGun]
        return String(data: try! JSONSerialization.data(withJSONObject: d), encoding: .utf8)!
    }

    private func yenile() { web.evaluateJavaScript("window.__iosDurumYaz && window.__iosDurumYaz(\(durum()))") }

    // MARK: sayfadan gelen istekler

    func userContentController(_ u: WKUserContentController, didReceive m: WKScriptMessage) {
        guard m.frameInfo.isMainFrame, let o = m.body as? [String: Any], let ne = o["is"] as? String else { return }
        let ad = (o["ad"] as? String).flatMap { $0.isEmpty ? nil : $0 } ?? "liste.txt"
        let metin = o["metin"] as? String ?? ""
        switch ne {
        case "dosyaPaylas": sinirli(ad, metin) { t in self.dosya(ad, t).map { self.paylas([$0]) } }
        case "metinPaylas": sinirli(ad, metin) { self.paylas([$0]) }
        case "dosyaKaydet": sinirli(ad, metin) { t in
            guard let u = self.dosya(ad, t) else { return }
            self.enUst().present(UIDocumentPickerViewController(forExporting: [u], asCopy: true), animated: true) }
        case "kopyala": sinirli(ad, metin) { UIPasteboard.general.string = $0 }
        case "titret": if let ms = o["ms"] as? Int, ms > 0 { UIImpactFeedbackGenerator(style: .medium).impactOccurred() }
        case "iletisim": UIApplication.shared.open(URL(string: "https://wa.me/bliestz")!)
        case "tamSurum": Odeme.shared.ekraniAc(enUst())
        case "tara": kamera(cizgi: o["cizgi"] as? Bool ?? false)
        default: break
        }
    }

    private func enUst() -> UIViewController {
        var v: UIViewController = self
        while let p = v.presentedViewController, !p.isBeingDismissed { v = p }
        return v
    }

    private func dosya(_ ad: String, _ metin: String) -> URL? {
        let guvenli = ad.components(separatedBy: CharacterSet(charactersIn: "\\/:*?\"<>|").union(.whitespacesAndNewlines)).joined(separator: "_")
        let u = FileManager.default.temporaryDirectory.appendingPathComponent(guvenli)
        do { try Data(metin.utf8).write(to: u, options: .atomic); return u } catch {
            uyari("Dosya hazırlanamadı", error.localizedDescription); return nil
        }
    }

    private func paylas(_ x: [Any]) {
        let a = UIActivityViewController(activityItems: x, applicationActivities: nil)
        a.popoverPresentationController?.sourceView = view
        a.popoverPresentationController?.sourceRect = CGRect(x: view.bounds.midX, y: view.bounds.maxY - 80, width: 1, height: 1)
        enUst().present(a, animated: true)
    }

    private func uyari(_ baslik: String, _ metin: String, _ dugme: String? = nil, _ yap: (() -> Void)? = nil) {
        let a = UIAlertController(title: baslik, message: metin, preferredStyle: .alert)
        if let dugme { a.addAction(UIAlertAction(title: dugme, style: .default) { _ in yap?() }) }
        a.addAction(UIAlertAction(title: dugme == nil ? "Tamam" : "Vazgeç", style: .cancel))
        enUst().present(a, animated: true)
    }

    /// Uygulamadan çıkan her metin buradan geçer (paylaş, kaydet, kopyala).
    private func sinirli(_ ad: String, _ metin: String, _ cik: @escaping (String) -> Void) {
        if Odeme.shared.aktif { cik(metin); return }
        let tam = "Tam sürüm"
        let ac = { Odeme.shared.ekraniAc(self.enUst()) }
        if ad.lowercased().hasSuffix(".json") {
            uyari("Deneme sürümü", "Yedek dosyası bütün karekodları içerdiği için deneme sürümünde yedek alınamaz.", tam, ac); return
        }
        let s = deneme.sinirla(metin)
        let gonder = { self.deneme.isle(s.yeni); cik(s.metin); self.yenile() }
        if s.gidecek == s.toplam { gonder(); return }
        if s.gidecek == 0 {
            uyari("Deneme hakkınız doldu", "Okutmaya devam edebilirsiniz. Paylaşmak için tam sürüm gerekir.", tam, ac); return
        }
        uyari("Deneme sürümü", "Bu listede \(s.toplam) karekod var, hakkınız kadar olan \(s.gidecek) tanesi gönderilecek.", "\(s.gidecek) karekodu gönder", gonder)
    }

    // MARK: kamera

    private func kamera(cizgi: Bool) {
        AVCaptureDevice.requestAccess(for: .video) { izin in
            DispatchQueue.main.async {
                guard izin else {
                    self.uyari("Kamera izni gerekli", "Karekod okumak için Ayarlar'dan kamera iznini açın.", "Ayarları aç") {
                        UIApplication.shared.open(URL(string: UIApplication.openSettingsURLString)!)
                    }
                    return
                }
                guard self.tarayici == nil else { return }
                self.web.evaluateJavaScript("window.__nOpen && window.__nOpen()")
                let t = Tarayici(cizgi: cizgi)
                t.gonder = { [weak self] kodlar, sonuc in self?.isle(kodlar, sonuc) }
                t.kapandi = { [weak self] in self?.web.evaluateJavaScript("window.__nClose && window.__nClose()") }
                t.modalPresentationStyle = .fullScreen
                self.tarayici = t
                self.present(t, animated: true)
            }
        }
    }

    /// Okunan kodları sayfadaki sayım koduna verir; sonuç oradan gelir (Android ile aynı yol).
    func isle(_ kodlar: [Kod], _ sonuc: @escaping (Sonuc?) -> Void) {
        let a = kodlar.map { ["t": $0.metin, "f": $0.tur] }
        web.callAsyncJavaScript("return window.__nCodes ? window.__nCodes(a) : null", arguments: ["a": a], in: nil, in: .page) { r in
            guard case .success(let v) = r, let s = v as? String else { sonuc(nil); return }
            sonuc(try? JSONDecoder().decode(Sonuc.self, from: Data(s.utf8)))
        }
    }

    // MARK: WebView

    func webView(_ w: WKWebView, decidePolicyFor a: WKNavigationAction, decisionHandler: @escaping (WKNavigationActionPolicy) -> Void) {
        guard let u = a.request.url, let s = u.scheme else { decisionHandler(.cancel); return }
        if s == Sayfa.sema || s == "about" || s == "blob" { decisionHandler(.allow); return }
        decisionHandler(.cancel)
        if ["https", "mailto", "tel"].contains(s) { UIApplication.shared.open(u) }
    }

    func webView(_ w: WKWebView, createWebViewWith c: WKWebViewConfiguration, for a: WKNavigationAction, windowFeatures f: WKWindowFeatures) -> WKWebView? {
        if let u = a.request.url, u.scheme == "https" { UIApplication.shared.open(u) }
        return nil
    }

    func webViewWebContentProcessDidTerminate(_ w: WKWebView) { w.reload() }

    func webView(_ w: WKWebView, requestMediaCapturePermissionFor o: WKSecurityOrigin, initiatedByFrame f: WKFrameInfo, type: WKMediaCaptureType,
                 decisionHandler: @escaping (WKPermissionDecision) -> Void) { decisionHandler(type == .camera ? .grant : .deny) }
}
