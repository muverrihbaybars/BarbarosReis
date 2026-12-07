package com.bee.barbarosreis.rota

import android.content.Context
import com.valhalla.valhalla.Valhalla
import com.valhalla.valhalla.config.ValhallaConfigFactory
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

    override fun hesapla(bas: Nokta, hedef: Nokta, yon: Float?, kacin: List<Nokta>): Rota {
        val istek = ValhallaIstegi.olustur(bas, hedef, yon, kacin)
        val cevap = synchronized(this) { motor().routeRaw(istek) }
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
    private val internetKacinan: RotaMotoru = InternetValhalla(),
) : RotaMotoru {

    @Volatile var sonKaynak: String = ""
        private set

    override fun hesapla(bas: Nokta, hedef: Nokta, yon: Float?, kacin: List<Nokta>): Rota {
        val v = yerel()
        if (v != null) {
            val ilk = runCatching { v.hesapla(bas, hedef, yon, kacin) }
            ilk.getOrNull()?.let { sonKaynak = "telefon"; return it }
            // Telefon içi motor bulamadıysa (ör. Türkiye dışı) internete düş
            val ikinci = runCatching { internetHesapla(bas, hedef, yon, kacin) }
            ikinci.getOrNull()?.let { sonKaynak = "internet"; return it }
            throw ilk.exceptionOrNull() ?: IllegalStateException("Rota bulunamadı")
        }
        return internetHesapla(bas, hedef, yon, kacin).also { sonKaynak = "internet" }
    }

    /** Kaçınılacak yer varsa internetteki Valhalla; o olmazsa düz OSRM. */
    private fun internetHesapla(bas: Nokta, hedef: Nokta, yon: Float?, kacin: List<Nokta>): Rota {
        if (kacin.isNotEmpty()) {
            runCatching { internetKacinan.hesapla(bas, hedef, yon, kacin) }.getOrNull()?.let { return it }
        }
        return internet.hesapla(bas, hedef, yon, kacin)
    }
}
