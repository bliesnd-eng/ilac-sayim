# İlaç sayımı

Eczanedeki ilaç kutularının karekodlarını (GS1 DataMatrix) okuyup sayan, tek dosyalık web uygulaması.

- Kamera ya da fotoğraf ile ekrandaki bütün karekodları aynı anda okur, aynı kutuyu ikinci kez saymaz.
- Barkod (GTIN), seri no, son kullanma tarihi ve parti numarasını ayırır.
- Tamam'a basınca sayımı .txt dosyası olarak kaydeder ve paylaşır.

Uygulama: https://bliesnd-eng.github.io/ilac-sayim/

Bu uygulama İsmail Emre SÜRMELİ tarafından hazırlanmıştır.

## Klasör listesi

Klasör sırtlarındaki yazıları telefon kamerasıyla okuyup alfabetik liste yapan uygulama: https://bliesnd-eng.github.io/ilac-sayim/klasor/

- Kamera ile tek tek ya da tek fotoğraftan birden çok klasör okunur (yazı tanıma telefonda yapılır, fotoğraf gönderilmez).
- Okunan yazı listeye eklenmeden önce kontrol edilip düzeltilebilir.
- Liste Türkçe alfabeye göre sıralanır; metin (.txt), Excel (.csv), yazdır/PDF olarak dışa aktarılır.
- Tek dosyalık sürüm: `klasor-listesi.html` (yazı tanıma içinde gömülü, internet gerekmez). `python3 klasor/tools/tek-dosya.py` ile yeniden üretilir.
