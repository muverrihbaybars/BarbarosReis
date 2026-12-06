package com.bee.barbarosreis.nav

import android.location.Location
import android.os.SystemClock
import com.bee.barbarosreis.rota.Geo
import com.bee.barbarosreis.rota.Rota
import kotlin.math.max
import kotlin.math.min

/**
 * Rota üzerinde ilerlemeyi izler; ne zaman ne söyleneceğine karar verir,
 * rotadan çıkılınca yeniden hesap ister.
 */
class Yonlendirici(private val d: Dinleyici) {

    interface Dinleyici {
        fun konus(metin: String, acil: Boolean)
        fun ekranGuncelle(durum: Durum)
        fun rotadanCikildi(konum: Location)
        fun varildi()
    }

    class Durum(
        val ok: String,
        val mesafe: String,
        val komut: String,
        val yolAdi: String,
        val kalanSure: Double,
        val kalanMesafe: Double,
    )

    var rota: Rota? = null
        private set

    private var ilerleme = 0.0
    private var parca = 0
    private var konusulanlar = IntArray(0)
    private var kalanSureler = DoubleArray(0)
    private val soylenenAsama = HashMap<Int, Int>()
    private val zincirlenen = HashSet<Int>()
    private val takipSoylenen = HashSet<Int>()
    private var disarida = 0
    private var sonYenidenHesap = 0L
    private var zayifGps = 0
    private var zayifSoylendi = false
    private var varisSoylendi = false

    fun baslat(r: Rota, ilk: Boolean) {
        rota = r
        ilerleme = 0.0
        parca = 0
        soylenenAsama.clear()
        zincirlenen.clear()
        takipSoylenen.clear()
        disarida = 0
        varisSoylendi = false
        konusulanlar = r.adimlar.indices
            .filter { it > 0 && Komutlar.eylem(r.adimlar[it]) != null }
            .toIntArray()
        // kalanSureler[i] = i'den sonraki adımların toplam süresi
        kalanSureler = DoubleArray(r.adimlar.size + 1)
        for (i in r.adimlar.size - 1 downTo 0) kalanSureler[i] = kalanSureler[i + 1] + r.adimlar[i].sure
        if (ilk) {
            d.konus("Yolculuk başlıyor. Varış yaklaşık ${Komutlar.sureSoz(r.sure)}.", false)
        }
    }

    fun bitir() {
        rota = null
    }

