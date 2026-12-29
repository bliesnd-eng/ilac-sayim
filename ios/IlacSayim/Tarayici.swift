import AVFoundation
import UIKit

/// Tam ekran yerel karekod tarayıcısı.
final class Tarayici: UIViewController, AVCaptureVideoDataOutputSampleBufferDelegate {
    var gonder: (([Kod], @escaping (Sonuc?) -> Void) -> Void)?
    var kapandi: (() -> Void)?

    private let oturum = AVCaptureSession()
    private let sira = DispatchQueue(label: "tr.ilacsayim.kamera")
    private let okuyucu: Okuyucu
    private lazy var onizleme = AVCaptureVideoPreviewLayer(session: oturum)
    private var cihaz: AVCaptureDevice?
    private var mesgul = false

    private struct Isaret { let katman: CAShapeLayer; let yazi: CATextLayer; let zaman: Date }
    private var isaretler: [String: Isaret] = [:]

    private let yeni = UILabel(), toplam = UILabel(), gorunen = UILabel(), liste = UILabel()
    private let flas = UIButton(type: .system)

    init(cizgi: Bool) { okuyucu = Okuyucu(cizgi: cizgi); super.init(nibName: nil, bundle: nil) }
    required init?(coder: NSCoder) { fatalError() }

    override var preferredStatusBarStyle: UIStatusBarStyle { .lightContent }

    override func viewDidLoad() {
        super.viewDidLoad()
        view.backgroundColor = .black
        onizleme.videoGravity = .resizeAspect
        view.layer.addSublayer(onizleme)
        arayuz()
        sira.async { self.kur() }
    }

    override func viewDidLayoutSubviews() { super.viewDidLayoutSubviews(); onizleme.frame = view.bounds }

    private func kur() {
        guard let c = AVCaptureDevice.default(.builtInWideAngleCamera, for: .video, position: .back),
              let g = try? AVCaptureDeviceInput(device: c), oturum.canAddInput(g) else {
            DispatchQueue.main.async { self.gorunen.text = "Kamera açılamadı." }
            return
        }
        oturum.beginConfiguration()
        if oturum.canSetSessionPreset(.hd1920x1080) { oturum.sessionPreset = .hd1920x1080 }
        oturum.addInput(g)
        let o = AVCaptureVideoDataOutput()
        o.videoSettings = [kCVPixelBufferPixelFormatTypeKey as String: kCVPixelFormatType_420YpCbCr8BiPlanarFullRange]
        o.alwaysDiscardsLateVideoFrames = true
        o.setSampleBufferDelegate(self, queue: sira)
        if oturum.canAddOutput(o) { oturum.addOutput(o) }
        oturum.commitConfiguration()
        if (try? c.lockForConfiguration()) != nil {
            if c.isFocusModeSupported(.continuousAutoFocus) { c.focusMode = .continuousAutoFocus }
            c.unlockForConfiguration()
        }
        cihaz = c
        oturum.startRunning()
        DispatchQueue.main.async {
            self.flas.isHidden = !c.hasTorch
            // Ekran hep dik: önizleme 90 derece döner, okunan kareler sensör yönünde kalır
            guard let b = self.onizleme.connection else { return }
            if #available(iOS 17, *) { if b.isVideoRotationAngleSupported(90) { b.videoRotationAngle = 90 } }
            else if b.isVideoOrientationSupported { b.videoOrientation = .portrait }
        }
    }

    // MARK: okuma

    func captureOutput(_ o: AVCaptureOutput, didOutput s: CMSampleBuffer, from c: AVCaptureConnection) {
        guard let b = CMSampleBufferGetImageBuffer(s) else { return }
        let w = CGFloat(CVPixelBufferGetWidth(b)), h = CGFloat(CVPixelBufferGetHeight(b))
        let kodlar = okuyucu.oku(b).map { k in Kod(metin: k.metin, tur: k.tur, kose: k.kose.map { CGPoint(x: $0.x / w, y: $0.y / h) }) }
        DispatchQueue.main.async { self.bulundu(kodlar) }
    }

    private func bulundu(_ hepsi: [Kod]) {
        var gorulen = Set<String>()
        let kodlar = hepsi.filter { gorulen.insert($0.metin).inserted }
        guard !kodlar.isEmpty else { eskileriSil(); return }
        guard !mesgul else { return }
        mesgul = true
        gonder?(kodlar) { [weak self] r in
            guard let self else { return }
            self.mesgul = false
            guard let r, r.s.count == kodlar.count else { return }
            for (i, k) in kodlar.enumerated() where !r.s[i].isEmpty { self.ciz(k, r.s[i], i < r.e.count ? r.e[i] : "") }
            self.eskileriSil()
            let say = { (d: String) in r.s.filter { $0 == d }.count }
            self.yeni.text = "\(r.n)"; self.toplam.text = "\(r.tot)"
            self.gorunen.text = "Ekranda \(kodlar.count) karekod: \(say("new")) yeni, \(say("dup")) önceden sayılmış"
                + (say("past") > 0 ? ", \(say("past")) tarihi geçmiş (sayılmadı)" : "")
            self.liste.text = r.last.joined(separator: "\n")
        }
    }

