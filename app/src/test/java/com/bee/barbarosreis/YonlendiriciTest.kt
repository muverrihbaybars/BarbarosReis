package com.bee.barbarosreis

import com.bee.barbarosreis.nav.Komutlar
import com.bee.barbarosreis.nav.Konum
import com.bee.barbarosreis.nav.Simulasyon
import com.bee.barbarosreis.nav.Yonlendirici
import com.bee.barbarosreis.rota.Adim
import com.bee.barbarosreis.rota.Geo
import com.bee.barbarosreis.rota.Nokta
import com.bee.barbarosreis.rota.OsrmCozucu
import com.bee.barbarosreis.rota.Rota
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Yönlendirici: gerçek Gümüşova–Düzce rotası boyunca saniyede bir konum verilip
 * hangi cümlelerin söylendiğine bakılır. Ekim 2026'daki "kaybolan son komut" hatası
 * (yavaşlayınca "şimdi dönün" söylenmiyordu) bu denemeyle yakalanırdı.
 */
class YonlendiriciTest {

    private var saat = 1_000_000L
    private fun yonlendirici(d: Dinleyici) = Yonlendirici(d) { saat }.apply { okUret = false }

    private fun oku(ad: String) = javaClass.classLoader!!.getResource(ad)!!.readText()

    private class Kayit(val metin: String, val acil: Boolean, val ilerleme: Double)

    private class Dinleyici : Yonlendirici.Dinleyici {
        val sozler = ArrayList<Kayit>()
        var ilerleme = 0.0
        var cikis = 0
        var varis = 0
        var sonDurum: Yonlendirici.Durum? = null
        override fun konus(metin: String, acil: Boolean) { sozler.add(Kayit(metin, acil, ilerleme)) }
        override fun ekranGuncelle(durum: Yonlendirici.Durum) { sonDurum = durum }
        override fun rotadanCikildi(konum: Konum) { cikis++ }
        override fun varildi() { varis++ }
    }

    /** Söylenmesi gereken manevralar (kalkış ve varış hariç). */
    private fun manevralar(r: Rota): List<Adim> =
        r.adimlar.drop(1).filter { it.tur != "arrive" && Komutlar.eylem(it) != null }

    /**
     * Rotayı baştan sona sürer. hizKmsa(kalan): sıradaki manevraya kalan metreye göre hız.
     */
    private fun sur(r: Rota, hizKmsa: (Double) -> Double): Dinleyici {
        val d = Dinleyici()
        val y = yonlendirici(d)
        y.baslat(r, ilk = true)
        val basMesafeler = manevralar(r).map { it.basMesafe }
        var s = 0.0
        var adim = 0
        while (d.varis == 0 && adim < 20_000) {
            val siradaki = basMesafeler.firstOrNull { it > s + 1 } ?: r.toplam
            val ms = hizKmsa(siradaki - s) / 3.6
            d.ilerleme = s
            y.konumGeldi(Yonlendirici.rotadaNokta(r, s, ms.toFloat(), 5f))
            saat += 1000
            s = (s + ms).coerceAtMost(r.toplam)
            adim++
        }
        return d
    }

    /** Her manevra ya kendi anında ya da öncekine "Hemen ardından" ile söylenmeli. */
    private fun herManevraSoylendi(r: Rota, d: Dinleyici, ad: String) {
        val acil = d.sozler.filter { it.acil }.map { it.metin }
        val eksik = ArrayList<String>()
        // Başlangıca 30 m'den yakın manevra yola çıkarken söylenemeyebilir
        for (a in manevralar(r).filter { it.basMesafe > 30 }) {
            val e = Komutlar.eylem(a)!!
            val tek = acil.any { it.startsWith(e) }
            val zincir = acil.any { it.contains("Hemen ardından " + Komutlar.kucukBas(e)) }
            if (!tek && !zincir) eksik.add("${a.basMesafe.toInt()} m: $e")
        }
        println("$ad: ${manevralar(r).size} manevra, ${d.sozler.size} cümle, eksik ${eksik.size}")
        assertTrue("$ad — söylenmeyen manevra: $eksik", eksik.isEmpty())
        assertEquals("$ad — varış bir kez", 1, d.varis)
        assertEquals("$ad — rotadayken yeniden hesap istenmemeli", 0, d.cikis)
    }