    fun konumGeldi(k: Location) {
        val r = rota ?: return
        if (varisSoylendi) return
        val n = r.noktalar.size

        // GPS zayıf mı?
        val dogruluk = if (k.hasAccuracy()) k.accuracy.toDouble() else 20.0
        if (dogruluk > 50) {
            zayifGps++
            if (zayifGps >= 15 && !zayifSoylendi) {
                zayifSoylendi = true
                d.konus("GPS sinyali zayıf.", false)
            }
        } else {
            zayifGps = 0
            zayifSoylendi = false
        }

        // Rotadaki en yakın parçayı bul (önce son bilinen yerin çevresinde)
        var enIyi = Double.MAX_VALUE
        var enJ = parca
        var enT = 0.0
        fun tara(a: Int, b: Int) {
            for (j in a..b) {
                val iz = Geo.izdusum(k.latitude, k.longitude, r.noktalar[j], r.noktalar[j + 1])
                if (iz.mesafe < enIyi - 0.5) {
                    enIyi = iz.mesafe; enJ = j; enT = iz.oran
                }
            }
        }
        tara(max(0, parca - 3), min(n - 2, parca + 80))
        if (enIyi > 100) tara(0, n - 2)

        val esik = 30.0 + min(dogruluk, 40.0)
        if (enIyi > esik) {
            if (dogruluk < 60) disarida++
            val simdi = SystemClock.elapsedRealtime()
            if (disarida >= 3 && simdi - sonYenidenHesap > 10_000) {
                sonYenidenHesap = simdi
                disarida = 0
                d.rotadanCikildi(k)
            }
            return
        }
        disarida = 0
        parca = enJ
        ilerleme = r.birikimli[enJ] + enT * (r.birikimli[enJ + 1] - r.birikimli[enJ])

        val kalanMesafe = r.toplam - ilerleme
        val kalanSure = kalanSureHesapla(r)

        if (kalanMesafe < 30) {
            varisSoylendi = true
            val son = r.adimlar.last()
            d.konus(Komutlar.eylem(son) ?: "Hedefinize ulaştınız.", true)
            d.ekranGuncelle(Durum("⚑", "", "Hedefinize ulaştınız", "", 0.0, 0.0))
            d.varildi()
            return
        }

        // Sıradaki sesli manevra
        var siraIdx = -1
        for (i in konusulanlar.indices) {
            if (r.adimlar[konusulanlar[i]].basMesafe > ilerleme + 8) { siraIdx = i; break }
        }
        if (siraIdx < 0) {
            d.ekranGuncelle(Durum("↑", Komutlar.mesafeYazi(kalanMesafe), "Düz devam edin", "", kalanSure, kalanMesafe))
            return
        }
        val s = konusulanlar[siraIdx]
        val adim = r.adimlar[s]
        val uzaklik = adim.basMesafe - ilerleme
        val eylem = Komutlar.eylem(adim) ?: ""
        val varis = adim.tur == "arrive"

        d.ekranGuncelle(
            Durum(
                Komutlar.ok(adim), Komutlar.mesafeYazi(uzaklik),
                eylem.removeSuffix("."), if (varis) "" else adim.okunacakAd,
                kalanSure, kalanMesafe
            )
        )

        // Bir önceki manevradan bu manevraya olan yol uzunluğu
        val oncekiBas = if (siraIdx > 0) r.adimlar[konusulanlar[siraIdx - 1]].basMesafe else 0.0
        val ayak = adim.basMesafe - oncekiBas

        // Uzun düzlük: "12 kilometre boyunca yolu takip edin."
        if (uzaklik > 3000 && ilerleme - oncekiBas < 400 && s !in takipSoylenen) {
            takipSoylenen.add(s)
            d.konus("${Komutlar.mesafeSoz(uzaklik)} boyunca yolu takip edin.".replaceFirstChar { it.uppercase() }, false)
        }

        val hiz = if (k.hasSpeed()) max(k.speed.toDouble(), 5.0) else 8.0
        val otoyol = hiz > 19.0 // ~70 km/sa üstü
        val esikler = (if (otoyol) listOf(2000.0, 1000.0, 400.0) else listOf(500.0, 200.0))
            .filter { ayak > it * 1.25 }
        val sonAn = max(if (varis) 40.0 else 30.0, hiz * 4.5)
        val asama = if (uzaklik <= sonAn) esikler.size else esikler.indexOfLast { it >= uzaklik }
        if (asama < 0) return
        val onceki = soylenenAsama[s] ?: -1
        if (asama <= onceki) return
        if (asama < esikler.size && s in zincirlenen) return
        soylenenAsama[s] = asama
        val ilkKez = onceki < 0

        val metin = StringBuilder()
        if (asama == esikler.size) {
            // Manevra anı
            metin.append(eylem)
            var zincir = false
            if (siraIdx + 1 < konusulanlar.size) {
                val sonraki = r.adimlar[konusulanlar[siraIdx + 1]]
                val sonrakiEylem = Komutlar.eylem(sonraki)
                if (sonrakiEylem != null && sonraki.basMesafe - adim.basMesafe < 150) {
                    metin.append(" Hemen ardından ").append(Komutlar.kucukBas(sonrakiEylem))
                    zincirlenen.add(konusulanlar[siraIdx + 1])
                    zincir = true
                }
            }
            if (!zincir && !varis && adim.okunacakAd.isNotBlank()) {
                metin.append(" ").append(adim.okunacakAd).append(".")
            }
            d.konus(metin.toString(), true)
        } else {
            metin.append(Komutlar.mesafeSoz(uzaklik)).append(" sonra ")
            if (varis) metin.append("hedefinize ulaşacaksınız.")
            else metin.append(Komutlar.kucukBas(eylem))
            if (ilkKez && !varis && adim.okunacakAd.isNotBlank()) {
                metin.append(" ").append(adim.okunacakAd).append(".")
            }
            d.konus(metin.toString(), false)
        }
    }

    private fun kalanSureHesapla(r: Rota): Double {
        val a = r.adimlar
        var k = 0
        while (k + 1 < a.size && a[k + 1].basMesafe <= ilerleme) k++
        val adimUzunluk = (if (k + 1 < a.size) a[k + 1].basMesafe else r.toplam) - a[k].basMesafe
        val oran = if (adimUzunluk > 1) ((ilerleme - a[k].basMesafe) / adimUzunluk).coerceIn(0.0, 1.0) else 1.0
        return kalanSureler[k + 1] + a[k].sure * (1 - oran)
    }
}
