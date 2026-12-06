package com.bee.barbarosreis.rota

import android.content.Context
import com.valhalla.valhalla.Valhalla
import com.valhalla.valhalla.config.ValhallaConfigFactory
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Telefon içi rota motoru (Valhalla). İnternet gerektirmez.
 * Cevabı OSRM biçiminde ister; böylece yönlendirme kodu internetteki OSRM ile aynı kalır.
 * Motor ilk kullanımda açılır (birkaç saniye sürebilir), sonra tekrar kullanılır.
 */
class ValhallaMotoru(private val context: Context, private val tar: File) : RotaMotoru {

    private var valhalla: Valhalla? = null

    @Synchronized
    private fun motor(): Valhalla =
        valhalla ?: Valhalla(context, ValhallaConfigFactory.usingTileExtract(tar.absolutePath))
            .also { valhalla = it }

    /** Arka planda önceden açmak için (ilk rota beklemesin). */
    fun isit() {
        runCatching { motor() }
    }

    @Synchronized
    fun kapat() {
        runCatching { valhalla?.close() }
        valhalla = null
    }

    override fun hesapla(bas: Nokta, hedef: Nokta, yon: Float?): Rota {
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
        val cevap = synchronized(this) { motor().routeRaw(istek.toString()) }
        return OsrmCozucu.coz(cevap)
    }
}

/**
 * Önce telefon içi motor; o yoksa ya da bulamazsa internetteki OSRM.
 * sonKaynak ekranda "çevrimdışı / internet" bilgisini göstermek için.
 */
class KarmaMotor(
    private val yerel: () -> ValhallaMotoru?,
    private val internet: RotaMotoru = OsrmMotoru(),
) : RotaMotoru {

    @Volatile var sonKaynak: String = ""
        private set

    override fun hesapla(bas: Nokta, hedef: Nokta, yon: Float?): Rota {
        val v = yerel()
        if (v != null) {
            val ilk = runCatching { v.hesapla(bas, hedef, yon) }
            ilk.getOrNull()?.let { sonKaynak = "telefon"; return it }
            // Telefon içi motor bulamadıysa (ör. Türkiye dışı) internete düş
            val ikinci = runCatching { internet.hesapla(bas, hedef, yon) }
            ikinci.getOrNull()?.let { sonKaynak = "internet"; return it }
            throw ilk.exceptionOrNull() ?: IllegalStateException("Rota bulunamadı")
        }
        return internet.hesapla(bas, hedef, yon).also { sonKaynak = "internet" }
    }
}
