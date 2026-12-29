/* Sayfanın Android'de kullandığı köprünün iPhone karşılığı. Sayfa window.AndroidBridge adını beklediği için ad aynıdır.
   WKWebView eşzamanlı yanıt veremez: durum window.__iosDurum'da tutulur, değişince uygulama __iosDurumYaz ile yeniler. */
(function () {
  var post = function (o) { window.webkit.messageHandlers.ios.postMessage(o); };
  var D = function () { return window.__iosDurum; };
  window.__iosDurumYaz = function (d) { window.__iosDurum = d; if (window.__iosYenile) window.__iosYenile(); };
  window.AndroidBridge = {
    platform: 'ios',
    shareFile: function (n, t) { post({ is: 'dosyaPaylas', ad: n, metin: t }); },
    shareText: function (n, t) { post({ is: 'metinPaylas', ad: n, metin: t }); },
    saveFile: function (n, t) { post({ is: 'dosyaKaydet', ad: n, metin: t }); },
    copy: function (t) { post({ is: 'kopyala', metin: t }); },
    vibrate: function (ms) { post({ is: 'titret', ms: ms }); },
    contact: function () { post({ is: 'iletisim' }); },
    store: function () { return true; },
    subscribed: function () { return !D().deneme; },
    renew: function () { post({ is: 'tamSurum' }); },
    isTrial: function () { return !!D().deneme; },
    trialMax: function () { return D().enCok; },
    trialLeft: function () { return D().kalan; },
    trialUsed: function () { return D().kullanilan; },
    trialDays: function () { return D().gun; },
    daysLeft: function () { return D().sureGun; }
  };
  window.AndroidScanner = { open: function (cizgi) { post({ is: 'tara', cizgi: !!cizgi }); } };
})();
