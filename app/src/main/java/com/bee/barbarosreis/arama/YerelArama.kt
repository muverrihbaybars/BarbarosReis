package com.bee.barbarosreis.arama

import android.database.sqlite.SQLiteDatabase
import com.bee.barbarosreis.rota.Geo
import com.bee.barbarosreis.rota.Nokta
import java.io.File
import kotlin.math.floor
import kotlin.math.ln

/** Türkçe harfleri sadeleştirir: "Gümüşova İlçesi" -> "gumusova ilcesi" (arama_dizini.py ile aynı). */
object Katla {
    fun katla(s: String): String {
        val sb = StringBuilder(s.length)
        for (c0 in s) {
            val c = when (c0) {
                'I' -> 'ı'
                'İ' -> 'i'
                else -> c0.lowercaseChar()
            }
            val d = when (c) {
                'ç' -> 'c'; 'ğ' -> 'g'; 'ı' -> 'i'; 'ö' -> 'o'; 'ş' -> 's'; 'ü' -> 'u'
                'â' -> 'a'; 'î' -> 'i'; 'û' -> 'u'; 'é' -> 'e'; 'ë' -> 'e'; 'á' -> 'a'
                else -> c
            }
            sb.append(if (d.isLetterOrDigit()) d else ' ')
        }
        return sb.toString().split(' ').filter { it.isNotEmpty() }.joinToString(" ")
    }
}

/**
 * Telefon içi adres arama (arama.db, SQLite FTS4).
 * Sıralama: adın başı eşleşmesi + yerin önemi + yakınlık.
 */
class YerelArama(dosya: File) {

    private val db: SQLiteDatabase =
        SQLiteDatabase.openDatabase(dosya.absolutePath, null, SQLiteDatabase.OPEN_READONLY)

    fun kapat() = runCatching { db.close() }

    fun ara(sorgu: String, yakin: Nokta?): List<Yer> {
        val k = Katla.katla(sorgu)
        val kelimeler = k.split(' ').filter { it.isNotEmpty() }.take(6)
        if (kelimeler.isEmpty()) return emptyList()
        val eslesme = kelimeler.joinToString(" ") { "$it*" }

        class Aday(val yer: Yer, val puan: Double)
        val adaylar = ArrayList<Aday>()
        db.rawQuery(
            "SELECT y.ad, y.tur, y.mahalle, y.ilce, y.il, y.lat, y.lon, y.onem " +
                "FROM ara a JOIN yer y ON y.id = a.docid WHERE ara MATCH ? LIMIT 600",
            arrayOf(eslesme)
        ).use { c ->
            while (c.moveToNext()) {
                val ad = c.getString(0) ?: continue
                val nokta = Nokta(c.getDouble(5), c.getDouble(6))
                var puan = c.getInt(7).toDouble()
                val katAd = Katla.katla(ad)
                if (katAd == k) puan += 40
                else if (katAd.startsWith(k)) puan += 25
                else if (katAd.contains(kelimeler[0])) puan += 8
                if (yakin != null) {
                    val km = Geo.mesafe(yakin, nokta) / 1000.0
                    puan -= 9.0 * ln(1.0 + km) // 1 km: -6, 10 km: -22, 100 km: -42
                }
                adaylar.add(Aday(Yer(ad, ayrinti(c.yazi(1), c.yazi(2), c.yazi(3), c.yazi(4), ad), nokta), puan))
            }
        }
        // Aynı ad ve aynı ayrıntı bir kez görünsün
        val gorulen = HashSet<String>()
        return adaylar.sortedByDescending { it.puan }
            .filter { gorulen.add(it.yer.baslik + "|" + it.yer.ayrinti) }
            .take(8)
            .map { it.yer }
    }

    /** Haritada seçilen noktaya en yakın isimli yer (yaklaşık 1 km içinde). */
    fun tersAra(n: Nokta): Yer? {
        val hx = floor(n.lon * 100).toInt()
        val hy = floor(n.lat * 100).toInt()
        var enIyi: Yer? = null
        var enIyiPuan = Double.MAX_VALUE
        db.rawQuery(
            "SELECT ad, tur, mahalle, ilce, il, lat, lon FROM yer " +
                "WHERE hx BETWEEN ? AND ? AND hy BETWEEN ? AND ?",
            arrayOf("${hx - 1}", "${hx + 1}", "${hy - 1}", "${hy + 1}")
        ).use { c ->
            while (c.moveToNext()) {
                val p = Nokta(c.getDouble(5), c.getDouble(6))
                val m = Geo.mesafe(n, p)
                // Yerleşim adları geniş alanı temsil eder; sokak ve yerleri öne al
                val ad = c.getString(0) ?: continue
                val tur = c.yazi(1)
                val puan = if (tur in YERLESIMLER) m * 3 else m
                if (puan < enIyiPuan) {
                    enIyiPuan = puan
                    enIyi = Yer(ad, ayrinti(tur, c.yazi(2), c.yazi(3), c.yazi(4), ad), n)
                }
            }
        }
        return enIyi?.takeIf { enIyiPuan < 1500 }
    }

    private fun ayrinti(tur: String, mahalle: String, ilce: String, il: String, ad: String): String {
        val yer = listOf(mahalle, ilce, il).filter { it.isNotBlank() && it != ad }.distinct()
        return if (yer.isEmpty()) tur else "$tur · ${yer.joinToString(", ")}"
    }

    /** Boş (NULL) sütun "" olur; Kotlin'de çökme olmasın. */
    private fun android.database.Cursor.yazi(i: Int): String = getString(i) ?: ""

    companion object {
        private val YERLESIMLER = setOf("Şehir", "İlçe", "Köy", "Mahalle", "Mezra", "Mevki", "Ada")
    }
}
