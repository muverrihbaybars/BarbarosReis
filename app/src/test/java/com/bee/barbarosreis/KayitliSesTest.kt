package com.bee.barbarosreis

import com.bee.barbarosreis.nav.Komutlar
import com.bee.barbarosreis.rota.Adim
import com.bee.barbarosreis.rota.Nokta
import com.bee.barbarosreis.rota.Serit
import com.bee.barbarosreis.ses.Parcalayici
import com.bee.barbarosreis.ses.Parcalayici.Parca
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Uygulamanın söylediği sabit cümleler kayıtlı seslerle (ses-uretim/parcalar.txt) tam karşılanıyor mu? */
class KayitliSesTest {

    private val p: Parcalayici = run {
        val f = listOf(File("../ses-uretim/parcalar.txt"), File("ses-uretim/parcalar.txt")).first { it.exists() }
        Parcalayici(f.readLines().filter { it.isNotBlank() }.associate { l -> l.substringBefore('\t') to l })
    }

    private fun tam(s: String) = assertTrue("Kayıtta yok: $s -> ${p.parcala(s)}", p.tamKayitli(s))

    private fun adim(tur: String, yon: String, cikis: Int? = null) =
        Adim(tur, yon, cikis, "", "", 0.0, Nokta(0.0, 0.0), 0.0)

    private val eylemler: List<String> by lazy {
        val turler = listOf("turn", "continue", "arrive", "roundabout", "rotary", "fork", "merge", "on ramp",
            "off ramp", "end of road", "new name", "depart")
        val yonler = listOf("right", "left", "slight right", "slight left", "sharp right", "sharp left", "uturn", "straight", "")
        val l = ArrayList<String>()
        for (t in turler) for (y in yonler) for (c in listOf<Int?>(null, 1, 2, 3, 4, 5, 6, 7, 8, 9))
            Komutlar.eylem(adim(t, y, c))?.let { l.add(it) }
        l.distinct()
    }

    @Test
    fun butunEylemlerVeOnekler() {
        assertTrue(eylemler.size > 25)
        for (e in eylemler) {
            tam(e)
            tam("Hemen ardından " + Komutlar.kucukBas(e))
        }
        var d = 15.0
        while (d <= 9700) {
            val m = Komutlar.mesafeSoz(d)
            tam("$m sonra hedefinize ulaşacaksınız.")
            for (e in eylemler) tam("$m sonra " + Komutlar.kucukBas(e))
            d += 7
        }
    }

    @Test
    fun uzunDuzlukler() {
        var d = 3001.0
        while (d < 500_000) {
            tam("${Komutlar.mesafeSoz(d)} boyunca yolu takip edin.".replaceFirstChar { it.uppercase() })
            d += 37
        }
    }

    @Test
    fun seritlerSureVeDurumlar() {
        for (t in 2..5) for (bas in 0 until t) for (son in bas until t) {
            val s = (0 until t).map { Serit(listOf("straight"), it in bas..son, null) }
            Komutlar.seritSoz(s)?.let { tam("300 metre sonra sağa dönün. $it") }
        }
        var sn = 1.0
        while (sn < 12 * 3600) { tam("Yolculuk başlıyor. Varış yaklaşık ${Komutlar.sureSoz(sn)}."); sn += 13 }
        for (h in 5..150 step 5) tam("Hız sınırı $h.")
        tam("GPS sinyali zayıf."); tam("Rota yeniden hesaplanıyor.")
        tam("İleride yol kapalı. Yeni rota alındı.")
        for (dk in 2..60) for (o in listOf("yol çalışması var", "şerit kapalı", "kaza var", "trafik yoğun"))
            tam("İleride $o. Yaklaşık $dk dakika gecikme.")
        for (o in listOf("arızalı araç var", "yolda tehlike var", "buzlanma var", "su baskını var", "sis var")) tam("İleride $o.")
        for (dk in 5..60) tam("Trafik nedeniyle daha hızlı bir yol seçildi. Yaklaşık $dk dakika kazanırsınız.")
    }

    @Test
    fun yolAdiTelefonaKalir() {
        val r = p.parcala("200 metre sonra sağa dönün. Atatürk Caddesi. Sağdaki iki şeridi kullanın.")
        assertEquals(4, r.size)
        assertTrue(r[0] is Parca.Kayit && !r[0].noktaIle)
        assertTrue(r[1] is Parca.Kayit && r[1].noktaIle)
        assertEquals(Parca.Metin("Atatürk Caddesi.", true), r[2])
        assertTrue(r[3] is Parca.Kayit)
        val d = p.parcala("Sola dönün. D 100.")
        assertEquals(Parca.Metin("D 100.", true), d[1])
        println("Kayıtlı ses: ${eylemler.size} eylem, bütün sabit cümleler kayıtta")
    }

    @Test
    fun yolAdiPaketi() {
        val temel = listOf(File("../ses-uretim/parcalar.txt"), File("ses-uretim/parcalar.txt")).first { it.exists() }
            .readLines().filter { it.isNotBlank() }.associate { l -> l.substringBefore('\t') to "temel" }
        // Pakette sabit komutla aynı olan bir söz ("Sağa dönün.") olsa da komutun kaydı kullanılmalı
        val paket = linkedMapOf("Atatürk Caddesi" to "paket/y00000.ogg", "D 100" to "paket/y00001.ogg",
            "D100" to "paket/y00001.ogg", "Sağa dönün" to "paket/y00002.ogg", "1001. Sokak" to "paket/y00003.ogg")
        val k = Parcalayici(Parcalayici.birlestir(temel, paket))
        val r = k.parcala("200 metre sonra sağa dönün. Atatürk Caddesi. Sağdaki iki şeridi kullanın.")
        assertEquals(4, r.size)
        assertTrue(r.all { it is Parca.Kayit })
        assertEquals(Parca.Kayit("paket/y00000.ogg", true), r[2])
        assertEquals("temel", (r[1] as Parca.Kayit).dosya)
        assertTrue(k.tamKayitli("Sola dönün. D 100."))
        assertTrue(k.tamKayitli("Sola dönün. D100."))
        assertTrue(k.tamKayitli("Hafif sağa dönün. 1001. Sokak."))
        // Pakette olmayan ad telefona kalır, gerisi kayıttan
        val y = k.parcala("Sola dönün. Bilinmeyen Sokak.")
        assertTrue(y[0] is Parca.Kayit)
        assertTrue(y.drop(1).any { it is Parca.Metin })
        // Paket boşsa temel aynen kalır
        assertTrue(Parcalayici.birlestir(temel, emptyMap()) === temel)
        println("Kayıtlı ses: yol adı paketi komutlarla birlikte çalışıyor")
    }
}
