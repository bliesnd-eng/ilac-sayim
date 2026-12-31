#!/usr/bin/env python3
"""TİTCK'nın ilaç geri çekme duyurularından geri-cekme.json üretir.

Kullanım: geri_cekme.py geri-cekme.json [sayfa sayısı]

Yalnızca "geri çekme işlemi" duyuruları alınır; geçici satış blokajları alınmaz.
Geri çekmenin iptal edildiği duyurular, daha önceki kaydı düşürür.
Duyurularda barkod yok: eşleştirme parti numarası + son kullanma ayı iledir.
Partisi yazmayan (bütün partileri kapsayan) duyurular listeye giremez, "eksik" altında durur.
"""
import datetime
import html
import json
import os
import re
import sys
import urllib.request
from concurrent.futures import ThreadPoolExecutor

BASE = 'https://www.titck.gov.tr/duyuru'
LOT = re.compile(r'([A-Z0-9][A-Z0-9\-/]{2,19})\s*\(\s*S\.?\s*K\.?\s*T\.?\s*[:.]?\s*'
                 r'(?:\d{1,2}[./])?(\d{1,2})\s*[./:]\s*(\d{4}|\d{2})\s*\)')
UYGULANDI = re.compile(r'geri çekme işlemi\s+(?:uygulan|başlatıl)', re.I)
IPTAL = re.compile(r'geri çekme işlemi[^.]{0,250}?(?:iptal edil|kaldırıl|sonlandırıl)', re.I)


def get(url):
    req = urllib.request.Request(url, headers={'User-Agent': 'Mozilla/5.0 (geri-cekme-listesi)'})
    for i in range(3):
        try:
            with urllib.request.urlopen(req, timeout=40) as r:
                return r.read().decode('utf-8', 'replace')
        except OSError:
            if i == 2:
                raise


def text(s):
    return re.sub(r'\s+', ' ', html.unescape(html.unescape(re.sub(r'<[^>]+>', ' ', s)))).strip()


def lots(t):
    """[(parti, 'YYAA', ürün adı)]"""
    out = []
    for m in LOT.finditer(t):
        mm, yy = int(m.group(2)), m.group(3)[-2:]
        if 1 <= mm <= 12:
            row = (m.group(1).strip('-/'), '%s%02d' % (yy, mm), name(t[:m.start()]))
            if row[:2] not in [r[:2] for r in out]:
                out.append(row)
    return out


def name(before):
    """Partiden önceki son '… adlı/isimli ürün' ifadesindeki ad."""
    ms = list(re.finditer(r'\s*[”“"]*\s*(?:adlı|isimli)\b', before)) or list(re.finditer(r'[”"]\s*ürün', before))
    if not ms:
        return ''
    s = before[:ms[-1].start()].rstrip(' ”“"')
    return re.split(r'[“”"]|olduğu |\)\s*,|\)\s+ve |parti\w*,? (?:ve )?|firmasının ', s)[-1].strip(' ,;:')[:120]


def parse(t):
    """('G' geri çekildi | 'K' geri çekme kaldırıldı | '' ilgisiz, partiler)"""
    if IPTAL.search(t):
        # İptal duyurusu önce eski duyuruyu bütün partileriyle anlatır; iptal edilenler ondan sonra yazar.
        i = t.find('duyurulmuştu')
        return 'K', lots(t[i:] if i >= 0 else t)
    if UYGULANDI.search(t):
        return 'G', lots(t)
    return '', []


def main():
    path, pages = sys.argv[1], int(sys.argv[2]) if len(sys.argv) > 2 else 3
    old = json.load(open(path, encoding='utf-8')) if os.path.exists(path) else {'d': [], 'eksik': []}
    recs = {r['u']: r for r in old['d'] + old.get('eksik', [])}
    found = {}
    for p in range(1, pages + 1):
        s = re.sub(r'<script.*?</script>|<style.*?</style>', '', get(f'{BASE}?aramaTipi=geriCekme&page={p}'), flags=re.S)
        for u, a in re.findall(r'<a[^>]*href="https://www\.titck\.gov\.tr/duyuru/([^"?]+)"[^>]*>(.*?)</a>', s, flags=re.S):
            d = re.match(r'(\d\d)\.(\d\d)\.(\d{4})', text(a))
            if d:
                found[u] = '-'.join(d.groups()[::-1])
    n = len(found)
    # Bilinen duyurular da yeniden okunur: TİTCK metni sonradan düzeltebilir.
    with ThreadPoolExecutor(4) as ex:
        pages_html = list(ex.map(lambda u: get(f'{BASE}/{u}'), found))
    for u, s in zip(found, pages_html):
        m = re.search(r'class="v2-detail-body">(.*?)</div>\s*</div>\s*<!--', s, re.S)
        if not m:
            sys.exit(f'Duyuru metni bulunamadı, sayfa düzeni değişmiş olabilir: {u}')
        kind, ls = parse(text(m.group(1)))
        recs.pop(u, None)
        if kind:
            recs[u] = {'u': u, 't': found[u], 's': kind, 'p': [list(x) for x in ls]}
    if n < pages * 5:
        sys.exit(f'Yalnızca {n} duyuru bulundu, sayfa düzeni değişmiş olabilir. Liste değiştirilmedi.')

    now = datetime.date.today()
    ym = now.strftime('%y%m')
    # Süresi dolan partiler düşer: tarihi geçmiş kutu zaten ayrıca uyarı veriyor.
    ds, eksik = [], []
    for r in sorted(recs.values(), key=lambda r: (r['t'], r['s'] == 'K', r['u'])):
        if not r['p']:
            if r['t'] >= str(now.year - 2):
                eksik.append(r)
            continue
        ps = [p for p in r['p'] if p[1] >= ym]
        if ps:
            ds.append({**r, 'p': ps})
    if not ds:
        sys.exit('Hiç parti bulunamadı. Liste değiştirilmedi.')
    same = ds == old['d'] and eksik == old.get('eksik', [])
    last = old.get('info', {}).get('date', '2000-01-01')
    # Liste aynıysa tarih haftada bir yenilenir; her gün boş yere kayıt oluşmaz.
    if same and (now - datetime.date.fromisoformat(last)).days < 7:
        print('Değişiklik yok.')
        return
    out = {'info': {'src': 'TİTCK ilaç geri çekme duyuruları', 'date': now.isoformat()}, 'd': ds, 'eksik': eksik}
    with open(path, 'w', encoding='utf-8') as f:
        f.write('{"info":' + json.dumps(out['info'], ensure_ascii=False) + ',\n"d":[\n'
                + ',\n'.join(json.dumps(r, ensure_ascii=False) for r in ds) + '],\n"eksik":[\n'
                + ',\n'.join(json.dumps(r, ensure_ascii=False) for r in eksik) + ']}\n')
    print(f'{n} duyuru okundu, {len(ds)} duyuruda {sum(len(r["p"]) for r in ds)} parti yazıldı, partisi olmayan {len(eksik)}.')


if __name__ == '__main__':
    main()
