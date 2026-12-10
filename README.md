# Barbaros Reis

Kişisel, reklamsız, çevrimdışı çalışacak Türkçe navigasyon uygulaması (Kotlin + MapLibre + OpenStreetMap).

## 1. aşama — harita ve konum
- Tam ekran harita (test için OpenFreeMap; gece modunda koyu harita)
- Mavi ok, takip modu (gidiş yönü yukarı, 45° eğik görünüm) / kuzey yukarı
- Haritayı elle kaydırınca takip bırakılır, "Konumuma dön" düğmesi çıkar
- Hız (km/sa) ve GPS doğruluğu paneli, ekran açık kalır

## Derleme
GitHub'a her gönderimde `.github/workflows/apk.yml` APK'yı derler ve **Releases** sayfasına koyar.
APK, depoda bulunmayan sabit bir anahtarla imzalanır: anahtar ve parolası GitHub gizlilerindedir (`BR_IMZA_ANAHTARI` = .jks dosyasının base64 hâli, `BR_IMZA_PAROLASI`). Böylece her sürüm eskisinin üstüne kurulur. Gizliler yoksa `apk.yml` sürüm yayımlamaz; dal denetimi ve yerel derleme Android'in deneme anahtarını kullanır.

Harita verisi © OpenStreetMap katkıda bulunanlar, OpenFreeMap.
