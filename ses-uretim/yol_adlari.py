"""Bölgedeki yol adlarının listesi (yazgı ile seslendirilecek).

OSM verisinden (osmium ile bölgeye kesilmiş ve highway yollarına süzülmüş .pbf)
adı ya da numarası olan yolları toplar, önem sırasına dizer ve
"anahtar<TAB>seslendirilecek metin<TAB>takma adlar (|)" satırları yazar.

Anahtar, uygulamanın söylediği adın aynısıdır (Valhalla'nın verdiği OSM "name"
ya da "ref"; bkz. Adim.okunacakAd). Metin, yazgı'nın doğru okuması için
açılmış hâlidir: "1001. Sk." -> "bin birinci sokak", "D 100" -> "de yüz".

Kullanım: python ses-uretim/yol_adlari.py bolge-yollar.osm.pbf cikti.txt [azami]
          python ses-uretim/yol_adlari.py --dene      (açma kurallarını gösterir)
"""
import re
import sys
from collections import defaultdict

# Yol sınıfı ağırlığı: ana yollar önce gelir, azami sayıya sığmazsa ara sokaklar düşer
AGIRLIK = {
    "motorway": 60, "trunk": 50, "primary": 40, "secondary": 30, "tertiary": 20,
    "motorway_link": 15, "trunk_link": 15, "primary_link": 12, "secondary_link": 10, "tertiary_link": 8,
    "unclassified": 6, "residential": 3, "living_street": 2, "service": 1,
}

BIRLER = ["", "bir", "iki", "üç", "dört", "beş", "altı", "yedi", "sekiz", "dokuz"]
ONLAR = ["", "on", "yirmi", "otuz", "kırk", "elli", "altmış", "yetmiş", "seksen", "doksan"]
SIRA_EKI = {
    "bir": "birinci", "iki": "ikinci", "üç": "üçüncü", "dört": "dördüncü", "beş": "beşinci",
    "altı": "altıncı", "yedi": "yedinci", "sekiz": "sekizinci", "dokuz": "dokuzuncu", "on": "onuncu",
    "yirmi": "yirminci", "otuz": "otuzuncu", "kırk": "kırkıncı", "elli": "ellinci", "altmış": "altmışıncı",
    "yetmiş": "yetmişinci", "seksen": "sekseninci", "doksan": "doksanıncı", "yüz": "yüzüncü",
    "bin": "bininci", "sıfır": "sıfırıncı",
}
HARF = {
    "A": "a", "B": "be", "C": "ce", "Ç": "çe", "D": "de", "E": "e", "F": "fe", "G": "ge", "H": "he",
    "I": "ı", "İ": "i", "J": "je", "K": "ka", "L": "le", "M": "me", "N": "ne", "O": "o", "Ö": "ö",
    "P": "pe", "R": "re", "S": "se", "Ş": "şe", "T": "te", "U": "u", "Ü": "ü", "V": "ve", "Y": "ye", "Z": "ze",
}
KISALTMA = {
    "cd": "caddesi", "cad": "caddesi", "cadd": "caddesi", "sk": "sokak", "sok": "sokak", "sokağı": "sokağı",
    "blv": "bulvarı", "bulv": "bulvarı", "mah": "mahallesi", "mh": "mahallesi", "mahall": "mahallesi",
    "çık": "çıkmazı", "çkm": "çıkmazı", "pk": "parkı", "st": "sitesi",
    "küm": "kümeevleri", "dr": "doktor", "prof": "profesör", "av": "avukat", "şht": "şehit", "şh": "şehit",
}


def tr_kucuk(s):
    return s.replace("I", "ı").replace("İ", "i").lower()


