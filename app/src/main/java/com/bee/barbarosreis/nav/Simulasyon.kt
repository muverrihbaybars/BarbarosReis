package com.bee.barbarosreis.nav

import android.location.Location
import android.os.Handler
import android.os.Looper
import com.bee.barbarosreis.rota.Rota

/**
 * Deneme sürüşü: arabaya binmeden rotayı sanal olarak sürer,
 * sesli komutları evde dinlemek için.
 *
 * Kipler: 50, 90, 150 km/sa (gerçek zamanlı) ve "Hızlı": manevralar arasındaki boş yolu
 * 10 kat hızlı geçer, manevraya [YAVAS_ONCE] m kala 50 km/sa'ya iner; böylece
 * hiçbir sesli komut kaçmaz ama uzun düzlükler beklenmez.
 */
class Simulasyon(private val rota: Rota, private val konumVer: (Location) -> Unit) {

    companion object {
        /** Hızlı kipte bildirilen hız (km/sa): şehir eşikleri (500 / 200 m) kullanılsın. */
        const val HIZLI_KMSA = 50
        const val KAT = 10
        /** Manevradan bu kadar önce gerçek hıza in (500 m uyarısı + konuşma payı). */
        const val YAVAS_ONCE = 650.0
        /** Manevradan bu kadar sonra yeniden hızlan. */
        const val YAVAS_SONRA = 60.0

        /**
         * Hızlı kipte bir saniyelik ilerleme sonrası yeni konum (m).
         * manevralar: rotadaki manevraların başlangıçtan uzaklıkları (sıralı).
         */
        fun hizliAdim(yol: Double, toplam: Double, manevralar: List<Double>): Double {
            val normal = HIZLI_KMSA / 3.6
            val sonraki = manevralar.firstOrNull { it > yol - YAVAS_SONRA }
            val yavasBas = sonraki?.let { it - YAVAS_ONCE } ?: (toplam - YAVAS_ONCE)
            val yavasBit = sonraki?.let { it + YAVAS_SONRA } ?: Double.MAX_VALUE
            if (yol >= yavasBas && yol < yavasBit) return (yol + normal).coerceAtMost(toplam)
            // Hızlı git ama yavaş bölgenin başını atlama
            val hizli = yol + normal * KAT
            return (if (yol < yavasBas) minOf(hizli, yavasBas) else hizli).coerceAtMost(toplam)
        }
    }

    private val h = Handler(Looper.getMainLooper())
    private var yol = 0.0
    private val manevralar = rota.adimlar.drop(1).map { it.basMesafe }.sorted()

    /** 50, 90, 150 ya da 0 (Hızlı). */
    var hizKmsa = 50
        private set

    val hizli get() = hizKmsa == 0

    /** Düğmede görünen yazı. */
    val etiket get() = if (hizli) "Hızlı ⏩" else "$hizKmsa km/sa"

    fun hiziDegistir(): String {
        hizKmsa = when (hizKmsa) { 50 -> 90; 90 -> 150; 150 -> 0; else -> 50 }
        return etiket
    }

    private val tik = object : Runnable {
        override fun run() {
            val bildirilen = if (hizli) HIZLI_KMSA else hizKmsa
            yol = if (hizli) hizliAdim(yol, rota.toplam, manevralar)
                else (yol + hizKmsa / 3.6).coerceAtMost(rota.toplam)
            konumVer(Yonlendirici.rotadaKonum(rota, yol, (bildirilen / 3.6).toFloat(), 5f, "deneme"))
            if (yol < rota.toplam) h.postDelayed(this, 1000)
        }
    }

    fun basla() {
        h.removeCallbacks(tik)
        h.post(tik)
    }

    fun dur() = h.removeCallbacks(tik)
}
