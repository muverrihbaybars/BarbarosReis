package com.bee.barbarosreis.rota

import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.Locale

/**
 * Rota hesaplayan motorun ortak yüzü: telefon içi Valhalla ya da internetteki OSRM.
 */
interface RotaMotoru {
    /**
     * Arka planda çağrılır. yon: araç yönü (derece), bilinmiyorsa null.
     * kacin: geçilmemesi gereken yol noktaları (kapalı yol, yoğun trafik).
     */
    fun hesapla(bas: Nokta, hedef: Nokta, yon: Float?, kacin: List<Nokta> = emptyList()): Rota
}

/** Valhalla isteği (telefon içi ve internetteki motor için aynı). */
object ValhallaIstegi {
    fun olustur(bas: Nokta, hedef: Nokta, yon: Float?, kacin: List<Nokta>): String {
        val b = JSONObject().put("lat", bas.lat).put("lon", bas.lon)
        if (yon != null) {
            b.put("heading", ((yon.toInt() % 360) + 360) % 360)
            b.put("heading_tolerance", 60)
        }
        val h = JSONObject().put("lat", hedef.lat).put("lon", hedef.lon)
        val istek = JSONObject()
            .put("locations", JSONArray().put(b).put(h))
            .put("costing", "auto")
            .put("format", "osrm")
            .put("shape_format", "polyline6")
            .put("directions_options", JSONObject().put("units", "kilometers"))
            // Hız sınırı her rota parçası için (annotation.maxspeed); şeritler zaten gelir
            .put(
                "filters",
                JSONObject().put("action", "include")
                    .put("attributes", JSONArray().put("shape_attributes.speed_limit"))
            )
        if (kacin.isNotEmpty()) {
            val dizi = JSONArray()
            kacin.take(40).forEach { dizi.put(JSONObject().put("lat", it.lat).put("lon", it.lon)) }
            istek.put("exclude_locations", dizi)
        }
        return istek.toString()
    }
}

/**
 * OpenStreetMap Almanya'nın (FOSSGIS) internetteki Valhalla sunucusu.
 * Kapalı yoldan kaçınmak gerektiğinde kullanılır (OSRM bunu yapamaz).
 */
class InternetValhalla : RotaMotoru {
    override fun hesapla(bas: Nokta, hedef: Nokta, yon: Float?, kacin: List<Nokta>): Rota =
        OsrmCozucu.coz(
            Ag.gonder("https://valhalla1.openstreetmap.de/route", ValhallaIstegi.olustur(bas, hedef, yon, kacin))
        )
}

/**
 * İnternette önce Valhalla (hız sınırı ve şerit bilgisi verir), olmazsa OSRM.
 */
class InternetMotoru(
    private val valhalla: RotaMotoru = InternetValhalla(),
    private val osrm: RotaMotoru = OsrmMotoru(),
) : RotaMotoru {
    override fun hesapla(bas: Nokta, hedef: Nokta, yon: Float?, kacin: List<Nokta>): Rota {
        val v = runCatching { valhalla.hesapla(bas, hedef, yon, kacin) }
        v.getOrNull()?.let { return it }
        return osrm.hesapla(bas, hedef, yon, kacin)
    }
}

/** OpenStreetMap'in kendi sitesindeki araç rota sunucusu (FOSSGIS OSRM). */
class OsrmMotoru : RotaMotoru {

    /** OSRM kaçınılacak nokta bilmez; kacin yok sayılır. */
    override fun hesapla(bas: Nokta, hedef: Nokta, yon: Float?, kacin: List<Nokta>): Rota {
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
        val seritNoktalari = ArrayList<SeritNoktasi>()
        val sinirlar = ArrayList<Int>()
        var aramaBasi = 0

        // Bir noktanın rota çizgisindeki yeri (ileriye doğru arayarak)
        fun yerBul(konum: Nokta, bas: Int): Int {
            var enIyi = bas
            var enIyiMesafe = Double.MAX_VALUE
            for (i in bas until noktalar.size) {
                val d = Geo.mesafe(konum, noktalar[i])
                if (d < enIyiMesafe) {
                    enIyiMesafe = d
                    enIyi = i
                    if (d < 1.0) break
                }
            }
            return enIyi
        }

        val ayaklar = r.getJSONArray("legs")
        for (l in 0 until ayaklar.length()) {
            val ayak = ayaklar.getJSONObject(l)
            ayak.optJSONObject("annotation")?.optJSONArray("maxspeed")?.let { dizi ->
                for (i in 0 until dizi.length()) {
                    val o = dizi.optJSONObject(i)
                    sinirlar.add(
                        when {
                            o == null -> 0
                            o.optBoolean("none") -> -1
                            o.has("speed") -> {
                                val v = o.optInt("speed")
                                if (o.optString("unit") == "mph") (v * 1.609).toInt() else v
                            }
                            else -> 0
                        }
                    )
                }
            }
            val adimDizisi = ayak.getJSONArray("steps")
            for (s in 0 until adimDizisi.length()) {
                val a = adimDizisi.getJSONObject(s)
                val m = a.getJSONObject("maneuver")
                val yer = m.getJSONArray("location")
                val konum = Nokta(yer.getDouble(1), yer.getDouble(0))
                val enIyi = yerBul(konum, aramaBasi)
                aramaBasi = enIyi
                // Bu adımdaki kavşakların şerit bilgisi
                val kavsaklar = a.optJSONArray("intersections")
                if (kavsaklar != null) {
                    var kAra = enIyi
                    for (k in 0 until kavsaklar.length()) {
                        val ks = kavsaklar.getJSONObject(k)
                        val kyer = ks.optJSONArray("location") ?: continue
                        val kn = Nokta(kyer.getDouble(1), kyer.getDouble(0))
                        val kIdx = yerBul(kn, kAra)
                        kAra = kIdx
                        val seritDizi = ks.optJSONArray("lanes") ?: continue
                        val seritler = ArrayList<Serit>()
                        for (j in 0 until seritDizi.length()) {
                            val sj = seritDizi.getJSONObject(j)
                            val oklar = ArrayList<String>()
                            sj.optJSONArray("indications")?.let { od ->
                                for (q in 0 until od.length()) oklar.add(od.optString(q))
                            }
                            val gecerli = sj.optString("valid_indication").ifBlank { null }
                            seritler.add(Serit(oklar, sj.optBoolean("valid") || sj.optBoolean("active"), gecerli))
                        }
                        if (seritler.isNotEmpty()) seritNoktalari.add(SeritNoktasi(birikimli[kIdx], seritler))
                    }
                }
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
        val parcaSayisi = noktalar.size - 1
        val hizSinirlari = if (sinirlar.isEmpty()) IntArray(0) else IntArray(parcaSayisi) { i ->
            // Sayılar tutmazsa orantılı eşle
            val j = if (sinirlar.size == parcaSayisi) i else (i.toLong() * sinirlar.size / parcaSayisi).toInt()
            sinirlar[j.coerceIn(0, sinirlar.size - 1)]
        }
        return Rota(
            noktalar, birikimli, adimlar, r.optDouble("duration", 0.0),
            hizSinirlari, seritNoktalari.sortedBy { it.basMesafe },
        )
    }
}
