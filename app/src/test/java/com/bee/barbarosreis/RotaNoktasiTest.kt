package com.bee.barbarosreis

import com.bee.barbarosreis.rota.Geo
import com.bee.barbarosreis.rota.OsrmCozucu
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Yola oturtma ve tünel tahmininin kullandığı "rotada s. metre" hesabı. */
class RotaNoktasiTest {

    private fun oku(ad: String) = javaClass.classLoader!!.getResource(ad)!!.readText()

    @Test fun noktaRotaninUstunde() {
        val r = OsrmCozucu.coz(oku("valhalla_gumusova_duzce.json"))
        var s = 0.0
        while (s < r.toplam) {
            val n = r.noktaAt(s)
            val p = n.parca
            val iz = Geo.izdusum(n.nokta.lat, n.nokta.lon, r.noktalar[p], r.noktalar[p + 1])
            assertTrue("$s m: rotadan ${iz.mesafe} m uzak", iz.mesafe < 0.5)
            // Başlangıçtan bu noktaya rota boyunca mesafe s'ye eşit olmalı
            val yol = r.birikimli[p] + Geo.mesafe(r.noktalar[p], n.nokta)
            assertEquals(s, yol, 1.0)
            assertTrue(n.yon in 0.0..360.0)
            s += 137.0
        }
        println("Rotada nokta: ${r.toplam.toInt()} m boyunca ${(r.toplam / 137).toInt()} nokta doğru")
    }

    @Test fun uclar() {
        val r = OsrmCozucu.coz(oku("valhalla_gumusova_duzce.json"))
        assertEquals(0.0, Geo.mesafe(r.noktaAt(-50.0).nokta, r.noktalar.first()), 0.01)
        assertEquals(0.0, Geo.mesafe(r.noktaAt(r.toplam + 500).nokta, r.noktalar.last()), 0.01)
    }
}
