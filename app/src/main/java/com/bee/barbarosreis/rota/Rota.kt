package com.bee.barbarosreis.rota

import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

data class Nokta(val lat: Double, val lon: Double)

/**
 * Rotadaki bir manevra (dönüş, kavşak, varış...).
 * tur / yon OSRM'nin "maneuver.type" ve "maneuver.modifier" değerleridir.
 * basMesafe: manevranın rotanın başından itibaren kaç metrede olduğu.
 */
data class Adim(
    val tur: String,
    val yon: String,
    val cikis: Int?,
    val ad: String,
    val ref: String,
    val sure: Double,
    val konum: Nokta,
    val basMesafe: Double,
) {
    /** Sesli okunacak yol adı: önce isim, yoksa yol numarası (ör. D 100). */
    val okunacakAd: String
        get() = ad.ifBlank { ref.substringBefore(";").trim() }
}

/** Bir şerit: gösterilen oklar ve rotaya uygun olup olmadığı. */
class Serit(val oklar: List<String>, val uygun: Boolean, val gecerliOk: String?)

/** Rotadaki şerit bilgisi olan kavşak (basMesafe: rotanın başından metre). */
class SeritNoktasi(val basMesafe: Double, val seritler: List<Serit>) {
    /** Hepsi uygunsa göstermeye değmez. */
    val anlamli: Boolean get() = seritler.size >= 2 && seritler.any { !it.uygun } && seritler.any { it.uygun }
}

class Rota(
    val noktalar: List<Nokta>,
    val birikimli: DoubleArray,
    val adimlar: List<Adim>,
    val sure: Double,
    /** Her parça (nokta i → i+1) için hız sınırı km/sa; 0 bilinmiyor, -1 sınırsız. Boş olabilir. */
    val hizSinirlari: IntArray = IntArray(0),
    val seritNoktalari: List<SeritNoktasi> = emptyList(),
) {
    val toplam: Double get() = birikimli.last()

    fun hizSiniri(parca: Int): Int =
        if (hizSinirlari.isEmpty()) 0 else hizSinirlari[parca.coerceIn(0, hizSinirlari.size - 1)]
}

object Geo {
    private const val R = 6371000.0

    fun mesafe(a: Nokta, b: Nokta): Double = mesafe(a.lat, a.lon, b.lat, b.lon)

    fun mesafe(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val h = sin(dLat / 2).pow(2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2).pow(2)
        return 2 * R * asin(sqrt(min(1.0, h)))
    }

    /** a'dan b'ye pusula yönü (derece, 0 = kuzey). */
    fun yon(a: Nokta, b: Nokta): Double {
        val la1 = Math.toRadians(a.lat)
        val la2 = Math.toRadians(b.lat)
        val dLon = Math.toRadians(b.lon - a.lon)
        val y = sin(dLon) * cos(la2)
        val x = cos(la1) * sin(la2) - sin(la1) * cos(la2) * cos(dLon)
        return (Math.toDegrees(atan2(y, x)) + 360.0) % 360.0
    }

    class Izdusum(val mesafe: Double, val oran: Double)

    /** p noktasının a–b doğru parçasına uzaklığı ve parçadaki yeri (0..1). */
    fun izdusum(pLat: Double, pLon: Double, a: Nokta, b: Nokta): Izdusum {
        val ky = R * PI / 180.0
        val kx = ky * cos(Math.toRadians(pLat))
        val ax = (a.lon - pLon) * kx
        val ay = (a.lat - pLat) * ky
        val bx = (b.lon - pLon) * kx
        val by = (b.lat - pLat) * ky
        val dx = bx - ax
        val dy = by - ay
        val uz2 = dx * dx + dy * dy
        var t = if (uz2 == 0.0) 0.0 else -(ax * dx + ay * dy) / uz2
        if (t < 0.0) t = 0.0
        if (t > 1.0) t = 1.0
        val x = ax + t * dx
        val y = ay + t * dy
        return Izdusum(sqrt(x * x + y * y), t)
    }

    fun birikimli(noktalar: List<Nokta>): DoubleArray {
        val d = DoubleArray(noktalar.size)
        for (i in 1 until noktalar.size) d[i] = d[i - 1] + mesafe(noktalar[i - 1], noktalar[i])
        return d
    }

    /** Google/OSRM polyline çözücü (polyline6 için hassasiyet 1e6). */
    fun polylineCoz(s: String, hassasiyet: Double = 1e6): List<Nokta> {
        val sonuc = ArrayList<Nokta>()
        var i = 0
        var lat = 0L
        var lon = 0L
        while (i < s.length) {
            var sonucDeger = 0L
            var kaydir = 0
            var b: Int
            do {
                b = s[i++].code - 63
                sonucDeger = sonucDeger or ((b and 0x1f).toLong() shl kaydir)
                kaydir += 5
            } while (b >= 0x20)
            lat += if (sonucDeger and 1L != 0L) (sonucDeger shr 1).inv() else (sonucDeger shr 1)
            sonucDeger = 0L
            kaydir = 0
            do {
                b = s[i++].code - 63
                sonucDeger = sonucDeger or ((b and 0x1f).toLong() shl kaydir)
                kaydir += 5
            } while (b >= 0x20)
            lon += if (sonucDeger and 1L != 0L) (sonucDeger shr 1).inv() else (sonucDeger shr 1)
            sonuc.add(Nokta(lat / hassasiyet, lon / hassasiyet))
        }
        return sonuc
    }
}
