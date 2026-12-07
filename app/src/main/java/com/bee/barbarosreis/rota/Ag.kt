package com.bee.barbarosreis.rota

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** Sunucu 2xx dışında bir kodla cevap verdi. */
class SunucuHatasi(val kod: Int) : IOException("Sunucu hatası ($kod)")

object Ag {
    private const val KIMLIK =
        "BarbarosReis/0.2 (kisisel navigasyon; github.com/muverrihbaybars/BarbarosReis)"

    /** Arka plan iş parçacığında çağrılmalı. */
    fun getir(adres: String): String = istek(adres, null)

    /** JSON gövdeli POST isteği. Arka plan iş parçacığında çağrılmalı. */
    fun gonder(adres: String, govde: String): String = istek(adres, govde)

    /** Form (application/x-www-form-urlencoded) gövdeli POST. Arka planda çağrılmalı. */
    fun formGonder(adres: String, govde: String): String =
        istek(adres, govde, "application/x-www-form-urlencoded; charset=UTF-8")

    private fun istek(adres: String, govde: String?, tur: String = "application/json"): String {
        val c = URL(adres).openConnection() as HttpURLConnection
        c.connectTimeout = 10_000
        c.readTimeout = 20_000
        c.setRequestProperty("User-Agent", KIMLIK)
        c.setRequestProperty("Accept-Language", "tr")
        if (govde != null) {
            c.requestMethod = "POST"
            c.doOutput = true
            c.setRequestProperty("Content-Type", tur)
            c.outputStream.use { it.write(govde.toByteArray(Charsets.UTF_8)) }
        }
        try {
            val kod = c.responseCode
            val akis = if (kod in 200..299) c.inputStream else c.errorStream
            val metin = akis?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
            if (kod !in 200..299) throw SunucuHatasi(kod)
            return metin
        } finally {
            c.disconnect()
        }
    }
}
