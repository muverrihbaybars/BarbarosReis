#!/usr/bin/env python3
"""
Türkiye OSM dosyasından telefon içi adres arama dizini (SQLite, FTS4) üretir.

Kullanım: python3 arama_dizini.py turkey.osm.pbf arama.db

Dizine girenler:
  - Yerleşimler (il/ilçe merkezi, kasaba, köy, mahalle...)
  - İsimli yollar (aynı ad + yakın yer tek kayıt)
  - İsimli yerler (eczane, okul, cami, market, benzinlik, otel...)
Her kayda il / ilçe / mahalle bilgisi idari sınırlardan eklenir.
"""
import math
import sqlite3
import sys
import time

import osmium
import shapely
from shapely import wkb as shapely_wkb

# ------------------------------------------------------------ Türkçe katlama
_TR = str.maketrans({
    "I": "ı", "İ": "i",
})
_ASCII = str.maketrans({
    "ç": "c", "ğ": "g", "ı": "i", "ö": "o", "ş": "s", "ü": "u",
    "â": "a", "î": "i", "û": "u", "é": "e", "ë": "e", "á": "a",
})


def katla(s: str) -> str:
    """'Gümüşova İlçesi' -> 'gumusova ilcesi' (uygulamadaki Katla.kt ile aynı)."""
    s = s.translate(_TR).lower().translate(_ASCII)
    out = []
    for ch in s:
        out.append(ch if ch.isalnum() else " ")
    return " ".join("".join(out).split())


# ------------------------------------------------------------ türler ve önem
YERLESIM = {
    "city": ("Şehir", 100), "town": ("İlçe", 90), "village": ("Köy", 70),
    "suburb": ("Mahalle", 75), "quarter": ("Mahalle", 70),
    "neighbourhood": ("Mahalle", 65), "hamlet": ("Mezra", 50),
    "locality": ("Mevki", 35), "isolated_dwelling": ("Mevki", 30),
    "island": ("Ada", 55),
}
YOL = {
    "motorway": 45, "trunk": 45, "primary": 45, "secondary": 42, "tertiary": 40,
    "unclassified": 34, "residential": 36, "living_street": 33, "pedestrian": 32,
    "road": 30,
}
YER_ANAHTARLARI = ("amenity", "shop", "tourism", "leisure", "office", "healthcare",
                   "historic", "craft", "railway", "aeroway", "public_transport",
                   "building", "natural")
TUR_ADI = {
    ("amenity", "pharmacy"): "Eczane", ("amenity", "hospital"): "Hastane",
    ("amenity", "clinic"): "Sağlık merkezi", ("amenity", "doctors"): "Muayenehane",
    ("amenity", "school"): "Okul", ("amenity", "kindergarten"): "Anaokulu",
    ("amenity", "university"): "Üniversite", ("amenity", "college"): "Okul",
    ("amenity", "place_of_worship"): "İbadethane", ("amenity", "fuel"): "Akaryakıt",
    ("amenity", "restaurant"): "Lokanta", ("amenity", "cafe"): "Kafe",
    ("amenity", "fast_food"): "Hızlı yemek", ("amenity", "bank"): "Banka",
    ("amenity", "atm"): "ATM", ("amenity", "police"): "Emniyet",
    ("amenity", "townhall"): "Belediye", ("amenity", "post_office"): "PTT",
    ("amenity", "bus_station"): "Otogar", ("amenity", "parking"): "Otopark",
    ("amenity", "marketplace"): "Pazar yeri", ("amenity", "courthouse"): "Adliye",
    ("amenity", "library"): "Kütüphane", ("amenity", "fire_station"): "İtfaiye",
    ("amenity", "car_wash"): "Oto yıkama", ("amenity", "charging_station"): "Şarj istasyonu",
    ("shop", "supermarket"): "Market", ("shop", "convenience"): "Bakkal",
    ("shop", "bakery"): "Fırın", ("shop", "car_repair"): "Oto tamir",
    ("shop", "mall"): "AVM", ("shop", "hardware"): "Hırdavat",
    ("tourism", "hotel"): "Otel", ("tourism", "museum"): "Müze",
    ("tourism", "attraction"): "Gezilecek yer", ("tourism", "viewpoint"): "Seyir yeri",
    ("tourism", "camp_site"): "Kamp alanı", ("tourism", "picnic_site"): "Piknik alanı",
    ("leisure", "park"): "Park", ("leisure", "stadium"): "Stadyum",
    ("leisure", "sports_centre"): "Spor tesisi", ("railway", "station"): "Tren istasyonu",
    ("aeroway", "aerodrome"): "Havalimanı", ("historic", "monument"): "Anıt",
    ("natural", "peak"): "Tepe", ("natural", "beach"): "Plaj",
    ("natural", "water"): "Göl",
}
ONEMLI_TURLER = {"Hastane": 62, "Havalimanı": 80, "Otogar": 66, "Üniversite": 60,
                 "AVM": 58, "Tren istasyonu": 58, "Belediye": 55, "Adliye": 52,
                 "Stadyum": 52, "Müze": 52}
