package com.bee.barbarosreis.harita

import android.content.Context
import com.bee.barbarosreis.rota.Ag
import com.bee.barbarosreis.rota.Nokta
import com.bee.barbarosreis.rota.SunucuHatasi
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.Locale

/**
 * Haritadaki hatayı OpenStreetMap'e "not" olarak bildirir.
 * Not hesap istemez; OSM gönüllüleri inceleyip haritayı düzeltir, düzeltme sonraki
 * aylık veri güncellemesiyle (her ayın 3'ü) uygulamaya gelir.
 * İnternet yoksa bildirim telefonda bekletilir, bağlantı gelince gönderilir.
 */
class HataBildirimi(context: Context) {

    companion object {
        const val ADRES = "https://api.openstreetmap.org/api/0.6/notes.json"
        private const val EN_FAZLA_GECMIS = 20

        /** Seçenekler: ekranda görünen ad → notta yazacak açıklama. */
        val TURLER: List<Pair<String, String>> = listOf(
            "Yol eksik (haritada yok)" to "Burada haritada olmayan bir yol var.",
            "Yol yok ya da kapalı (haritada var)" to "Haritada görünen yol burada yok ya da kalıcı olarak kapalı.",
            "Tek yön / dönüş yasağı yanlış" to "Tek yön ya da dönüş yasağı bilgisi yanlış.",
            "Hız sınırı yanlış ya da eksik" to "Hız sınırı bilgisi yanlış ya da eksik.",
            "Yol ya da yer adı yanlış" to "Yol ya da yer adı yanlış.",
            "Adres / yer bulunamıyor" to "Bu yer ya da adres haritada bulunamıyor.",
            "Diğer" to "Haritada hata var.",
        )

        /** Notun metni. Saf işlev; birim denemesi var. */
        fun metin(tur: Int, aciklama: String, surum: String): String {
            val bas = TURLER.getOrNull(tur)?.second ?: TURLER.last().second
            val ek = aciklama.trim()
            return buildString {
                append(bas)
                if (ek.isNotEmpty()) append("\n\n").append(ek)
                append("\n\n(Barbaros Reis navigasyon uygulamasından gönderildi, sürüm ")
                append(surum).append(". #BarbarosReis)")
            }
        }

        /** OSM not isteğinin form gövdesi. */
        fun govde(n: Nokta, metin: String): String {
            fun k(s: String) = URLEncoder.encode(s, "UTF-8")
            val lat = String.format(Locale.US, "%.6f", n.lat)
            val lon = String.format(Locale.US, "%.6f", n.lon)
            return "lat=$lat&lon=$lon&text=${k(metin)}"
        }

        /** Sunucu cevabından not numarası (GeoJSON: properties.id). */
        fun notNumarasi(cevap: String): Long =
            JSONObject(cevap).getJSONObject("properties").getLong("id")

        fun notAdresi(id: Long) = "https://www.openstreetmap.org/note/$id"
    }

    class Gonderilen(val id: Long, val baslik: String, val zaman: Long)

    private val ayar = context.getSharedPreferences("hata_bildirimi", Context.MODE_PRIVATE)

    /** Gönderilemeyip bekleyen bildirim sayısı. */
    val bekleyenSayisi: Int get() = bekleyenler().length()

    val gonderilenler: List<Gonderilen>
        get() = runCatching {
            val a = JSONArray(ayar.getString("gonderilen", "[]"))
            (0 until a.length()).map {
                val o = a.getJSONObject(it)
                Gonderilen(o.getLong("id"), o.optString("baslik"), o.optLong("zaman"))
            }
        }.getOrDefault(emptyList())

    /**
     * Bildirimi gönderir; olmazsa bekletir. Arka plan iş parçacığında çağrılmalı.
     * Dönüş: not numarası (gönderildiyse) ya da null (bekletildi).
     */
    @Synchronized
    fun gonder(n: Nokta, baslik: String, metin: String): Long? {
        val id = runCatching { tekGonder(n, baslik, metin) }
            .onFailure { com.bee.barbarosreis.HataKaydi.yaz("OSM", "Harita bildirimi gönderilemedi", it) }
            .getOrNull()
        if (id == null) {
            val a = bekleyenler()
            a.put(JSONObject().put("lat", n.lat).put("lon", n.lon)
                .put("baslik", baslik).put("metin", metin).put("zaman", System.currentTimeMillis()))
            ayar.edit().putString("bekleyen", a.toString()).apply()
        }
        return id
    }

    /** Bekleyenleri göndermeyi dener; gönderilen sayısını döndürür. Arka planda çağrılmalı. */
    @Synchronized
    fun bekleyenleriGonder(): Int {
        val a = bekleyenler()
        if (a.length() == 0) return 0
        val kalan = JSONArray()
        var giden = 0
        for (i in 0 until a.length()) {
            val o = a.getJSONObject(i)
            val n = Nokta(o.getDouble("lat"), o.getDouble("lon"))
            val s = runCatching { tekGonder(n, o.optString("baslik"), o.getString("metin")) }
            val e = s.exceptionOrNull()
            // Sunucu kalıcı olarak reddettiyse (ör. 400, 403) sonsuza dek denenmesin
            val kalici = e is SunucuHatasi && e.kod in 400..499 && e.kod != 408 && e.kod != 429
            if (s.isSuccess) giden++ else if (!kalici) kalan.put(o)
        }
        ayar.edit().putString("bekleyen", kalan.toString()).apply()
        return giden
    }

    private fun tekGonder(n: Nokta, baslik: String, metin: String): Long {
        val id = notNumarasi(Ag.formGonder(ADRES, govde(n, metin)))
        val a = runCatching { JSONArray(ayar.getString("gonderilen", "[]")) }.getOrDefault(JSONArray())
        val yeni = JSONArray()
        yeni.put(JSONObject().put("id", id).put("baslik", baslik).put("zaman", System.currentTimeMillis()))
        for (i in 0 until minOf(a.length(), EN_FAZLA_GECMIS - 1)) yeni.put(a.get(i))
        ayar.edit().putString("gonderilen", yeni.toString()).apply()
        return id
    }

    private fun bekleyenler(): JSONArray =
        runCatching { JSONArray(ayar.getString("bekleyen", "[]")) }.getOrDefault(JSONArray())
}
