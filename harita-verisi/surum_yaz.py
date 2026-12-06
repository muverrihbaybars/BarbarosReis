#!/usr/bin/env python3
"""Sürüm dosyalarından uygulamanın okuduğu surum.json'u yazar.
Kullanım: surum_yaz.py varliklar.json ETIKET TARIH sahip/depo"""
import json
import re
import sys

varliklar = json.load(open(sys.argv[1]))["assets"]
etiket, tarih, depo = sys.argv[2], sys.argv[3], sys.argv[4]
taban = f"https://github.com/{depo}/releases/download/{etiket}/"
gruplar = {}
for v in varliklar:
    ad = v["name"]
    m = re.match(r"^(.*)\.(\d{3})$", ad)
    kok = m.group(1) if m else ad
    gruplar.setdefault(kok, []).append((ad, v["size"]))
dosyalar = []
for kok in ("turkiye.pmtiles", "valhalla.tar", "arama.db", "stil.zip"):
    if kok not in gruplar:
        sys.exit(f"eksik dosya: {kok}")
    parcalar = sorted(gruplar[kok])
    dosyalar.append({
        "ad": kok,
        "boyut": sum(b for _, b in parcalar),
        "parcalar": [{"url": taban + a, "boyut": b} for a, b in parcalar],
    })
print(json.dumps({"surum": tarih, "etiket": etiket, "dosyalar": dosyalar},
                 ensure_ascii=False, indent=1))
