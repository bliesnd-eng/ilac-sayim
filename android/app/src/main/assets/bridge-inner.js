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
    window.__nClose = () => { mode = null; try { if (sess.n) msg('ok', sess.n + ' yeni kutu sayıldı', 'Toplam ' + items.length + ' kutu.'); render(); } catch (e) {} };
  }
} catch (e) { console.warn('android köprüsü', e); }
/* ---------- Ayarlar: SKT uyarı süresi (SKT sekmesindeki seçimle aynı) ---------- */
try {
  const sel = $('#expDays'), det = $('#who') && $('#who').closest('details');
  if (sel && det && !document.getElementById('expDays2')) {
    const lab = document.createElement('label'); lab.className = 'f'; lab.htmlFor = 'expDays2'; lab.textContent = 'Son kullanma tarihi uyarısı';
    const s2 = sel.cloneNode(true); s2.id = 'expDays2'; s2.value = sel.value;
    const hint = document.createElement('p'); hint.className = 'hint';
    hint.textContent = 'Bu süre içinde tarihi dolacak kutular okunurken kırmızı uyarı verilir ve SKT sekmesinde "Yaklaşanlar" altında listelenir.';
    s2.onchange = () => { sel.value = s2.value; sel.dispatchEvent(new Event('change')); };
    sel.addEventListener('change', () => { s2.value = sel.value; });
    const sm = det.querySelector('summary');
    sm.after(lab, s2, hint);
    // Ayarlar başlığı belirgin bir düğme gibi görünsün
    sm.textContent = 'Ayarlar (SKT uyarısı, dosya biçimi, yedek…)';
    sm.setAttribute('style', 'display:block;padding:14px 16px;margin:8px 0;border:2px solid var(--red,#c8102e);border-radius:12px;font-weight:700;cursor:pointer');
  }
} catch (e) { console.warn('skt ayarı', e); }
