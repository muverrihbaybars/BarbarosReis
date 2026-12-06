# Barbaros Reis

Kişisel, reklamsız, çevrimdışı çalışacak Türkçe navigasyon uygulaması (Kotlin + MapLibre + OpenStreetMap).

## 1. aşama — harita ve konum
- Tam ekran harita (test için OpenFreeMap; gece modunda koyu harita)
- Mavi ok, takip modu (gidiş yönü yukarı, 45° eğik görünüm) / kuzey yukarı
- Haritayı elle kaydırınca takip bırakılır, "Konumuma dön" düğmesi çıkar
- Hız (km/sa) ve GPS doğruluğu paneli, ekran açık kalır

## Derleme
GitHub'a her gönderimde `.github/workflows/apk.yml` APK'yı derler ve **Releases** sayfasına koyar.
`keystore/` içindeki test anahtarı her sürümün eskisinin üstüne kurulabilmesi içindir; kişisel kullanım içindir.

Harita verisi © OpenStreetMap katkıda bulunanlar, OpenFreeMap.
