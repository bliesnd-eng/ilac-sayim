/* İnternet yokken site açılabilsin: sayfa ve listeler telefonda saklanır.
   Önce hep yeni sürüm denenir; internet yoksa ya da 5 saniyede inmezse saklanan kopya açılır,
   inen yeni kopya bir sonraki açılışta kullanılır. Başka dosyalara (ac.html, tasi.html, APK) karışmaz. */
const C = 'ilac-sayim-1';
const PAGE = new URL('./', self.registration.scope).href;
const DATA = ['ilaclar.json', 'geri-cekme.json'].map(f => new URL(f, PAGE).href);

async function pull(url) {
  const r = await fetch(url, { cache: 'no-cache', credentials: 'same-origin' });
  if (!r.ok) return r;
  const body = await r.blob(); // yarım inen kopya saklanmasın
  const h = { 'Content-Type': r.headers.get('Content-Type') || 'text/html; charset=utf-8' };
  const c = await caches.open(C);
  await c.put(url, new Response(body, { headers: h })).catch(() => {});
  return new Response(body, { headers: h });
}
self.addEventListener('install', e => e.waitUntil(
  pull(PAGE).then(r => { if (!r.ok) throw new Error('sayfa inmedi'); return Promise.allSettled(DATA.map(pull)); }).then(() => self.skipWaiting())));
self.addEventListener('activate', e => e.waitUntil(
  caches.keys().then(ks => Promise.all(ks.filter(k => k.startsWith('ilac-sayim-') && k !== C).map(k => caches.delete(k)))).then(() => self.clients.claim())));
self.addEventListener('fetch', e => {
  if (e.request.method !== 'GET') return;
  const u = new URL(e.request.url), at = u.origin + u.pathname;
  const url = at === PAGE || at === PAGE + 'index.html' ? PAGE : DATA.includes(at) ? at : '';
  if (!url) return;
  const net = pull(url);
  e.waitUntil(net.catch(() => {}));
  e.respondWith((async () => {
    const old = await (await caches.open(C)).match(url);
    if (!old) return net;
    const late = new Promise(ok => setTimeout(ok, 5000));
    const r = await Promise.race([net.catch(() => null), late]);
    return r && r.ok ? r : old;
  })());
});
