(function () {
  var B = window.AndroidBridge;
  if (!B) return;
  try {
    navigator.canShare = function (d) { return !!d; };
    navigator.share = function (d) {
      d = d || {};
      if (d.files && d.files.length) {
        var f = d.files[0];
        return f.text().then(function (t) { B.shareFile(f.name || 'liste.txt', t); });
      }
      B.shareText(d.title || '', d.text || d.url || '');
      return Promise.resolve();
    };
  } catch (e) {}
  try {
    var cb = navigator.clipboard || {};
    cb.writeText = function (t) { B.copy(String(t)); return Promise.resolve(); };
    if (!navigator.clipboard) Object.defineProperty(navigator, 'clipboard', { value: cb });
  } catch (e) {}
  var oc = HTMLAnchorElement.prototype.click;
  HTMLAnchorElement.prototype.click = function () {
    if (this.download && /^(blob|data):/.test(this.href)) {
      var name = this.download;
      fetch(this.href).then(function (r) { return r.text(); }).then(function (t) { B.saveFile(name, t); });
      return;
    }
    return oc.call(this);
  };
  try { navigator.vibrate = function (p) { B.vibrate(Array.isArray(p) ? p.reduce(function (a, b) { return a + b; }, 0) : (+p || 0)); return true; }; } catch (e) {}
  Element.prototype.requestFullscreen = function () { return Promise.resolve(); };
})();
