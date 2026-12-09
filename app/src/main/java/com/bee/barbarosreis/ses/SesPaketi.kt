package com.bee.barbarosreis.ses

import android.content.Context
import com.bee.barbarosreis.rota.Ag
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.ZipInputStream

/**
 * Bölge yol adı ses paketi (Düzce–Sakarya–Bolu, yazgı kadın 1).
 *
 * GitHub'daki "ses-paketi" sürümünden yol-adlari.zip indirilir ve uygulamanın kendi
 * klasörüne açılır: dizin.json (ad -> dosya) + yNNNNN.ogg. Kuruluysa [KayitliSes] bu adları
 * telefonun sesi yerine kayıttan okur; pakette olmayan adlar yine telefonun sesiyle söylenir.
 */
class SesPaketi(context: Context) {

    companion object {
        const val BILGI_ADRESI =
            "https://github.com/muverrihbaybars/BarbarosReis/releases/download/ses-paketi/yol-adlari.json"
        /** Dizindeki dosya adlarına eklenen önek: KayitliSes dosyayı assets yerine klasörden açar. */
        const val ONEK = "paket/"

        fun klasor(c: Context) = File(c.applicationContext.filesDir, "ses-paketi")

        /** Kurulu paketin anahtar -> "paket/yNNNNN.ogg" eşlemesi (önem sırasıyla); kurulu değilse boş. */
        fun dizin(c: Context): Map<String, String> {
            val f = File(klasor(c), "dizin.json")
            if (!f.exists()) return emptyMap()
            val a = JSONObject(f.readText()).getJSONArray("parcalar")
            val m = LinkedHashMap<String, String>(a.length() * 2)
            for (i in 0 until a.length()) {
                val p = a.getJSONArray(i)
                m[p.getString(0)] = ONEK + p.getString(1)
            }
            return m
        }
    }

    class Bilgi(val surum: String, val adet: Int, val boyut: Long, val bolge: String, val url: String)

    class Iptal : IOException("İptal edildi")

    private val c = context.applicationContext
    private val ayar get() = c.getSharedPreferences("ses-paketi", Context.MODE_PRIVATE)
    val klasor: File get() = klasor(c)

    val kurulu: Boolean get() = File(klasor, "dizin.json").exists()
    val kuruluSurum: String get() = ayar.getString("surum", "") ?: ""
    val kuruluAdet: Int get() = ayar.getInt("adet", 0)
    val kuruluBolge: String get() = ayar.getString("bolge", "") ?: ""

    fun boyut(): Long = klasor.walkTopDown().filter { it.isFile }.sumOf { it.length() }

    /** Arka planda çağrılmalı. */
    fun bilgiGetir(): Bilgi {
        val j = JSONObject(Ag.getir(BILGI_ADRESI + "?t=" + System.currentTimeMillis()))
        return Bilgi(j.getString("surum"), j.getInt("adet"), j.getLong("boyut"),
            j.optString("bolge", "Düzce, Sakarya, Bolu"), j.getString("url"))
    }

    /**
     * Arka planda çağrılmalı: indirir, geçici klasöre açar, sonra eskisinin yerine koyar.
     * Yarıda kalırsa kurulu paket bozulmaz.
     */
    fun indirKur(b: Bilgi, ilerleme: (Long, Long) -> Unit, iptal: () -> Boolean) {
        val zip = File(c.cacheDir, "yol-adlari.zip")
        try {
            indir(b.url, zip, b.boyut, ilerleme, iptal)
            val yeni = File(c.filesDir, "ses-paketi.yeni").apply { deleteRecursively(); mkdirs() }
            ZipInputStream(zip.inputStream().buffered()).use { z ->
                while (true) {
                    val e = z.nextEntry ?: break
                    if (iptal()) throw Iptal()
                    val ad = e.name.substringAfterLast('/')
                    if (e.isDirectory || ad.isEmpty() || ad.startsWith(".")) continue
                    if (!(ad.endsWith(".ogg") || ad == "dizin.json")) continue
                    File(yeni, ad).outputStream().use { z.copyTo(it) }
                }
            }
            if (!File(yeni, "dizin.json").exists()) throw IOException("Pakette dizin yok")
            val eski = File(c.filesDir, "ses-paketi.eski").apply { deleteRecursively() }
            if (klasor.exists() && !klasor.renameTo(eski)) klasor.deleteRecursively()
            if (!yeni.renameTo(klasor)) throw IOException("Paket yerine konamadı")
            eski.deleteRecursively()
            ayar.edit().putString("surum", b.surum).putInt("adet", b.adet).putString("bolge", b.bolge).apply()
        } finally {
            zip.delete()
            File(c.filesDir, "ses-paketi.yeni").deleteRecursively()
        }
    }

    fun sil() {
        klasor.deleteRecursively()
        ayar.edit().clear().apply()
    }

    private fun indir(adres: String, hedef: File, beklenen: Long, ilerleme: (Long, Long) -> Unit, iptal: () -> Boolean) {
        var url = URL(adres)
        var bag: HttpURLConnection
        var yonlendirme = 0
        while (true) {
            bag = url.openConnection() as HttpURLConnection
            bag.connectTimeout = 15_000
            bag.readTimeout = 30_000
            bag.instanceFollowRedirects = false
            bag.setRequestProperty("User-Agent", "BarbarosReis (kisisel navigasyon)")
            val kod = bag.responseCode
            if (kod in 300..399 && yonlendirme < 5) {
                val yer = bag.getHeaderField("Location") ?: throw IOException("Yönlendirme adresi yok")
                bag.disconnect()
                url = URL(url, yer)
                yonlendirme++
                continue
            }
            if (kod !in 200..299) { bag.disconnect(); throw IOException("Sunucu hatası ($kod)") }
            break
        }
        val toplam = bag.contentLengthLong.takeIf { it > 0 } ?: beklenen
        try {
            bag.inputStream.use { g ->
                hedef.outputStream().use { o ->
                    val tampon = ByteArray(64 * 1024)
                    var n = 0L
                    var son = 0L
                    while (true) {
                        if (iptal()) throw Iptal()
                        val r = g.read(tampon)
                        if (r < 0) break
                        o.write(tampon, 0, r)
                        n += r
                        if (n - son > 256 * 1024) { son = n; ilerleme(n, toplam) }
                    }
                    ilerleme(n, toplam)
                    if (toplam > 0 && n < toplam) throw IOException("İndirme yarıda kaldı")
                }
            }
        } finally {
            bag.disconnect()
        }
    }
}
