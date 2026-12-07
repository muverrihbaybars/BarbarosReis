package com.bee.barbarosreis.nav

import android.location.Location
import android.os.Handler
import android.os.Looper
import com.bee.barbarosreis.rota.Rota

/**
 * Deneme sürüşü: arabaya binmeden rotayı sanal olarak sürer,
 * sesli komutları evde dinlemek için.
 */
class Simulasyon(private val rota: Rota, private val konumVer: (Location) -> Unit) {

    private val h = Handler(Looper.getMainLooper())
    private var yol = 0.0

    /** m/sn. 50, 90 ve 150 km/sa arasında değiştirilebilir. */
    var hizKmsa = 50
        private set

    fun hiziDegistir(): Int {
        hizKmsa = when (hizKmsa) { 50 -> 90; 90 -> 150; else -> 50 }
        return hizKmsa
    }

    private val tik = object : Runnable {
        override fun run() {
            yol += hizKmsa / 3.6
            if (yol > rota.toplam) yol = rota.toplam
            konumVer(Yonlendirici.rotadaKonum(rota, yol, (hizKmsa / 3.6).toFloat(), 5f, "deneme"))
            if (yol < rota.toplam) h.postDelayed(this, 1000)
        }
    }

    fun basla() {
        h.removeCallbacks(tik)
        h.post(tik)
    }

    fun dur() = h.removeCallbacks(tik)
}
