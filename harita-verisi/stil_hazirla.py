#!/usr/bin/env python3
"""
OpenFreeMap 'liberty' (gündüz) ve 'dark' (gece) stillerini çevrimdışı kullanım için hazırlar.

Kullanım: python3 stil_hazirla.py cikti_klasoru

Çıktı:
  gunduz.json, gece.json   -> kaynak telefon içi pmtiles'a, yazı tipi ve semboller dosyaya bakar
  fonts/<yazitipi>/<aralik>.pbf
  sprites/<ad>.json|.png, <ad>@2x.json|.png

Stillerdeki yer tutucular (uygulama açılışta gerçek yollarla değiştirir):
  {{HARITA}} -> turkiye.pmtiles dosyasının tam yolu
  {{STIL}}   -> bu klasörün tam yolu
"""
import json
import os
import re
import sys
import urllib.request
from concurrent.futures import ThreadPoolExecutor

KOK = "https://tiles.openfreemap.org"
STILLER = {"gunduz": f"{KOK}/styles/liberty", "gece": f"{KOK}/styles/dark"}
UA = {"User-Agent": "BarbarosReis-harita-verisi/1.0 (github.com/muverrihbaybars/BarbarosReis)"}


def getir(url):
    req = urllib.request.Request(url, headers=UA)
    with urllib.request.urlopen(req, timeout=60) as r:
        return r.read()


def yazi_tiplerini_topla(deger, kume):
    if isinstance(deger, list):
        if deger and all(isinstance(x, str) for x in deger) and any("Noto" in x or "Sans" in x or "Regular" in x or "Bold" in x or "Italic" in x for x in deger):
            kume.add(tuple(deger))
        for x in deger:
            yazi_tiplerini_topla(x, kume)
    elif isinstance(deger, dict):
        for x in deger.values():
            yazi_tiplerini_topla(x, kume)


def dosya_adi(ad):
    return re.sub(r"[^A-Za-z0-9]", "", ad)


def adlari_degistir(deger, eslem):
    if isinstance(deger, str):
        return eslem.get(deger, deger)
    if isinstance(deger, list):
        return [adlari_degistir(x, eslem) for x in deger]
    if isinstance(deger, dict):
        return {k: adlari_degistir(v, eslem) for k, v in deger.items()}
    return deger


def main():
    cikti = sys.argv[1]
    os.makedirs(cikti, exist_ok=True)
    stiller = {ad: json.loads(getir(url)) for ad, url in STILLER.items()}

    # --- yazı tipleri
    yiginlar = set()
    for s in stiller.values():
        for l in s.get("layers", []):
            tf = l.get("layout", {}).get("text-font")
            if tf is not None:
                yazi_tiplerini_topla(tf, yiginlar)
    tekil = sorted({f for y in yiginlar for f in y})
    print("yazı tipleri:", tekil, flush=True)
    glyph_kalibi = next(iter(stiller.values()))["glyphs"]
    eslem = {f: dosya_adi(f) for f in tekil}

    isler = []
    for f in tekil:
        os.makedirs(os.path.join(cikti, "fonts", eslem[f]), exist_ok=True)
        for b in range(0, 65536, 256):
            aralik = f"{b}-{b + 255}"
            url = (glyph_kalibi.replace("{fontstack}", urllib.request.quote(f))
                   .replace("{range}", aralik))
            isler.append((url, os.path.join(cikti, "fonts", eslem[f], aralik + ".pbf")))

    def indir(is_):
        url, yol = is_
        try:
            veri = getir(url)
        except Exception:
            return 0
        with open(yol, "wb") as fh:
            fh.write(veri)
        return 1

    with ThreadPoolExecutor(16) as h:
        tamam = sum(h.map(indir, isler))
    print(f"yazı tipi parçası: {tamam}/{len(isler)}", flush=True)

    # --- semboller (sprite)
    os.makedirs(os.path.join(cikti, "sprites"), exist_ok=True)
    for ad, s in stiller.items():
        sp = s.get("sprite")
        liste = sp if isinstance(sp, list) else [{"id": "default", "url": sp}]
        yeni = []
        for oge in liste:
            if not oge.get("url"):
                continue
            temel = f"{ad}-{oge['id']}"
            for ek in ("", "@2x"):
                for uz in (".json", ".png"):
                    try:
                        veri = getir(oge["url"] + ek + uz)
                    except Exception as e:
                        print("sembol alınamadı:", oge["url"] + ek + uz, e)
                        continue
                    with open(os.path.join(cikti, "sprites", temel + ek + uz), "wb") as fh:
                        fh.write(veri)
            yeni.append({"id": oge["id"], "url": "file://{{STIL}}/sprites/" + temel})
        if isinstance(sp, list):
            s["sprite"] = yeni
        elif yeni:
            s["sprite"] = yeni[0]["url"]

    # --- kaynaklar ve yazılar
    for ad, s in stiller.items():
        kaynaklar = s.get("sources", {})
        vektor = [k for k, v in kaynaklar.items() if v.get("type") == "vector"]
        silinecek = [k for k, v in kaynaklar.items() if v.get("type") != "vector"]
        for k in silinecek:
            del kaynaklar[k]
        for k in vektor:
            kaynaklar[k] = {
                "type": "vector",
                "url": "pmtiles://file://{{HARITA}}",
                "attribution": "© OpenStreetMap katkıda bulunanlar · OpenMapTiles · OpenFreeMap",
            }
        s["layers"] = [l for l in s["layers"] if l.get("source") not in silinecek]
        s["layers"] = [adlari_degistir(l, eslem) if "layout" in l else l for l in s["layers"]]
        for l in s["layers"]:
            tf = l.get("layout", {}).get("text-font")
            # Birden çok yazı tipli yığın tek dosya klasörüne denk gelmez: ilkini kullan
            if isinstance(tf, list) and len(tf) > 1 and all(isinstance(x, str) for x in tf):
                l["layout"]["text-font"] = tf[:1]
        s["glyphs"] = "file://{{STIL}}/fonts/{fontstack}/{range}.pbf"
        # Türkçe adı öne al: name:tr yoksa name
        metin = json.dumps(s, ensure_ascii=False)
        with open(os.path.join(cikti, ad + ".json"), "w", encoding="utf-8") as fh:
            fh.write(metin)
        print(f"{ad}: {len(s['layers'])} katman, kaynaklar {list(kaynaklar)}", flush=True)


if __name__ == "__main__":
    main()
