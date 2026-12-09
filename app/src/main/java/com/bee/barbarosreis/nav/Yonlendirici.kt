package com.bee.barbarosreis.nav

import android.location.Location
import android.os.SystemClock
import com.bee.barbarosreis.rota.Geo
import com.bee.barbarosreis.rota.Rota
import com.bee.barbarosreis.rota.Serit
import com.bee.barbarosreis.rota.SeritNoktasi
import kotlin.math.max
import kotlin.math.min

/**
 * Rota üzerinde ilerlemeyi izler; ne zaman ne söyleneceğine karar verir,
 * rotadan çıkılınca yeniden hesap ister.
 */
/**
 * Android'den bağımsız konum: yönlendirme mantığı telefonsuz denenebilsin diye.
 * hiz m/sn, dogruluk m, yon derece; bilinmiyorsa null.
 */
data class Konum(
    val lat: Double,
    val lon: Double,
    val hiz: Float? = null,
    val dogruluk: Float? = null,
    val yon: Float? = null,
    val saglayici: String = "gps",
    val zaman: Long = 0L,
    val nanos: Long = 0L,
) {
    companion object {
        fun den(k: Location) = Konum(
            k.latitude, k.longitude,
            if (k.hasSpeed()) k.speed else null,
            if (k.hasAccuracy()) k.accuracy else null,
            if (k.hasBearing()) k.bearing else null,
            k.provider ?: "gps", k.time, k.elapsedRealtimeNanos,
        )
    }
}

