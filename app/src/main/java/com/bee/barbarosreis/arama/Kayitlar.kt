package com.bee.barbarosreis.arama

import android.content.Context
import com.bee.barbarosreis.rota.Nokta
import org.json.JSONArray
import org.json.JSONObject

/**
 * Ev, İş ve son gidilen yerler. Sadece bu telefonda (SharedPreferences) saklanır.
 */
class Kayitlar(context: Context) {

    private companion object {
        const val EN_FAZLA_SON = 8
    }

    private val ayar = context.getSharedPreferences("kayitlar", Context.MODE_PRIVATE)

    var ev: Yer?
        get() = oku(ayar.getString("ev", null))
        set(v) { ayar.edit().putString("ev", v?.let { yaz(it).toString() }).apply() }

    var is_: Yer?
        get() = oku(ayar.getString("is", null))
        set(v) { ayar.edit().putString("is", v?.let { yaz(it).toString() }).apply() }

    val sonlar: List<Yer>
        get() {
            val d = ayar.getString("sonlar", null) ?: return emptyList()
            return runCatching {
                val a = JSONArray(d)
                (0 until a.length()).mapNotNull { oku(a.getJSONObject(it).toString()) }
            }.getOrDefault(emptyList())
        }

    /** Gidilen yeri listenin başına koyar; aynı yer (≈50 m) bir kez tutulur. */
    fun sonaEkle(y: Yer) {
        if (y.baslik == "Seçilen nokta") return
        val yeni = ArrayList<Yer>()
        yeni.add(y)
        sonlar.filterTo(yeni) { !ayni(it, y) }
        kaydet(yeni.take(EN_FAZLA_SON))
    }

    fun sondanSil(y: Yer) = kaydet(sonlar.filter { !ayni(it, y) })

    private fun kaydet(l: List<Yer>) {
        val a = JSONArray()
        l.forEach { a.put(yaz(it)) }
        ayar.edit().putString("sonlar", a.toString()).apply()
    }

    private fun ayni(a: Yer, b: Yer): Boolean =
        Math.abs(a.nokta.lat - b.nokta.lat) < 0.0005 && Math.abs(a.nokta.lon - b.nokta.lon) < 0.0005

    private fun yaz(y: Yer) = JSONObject()
        .put("b", y.baslik).put("a", y.ayrinti)
        .put("lat", y.nokta.lat).put("lon", y.nokta.lon)

    private fun oku(s: String?): Yer? {
        if (s == null) return null
        return runCatching {
            val o = JSONObject(s)
            Yer(o.getString("b"), o.optString("a"), Nokta(o.getDouble("lat"), o.getDouble("lon")))
        }.getOrNull()
    }
}
