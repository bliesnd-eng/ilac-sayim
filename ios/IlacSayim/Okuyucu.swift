import CoreVideo
import Foundation
import ZXingCpp

struct Kod { let metin: String; let tur: String; let kose: [CGPoint] }

/// Sayfadaki __nCodes yanıtı: s durumlar (new/dup/past), e son kullanma uyarısı, n yeni, tot toplam, last son okunanlar.
struct Sonuc: Decodable { let s: [String]; let e: [String]; let n: Int; let tot: Int; let last: [String] }

/// zxing-cpp: sitede ve Android'de kullanılan okuyucunun aynısı. Ters renkli (siyah zemin) kodları da okur.
final class Okuyucu {
    private let r: ZXIBarcodeReader

    init(cizgi: Bool) {
        let o = ZXIReaderOptions()
        var f: [ZXIFormat] = [.DATA_MATRIX]
        if cizgi { f += [.EAN_13, .EAN_8, .CODE_128] }
        o.formats = f.map { NSNumber(value: $0.rawValue) }
        o.tryHarder = true
        o.tryRotate = true
        o.tryInvert = true
        o.tryDownscale = true
        o.maxNumberOfSymbols = 50
        o.textMode = .plain // ayraçlar (GS) olduğu gibi kalsın
        r = ZXIBarcodeReader(options: o)
    }

    func oku(_ b: CVPixelBuffer) -> [Kod] { cevir(try? r.read(b)) }
    func oku(_ g: CGImage) -> [Kod] { cevir(try? r.read(g)) }

    private func cevir(_ x: [ZXIResult]?) -> [Kod] {
        (x ?? []).compactMap { z in
            guard !z.text.isEmpty else { return nil }
            let tur: String
            switch z.format {
            case .EAN_13: tur = "EAN13"
            case .EAN_8: tur = "EAN8"
            case .CODE_128: tur = "Code128"
            default: tur = "DataMatrix"
            }
            let p = z.position
            return Kod(metin: z.text, tur: tur, kose: [p.topLeft, p.topRight, p.bottomRight, p.bottomLeft].map { CGPoint(x: CGFloat($0.x), y: CGFloat($0.y)) })
        }
    }
}
