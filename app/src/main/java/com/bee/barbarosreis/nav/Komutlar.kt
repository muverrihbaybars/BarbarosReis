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
        else -> "${(d / 1000).roundToInt()} kilometre"
    }

    /** Ekran için mesafe: "350 m", "1,4 km". */
    fun mesafeYazi(d: Double): String = when {
        d < 1000 -> "${((d / 10).roundToInt() * 10).coerceAtLeast(0)} m"
        d < 10000 -> String.format(tr, "%.1f km", d / 1000)
        else -> "${(d / 1000).roundToInt()} km"
    }

    fun sureSoz(sn: Double): String {
        val dk = ceil(sn / 60.0).toInt().coerceAtLeast(1)
        return if (dk < 60) "$dk dakika"
        else if (dk % 60 == 0) "${dk / 60} saat"
        else "${dk / 60} saat ${dk % 60} dakika"
    }

    fun sureYazi(sn: Double): String {
        val dk = ceil(sn / 60.0).toInt().coerceAtLeast(1)
        return if (dk < 60) "$dk dk" else "${dk / 60} sa ${dk % 60} dk"
    }
}
