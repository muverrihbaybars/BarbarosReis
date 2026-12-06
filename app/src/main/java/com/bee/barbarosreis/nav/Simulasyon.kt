package com.bee.barbarosreis.nav

import android.location.Location
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.bee.barbarosreis.rota.Geo
import com.bee.barbarosreis.rota.Rota
import java.util.Arrays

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
            konumVer(konumAt(yol))
            if (yol < rota.toplam) h.postDelayed(this, 1000)
        }
    }

    fun basla() {
        h.removeCallbacks(tik)
        h.post(tik)
    }

    fun dur() = h.removeCallbacks(tik)

    private fun konumAt(s: Double): Location {
        val b = rota.birikimli
        var i = Arrays.binarySearch(b, s)
        if (i < 0) i = -i - 2
        i = i.coerceIn(0, b.size - 2)
        val a = rota.noktalar[i]
        val c = rota.noktalar[i + 1]
        val uz = b[i + 1] - b[i]
        val t = if (uz > 0) ((s - b[i]) / uz).coerceIn(0.0, 1.0) else 0.0
        return Location("deneme").apply {
            latitude = a.lat + (c.lat - a.lat) * t
            longitude = a.lon + (c.lon - a.lon) * t
            bearing = Geo.yon(a, c).toFloat()
            speed = (hizKmsa / 3.6).toFloat()
            accuracy = 5f
            time = System.currentTimeMillis()
            elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos()
        }
    }
}