    /** Deneme sürüşünün "Hızlı" kipi: boş yolu atlar ama hiçbir komutu kaçırmaz. */
    @Test fun hizliDenemeHerKomut() {
        val r = OsrmCozucu.coz(oku("valhalla_gumusova_duzce.json"))
        val d = Dinleyici()
        val y = yonlendirici(d)
        y.baslat(r, ilk = true)
        val man = r.adimlar.drop(1).map { it.basMesafe }.sorted()
        val ms = (Simulasyon.HIZLI_KMSA / 3.6).toFloat()
        var s = 0.0
        var saniye = 0
        while (d.varis == 0 && saniye < 20_000) {
            d.ilerleme = s
            y.konumGeldi(Yonlendirici.rotadaNokta(r, s, ms, 5f))
            saat += 1000
            s = Simulasyon.hizliAdim(s, r.toplam, man)
            saniye++
        }
        herManevraSoylendi(r, d, "Hızlı deneme")
        val gercek150 = r.toplam / (150 / 3.6)
        println("Hızlı deneme: ${(r.toplam / 1000).toInt()} km, $saniye sn (150 km/sa ile ${gercek150.toInt()} sn)")
        assertTrue("Hızlı kip 150 km/sa'nın yarısından kısa sürmeli", saniye < gercek150 / 2)
    }

    @Test fun sehirHizindaHerKomut() {
        val r = OsrmCozucu.coz(oku("valhalla_gumusova_duzce.json"))
        val d = sur(r) { 45.0 }
        herManevraSoylendi(r, d, "45 km/sa")
        assertTrue(d.sozler.first().metin.startsWith("Yolculuk başlıyor"))
    }

    @Test fun yolHizindaHerKomut() {
        val r = OsrmCozucu.coz(oku("valhalla_gumusova_duzce.json"))
        herManevraSoylendi(r, sur(r) { 95.0 }, "95 km/sa")
    }

    /** Eski hata: hızlı gelip manevraya yaklaşırken yavaşlayınca son komut kayboluyordu. */
    @Test fun yavaslayincaSonKomutKaybolmaz() {
        val r = OsrmCozucu.coz(oku("valhalla_gumusova_duzce.json"))
        val d = sur(r) { kalan -> if (kalan > 350) 100.0 else 35.0 }
        herManevraSoylendi(r, d, "100→35 km/sa")
    }

    @Test fun ayniCumleKisaArayaTekrarlanmaz() {
        val r = OsrmCozucu.coz(oku("valhalla_gumusova_duzce.json"))
        val d = sur(r) { 60.0 }
        // Aynı manevra ve aynı mesafe cümlesi art arda tekrarlanmamalı
        // Aynı cümle 100 m içinde iki kez söylenmemeli (iki ayrı ama aynı adlı dönüş olabilir)
        val sozler = d.sozler.filter { !it.metin.startsWith("Hız sınırı") }
        val tekrar = ArrayList<String>()
        for (i in sozler.indices) for (j in i + 1 until sozler.size) {
            if (sozler[j].ilerleme - sozler[i].ilerleme > 100) break
            if (sozler[i].metin == sozler[j].metin) tekrar.add("${sozler[i].ilerleme.toInt()}→${sozler[j].ilerleme.toInt()} m: ${sozler[i].metin}")
        }
        println("Tekrar denetimi: ${sozler.size} cümle, tekrar ${tekrar.size} $tekrar")
        assertTrue("tekrar: $tekrar", tekrar.isEmpty())
    }

    // ------------------------------------------------ Elle kurulmuş düz rota

