package com.bee.barbarosreis.rota

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

object Ag {
    private const val KIMLIK =
        "BarbarosReis/0.2 (kisisel navigasyon; github.com/muverrihbaybars/BarbarosReis)"

    /** Arka plan iş parçacığında çağrılmalı. */
    fun getir(adres: String): String {
        val c = URL(adres).openConnection() as HttpURLConnection
        c.connectTimeout = 10_000
        c.readTimeout = 20_000
        c.setRequestProperty("User-Agent", KIMLIK)
        c.setRequestProperty("Accept-Language", "tr")
        try {
            val kod = c.responseCode
            val akis = if (kod in 200..299) c.inputStream else c.errorStream
            val metin = akis?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
            if (kod !in 200..299) throw IOException("Sunucu hatası ($kod)")
            return metin
        } finally {
            c.disconnect()
        }
    }
}
