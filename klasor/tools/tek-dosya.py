#!/usr/bin/env python3
"""klasor/index.html'den, metin tanıma dosyaları gömülü tek dosyalık klasor-listesi.html üretir.

Kullanım:  python3 klasor/tools/tek-dosya.py
"""
import base64, pathlib

root = pathlib.Path(__file__).resolve().parents[1]
ocr = root / 'ocr'
src = (root / 'index.html').read_text(encoding='utf-8')

def text(p):
    s = (ocr / p).read_text(encoding='utf-8')
    assert '</script' not in s.lower(), p
    return s

lib = text('tesseract.min.js')
worker = text('worker.min.js')
core = text('core/tesseract-core-lstm.wasm.js')
lang = base64.b64encode((ocr / 'lang/tur.traineddata.gz').read_bytes()).decode()

embed = f'''<script>{lib}</script>
<script type="text/plain" id="embWorker">{worker}</script>
<script type="text/plain" id="embCore">{core}</script>
<script type="text/plain" id="embLang">{lang}</script>
<script>
// Gömülü dosyalardan blob adresleri üretilir; internet gerekmez.
window.EMB = (() => {{
  const txt = id => {{ const e = document.getElementById(id); const t = e.textContent; e.remove(); return t; }};
  // Dosyadan (file://) açıldığında işçi başka adres yükleyemez; çekirdek ve dil verisi işçinin içine konur.
  const pre = 'const __L=' + JSON.stringify(txt('embLang')) + ';' +
    'const __f=self.fetch.bind(self);self.fetch=(r,o)=>{{if(/traineddata/.test(String(r&&r.url||r))){{const b=atob(__L),u=new Uint8Array(b.length);for(let i=0;i<b.length;i++)u[i]=b.charCodeAt(i);return Promise.resolve(new Response(u));}}return __f(r,o);}};' +
    'const __i=self.importScripts;self.importScripts=(...a)=>{{if(a.every(x=>/gomulu-core/.test(x)))return;return __i.apply(self,a);}};\\n';
  const code = pre + txt('embCore') + '\\n;self.TesseractCore=self.TesseractCore||TesseractCore;\\n' + txt('embWorker');
  const url = URL.createObjectURL(new Blob([code], {{type: 'application/javascript'}}));
  return {{workerPath: url, corePath: 'https://gomulu.invalid/gomulu-core.js', langPath: 'https://gomulu.invalid/lang', workerBlobURL: false, cacheMethod: 'none'}};
}})();
</script>'''

def rep(old, new):
    global src
    assert src.count(old) == 1, old
    src = src.replace(old, new)

rep('<script src="ocr/tesseract.min.js"></script>', embed)
rep("const base = new URL('ocr/', location.href).href;", '')
rep("""      workerPath: base + 'worker.min.js',
      corePath: base + 'core/',
      langPath: base + 'lang/',""", "      ...window.EMB,")
rep('Metin tanıma ilk kullanımda hazırlanır (yaklaşık 5 MB, bir kez indirilir).', 'Metin tanıma bu dosyanın içindedir, internet gerekmez.')

out = root.parent / 'klasor-listesi.html'
out.write_text(src, encoding='utf-8')
print(out, round(out.stat().st_size / 1e6, 1), 'MB')
