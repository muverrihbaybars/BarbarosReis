package com.bee.barbarosreis

import com.bee.barbarosreis.ses.SesDuzeyi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.sin

/** Çıkışa göre ses düzeyi: kazanç doğru mu, yükseltmede taşma (cızırtı) var mı? */
class SesDuzeyiTest {

    // Kayıtlar gibi: tepe ~0,89, konuşma ~-19 dBFS
    private val dalga = ShortArray(24000) { i ->
        val zarf = if (i % 6000 < 300) 0.89 else 0.25
        (sin(i * 0.07) * zarf * 32767).toInt().toShort()
    }

    @Test
    fun normalDokunmaz() {
        assertSame(dalga, SesDuzeyi.uygula(dalga, SesDuzeyi.db(1)))
    }

    @Test
    fun kisikYariya() {
        val k = SesDuzeyi.uygula(dalga, SesDuzeyi.db(0))
        for (i in dalga.indices step 97) assertEquals(dalga[i] * Math.pow(10.0, -6.0 / 20), k[i].toDouble(), 2.0)
        assertEquals(0.501f, SesDuzeyi.ttsDuzey(0), 0.01f)
        assertEquals(1f, SesDuzeyi.ttsDuzey(3), 0f)
    }

    @Test
    fun yukseltmeTasmaz() {
        for (d in 2..3) {
            val y = SesDuzeyi.uygula(dalga, SesDuzeyi.db(d))
            assertTrue(y.all { abs(it.toInt()) <= 32767 })
            // Sessiz kısımlar tam kazançla yükselir, tepeler sınırlanır ama sırası korunur
            val k = Math.pow(10.0, SesDuzeyi.db(d) / 20)
            for (i in dalga.indices) {
                if (abs(dalga[i] / 32768.0 * k) < 0.69) assertEquals(dalga[i] * k, y[i].toDouble(), 3.0)
                if (dalga[i] > 0) assertTrue(y[i] >= 0)
            }
            val tepe = y.maxOf { abs(it.toInt()) } / 32767.0
            println("Ses düzeyi: ${SesDuzeyi.adlar[d]} (+${SesDuzeyi.db(d)} dB) tepe ${"%.3f".format(tepe)}")
            assertTrue(tepe < 1.0)
        }
    }
}