    private func ciz(_ k: Kod, _ durum: String, _ skt: String) {
        let p = k.kose.map { onizleme.layerPointConverted(fromCaptureDevicePoint: $0) }
        guard let x0 = p.map(\.x).min(), let x1 = p.map(\.x).max(), let y0 = p.map(\.y).min(), let y1 = p.map(\.y).max() else { return }
        let pay = max(6, (x1 - x0) * 0.12)
        let kutu = CGRect(x: x0 - pay, y: y0 - pay, width: x1 - x0 + 2 * pay, height: y1 - y0 + 2 * pay)
        let uyari = !skt.isEmpty
        let renk: UIColor = uyari ? .systemRed : durum == "new" ? .systemGreen : .systemOrange
        CATransaction.begin(); CATransaction.setDisableActions(true)
        let e = isaretler[k.metin]
        let kat = e?.katman ?? CAShapeLayer(), yazi = e?.yazi ?? CATextLayer()
        if e == nil { view.layer.insertSublayer(kat, above: onizleme); view.layer.insertSublayer(yazi, above: kat) }
        kat.path = UIBezierPath(roundedRect: kutu, cornerRadius: 8).cgPath
        kat.lineWidth = 4; kat.strokeColor = renk.cgColor; kat.fillColor = renk.withAlphaComponent(0.2).cgColor
        let ad = (durum == "new" ? "✓ Sayıldı" : durum == "past" ? "SAYILMADI" : "Zaten sayılmış")
            + (skt == "gecti" ? " · SKT geçmiş" : skt == "yakin" ? " · SKT yakın" : "")
        let bic = UIFont.boldSystemFont(ofSize: 13)
        yazi.string = NSAttributedString(string: " \(ad) ", attributes: [.font: bic, .foregroundColor: uyari ? UIColor.white : .black])
        yazi.backgroundColor = renk.cgColor; yazi.contentsScale = view.traitCollection.displayScale
        yazi.frame = CGRect(x: kutu.minX, y: kutu.minY - 20 < 0 ? kutu.maxY + 2 : kutu.minY - 20,
                            width: ceil((" \(ad) " as NSString).size(withAttributes: [.font: bic]).width), height: 18)
        CATransaction.commit()
        isaretler[k.metin] = Isaret(katman: kat, yazi: yazi, zaman: Date())
    }

    private func eskileriSil() {
        for (a, i) in isaretler where Date().timeIntervalSince(i.zaman) > 0.7 {
            i.katman.removeFromSuperlayer(); i.yazi.removeFromSuperlayer(); isaretler[a] = nil
        }
    }

    // MARK: arayüz

    private func arayuz() {
        func sayac(_ l: UILabel, _ ad: String) -> UIStackView {
            l.text = "0"; l.textColor = .white; l.font = .systemFont(ofSize: 30, weight: .bold)
            let a = UILabel(); a.text = ad; a.textColor = .white; a.font = .systemFont(ofSize: 13)
            let s = UIStackView(arrangedSubviews: [l, a]); s.axis = .vertical; return s
        }
        func dugme(_ b: UIButton, _ ad: String, _ e: Selector) {
            var c = UIButton.Configuration.filled(); c.title = ad; c.baseBackgroundColor = .darkGray; c.baseForegroundColor = .white
            b.configuration = c; b.addTarget(self, action: e, for: .touchUpInside)
        }
        let kapat = UIButton(type: .system)
        dugme(flas, "Flaş", #selector(flasDegis)); dugme(kapat, "Bitti", #selector(kapatBas))
        flas.isHidden = true
        let ust = UIStackView(arrangedSubviews: [sayac(yeni, "yeni sayıldı"), sayac(toplam, "toplam kutu"), UIView(), flas, kapat])
        ust.spacing = 16; ust.alignment = .center
        gorunen.text = "Karekodları ekrana sığdırın. Birden fazla kutu aynı anda okunur."
        gorunen.textColor = .white; gorunen.font = .systemFont(ofSize: 15); gorunen.numberOfLines = 0
        liste.textColor = UIColor(red: 0.73, green: 0.97, blue: 0.82, alpha: 1); liste.font = .systemFont(ofSize: 14); liste.numberOfLines = 6
        let alt = UIStackView(arrangedSubviews: [gorunen, liste]); alt.axis = .vertical; alt.spacing = 6
        let g = view.safeAreaLayoutGuide
        for (s, ustte) in [(ust, true), (alt, false)] {
            let z = UIView(); z.backgroundColor = UIColor.black.withAlphaComponent(0.75)
            z.translatesAutoresizingMaskIntoConstraints = false; s.translatesAutoresizingMaskIntoConstraints = false
            view.addSubview(z); z.addSubview(s)
            NSLayoutConstraint.activate([
                z.leadingAnchor.constraint(equalTo: view.leadingAnchor), z.trailingAnchor.constraint(equalTo: view.trailingAnchor),
                ustte ? z.topAnchor.constraint(equalTo: view.topAnchor) : z.bottomAnchor.constraint(equalTo: view.bottomAnchor),
                s.leadingAnchor.constraint(equalTo: g.leadingAnchor, constant: 14), s.trailingAnchor.constraint(equalTo: g.trailingAnchor, constant: -14),
                ustte ? s.topAnchor.constraint(equalTo: g.topAnchor, constant: 8) : s.topAnchor.constraint(equalTo: z.topAnchor, constant: 10),
                ustte ? z.bottomAnchor.constraint(equalTo: s.bottomAnchor, constant: 8) : s.bottomAnchor.constraint(equalTo: g.bottomAnchor, constant: -10),
            ])
        }
    }

    @objc private func flasDegis() {
        guard let c = cihaz, (try? c.lockForConfiguration()) != nil else { return }
        c.torchMode = c.torchMode == .on ? .off : .on
        c.unlockForConfiguration()
        flas.configuration?.title = c.torchMode == .on ? "Flaş açık" : "Flaş"
    }

    @objc private func kapatBas() {
        sira.async { self.oturum.stopRunning() }
        dismiss(animated: true) { self.kapandi?() }
    }
}
