package com.bee.barbarosreis.nav

import android.location.Location
import android.os.Handler
import android.os.Looper
import com.bee.barbarosreis.rota.Rota

/**
 * Deneme sürüşü: arabaya binmeden rotayı sanal olarak sürer,
 * sesli komutları evde dinlemek için.
 *
 * Kipler: 50, 90, 150 km/sa (gerçek zamanlı) ve "Hızlı": sesli komutların söylendiği
 * kısa bölgelerde (500 m, 200 m, dönüş anı) yavaş, aralarında 20 kat hızlı gider;
 * böylece hiçbir komut kaçmaz ama uzun düzlükler beklenmez.
 */
class Simulasyon(private val rota: Rota, private val konumVer: (Location) -> Unit) {

    companion object {
        /** Hızlı kipte bildirilen hız (km/sa): şehir eşikleri (500 / 200 m) kullanılsın. */
        const val HIZLI_KMSA = 50
        const val KAT = 20
        /** Komut bölgelerinde saniyede gidilen yol: ~3 sn'de cümle biter. */
        const val BOLGE_HIZI = 28.0
        /**
         * Sesli komutların söylendiği yerler (manevradan önce m): 500 m, 200 m ve "şimdi".
         * Bu bölgelerde gerçek hızla gidilir, aralarında hızlı.
         */
        private val BOLGELER = listOf(520.0 to 440.0, 220.0 to 140.0, 75.0 to -20.0)

        /**
         * Hızlı kipte bir saniyelik ilerleme sonrası yeni konum (m).
         * manevralar: rotadaki manevraların başlangıçtan uzaklıkları (varış dahil).
         */
        fun hizliAdim(yol: Double, toplam: Double, manevralar: List<Double>): Double {
            val normal = HIZLI_KMSA / 3.6
            var sonrakiBas = toplam
            for (m in manevralar + toplam) {
                for ((once, sonra) in BOLGELER) {
                    val bas = m - once
                    val bit = m - sonra
                    if (yol >= bas && yol < bit) return (yol + BOLGE_HIZI).coerceAtMost(toplam)
                    if (bas > yol && bas < sonrakiBas) sonrakiBas = bas
                }
            }
            return minOf(yol + normal * KAT, sonrakiBas, toplam)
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
