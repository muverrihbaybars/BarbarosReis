"""Uygulamanın söylediği sabit cümle parçalarının listesi (tek kaynak).

Çalıştırınca parcalar.txt yazılır: her satır "anahtar<TAB>seslendirilecek metin".
Anahtar, uygulamanın ürettiği metnin aynısıdır (Komutlar.kt, Yonlendirici.kt,
RotaTrafigi.kt, TrafikPlani.kt). Uygulama cümleyi bu anahtarlara böler; kalan
kısımlar (yol adları) telefonun sesiyle okunur. Bir değişiklikte hem bu liste
hem Kotlin tarafı güncellenmeli; KayitliSesTest ikisinin uyumunu denetler.
"""
import os

P = []


def ekle(anahtar, metin=None):
    P.append((anahtar, metin or anahtar))


def bas(s):
    return s[0].upper() + s[1:]


# ---- Mesafeler (Komutlar.mesafeSoz ile aynı yuvarlama)
metreler = [f"{m} metre" for m in range(10, 100, 10)] + [f"{m} metre" for m in range(100, 1000, 50)]
yarimlar = []
for y in range(2, 20):  # 1 .. 9 buçuk km
    tam = y // 2
    yarimlar.append(f"{tam} kilometre" if y % 2 == 0 else f"{tam} buçuk kilometre")
uzunlar = ([f"{k} kilometre" for k in range(10, 60)] + [f"{k} kilometre" for k in range(60, 100, 5)]
           + [f"{k} kilometre" for k in range(100, 510, 10)])

# "200 metre sonra, sağa dönün." -> önek ayrı kayıt (manevra uyarıları en çok 2 km önce)
for m in metreler + yarimlar:
    ekle(f"{m} sonra", f"{m} sonra,")

# "12 kilometre boyunca yolu takip edin." (3 km'den uzun düzlükler)
for m in yarimlar[4:] + uzunlar:
    ekle(f"{m} boyunca yolu takip edin.", bas(f"{m} boyunca yolu takip edin."))

# ---- Eylemler (Komutlar.eylem)
for s in ["Hedefiniz sağda.", "Hedefiniz solda.", "Hedefinize ulaştınız.", "hedefinize ulaşacaksınız.",
          "Dönel kavşağa girin.",
          "Yol ayrımında sağdan devam edin.", "Yol ayrımında soldan devam edin.", "Ana yola katılın.",
          "Sağdaki bağlantı yoluna girin.", "Soldaki bağlantı yoluna girin.", "Bağlantı yoluna girin.",
          "Soldaki çıkıştan ayrılın.", "Sağdaki çıkıştan ayrılın.", "Çıkıştan ayrılın.",
          "Yolun sonunda sağa dönün.", "Yolun sonunda sola dönün.", "U dönüşü yapın.",
          "Hafif sağdan devam edin.", "Hafif soldan devam edin.",
          "Sağa dönün.", "Sola dönün.", "Hafif sağa dönün.", "Hafif sola dönün.",
          "Keskin sağa dönün.", "Keskin sola dönün."]:
    ekle(s, bas(s))
for s in ["birinci", "ikinci", "üçüncü", "dördüncü", "beşinci", "altıncı", "yedinci", "sekizinci", "dokuzuncu"]:
    ekle(f"Dönel kavşaktan {s} çıkışı alın.")
ekle("Hemen ardından", "Hemen ardından,")

# ---- Şeritler (Komutlar.seritSoz)
ekle("Sol şeridi kullanın."); ekle("Sağ şeridi kullanın."); ekle("Orta şeridi kullanın.")
for n in ["iki", "üç", "dört"]:
    ekle(f"Soldaki {n} şeridi kullanın."); ekle(f"Sağdaki {n} şeridi kullanın.")

# ---- Durumlar
ekle("GPS sinyali zayıf.")
ekle("Rota yeniden hesaplanıyor.")
ekle("Yolculuk başlıyor.")
for h in range(5, 155, 5):
    ekle(f"Hız sınırı {h}.")

# "Varış yaklaşık 25 dakika." (Komutlar.sureSoz ile aynı yuvarlama)
sureler = [f"{d} dakika" for d in range(1, 60)]
for h in range(1, 13):
    sureler.append(f"{h} saat")
    dakikalar = range(5, 60, 5) if h < 6 else [30]
    sureler += [f"{h} saat {d} dakika" for d in dakikalar]
for s in sureler:
    ekle(f"Varış yaklaşık {s}.")

# ---- Trafik (RotaTrafigi.soz, TrafikPlani)
for s in ["İleride yol kapalı.", "İleride yol çalışması var.", "İleride şerit kapalı.", "İleride kaza var.",
          "İleride trafik yoğun.", "İleride arızalı araç var.", "İleride yolda tehlike var.",
          "İleride buzlanma var.", "İleride su baskını var.", "İleride sis var.",
          "Yeni rota alındı.", "Trafik nedeniyle daha hızlı bir yol seçildi."]:
    ekle(s)
for d in range(2, 61):
    ekle(f"Yaklaşık {d} dakika gecikme.")
for d in range(5, 61):
    ekle(f"Yaklaşık {d} dakika kazanırsınız.")

if __name__ == "__main__":
    yol = os.path.join(os.path.dirname(os.path.abspath(__file__)), "parcalar.txt")
    anahtarlar = [a for a, _ in P]
    assert len(anahtarlar) == len(set(anahtarlar)), "tekrarlanan anahtar"
    with open(yol, "w", encoding="utf-8") as f:
        for a, m in P:
            f.write(f"{a}\t{m}\n")
    print(len(P), "parça")
