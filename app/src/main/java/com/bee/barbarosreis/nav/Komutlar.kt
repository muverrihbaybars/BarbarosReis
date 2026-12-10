package com.bee.barbarosreis.nav

import com.bee.barbarosreis.rota.Adim
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.roundToInt

/** Manevraları doğal Türkçe cümlelere çevirir. */
object Komutlar {

    private val tr = Locale("tr", "TR")

    private fun sag(y: String) = y == "right" || y == "slight right" || y == "sharp right"
    private fun sol(y: String) = y == "left" || y == "slight left" || y == "sharp left"

    /** Bu manevra için söylenecek eylem; null ise sessiz geçilir. */
    fun eylem(a: Adim): String? {
        val y = a.yon
        return when (a.tur) {
            "depart", "new name", "notification", "exit roundabout", "exit rotary" -> null
            "arrive" -> when {
                sag(y) -> "Hedefiniz sağda."
                sol(y) -> "Hedefiniz solda."
                else -> "Hedefinize ulaştınız."
            }
            "roundabout", "rotary" -> {
                val c = a.cikis
                if (c != null && c in 1..9) "Dönel kavşaktan ${sira(c)} çıkışı alın."
                else "Dönel kavşağa girin."
            }
            "fork" -> when {
                sag(y) -> "Yol ayrımında sağdan devam edin."
                sol(y) -> "Yol ayrımında soldan devam edin."
                else -> null
            }
            "merge" -> "Ana yola katılın."
            "on ramp" -> when {
                sag(y) -> "Sağdaki bağlantı yoluna girin."
                sol(y) -> "Soldaki bağlantı yoluna girin."
                else -> "Bağlantı yoluna girin."
            }
            "off ramp" -> when {
                sol(y) -> "Soldaki çıkıştan ayrılın."
                sag(y) -> "Sağdaki çıkıştan ayrılın."
                else -> "Çıkıştan ayrılın."
            }
            "end of road" -> when {
                sag(y) -> "Yolun sonunda sağa dönün."
                sol(y) -> "Yolun sonunda sola dönün."
                else -> null
            }
            "continue" -> when (y) {
                "uturn" -> "U dönüşü yapın."
                "slight right" -> "Hafif sağdan devam edin."
                "slight left" -> "Hafif soldan devam edin."
                "right", "sharp right", "left", "sharp left" -> donus(y)
                else -> null
            }
            else -> donus(y) // turn, roundabout turn
        }
    }

    private fun donus(y: String): String? = when (y) {
        "right" -> "Sağa dönün."
        "left" -> "Sola dönün."
        "slight right" -> "Hafif sağa dönün."
        "slight left" -> "Hafif sola dönün."
        "sharp right" -> "Keskin sağa dönün."
        "sharp left" -> "Keskin sola dönün."
        "uturn" -> "U dönüşü yapın."
        else -> null
    }

    private fun sira(n: Int) = when (n) {
        1 -> "birinci"; 2 -> "ikinci"; 3 -> "üçüncü"; 4 -> "dördüncü"; 5 -> "beşinci"
        6 -> "altıncı"; 7 -> "yedinci"; 8 -> "sekizinci"; else -> "dokuzuncu"
    }

    /** Ekrandaki ok işareti. */
    fun ok(a: Adim): String = when {
        a.tur == "arrive" -> "⚑"
        a.tur == "roundabout" || a.tur == "rotary" -> "⟳"
        else -> when (a.yon) {
            "uturn" -> "↶"
            "slight right" -> "↗"
            "right" -> "↱"
            "sharp right" -> "↘"
            "slight left" -> "↖"
            "left" -> "↰"
            "sharp left" -> "↙"
            else -> "↑"
        }
    }

    /** "Sağa dönün." -> "sağa dönün." (U dönüşü büyük kalır) */
    fun kucukBas(s: String): String =
        if (s.startsWith("U ")) s else s.replaceFirstChar { it.lowercase(tr) }