def sayi_soz(n):
    """Boşluklu Türkçe sayı: 1453 -> 'bin dört yüz elli üç'."""
    if n == 0:
        return "sıfır"
    s = []
    if n >= 1_000_000:
        s.append(sayi_soz(n // 1_000_000) + " milyon")
        n %= 1_000_000
    if n >= 1000:
        b = n // 1000
        s.append("bin" if b == 1 else sayi_soz(b) + " bin")
        n %= 1000
    if n >= 100:
        y = n // 100
        s.append("yüz" if y == 1 else BIRLER[y] + " yüz")
        n %= 100
    if n >= 10:
        s.append(ONLAR[n // 10])
        n %= 10
    if n:
        s.append(BIRLER[n])
    return " ".join(s)


def sira_soz(n):
    k = sayi_soz(n).split(" ")
    k[-1] = SIRA_EKI[k[-1]]
    return " ".join(k)


def ref_soz(ref):
    """'D 100' -> 'de yüz', 'O-4' -> 'o dört', 'E80' -> 'e seksen'. Uymuyorsa None."""
    m = re.fullmatch(r"([A-ZÇĞİÖŞÜ]{1,3})[\s-]*(\d{1,4})(?:[\s-]+(\d{1,3}))?", ref.strip())
    if not m:
        return None
    harfler = " ".join(HARF.get(h, tr_kucuk(h)) for h in m.group(1))
    s = harfler + " " + sayi_soz(int(m.group(2)))
    if m.group(3):
        s += " " + sayi_soz(int(m.group(3)))
    return s


def takma_adlar(ad):
    """Yol numarasının öbür yazılışları ("D 100" için "D100", "D-100"); aynı kaydı kullanır."""
    m = re.fullmatch(r"([A-ZÇĞİÖŞÜ]{1,3})[\s-]*(\d{1,4})", ad.strip())
    if not m:
        return []
    h, n = m.group(1), m.group(2)
    return [v for v in (f"{h} {n}", f"{h}{n}", f"{h}-{n}") if v != ad.strip()]


def ad_soz(ad):
    """Yol adını yazgı'nın okuyacağı hâle açar. Okunamayacaksa None."""
    ad = ad.strip()
    if not ad or len(ad) > 60:
        return None
    if ref_soz(ad):
        return ref_soz(ad)
    s = ad.replace("/", " ").replace("-", " ").replace("(", " ").replace(")", " ").replace("’", "'")
    cikti = []
    for k in s.split():
        m = re.fullmatch(r"(\d+)\.", k)
        if m:
            cikti.append(sira_soz(int(m.group(1))))
            continue
        m = re.fullmatch(r"(\d+)", k)
        if m:
            cikti.append(sayi_soz(int(m.group(1))))
            continue
        m = re.fullmatch(r"(\d+)'?([a-zçğıöşü]+)", tr_kucuk(k))  # 2'nci, 15inci
        if m:
            cikti.append(sira_soz(int(m.group(1))))
            continue
        cekirdek = tr_kucuk(k).rstrip(".")
        if cekirdek in KISALTMA and (k.endswith(".") or len(cekirdek) <= 4):
            cikti.append(KISALTMA[cekirdek])
            continue
        if re.search(r"\d", k):
            return None  # "A1B" gibi karışık; telefon sesi okusun
        temiz = k.rstrip(".,;:")
        if not temiz or not re.fullmatch(r"[A-Za-zÇĞİÖŞÜçğıöşüÂâÎîÛû'.]+", temiz):
            return None
        cikti.append(temiz)
    if not cikti or len(cikti) > 8:
        return None
    return " ".join(cikti)


def topla(pbf):
    import osmium

    puan = defaultdict(float)

    class Yollar(osmium.SimpleHandler):
        def way(self, w):
            t = w.tags
            sinif = t.get("highway")
            if sinif not in AGIRLIK:
                return
            a = AGIRLIK[sinif]
            ad = t.get("name")
            if ad:
                puan[ad.strip()] += a
            ref = t.get("ref")
            if ref:
                for r in ref.split(";"):
                    if r.strip():
                        puan[r.strip()] += a * 2

    Yollar().apply_file(pbf)
    return puan


def main():
    if sys.argv[1:2] == ["--dene"]:
        for a in ["1001. Sokak", "Atatürk Bulvarı", "D 100", "O-4", "E80", "İstanbul Cd.", "2. Sk.",
                  "Şht. Ahmet Yılmaz Sk.", "Bolu-Düzce Yolu", "15 Temmuz Caddesi", "D-655", "A1B Sokak",
                  "Prof. Dr. Ali Kaya Cad.", "1453 Sokak"]:
            print(f"{a!r:32} -> {ad_soz(a)!r}")
        return
    pbf, cikti = sys.argv[1], sys.argv[2]
    azami = int(sys.argv[3]) if len(sys.argv) > 3 else 10000
    puan = topla(pbf)
    satirlar = []
    goruldu = set()
    for ad, _ in sorted(puan.items(), key=lambda x: (-x[1], x[0])):
        metin = ad_soz(ad)
        if not metin:
            continue
        k = re.sub(r"[^a-zçğıöşüâîû0-9 ]", "", tr_kucuk(ad))
        k = " ".join(k.split())
        if not k or k in goruldu:
            continue
        goruldu.add(k)
        satirlar.append(f"{ad}\t{metin}\t{'|'.join(takma_adlar(ad))}")
        if len(satirlar) >= azami:
            break
    with open(cikti, "w", encoding="utf-8") as f:
        f.write("\n".join(satirlar) + "\n")
    print(f"{len(puan)} farklı ad/numara, {len(satirlar)} tanesi listeye alındı")


if __name__ == "__main__":
    main()
