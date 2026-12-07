package com.bee.barbarosreis.trafik

import com.bee.barbarosreis.rota.Nokta
import com.bee.barbarosreis.rota.Rota
import com.bee.barbarosreis.rota.RotaMotoru
import kotlin.math.ceil

/**
 * Trafiğe göre rota kararı: olayları getirir, kapalı yol rotadaysa çevresinden yeni rota alır,
 * ciddi yoğunluk varsa daha hızlı bir yol arar. Arka planda çağrılır.
 */
object TrafikPlani {

    class Sonuc(
        val rota: Rota,
        val olaylar: List<RotaOlayi>,
        /** Rota değiştiyse ekranda ve seste söylenecek açıklama. */
        val mesaj: String?,
        /** Yeni öğrenilen kapalı yol noktaları (sonraki hesaplarda da kaçınılır). */
        val kapaliNoktalar: List<Nokta>,
        /** Kaynak olay listesi: rotadan çıkınca yeni rotaya istek atmadan oturtmak için. */
        val hamOlaylar: List<TrafikOlayi>,
    )

    fun degerlendir(
        anahtar: String,
        motor: RotaMotoru,
        r: Rota,
        hedef: Nokta,
        simdi: Nokta,
        yon: Float?,
        ilerleme: Double,
        bilinenKapali: List<Nokta>,
    ): Sonuc {
        val olaylar = TomTom.rotaBoyuncaOlaylar(anahtar, kalanNoktalar(r, ilerleme))
        val ro = RotaTrafigi.oturt(r, olaylar)
        val kalanOran = ((r.toplam - ilerleme) / r.toplam).coerceIn(0.0, 1.0)
        val mevcutKalan = r.sure * kalanOran + RotaTrafigi.kalanGecikme(ro, ilerleme)

        // 1) Rotada kapalı yol varsa çevresinden dolaş
        val kapali = RotaTrafigi.kapaliNoktalar(r, ro, ilerleme)
        if (kapali.isNotEmpty()) {
            val kacin = bilinenKapali + kapali
            val yeni = runCatching { motor.hesapla(simdi, hedef, yon, kacin) }.getOrNull()
            if (yeni != null) {
                val yeniOlaylar = runCatching { TomTom.rotaBoyuncaOlaylar(anahtar, yeni.noktalar) }
                    .getOrDefault(olaylar)
                val yro = RotaTrafigi.oturt(yeni, yeniOlaylar)
                if (yro.none { it.olay.kapali }) {
                    return Sonuc(yeni, yro, "İleride yol kapalı. Yeni rota alındı.", kapali, yeniOlaylar)
                }
            }
            return Sonuc(r, ro, null, kapali, olaylar)
        }

        // 2) Ciddi yoğunluk: en az 5 dakika ve %10 kazandıran yol varsa onu seç
        val yogun = RotaTrafigi.yogunNoktalar(r, ro, ilerleme)
        if (yogun.isNotEmpty() && RotaTrafigi.kalanGecikme(ro, ilerleme) >= 300) {
            val alt = runCatching { motor.hesapla(simdi, hedef, yon, bilinenKapali + yogun) }.getOrNull()
            if (alt != null) {
                val altOlaylar = runCatching { TomTom.rotaBoyuncaOlaylar(anahtar, alt.noktalar) }.getOrNull()
                if (altOlaylar != null) {
                    val aro = RotaTrafigi.oturt(alt, altOlaylar)
                    val altSure = alt.sure + RotaTrafigi.kalanGecikme(aro, 0.0)
                    val kazanc = mevcutKalan - altSure
                    if (kazanc >= 300 && kazanc >= mevcutKalan * 0.1 && aro.none { it.olay.kapali }) {
                        val dk = ceil(kazanc / 60.0).toInt()
                        return Sonuc(
                            alt, aro,
                            "Trafik nedeniyle daha hızlı bir yol seçildi. Yaklaşık $dk dakika kazanırsınız.",
                            emptyList(), altOlaylar,
                        )
                    }
                }
            }
        }
        return Sonuc(r, ro, null, emptyList(), olaylar)
    }

    /** Rotanın henüz geçilmemiş kısmı (gereksiz alan sorgulanmasın). */
    private fun kalanNoktalar(r: Rota, ilerleme: Double): List<Nokta> {
        if (ilerleme <= 0) return r.noktalar
        var i = 0
        while (i + 1 < r.noktalar.size && r.birikimli[i + 1] < ilerleme - 200) i++
        return r.noktalar.subList(i, r.noktalar.size)
    }
}
