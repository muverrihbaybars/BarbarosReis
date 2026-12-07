package com.bee.barbarosreis

import com.bee.barbarosreis.nav.Komutlar
import com.bee.barbarosreis.rota.OsrmCozucu
import com.bee.barbarosreis.rota.Serit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Gerçek sunucu cevaplarıyla (GitHub'da alındı) çözücü denemesi. */
class RotaCozucuTest {

    private fun oku(ad: String) = javaClass.classLoader!!.getResource(ad)!!.readText()

    @Test fun valhallaHizSinirlari() {
        val r = OsrmCozucu.coz(oku("valhalla_gumusova_duzce.json"))
        assertEquals(r.noktalar.size - 1, r.hizSinirlari.size)
        val bilinen = r.hizSinirlari.filter { it > 0 }.toSet()
        println("Gümüşova–Düzce sınırlar: $bilinen, adım ${r.adimlar.size}, ${r.toplam.toInt()} m")
        assertTrue(70 in bilinen && 50 in bilinen)
        assertTrue(r.adimlar.isNotEmpty())
    }

    @Test fun valhallaSeritler() {
        val r = OsrmCozucu.coz(oku("valhalla_istanbul.json"))
        println("İstanbul şerit noktaları: " + r.seritNoktalari.joinToString { n ->
            "${n.basMesafe.toInt()} m " + n.seritler.joinToString("") { s -> (if (s.uygun) "*" else "") + Komutlar.seritOku(s) }
        })
        assertTrue(r.seritNoktalari.isNotEmpty())
        assertTrue(r.seritNoktalari.any { it.anlamli })
        // sırayla artan
        assertTrue(r.seritNoktalari.zipWithNext().all { (a, b) -> a.basMesafe <= b.basMesafe })
    }

    @Test fun osrmEskisiGibi() {
        val r = OsrmCozucu.coz(oku("osrm_gumusova_duzce.json"))
        assertEquals(0, r.hizSinirlari.size)
        assertEquals(0, r.hizSiniri(5))
        assertTrue(r.adimlar.isNotEmpty())
    }

    @Test fun seritSozleri() {
        fun s(vararg u: Boolean) = u.map { Serit(listOf("straight"), it, null) }
        assertEquals("Sağdaki iki şeridi kullanın.", Komutlar.seritSoz(s(false, false, true, true)))
        assertEquals("Sol şeridi kullanın.", Komutlar.seritSoz(s(true, false, false)))
        assertEquals("Orta şeridi kullanın.", Komutlar.seritSoz(s(false, true, false)))
        assertNull(Komutlar.seritSoz(s(true, true)))
        assertNull(Komutlar.seritSoz(s(true, false, true)))
    }
}
