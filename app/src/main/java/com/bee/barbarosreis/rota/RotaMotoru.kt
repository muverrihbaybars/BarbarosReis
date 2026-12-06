package com.bee.barbarosreis.rota

import org.json.JSONObject
import java.io.IOException
import java.util.Locale

/**
 * Rota hesaplayan motorun ortak yüzü: telefon içi Valhalla ya da internetteki OSRM.
 */
interface RotaMotoru {
    /** Arka planda çağrılır. yon: araç yönü (derece), bilinmiyorsa null. */
    fun hesapla(bas: Nokta, hedef: Nokta, yon: Float?): Rota
}

/** OpenStreetMap'in kendi sitesindeki araç rota sunucusu (FOSSGIS OSRM). */
class OsrmMotoru : RotaMotoru {

    override fun hesapla(bas: Nokta, hedef: Nokta, yon: Float?): Rota {
        val k = String.format(
            Locale.US, "%.6f,%.6f;%.6f,%.6f", bas.lon, bas.lat, hedef.lon, hedef.lat
        )
        var adres = "https://routing.openstreetmap.de/routed-car/route/v1/driving/$k" +
            "?overview=full&geometries=polyline6&steps=true&alternatives=false"
        if (yon != null) {
            val d = ((yon.toInt() % 360) + 360) % 360
            adres += "&bearings=$d,60;"
        }
        return OsrmCozucu.coz(Ag.getir(adres))
    }
}

/**
 * OSRM biçimindeki rota cevabını çözer. İnternetteki OSRM de telefon içi Valhalla da
 * (format = osrm) bu biçimde cevap verir; yönlendirme kodu ikisinde de aynı kalır.
 */
object OsrmCozucu {

    fun coz(json: String): Rota {
        val kok = JSONObject(json)
        if (kok.optString("code") != "Ok") {
            throw IOException("Rota bulunamadı (${kok.optString("code")})")
        }
        val rotalar = kok.getJSONArray("routes")
        if (rotalar.length() == 0) throw IOException("Rota bulunamadı")
        val r = rotalar.getJSONObject(0)
        val noktalar = Geo.polylineCoz(r.getString("geometry"))
        if (noktalar.size < 2) throw IOException("Hedef çok yakın")
        val birikimli = Geo.birikimli(noktalar)

        val adimlar = ArrayList<Adim>()
        var aramaBasi = 0
        val ayaklar = r.getJSONArray("legs")
        for (l in 0 until ayaklar.length()) {
            val adimDizisi = ayaklar.getJSONObject(l).getJSONArray("steps")
            for (s in 0 until adimDizisi.length()) {
                val a = adimDizisi.getJSONObject(s)
                val m = a.getJSONObject("maneuver")
                val yer = m.getJSONArray("location")
                val konum = Nokta(yer.getDouble(1), yer.getDouble(0))
                // Manevranın rota çizgisindeki yerini bul (ileriye doğru arayarak)
                var enIyi = aramaBasi
                var enIyiMesafe = Double.MAX_VALUE
                for (i in aramaBasi until noktalar.size) {
                    val d = Geo.mesafe(konum, noktalar[i])
                    if (d < enIyiMesafe) {
                        enIyiMesafe = d
                        enIyi = i
                        if (d < 1.0) break
                    }
                }
                aramaBasi = enIyi
                adimlar.add(
                    Adim(
                        tur = m.optString("type"),
                        yon = m.optString("modifier"),
                        cikis = if (m.has("exit")) m.optInt("exit") else null,
                        ad = a.optString("name"),
                        ref = a.optString("ref"),
                        sure = a.optDouble("duration", 0.0),
                        konum = konum,
                        basMesafe = birikimli[enIyi],
                    )
                )
            }
        }
        return Rota(noktalar, birikimli, adimlar, r.optDouble("duration", 0.0))
    }
}
