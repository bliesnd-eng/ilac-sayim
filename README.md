# İlaç sayımı

Eczanedeki ilaç kutularının karekodlarını (GS1 DataMatrix) okuyup sayan, tek dosyalık web uygulaması.

- Kamera ile ekrandaki bütün karekodları aynı anda okur, aynı kutuyu ikinci kez saymaz.
- Son kullanma tarihi geçmiş kutuda uyarı verir, kutuyu sayıma ve dosyaya eklemez (SKT sekmesinde ayrı listelenir).
- Barkod (GTIN), seri no, son kullanma tarihi ve parti numarasını ayırır.
- Tamam'a basınca sayımı .txt dosyası olarak kaydeder ve paylaşır.
- Şifreli eczacı, "Çalışanlar" ekranından çalışanlarının telefonlarına süreli izin verebilir, her izni bir kez uzatabilir (site ve Android, sunucusuz; ayrıntı index.html'de LIC, Android'de Izin.kt).
- Güncellemeden sonra "Yenilikler" penceresi bir kez çıkar. Kullanıcının göreceği her değişiklikte index.html'deki `NEWS` listesinin en üstüne kısa bir kayıt eklenir (`n` bir artar).
- Okunan kutular tarayıcı hafızasında sıkı biçimde durur (`ilacSayim.v2`, yaklaşık 75.000 kutu). Kaydedilemeyen kutu sayılmaz, uyarı çıkar.
- `sw.js`: site internetsiz de açılır (yalnız ilacsayimi.github.io; APK kendi kopyasını kullanır).
- `geri-cekme.json`: TİTCK geri çekme duyurularındaki partiler. `.github/workflows/geri-cekme.yml` her gün yeniler; eşleştirme parti numarası ve son kullanma ayı iledir.

Uygulama: https://bliesnd-eng.github.io/ilac-sayim/