    /** Kuzeye giden 3 km'lik düz yol; 2 km'de sağa dönüş. */
    private fun duzRota(sinir: Int = 0): Rota {
        val bas = Nokta(40.80, 31.15)
        val noktalar = (0..30).map { Nokta(bas.lat + it * 0.0009, bas.lon) }
        val bir = DoubleArray(noktalar.size)
        for (i in 1 until noktalar.size) bir[i] = bir[i - 1] + Geo.mesafe(noktalar[i - 1], noktalar[i])
        val donus = noktalar[20]
        val adimlar = listOf(
            Adim("depart", "", null, "", "", 120.0, noktalar[0], 0.0),
            Adim("turn", "right", null, "Atatürk Caddesi", "", 60.0, donus, bir[20]),
            Adim("arrive", "", null, "", "", 0.0, noktalar.last(), bir.last()),
        )
        val sinirlar = if (sinir > 0) IntArray(noktalar.size - 1) { sinir } else IntArray(0)
        return Rota(noktalar, bir, adimlar, 180.0, sinirlar)
    }

    @Test fun donusCumleleri() {
        val r = duzRota()
        val d = sur(r) { 50.0 }
        val metinler = d.sozler.map { it.metin }
        println("Düz rota: $metinler")
        assertTrue(metinler.any { it.startsWith("500 metre sonra sağa dönün. Atatürk Caddesi.") })
        assertTrue(metinler.any { it.startsWith("200 metre sonra sağa dönün") })
        assertTrue(metinler.any { it == "Sağa dönün. Atatürk Caddesi." })
        assertEquals("varış bir kez söylenir", 1, metinler.count { it == "Hedefinize ulaştınız." })
        // Manevra anındaki söz, manevraya en çok ~70 m kala söylenmeli
        val an = d.sozler.first { it.metin.startsWith("Sağa dönün") }
        assertTrue(r.adimlar[1].basMesafe - an.ilerleme in 0.0..70.0)
    }

    @Test fun hizSiniriAsiminBirKezUyarir() {
        val r = duzRota(sinir = 50)
        val d = sur(r) { 75.0 }
        assertEquals(1, d.sozler.count { it.metin == "Hız sınırı 50." })
    }

    @Test fun sinirAltindaUyarmaz() {
        val r = duzRota(sinir = 50)
        val d = sur(r) { 53.0 } // %10 / 5 km/sa payın içinde
        assertEquals(0, d.sozler.count { it.metin.startsWith("Hız sınırı") })
    }

    @Test fun rotadanCikincaYenidenHesap() {
        val r = duzRota()
        val d = Dinleyici()
        val y = yonlendirici(d)
        y.baslat(r, ilk = false)
        saat += 30_000
        // Rotanın ~300 m doğusunda, iyi GPS ile 4 konum
        repeat(4) {
            val k = Yonlendirici.rotadaNokta(r, 500.0 + it * 10, 10f, 5f)
            y.konumGeldi(k.copy(lon = k.lon + 0.0036))
            saat += 1000
        }
        assertEquals(1, d.cikis)
        assertTrue(!y.rotada)
    }

    @Test fun zayifGpsBirKezSoylenir() {
        val r = duzRota()
        val d = Dinleyici()
        val y = yonlendirici(d)
        y.baslat(r, ilk = false)
        repeat(30) {
            y.konumGeldi(Yonlendirici.rotadaNokta(r, 100.0 + it, 1f, 80f))
        }
        assertEquals(1, d.sozler.count { it.metin == "GPS sinyali zayıf." })
        assertEquals(0, d.cikis)
    }

    @Test fun tunelTahmindeUyariYok() {
        val r = duzRota(sinir = 50)
        val d = Dinleyici()
        val y = yonlendirici(d)
        y.baslat(r, ilk = false)
        repeat(20) {
            y.konumGeldi(Yonlendirici.rotadaNokta(r, 100.0 + it * 25, 25f, 80f, Yonlendirici.TAHMIN))
        }
        assertEquals(0, d.sozler.count { it.metin.startsWith("Hız sınırı") || it.metin.startsWith("GPS") })
        assertTrue(y.oturtuldu)
    }
}
