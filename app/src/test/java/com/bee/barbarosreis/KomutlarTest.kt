package com.bee.barbarosreis

import com.bee.barbarosreis.nav.Komutlar
import org.junit.Assert.assertEquals
import org.junit.Test

/** Ekrandaki mesafe ve süre yazıları (09.12 kontrolü). */
class KomutlarTest {

    @Test
    fun mesafeYazisi() {
        assertEquals("0 m", Komutlar.mesafeYazi(2.0))
        assertEquals("350 m", Komutlar.mesafeYazi(348.0))
        assertEquals("990 m", Komutlar.mesafeYazi(994.0))
        // Eskiden "1000 m" yazıyordu
        assertEquals("1,0 km", Komutlar.mesafeYazi(996.0))
        assertEquals("1,4 km", Komutlar.mesafeYazi(1420.0))
        assertEquals("9,9 km", Komutlar.mesafeYazi(9940.0))
        // Eskiden "10,0 km" yazıyordu
        assertEquals("10 km", Komutlar.mesafeYazi(9960.0))
        assertEquals("123 km", Komutlar.mesafeYazi(123_400.0))
    }

    @Test
    fun sureYazisi() {
        assertEquals("1 dk", Komutlar.sureYazi(10.0))
        assertEquals("59 dk", Komutlar.sureYazi(59 * 60.0))
        // Eskiden "1 sa 0 dk"
        assertEquals("1 sa", Komutlar.sureYazi(3600.0))
        assertEquals("1 sa 5 dk", Komutlar.sureYazi(3900.0))
    }
}
