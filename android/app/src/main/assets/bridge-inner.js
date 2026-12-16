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
