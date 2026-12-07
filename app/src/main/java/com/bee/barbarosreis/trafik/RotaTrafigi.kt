package com.bee.barbarosreis.trafik

import com.bee.barbarosreis.rota.Geo
import com.bee.barbarosreis.rota.Nokta
import com.bee.barbarosreis.rota.Rota
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/** Rotanın üstüne düşen bir olay: rotanın başından kaçıncı metrede başlayıp bittiği. */
class RotaOlayi(val olay: TrafikOlayi, val bas: Double, val bit: Double, val gecikme: Double) {
    val anahtar: String =
        String.format(Locale.US, "%d:%.4f,%.4f", olay.tur, olay.noktalar.first().lat, olay.noktalar.first().lon)
}

/**
 * Trafik olaylarını rotaya oturtur; kalan gecikmeyi hesaplar, sesli uyarıları seçer.
 */
object RotaTrafigi {

    private const val YAKIN = 30.0 // metre: olay çizgisi rotaya bu kadar yakınsa rotada sayılır

    /** Olayları rotaya oturtur (karşı yöndeki şeritler ve rotayı sadece kesen yollar elenir). */
    fun oturt(r: Rota, olaylar: List<TrafikOlayi>): List<RotaOlayi> {
        val sonuc = ArrayList<RotaOlayi>()
        for (o in olaylar) {
            val ornek = ornekle(o.noktalar, 15)
            val yerler = ornek.mapNotNull { rotadakiYer(r, it) }
            if (o.noktalar.size == 1 || olayUzunlugu(o) < 40) {
                if (yerler.isEmpty()) continue
                val y = yerler.min()
                sonuc.add(RotaOlayi(o, y, y + 20, o.gecikme.toDouble()))
                continue
            }
            if (yerler.size < 2) continue
            // Trafik yönü rotayla aynı olmalı: olay boyunca rotadaki yer ilerlemeli
            if (yerler.last() < yerler.first() + 5) continue
            val bas = yerler.first()
            val bit = yerler.last()
            val oran = ((bit - bas) / olayUzunlugu(o)).coerceIn(0.0, 1.0)
            sonuc.add(RotaOlayi(o, bas, bit, o.gecikme * oran))
        }
        sonuc.sortBy { it.bas }
        return sonuc
    }

    /** Noktanın rotadaki yeri (baştan metre) — rotaya yakın değilse null. */
    private fun rotadakiYer(r: Rota, p: Nokta): Double? {
        val n = r.noktalar
        var enIyi = Double.MAX_VALUE
        var yer = 0.0
        val esik = 0.003 // ~300 m: kaba eleme
        for (j in 0 until n.size - 1) {
            val a = n[j]
            val b = n[j + 1]
            if (p.lat < min(a.lat, b.lat) - esik || p.lat > max(a.lat, b.lat) + esik) continue
            if (p.lon < min(a.lon, b.lon) - esik || p.lon > max(a.lon, b.lon) + esik) continue
            val iz = Geo.izdusum(p.lat, p.lon, a, b)
            if (iz.mesafe < enIyi) {
                enIyi = iz.mesafe
                yer = r.birikimli[j] + iz.oran * (r.birikimli[j + 1] - r.birikimli[j])
            }
        }
        return if (enIyi <= YAKIN) yer else null
    }

    private fun ornekle(l: List<Nokta>, adet: Int): List<Nokta> {
        if (l.size <= adet) return l
        return (0 until adet).map { l[(it.toLong() * (l.size - 1) / (adet - 1)).toInt()] }
    }

    private fun olayUzunlugu(o: TrafikOlayi): Double {
        var t = 0.0
        for (i in 1 until o.noktalar.size) t += Geo.mesafe(o.noktalar[i - 1], o.noktalar[i])
        return max(t, 1.0)
    }

    /** Rotanın verilen yerinden (metre) sonraki toplam trafik gecikmesi (saniye). */
    fun kalanGecikme(olaylar: List<RotaOlayi>, ilerleme: Double): Double {
        var t = 0.0
        for (o in olaylar) {
            if (o.bit <= ilerleme) continue
            val uz = o.bit - o.bas
            t += if (o.bas >= ilerleme || uz <= 0) o.gecikme
            else o.gecikme * (o.bit - ilerleme) / uz
        }
        return t
    }

