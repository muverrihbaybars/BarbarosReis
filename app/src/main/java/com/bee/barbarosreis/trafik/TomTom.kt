package com.bee.barbarosreis.trafik

import android.content.Context
import com.bee.barbarosreis.rota.Ag
import com.bee.barbarosreis.rota.Nokta
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.Locale
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min

/** TomTom anahtarı ve trafik katmanı tercihi (telefonda saklanır, başka yere gitmez). */
class TrafikAyar(c: Context) {
    private val p = c.getSharedPreferences("trafik", Context.MODE_PRIVATE)

    var anahtar: String
        get() = p.getString("anahtar", "")!!.trim()
        set(v) = p.edit().putString("anahtar", v.trim()).apply()

    var katmanAcik: Boolean
        get() = p.getBoolean("katman", true)
        set(v) = p.edit().putBoolean("katman", v).apply()

    val hazir: Boolean get() = anahtar.length >= 20
}

/**
 * TomTom'dan gelen bir trafik olayı.
 * tur: TomTom "iconCategory" (1 kaza, 6 yoğun trafik, 7 şerit kapalı, 8 yol kapalı, 9 yol çalışması…)
 * buyukluk: "magnitudeOfDelay" 0–4; gecikme saniye.
 * noktalar trafiğin aktığı yönde sıralıdır.
 */
data class TrafikOlayi(
    val tur: Int,
    val buyukluk: Int,
    val gecikme: Int,
    val aciklama: String,
    val yol: String,
    val noktalar: List<Nokta>,
) {
    val kapali: Boolean get() = tur == 8
}

/** TomTom Traffic API (ücretsiz plan: günde 2.500 istek + 50.000 harita karesi). */
object TomTom {

    /** Trafik akış renkleri (yeşil–sarı–kırmızı) için harita karesi adresi. */
    fun akisKaresi(anahtar: String, gece: Boolean): String =
        "https://api.tomtom.com/traffic/map/4/tile/flow/" +
            (if (gece) "relative0-dark" else "relative0") +
            "/{z}/{x}/{y}.png?tileSize=256&key=" + URLEncoder.encode(anahtar, "UTF-8")

    private val ALANLAR = "{incidents{type,geometry{type,coordinates}," +
        "properties{iconCategory,magnitudeOfDelay,events{description,code},from,to,delay,roadNumbers}}}"

    /**
     * Rota boyunca olayları getirir. TomTom tek sorguda en çok 10.000 km² alan kabul eder;
     * uzun rota parçalara bölünür. Arka planda çağrılır.
     */
    fun rotaBoyuncaOlaylar(anahtar: String, noktalar: List<Nokta>): List<TrafikOlayi> {
        val sonuc = LinkedHashMap<String, TrafikOlayi>()
        for (k in kutular(noktalar)) {
            for (o in olaylar(anahtar, k)) {
                val ilk = o.noktalar.first()
                val anah = String.format(Locale.US, "%d:%.5f,%.5f", o.tur, ilk.lat, ilk.lon)
                sonuc[anah] = o
            }
        }
        return sonuc.values.toList()
    }

    private class Kutu(var gMin: Double, var eMin: Double, var gMax: Double, var eMax: Double) {
        fun ekle(n: Nokta) {
            gMin = min(gMin, n.lat); gMax = max(gMax, n.lat)
            eMin = min(eMin, n.lon); eMax = max(eMax, n.lon)
        }
        fun alanKm2(pay: Double): Double {
            val dy = (gMax - gMin + 2 * pay) * 111.0
            val dx = (eMax - eMin + 2 * pay) * 111.0 * cos(Math.toRadians((gMin + gMax) / 2))
            return dx * dy
        }
    }

    private const val PAY = 0.005 // ~500 m kenar payı

    private fun kutular(noktalar: List<Nokta>): List<Kutu> {
        val liste = ArrayList<Kutu>()
        if (noktalar.isEmpty()) return liste
        var k = Kutu(noktalar[0].lat, noktalar[0].lon, noktalar[0].lat, noktalar[0].lon)
        var onceki = noktalar[0]
        for (n in noktalar) {
            val dene = Kutu(k.gMin, k.eMin, k.gMax, k.eMax).also { it.ekle(n) }
            if (dene.alanKm2(PAY) > 9000.0) {
                liste.add(k)
                k = Kutu(onceki.lat, onceki.lon, onceki.lat, onceki.lon)
                k.ekle(n)
            } else {
                k = dene
            }
            onceki = n
        }
        liste.add(k)
        return liste
    }

    private fun olaylar(anahtar: String, k: Kutu): List<TrafikOlayi> {
        val bbox = String.format(
            Locale.US, "%.5f,%.5f,%.5f,%.5f",
            k.eMin - PAY, k.gMin - PAY, k.eMax + PAY, k.gMax + PAY
        )
        val adres = "https://api.tomtom.com/traffic/services/5/incidentDetails" +
            "?key=" + URLEncoder.encode(anahtar, "UTF-8") +
            "&bbox=" + bbox +
            "&fields=" + URLEncoder.encode(ALANLAR, "UTF-8") +
            "&language=tr-TR&timeValidityFilter=present"
        return coz(Ag.getir(adres))
    }

    fun coz(json: String): List<TrafikOlayi> {
        val dizi = JSONObject(json).optJSONArray("incidents") ?: return emptyList()
        val liste = ArrayList<TrafikOlayi>()
        for (i in 0 until dizi.length()) {
            val f = dizi.optJSONObject(i) ?: continue
            val g = f.optJSONObject("geometry") ?: continue
            val p = f.optJSONObject("properties") ?: continue
            val noktalar = koordinatlar(g)
            if (noktalar.isEmpty()) continue
            val olaylar = p.optJSONArray("events")
            val aciklama = (0 until (olaylar?.length() ?: 0))
                .mapNotNull { olaylar!!.optJSONObject(it)?.optString("description")?.takeIf { d -> d.isNotBlank() } }
                .joinToString(", ")
            val yollar = p.optJSONArray("roadNumbers")
            val yol = (0 until (yollar?.length() ?: 0)).joinToString(", ") { yollar!!.optString(it) }
            liste.add(
                TrafikOlayi(
                    tur = p.optInt("iconCategory", 0),
                    buyukluk = p.optInt("magnitudeOfDelay", 0),
                    gecikme = p.optInt("delay", 0).coerceAtLeast(0),
                    aciklama = aciklama,
                    yol = yol,
                    noktalar = noktalar,
                )
            )
        }
        return liste
    }

    private fun koordinatlar(g: JSONObject): List<Nokta> {
        val k = g.optJSONArray("coordinates") ?: return emptyList()
        return when (g.optString("type")) {
            "Point" -> listOf(Nokta(k.getDouble(1), k.getDouble(0)))
            "LineString" -> (0 until k.length()).map { i ->
                val c: JSONArray = k.getJSONArray(i)
                Nokta(c.getDouble(1), c.getDouble(0))
            }
            else -> emptyList()
        }
    }
}