    /** Konuşma için yuvarlanmış mesafe: "200 metre", "bir buçuk kilometre". */
    fun mesafeSoz(d: Double): String = when {
        d < 100 -> "${((d / 10).roundToInt() * 10).coerceAtLeast(10)} metre"
        d < 950 -> "${(d / 50).roundToInt() * 50} metre"
        d < 9750 -> {
            val yarim = (d / 500).roundToInt()
            val tam = yarim / 2
            if (yarim % 2 == 0) "$tam kilometre" else "$tam buçuk kilometre"
        }
        d < 59500 -> "${(d / 1000).roundToInt()} kilometre"
        d < 97500 -> "${(d / 5000).roundToInt() * 5} kilometre"   // kayıtlı seste 60-95 km beşer
        else -> "${(d / 10000).roundToInt() * 10} kilometre"      // 100 km üstü onar
    }

    /** Ekran için mesafe: "350 m", "1,4 km". */
    fun mesafeYazi(d: Double): String {
        val m = ((d / 10).roundToInt() * 10).coerceAtLeast(0)
        return when {
            m < 1000 -> "$m m" // 995 m "1000 m" değil "1,0 km" yazılsın
            d < 9950 -> String.format(tr, "%.1f km", d / 1000)
            else -> "${(d / 1000).roundToInt()} km"
        }
    }

    fun sureSoz(sn: Double): String {
        var dk = ceil(sn / 60.0).toInt().coerceAtLeast(1)
        // Bir saatten uzunda beş dakikaya, altı saatten uzunda yarım saate yuvarla (kayıtlı ses)
        if (dk >= 60) dk = if (dk < 360) ((dk + 2) / 5) * 5 else ((dk + 15) / 30) * 30
        return if (dk < 60) "$dk dakika"
        else if (dk % 60 == 0) "${dk / 60} saat"
        else "${dk / 60} saat ${dk % 60} dakika"
    }

    fun sureYazi(sn: Double): String {
        val dk = ceil(sn / 60.0).toInt().coerceAtLeast(1)
        return if (dk < 60) "$dk dk" else if (dk % 60 == 0) "${dk / 60} sa" else "${dk / 60} sa ${dk % 60} dk"
    }

    private fun sayi(n: Int) = when (n) { 2 -> "iki"; 3 -> "üç"; 4 -> "dört"; else -> n.toString() }

    /**
     * Uygun şeritler bir kenarda toplanmışsa: "Sağ şeridi kullanın." / "Soldaki iki şeridi kullanın."
     * Ortadaysa ya da dağınıksa söylenmez (sadece ekranda görünür).
     */
    fun seritSoz(seritler: List<com.bee.barbarosreis.rota.Serit>): String? {
        val t = seritler.size
        val uygun = seritler.indices.filter { seritler[it].uygun }
        val m = uygun.size
        if (t < 2 || m == 0 || m == t) return null
        val bitisik = uygun.last() - uygun.first() + 1 == m
        if (!bitisik) return null
        return when {
            uygun.first() == 0 -> if (m == 1) "Sol şeridi kullanın." else "Soldaki ${sayi(m)} şeridi kullanın."
            uygun.last() == t - 1 -> if (m == 1) "Sağ şeridi kullanın." else "Sağdaki ${sayi(m)} şeridi kullanın."
            t == 3 && m == 1 -> "Orta şeridi kullanın."
            else -> null
        }
    }

    /** Şerit oku: uygun şeritte rotanın gideceği yön, değilse şeridin ilk oku. */
    fun seritOku(s: com.bee.barbarosreis.rota.Serit): String {
        val y = if (s.uygun && s.gecerliOk != null) s.gecerliOk else s.oklar.firstOrNull() ?: "straight"
        return when (y) {
            "uturn" -> "↶"
            "sharp left" -> "↙"
            "left" -> "↰"
            "slight left" -> "↖"
            "slight right" -> "↗"
            "right" -> "↱"
            "sharp right" -> "↘"
            else -> "↑"
        }
    }
}
