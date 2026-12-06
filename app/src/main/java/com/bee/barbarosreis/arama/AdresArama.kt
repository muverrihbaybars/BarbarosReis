package com.bee.barbarosreis.arama

import com.bee.barbarosreis.rota.Ag
import com.bee.barbarosreis.rota.Nokta
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.Locale

data class Yer(val baslik: String, val ayrinti: String, val nokta: Nokta)

/**
 * Adres arama: telefon içi dizin (arama.db) varsa önce o; yoksa ya da sonuç çıkmazsa
 * OpenStreetMap Nominatim (internet). Nominatim kuralı: saniyede en fazla 1 istek;
 * bu yüzden sadece "Ara"ya basınca sorgulanır.
 */
object AdresArama {

    /** Telefon içi arama; MainActivity veri kurulunca ayarlar. */
    @Volatile var yerel: YerelArama? = null

    fun ara(sorgu: String, yakin: Nokta?): List<Yer> {
        val y = yerel
        if (y != null) {
            val s = runCatching { y.ara(sorgu, yakin) }.getOrDefault(emptyList())
            if (s.isNotEmpty()) return s
            return runCatching { internettenAra(sorgu, yakin) }.getOrDefault(emptyList())
        }
        return internettenAra(sorgu, yakin)
    }

    fun tersAra(n: Nokta): Yer? {
        yerel?.let { y -> runCatching { y.tersAra(n) }.getOrNull()?.let { return it } }
        return runCatching { internettenTersAra(n) }.getOrNull()
    }

    private fun internettenAra(sorgu: String, yakin: Nokta?): List<Yer> {
        val q = URLEncoder.encode(sorgu, "UTF-8")
        var adres = "https://nominatim.openstreetmap.org/search?format=jsonv2&countrycodes=tr" +
            "&accept-language=tr&limit=8&q=$q"
        if (yakin != null) {
            // Yakındaki sonuçları öne çıkar (dışarıdakileri de getirir)
            adres += String.format(
                Locale.US, "&viewbox=%.4f,%.4f,%.4f,%.4f",
                yakin.lon - 0.6, yakin.lat + 0.4, yakin.lon + 0.6, yakin.lat - 0.4
            )
        }
        val dizi = JSONArray(Ag.getir(adres))
        val sonuc = ArrayList<Yer>()
        for (i in 0 until dizi.length()) {
            val o = dizi.getJSONObject(i)
            sonuc.add(yerOlustur(o) ?: continue)
        }
        return sonuc
    }

    private fun internettenTersAra(n: Nokta): Yer? {
        val adres = String.format(
            Locale.US,
            "https://nominatim.openstreetmap.org/reverse?format=jsonv2&accept-language=tr&zoom=17&lat=%.6f&lon=%.6f",
            n.lat, n.lon
        )
        val o = JSONObject(Ag.getir(adres))
        if (o.has("error")) return null
        return yerOlustur(o)?.copy(nokta = n)
    }

    private fun yerOlustur(o: JSONObject): Yer? {
        val lat = o.optString("lat").toDoubleOrNull() ?: return null
        val lon = o.optString("lon").toDoubleOrNull() ?: return null
        val tam = o.optString("display_name")
        val parcalar = tam.split(",").map { it.trim() }.filter { it.isNotEmpty() }
        val ad = o.optString("name").ifBlank { parcalar.firstOrNull() ?: "Seçilen yer" }
        val ayrinti = parcalar
            .filter { it != ad && it != "Türkiye" && !it.all { c -> c.isDigit() } }
            .take(3)
            .joinToString(", ")
        return Yer(ad, ayrinti, Nokta(lat, lon))
    }
}
