/* ---------- Android yerel karekod okuyucu (ML Kit) ---------- */
try {
  if (window.AndroidScanner) {
    $('#camBtn').onclick = () => { try { beep(0, 1); } catch (e) {} AndroidScanner.open(!!set.lin); };
    window.__nOpen = () => { mode = 'cam'; sess = { n: 0, list: [] }; marks = []; };
    window.__nCodes = arr => {
      const ex = [];
      const out = arr.map(a => { try { const r = process([{ text: a.t, fmt: a.f, pts: [] }], true)[0]; ex.push(r && r.exp ? r.exp : ''); return r ? r.st : ''; } catch (e) { ex.push(''); return ''; } });
      return JSON.stringify({ s: out, e: ex, n: sess.n, tot: items.length, last: sess.list.slice(0, 3).map(o => { try { return (nameOf(o.gtin) ? nameOf(o.gtin) + ' · ' : '') + plainTxt(o); } catch (e) { return ''; } }) });
    };
    window.__nClose = () => { mode = null; try { if (typeof sessEnd === 'function') sessEnd(); else if (sess.n) msg('ok', sess.n + ' yeni kutu sayıldı', 'Toplam ' + items.length + ' kutu.'); render(); } catch (e) {} };
  }
} catch (e) { console.warn('android köprüsü', e); }
/* ---------- Ayarlar: SKT uyarı süresi (SKT sekmesindeki seçimle aynı) ---------- */
try {
  const sel = $('#expDays'), det = $('#who') && $('#who').closest('details');
  if (sel && det && !document.getElementById('expDays2')) {
    const lab = document.createElement('label'); lab.className = 'f'; lab.htmlFor = 'expDays2'; lab.textContent = 'Son kullanma tarihi uyarısı';
    const s2 = sel.cloneNode(true); s2.id = 'expDays2'; s2.value = sel.value;
    const hint = document.createElement('p'); hint.className = 'hint';
    hint.textContent = 'Bu süre içinde tarihi dolacak kutular okunurken kırmızı uyarı verilir ve SKT sekmesinde "Yaklaşanlar" altında listelenir. Tarihi geçmiş kutular uyarı verir ama sayılmaz.';
    s2.onchange = () => { sel.value = s2.value; sel.dispatchEvent(new Event('change')); };
    sel.addEventListener('change', () => { s2.value = sel.value; });
    const sm = det.querySelector('summary');
    sm.after(lab, s2, hint);
    // Ayarlar başlığı belirgin bir düğme gibi görünsün
    sm.textContent = 'Ayarlar (SKT uyarısı, dosya biçimi, yedek…)';
    sm.setAttribute('style', 'display:block;padding:14px 16px;margin:8px 0;border:2px solid var(--red,#c8102e);border-radius:12px;font-weight:700;cursor:pointer');
  }
} catch (e) { console.warn('skt ayarı', e); }
/* ---------- Başlıkta, sol üstte belirgin Ayarlar düğmesi ---------- */
try {
  const det = $('#who') && $('#who').closest('details'), hw = document.querySelector('header .wrap');
  if (det && hw && !document.getElementById('setTop')) {
    const row = document.createElement('div');
    row.setAttribute('style', 'flex-basis:100%;display:flex;margin:-6px 0 6px');
    const b = document.createElement('button');
    b.type = 'button'; b.id = 'setTop';
    b.innerHTML = '<svg viewBox="0 0 24 24" width="20" height="20" aria-hidden="true" style="vertical-align:-4px;margin-right:8px"><path fill="currentColor" d="M19.4 13a7.5 7.5 0 0 0 0-2l2.1-1.6-2-3.5-2.5 1a7.6 7.6 0 0 0-1.7-1L15 3h-4l-.4 2.9a7.6 7.6 0 0 0-1.7 1l-2.5-1-2 3.5L6.6 11a7.5 7.5 0 0 0 0 2l-2.1 1.6 2 3.5 2.5-1a7.6 7.6 0 0 0 1.7 1L11 21h4l.4-2.9a7.6 7.6 0 0 0 1.7-1l2.5 1 2-3.5zM13 15.5a3.5 3.5 0 1 1 0-7 3.5 3.5 0 0 1 0 7z"/></svg>Ayarlar';
    b.setAttribute('style', 'min-height:40px;padding:0 14px;border-radius:10px;border:2px solid #fff;background:rgba(255,255,255,.12);color:#fff;font-weight:700');
    // Tam ekran Ayarlar sayfası: Ayarlar bölümü geçici olarak bu sayfaya taşınır
    const ph = document.createComment('ayarlar');
    const ov = document.createElement('div');
    ov.id = 'setPage';
    ov.setAttribute('style', 'position:fixed;inset:0;z-index:2000;background:var(--bg,#fff);color:var(--ink,#151515);overflow-y:auto;display:none');
    ov.innerHTML = '<div style="position:sticky;top:0;z-index:1;background:var(--red,#c8102e);color:#fff;display:flex;align-items:center;justify-content:space-between;padding:14px 16px"><b style="font-size:20px">Ayarlar</b><button type="button" id="setClose" style="min-height:40px;padding:0 16px;border-radius:10px;border:2px solid #fff;background:none;color:#fff;font-weight:700">Kapat</button></div><div class="wrap" id="setBody" style="padding-top:8px;padding-bottom:40px"></div>';
    document.body.appendChild(ov);
    const sm = det.querySelector('summary');
    const closeSet = () => {
      if (ov.style.display === 'none') return false;
      ov.style.display = 'none'; document.body.style.overflow = '';
      ph.replaceWith(det); det.open = false; det.style.display = 'none';
      return true;
    };
    b.onclick = () => {
      det.replaceWith(ph); ov.querySelector('#setBody').appendChild(det);
      det.open = true; det.style.display = ''; if (sm) sm.style.display = 'none';
      ov.style.display = 'block'; ov.scrollTop = 0; document.body.style.overflow = 'hidden';
    };
    ov.querySelector('#setClose').onclick = closeSet;
    window.__nBack = closeSet;
    // Ayarlar yalnızca üstteki düğmeden açılır; sayfanın altındaki ikinci Ayarlar yeri gizlenir
    det.style.display = 'none';
    row.appendChild(b);
    hw.insertBefore(row, hw.firstChild);
  }
} catch (e) { console.warn('ayarlar düğmesi', e); }