class Yonlendirici(
    private val d: Dinleyici,
    /** Saat (ms, açılıştan beri); denemelerde elle ilerletilir. */
    private val saat: () -> Long = { SystemClock.elapsedRealtime() },
) {

    interface Dinleyici {
        fun konus(metin: String, acil: Boolean)
        fun ekranGuncelle(durum: Durum)
        fun rotadanCikildi(konum: Konum)
        fun varildi()
    }

    class Durum(
        val ok: String,
        val mesafe: String,
        val komut: String,
        val yolAdi: String,
        val kalanSure: Double,
        val kalanMesafe: Double,
        /** km/sa; 0 bilinmiyor, -1 sınırsız. */
        val hizSiniri: Int = 0,
        /** Hız sınırı aşılıyor mu (gösterge kırmızı olur). */
        val asim: Boolean = false,
        /** İlerideki kavşağın şeritleri (soldan sağa); gösterilecek bir şey yoksa null. */
        val seritler: List<Serit>? = null,
        /** Sıradaki sesli manevraya kalan metre (yoksa sonsuz); trafik uyarısı araya girmesin diye. */
        val manevraUzaklik: Double = Double.POSITIVE_INFINITY,
    )

    var rota: Rota? = null
        private set

    companion object {
        /** Tünel tahmininden gelen konumların sağlayıcı adı. */
        const val TAHMIN = "tahmin"

        /** Rotanın s. metresinde, rota yönüne bakan konum (Android'siz). */
        fun rotadaNokta(r: Rota, s: Double, hiz: Float, dogruluk: Float, saglayici: String = "gps"): Konum {
            val n = r.noktaAt(s)
            return Konum(n.nokta.lat, n.nokta.lon, hiz, dogruluk, n.yon.toFloat(), saglayici)
        }

        /** Rotanın s. metresinde, rota yönüne bakan bir konum. */
        fun rotadaKonum(r: Rota, s: Double, hiz: Float, dogruluk: Float, saglayici: String): Location {
            val n = r.noktaAt(s)
            return Location(saglayici).apply {
                latitude = n.nokta.lat
                longitude = n.nokta.lon
                bearing = n.yon.toFloat()
                speed = hiz
                accuracy = dogruluk
                time = System.currentTimeMillis()
                elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos()
            }
        }
    }

    /** Son konumun rotaya oturtulmuş hâli (ok yoldan kaymasın); rotadan uzaksa null. */
    var oturtulmus: Location? = null
        private set

    /** Son konum rotanın üstünde miydi? */
    var rotada = false
        private set

    /** Rotanın başından kaç metre ilerlendi. */
    val ilerlemeMetre: Double get() = ilerleme

    private var ilerleme = 0.0
    private var parca = 0
    private var konusulanlar = IntArray(0)
    private var kalanSureler = DoubleArray(0)
    /** Her manevra için en son hangi uzaklık eşiğinde konuşuldu (m; 0 = manevra anı). */
    private val soylenenEsik = HashMap<Int, Double>()
    private val zincirlenen = HashSet<Int>()
    private val takipSoylenen = HashSet<Int>()
    private var disarida = 0
    private var sonYenidenHesap = 0L
    private var zayifGps = 0
    private var zayifSoylendi = false
    private var varisSoylendi = false
    private var asimSayac = 0
    private var asimSoylendi = false
    private var sonSinir = 0

    fun baslat(r: Rota, ilk: Boolean) {
        rota = r
        ilerleme = 0.0
        parca = 0
        soylenenEsik.clear()
        zincirlenen.clear()
        takipSoylenen.clear()
        disarida = 0
        varisSoylendi = false
        asimSayac = 0
        asimSoylendi = false
        sonSinir = 0
        rotada = false
        oturtulmus = null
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
        rotada = false
        oturtulmus = null
    }

    fun konumGeldi(k: Location) = konumGeldi(Konum.den(k))

    /** Yola oturtulmuş konum lazım mı (Android Location üretir; denemelerde kapatılır). */
    var okUret = true

    /** Son konumun rotaya oturtulmuş olup olmadığı (denemeler için). */
    var oturtuldu = false
        private set

    fun konumGeldi(k: Konum) {
        oturtulmus = null
        oturtuldu = false
        val r = rota ?: return
        if (varisSoylendi) return
        val n = r.noktalar.size
        val tahmin = k.saglayici == TAHMIN

        // GPS zayıf mı? (Tünel tahmini sürerken söylenmez.)
        val dogruluk = k.dogruluk?.toDouble() ?: 20.0
        if (tahmin) {
            zayifGps = 0
        } else if (dogruluk > 50) {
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
                val iz = Geo.izdusum(k.lat, k.lon, r.noktalar[j], r.noktalar[j + 1])
                if (iz.mesafe < enIyi - 0.5) {
                    enIyi = iz.mesafe; enJ = j; enT = iz.oran
                }
            }
        }
        tara(max(0, parca - 3), min(n - 2, parca + 80))
        if (enIyi > 100) tara(0, n - 2)

        val esik = 30.0 + min(dogruluk, 40.0)
        if (enIyi > esik) {
            rotada = false
            if (dogruluk < 60) disarida++
            val simdi = saat()
            if (disarida >= 3 && simdi - sonYenidenHesap > 10_000) {
                sonYenidenHesap = simdi
                disarida = 0
                d.rotadanCikildi(k)
            }
            return
        }
        disarida = 0
        rotada = true
        // Geri gitme: GPS titremesiyle ok birkaç metre geri sıçramasın
        val yeni = r.birikimli[enJ] + enT * (r.birikimli[enJ + 1] - r.birikimli[enJ])
        if (yeni < ilerleme && ilerleme - yeni < 15 && enJ >= parca - 1) {
            // Aynı yerde titreme: ilerlemeyi koru
        } else {
            parca = enJ
            ilerleme = yeni
        }

        // Yola oturtma: yeterince yakınsa ok rotanın üstüne, rota yönünde çizilir
        val oturtEsik = 12.0 + min(dogruluk, 30.0)
        if (enIyi <= oturtEsik || tahmin) {
            oturtuldu = true
            if (okUret) {
                oturtulmus = rotadaKonum(r, ilerleme, k.hiz ?: 0f, k.dogruluk ?: 0f, k.saglayici).also {
                    it.time = k.zaman
                    it.elapsedRealtimeNanos = k.nanos
                }
            }
        }

        val kalanMesafe = r.toplam - ilerleme
        val kalanSure = kalanSureHesapla(r)
        val hiz = k.hiz?.let { max(it.toDouble(), 5.0) } ?: 8.0

        // Hız sınırı ve aşım uyarısı
        val sinir = r.hizSiniri(enJ)
        if (sinir != sonSinir) { sonSinir = sinir; asimSoylendi = false; asimSayac = 0 }
        val kmh = (k.hiz ?: 0f) * 3.6
        val asim = !tahmin && sinir > 0 && kmh > sinir + max(5.0, sinir * 0.1)
        if (tahmin) {
            // Tahmini hızla uyarı verilmez
        } else if (asim) {
            asimSayac++
            if (asimSayac >= 4 && !asimSoylendi) {
                asimSoylendi = true
                d.konus("Hız sınırı $sinir.", false)
            }
        } else {
            asimSayac = 0
            if (sinir > 0 && kmh <= sinir) asimSoylendi = false
        }

        // Gösterilecek şeritler: yakındaki, işe yarar bilgisi olan ilk kavşak
        val gosterMesafe = max(300.0, hiz * 25)
        val seritler = r.seritNoktalari.firstOrNull {
            it.basMesafe > ilerleme - 5 && it.basMesafe - ilerleme <= gosterMesafe && it.anlamli
        }?.seritler

        if (kalanMesafe < 30) {
            varisSoylendi = true
            val son = r.adimlar.last()
            // Varış cümlesi yaklaşırken (manevra anı olarak) söylendiyse tekrarlanmaz
            if (soylenenEsik[r.adimlar.lastIndex] != 0.0) {
                d.konus(Komutlar.eylem(son) ?: "Hedefinize ulaştınız.", true)
            }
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
            d.ekranGuncelle(
                Durum("↑", Komutlar.mesafeYazi(kalanMesafe), "Düz devam edin", "", kalanSure, kalanMesafe, sinir, asim, seritler)
            )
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
                kalanSure, kalanMesafe, sinir, asim, seritler, uzaklik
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

        val otoyol = hiz > 19.0 // ~70 km/sa üstü
        val esikler = (if (otoyol) listOf(2000.0, 1000.0, 400.0) else listOf(500.0, 200.0))
            .filter { ayak > it * 1.25 }
        val sonAn = max(if (varis) 40.0 else 30.0, hiz * 4.5)
        val asama = if (uzaklik <= sonAn) esikler.size else esikler.indexOfLast { it >= uzaklik }
        if (asama < 0) return
        // Eşik sırası değil eşiğin kendisi saklanır: manevraya yaklaşırken hız 70 km/sa'nın
        // altına inip otoyol/şehir eşik listesi değişse de "şimdi dönün" komutu kaybolmasın.
        val esikDeger = if (asama == esikler.size) 0.0 else esikler[asama]
        val onceki = soylenenEsik[s]
        if (onceki != null && esikDeger >= onceki) return
        if (asama < esikler.size && s in zincirlenen) return
        soylenenEsik[s] = esikDeger
        val ilkKez = onceki == null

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
            // Manevradan önceki son uyarıda hangi şeritte durulacağı
            if (!varis && asama == esikler.size - 1) {
                manevraSeridi(r, adim.basMesafe)?.let { metin.append(" ").append(it) }
            }
            d.konus(metin.toString(), false)
        }
    }

    /** Manevranın hemen önündeki kavşakta uygun şeritleri söze çevirir. */
    private fun manevraSeridi(r: Rota, manevra: Double): String? {
        val n: SeritNoktasi = r.seritNoktalari.lastOrNull {
            it.basMesafe in (manevra - 120)..(manevra + 5) && it.anlamli
        } ?: return null
        return Komutlar.seritSoz(n.seritler)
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