ATLANAN_YER = {("building", None), ("natural", None), ("railway", None),
               ("public_transport", None), ("aeroway", None)}


def yer_turu(tags):
    for k in YER_ANAHTARLARI:
        v = tags.get(k)
        if v is None:
            continue
        ad = TUR_ADI.get((k, v))
        if ad:
            return ad
        if (k, None) in ATLANAN_YER:
            continue
        if k in ("amenity", "shop", "tourism", "leisure", "office", "healthcare",
                 "historic", "craft"):
            return {"amenity": "Tesis", "shop": "Dükkân", "tourism": "Turistik yer",
                    "leisure": "Eğlence/spor", "office": "Ofis", "healthcare": "Sağlık",
                    "historic": "Tarihi yer", "craft": "Usta"}[k]
    return None


# ------------------------------------------------------------ 1. geçiş: idari sınırlar
def idari_sinirlar(pbf):
    """admin_level 4 (il), 6 (ilçe), 8 (mahalle/köy) çokgenleri."""
    t0 = time.time()
    fab = osmium.geom.WKBFactory()
    sinirlar = {4: [], 6: [], 8: []}
    fp = (osmium.FileProcessor(pbf)
          .with_areas(osmium.filter.TagFilter(("boundary", "administrative")))
          .with_filter(osmium.filter.EntityFilter(osmium.osm.AREA)))
    for o in fp:
        if not o.is_area():
            continue
        t = o.tags
        if t.get("boundary") != "administrative":
            continue
        try:
            seviye = int(t.get("admin_level", "0"))
        except ValueError:
            continue
        if seviye not in sinirlar:
            continue
        ad = t.get("name:tr") or t.get("name")
        if not ad:
            continue
        try:
            g = shapely_wkb.loads(fab.create_multipolygon(o), hex=True)
        except Exception:
            continue
        if not g.is_valid:
            g = g.buffer(0)
        sinirlar[seviye].append((ad, g))
    agaclar = {}
    for s, liste in sinirlar.items():
        if liste:
            agaclar[s] = ([a for a, _ in liste], [g for _, g in liste],
                          shapely.STRtree([g for _, g in liste]))
    print(f"idari sınırlar: il {len(sinirlar[4])}, ilçe {len(sinirlar[6])}, "
          f"mahalle/köy {len(sinirlar[8])} ({time.time() - t0:.0f} sn)", flush=True)
    return agaclar


def bul(agaclar, seviye, noktalar):
    """Her nokta için içinde olduğu sınırın adı (yoksa '')."""
    sonuc = [""] * len(noktalar)
    if seviye not in agaclar or not noktalar:
        return sonuc
    adlar, geomlar, agac = agaclar[seviye]
    pts = shapely.points(noktalar)
    ni, gi = agac.query(pts, predicate="within")
    for n, g in zip(ni, gi):
        if not sonuc[n]:
            sonuc[n] = adlar[g]
    return sonuc