    /** Rotadaki bir yerin koordinatı (kaçınılacak nokta için). */
    fun rotadakiNokta(r: Rota, m: Double): Nokta {
        val b = r.birikimli
        var j = 0
        while (j + 2 < b.size && b[j + 1] < m) j++
        val uz = b[j + 1] - b[j]
        val t = if (uz > 0) ((m - b[j]) / uz).coerceIn(0.0, 1.0) else 0.0
        val a = r.noktalar[j]
        val c = r.noktalar[j + 1]
        return Nokta(a.lat + (c.lat - a.lat) * t, a.lon + (c.lon - a.lon) * t)
    }

    /** Kapalı yollar için kaçınma noktaları (olayın ortası, rota üzerinde). */
    fun kapaliNoktalar(r: Rota, olaylar: List<RotaOlayi>, ilerleme: Double = 0.0): List<Nokta> =
        olaylar.filter { it.olay.kapali && it.bit > ilerleme + 50 }
            .map { rotadakiNokta(r, (max(it.bas, ilerleme + 30) + it.bit) / 2) }

    /** Ciddi yoğunluklar (en az 2 dk gecikme) için kaçınma noktaları. */
    fun yogunNoktalar(r: Rota, olaylar: List<RotaOlayi>, ilerleme: Double = 0.0): List<Nokta> =
        olaylar.filter { !it.olay.kapali && it.gecikme >= 120 && it.bas > ilerleme + 300 }
            .map { rotadakiNokta(r, (it.bas + it.bit) / 2) }

    // ------------------------------------------------------------------ Sesli uyarı

    /** Bu olay için söylenecek cümle; null ise sessiz geçilir. */
    fun soz(o: RotaOlayi): String? {
        val dk = ceil(o.gecikme / 60.0).toInt()
        val ek = if (o.gecikme >= 90) " Yaklaşık $dk dakika gecikme." else ""
        return when (o.olay.tur) {
            8 -> "İleride yol kapalı."
            9 -> "İleride yol çalışması var.$ek"
            7 -> "İleride şerit kapalı.$ek"
            1 -> "İleride kaza var.$ek"
            6 -> if (o.olay.buyukluk >= 2 || o.gecikme >= 60) "İleride trafik yoğun.$ek" else null
            14 -> "İleride arızalı araç var."
            3 -> "İleride yolda tehlike var."
            5 -> "İleride buzlanma var."
            11 -> "İleride su baskını var."
            2 -> "İleride sis var."
            else -> null
        }
    }

    /** Ekranda kısa ad. */
    fun kisaAd(tur: Int): String = when (tur) {
        8 -> "Yol kapalı"
        9 -> "Yol çalışması"
        7 -> "Şerit kapalı"
        1 -> "Kaza"
        6 -> "Yoğun trafik"
        14 -> "Arızalı araç"
        5 -> "Buzlanma"
        11 -> "Su baskını"
        2 -> "Sis"
        else -> "Yol durumu"
    }

    fun renk(o: TrafikOlayi): String = when {
        o.tur == 8 -> "#D7263D"
        o.tur == 9 || o.tur == 7 -> "#F08A24"
        o.tur == 6 && o.buyukluk >= 3 -> "#8E1B2C"
        o.tur == 6 -> "#E4572E"
        o.tur == 1 -> "#C2185B"
        else -> "#E0B000"
    }

    /** Hıza göre uyarı mesafesi (metre). */
    fun uyariMesafesi(hizMs: Double): Double = if (hizMs > 19.0) 1500.0 else 700.0

    /** Şu an söylenmesi gereken olay (yoksa null). soylenenler'e eklemek çağırana kalır. */
    fun siradakiUyari(
        olaylar: List<RotaOlayi>, ilerleme: Double, hizMs: Double, soylenenler: Set<String>,
    ): RotaOlayi? {
        val esik = uyariMesafesi(hizMs)
        return olaylar.firstOrNull {
            val uzak = it.bas - ilerleme
            uzak > 0 && uzak <= esik && it.anahtar !in soylenenler && soz(it) != null
        }
    }

    /** "+7 dk" gibi kısa yazı; 1 dakikadan az ise boş. */
    fun gecikmeYazi(sn: Double): String {
        if (sn < 60) return ""
        val dk = ceil(sn / 60.0).toInt()
        return if (dk < 60) "+$dk dk" else "+${dk / 60} sa ${dk % 60} dk"
    }
}
