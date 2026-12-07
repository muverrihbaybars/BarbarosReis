package com.bee.barbarosreis.nav

import android.content.Context
import com.bee.barbarosreis.arama.Yer
import com.bee.barbarosreis.rota.Nokta

/**
 * Sürmekte olan yolculuğun hedefi. Telefon (HyperOS) uygulamayı arka planda öldürürse
 * ya da ekran yeniden kurulursa açılışta "Yolculuğa devam et?" diye sorabilmek için.
 * Sadece bu telefonda saklanır; yolculuk bitince silinir.
 */
class YolculukKaydi(context: Context) {

    companion object {
        /** Son konumdan bu kadar süre sonra eski yolculuk sorulmaz. */
        const val GECERLILIK_MS = 3 * 60 * 60 * 1000L
        private const val DOKUNMA_ARALIK = 30_000L
    }

    private val ayar = context.getSharedPreferences("yolculuk", Context.MODE_PRIVATE)
    private var sonDokunma = 0L

    fun kaydet(y: Yer) {
        sonDokunma = System.currentTimeMillis()
        ayar.edit()
            .putString("b", y.baslik).putString("a", y.ayrinti)
            .putString("lat", y.nokta.lat.toString()).putString("lon", y.nokta.lon.toString())
            .putLong("zaman", sonDokunma)
            .apply()
    }

    /** Yolculuk sürüyor: zamanı arada bir yeniler (her konumda yazmaz). */
    fun dokun() {
        val simdi = System.currentTimeMillis()
        if (simdi - sonDokunma < DOKUNMA_ARALIK) return
        if (!ayar.contains("b")) return
        sonDokunma = simdi
        ayar.edit().putLong("zaman", simdi).apply()
    }

    fun sil() {
        ayar.edit().clear().apply()
    }

    /** Yarım kalmış, hâlâ geçerli yolculuğun hedefi; yoksa null. */
    fun yarimKalan(): Yer? {
        val b = ayar.getString("b", null) ?: return null
        val zaman = ayar.getLong("zaman", 0L)
        if (System.currentTimeMillis() - zaman > GECERLILIK_MS) { sil(); return null }
        val lat = ayar.getString("lat", null)?.toDoubleOrNull() ?: return null
        val lon = ayar.getString("lon", null)?.toDoubleOrNull() ?: return null
        return Yer(b, ayar.getString("a", "") ?: "", Nokta(lat, lon))
    }
}