# ------------------------------------------------------------ 2. geçiş: kayıtlar
def kayitlari_topla(pbf):
    t0 = time.time()
    kayitlar = []           # (ad, tur, lon, lat, onem)
    yol_gordum = {}         # (katlanmis ad, hücre) -> indeks

    def ekle(ad, tur, lon, lat, onem):
        kayitlar.append([ad, tur, lon, lat, onem])

    fp = (osmium.FileProcessor(pbf, osmium.osm.NODE | osmium.osm.WAY)
          .with_locations("flex_mem")
          .with_filter(osmium.filter.KeyFilter("name")))
    for o in fp:
        t = o.tags
        ad = t.get("name:tr") or t.get("name")
        if not ad or len(ad) > 120:
            continue
        if o.is_node():
            if not o.location.valid():
                continue
            lon, lat = o.location.lon, o.location.lat
            p = t.get("place")
            if p in YERLESIM:
                tur, onem = YERLESIM[p]
                if p == "city" and t.get("capital") in ("4", "yes"):
                    onem += 5
                ekle(ad, tur, lon, lat, onem)
                continue
            tur = yer_turu(t)
            if tur:
                ekle(ad, tur, lon, lat, ONEMLI_TURLER.get(tur, 20))
        else:
            dugumler = o.nodes
            n = len(dugumler)
            if n < 2:
                continue
            hw = t.get("highway")
            if hw in YOL:
                orta = dugumler[n // 2]
                if not orta.location.valid():
                    continue
                lon, lat = orta.location.lon, orta.location.lat
                anahtar = (katla(ad), int(lat * 50), int(lon * 50))  # ~2 km hücre
                if anahtar in yol_gordum:
                    k = kayitlar[yol_gordum[anahtar]]
                    k[4] = max(k[4], YOL[hw])
                    continue
                yol_gordum[anahtar] = len(kayitlar)
                ekle(ad, "Cadde/sokak", lon, lat, YOL[hw])
                continue
            tur = yer_turu(t)
            if not tur and t.get("place") in YERLESIM:
                tur, onem = YERLESIM[t.get("place")]
            elif tur:
                onem = ONEMLI_TURLER.get(tur, 20)
            else:
                continue
            # kapalı yol: düğüm ortalaması yeterli bir merkez
            sx = sy = 0.0
            sayi = 0
            for d in dugumler:
                if d.location.valid():
                    sx += d.location.lon
                    sy += d.location.lat
                    sayi += 1
            if sayi == 0:
                continue
            ekle(ad, tur, sx / sayi, sy / sayi, onem)
    print(f"kayıt: {len(kayitlar)} ({time.time() - t0:.0f} sn)", flush=True)
    return kayitlar


def main():
    pbf, cikti = sys.argv[1], sys.argv[2]
    agaclar = idari_sinirlar(pbf)
    kayitlar = kayitlari_topla(pbf)

    noktalar = [(k[2], k[3]) for k in kayitlar]
    il = bul(agaclar, 4, noktalar)
    ilce = bul(agaclar, 6, noktalar)
    mah = bul(agaclar, 8, noktalar)

    db = sqlite3.connect(cikti)
    db.executescript("""
        PRAGMA page_size = 4096;
        CREATE TABLE yer (id INTEGER PRIMARY KEY, ad TEXT, tur TEXT, mahalle TEXT,
                          ilce TEXT, il TEXT, lat REAL, lon REAL, onem INTEGER,
                          hx INTEGER, hy INTEGER);
        CREATE VIRTUAL TABLE ara USING fts4(metin, prefix="2,3,4");
        CREATE TABLE bilgi (anahtar TEXT PRIMARY KEY, deger TEXT);
    """)
    sat = []
    fts = []
    for i, (k, a, b, c) in enumerate(zip(kayitlar, il, ilce, mah), start=1):
        ad, tur, lon, lat, onem = k
        if c == ad:
            c = ""
        sat.append((i, ad, tur, c, b, a, round(lat, 6), round(lon, 6), onem,
                    int(math.floor(lon * 100)), int(math.floor(lat * 100))))
        # aranacak metin: ad + yer bilgisi (ör. "atatürk caddesi gümüşova düzce")
        fts.append((i, " ".join(x for x in (katla(ad), katla(c), katla(b), katla(a)) if x)))
    db.executemany("INSERT INTO yer VALUES (?,?,?,?,?,?,?,?,?,?,?)", sat)
    db.executemany("INSERT INTO ara(docid, metin) VALUES (?,?)", fts)
    db.execute("CREATE INDEX hucre ON yer(hx, hy)")
    db.execute("INSERT INTO bilgi VALUES ('surum', '1')")
    db.execute("INSERT INTO bilgi VALUES ('kayit', ?)", (str(len(sat)),))
    db.commit()
    db.execute("INSERT INTO ara(ara) VALUES ('optimize')")
    db.commit()
    db.execute("VACUUM")
    db.close()
    print(f"yazıldı: {cikti}, {len(sat)} kayıt", flush=True)


if __name__ == "__main__":
    main()
