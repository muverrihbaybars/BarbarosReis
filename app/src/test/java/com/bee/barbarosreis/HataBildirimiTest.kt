package com.bee.barbarosreis

import com.bee.barbarosreis.harita.HataBildirimi
import com.bee.barbarosreis.rota.Nokta
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URLDecoder

class HataBildirimiTest {

    @Test
    fun metinTurVeAciklamaIcerir() {
        val m = HataBildirimi.metin(3, "  Burada sınır 50, haritada 90 görünüyor. ", "0.8.15")
        assertTrue(m.startsWith("Hız sınırı bilgisi yanlış ya da eksik."))
        assertTrue(m.contains("\n\nBurada sınır 50, haritada 90 görünüyor.\n\n"))
        assertTrue(m.endsWith("sürüm 0.8.15. #BarbarosReis)"))
    }

    @Test
    fun aciklamasizVeGecersizTur() {
        val m = HataBildirimi.metin(99, "", "0.8")
        assertTrue(m.startsWith("Haritada hata var.\n\n(Barbaros Reis"))
    }

    @Test
    fun govdeTurkceHarfleriKodlar() {
        val g = HataBildirimi.govde(Nokta(40.84381234, 31.15651234), "Gümüşova'da çıkış yok & şerit")
        assertTrue(g.startsWith("lat=40.843812&lon=31.156512&text="))
        val metin = URLDecoder.decode(g.substringAfter("text="), "UTF-8")
        assertEquals("Gümüşova'da çıkış yok & şerit", metin)
        assertTrue(!g.substringAfter("text=").contains("&"))
    }

    @Test
    fun cevaptanNotNumarasi() {
        val cevap = """{"type":"Feature","geometry":{"type":"Point","coordinates":[31.1565,40.8438]},
            "properties":{"id":4512345,"url":"https://api.openstreetmap.org/api/0.6/notes/4512345.json",
            "status":"open","comments":[]}}"""
        assertEquals(4512345L, HataBildirimi.notNumarasi(cevap))
        assertEquals("https://www.openstreetmap.org/note/4512345", HataBildirimi.notAdresi(4512345L))
    }
}
