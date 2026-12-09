package com.bee.barbarosreis.veri

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.os.StatFs
import com.bee.barbarosreis.rota.Ag
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipInputStream

/**
 * Harita verisini GitHub'daki "harita" sürümünden indirir ve kurar.
 *
 * İndirmeyi Android'in kendi indirme yöneticisi yapar: uygulama kapansa da sürer,
 * bağlantı koparsa kaldığı yerden devam eder, bildirimde ilerleme görünür.
 * Büyük dosyalar parça parça gelir (GitHub sınırı 2 GB), kurulumda birleştirilir.
 */
class Indirici(private val context: Context, private val depo: VeriDeposu) {

    companion object {
        const val SURUM_ADRESI =
            "https://github.com/muverrihbaybars/BarbarosReis/releases/download/harita/surum.json"
        private const val PAY = 300L * 1024 * 1024 // kurulum için fazladan boş yer
    }

    class Parca(val url: String, val boyut: Long) {
        val ad: String get() = url.substringAfterLast('/')
    }
    class Dosya(val ad: String, val boyut: Long, val parcalar: List<Parca>)
    class Surum(val surum: String, val dosyalar: List<Dosya>) {
        val toplam: Long get() = dosyalar.sumOf { it.boyut }
    }

    class Durum(
        val indirilen: Long,
        val toplam: Long,
        val tamam: Boolean,
        val hata: String?,
        val bekleme: String?,
    )

    private val dm = context.getSystemService(DownloadManager::class.java)
    private val ayar get() = context.getSharedPreferences("indirme", Context.MODE_PRIVATE)
    private val indirmeKlasoru: File
        get() = (context.getExternalFilesDir("indirme") ?: File(context.filesDir, "indirme"))
            .apply { mkdirs() }

    /** Arka planda: sunucudaki güncel veri bilgisini getirir. */
    fun surumuGetir(): Surum {
        val j = JSONObject(Ag.getir(SURUM_ADRESI + "?t=" + System.currentTimeMillis()))
        val dosyalar = ArrayList<Dosya>()
        val d = j.getJSONArray("dosyalar")
        for (i in 0 until d.length()) {
            val o = d.getJSONObject(i)
            val p = o.getJSONArray("parcalar")
            val parcalar = (0 until p.length()).map {
                val x = p.getJSONObject(it)
                Parca(x.getString("url"), x.getLong("boyut"))
            }
            dosyalar.add(Dosya(o.getString("ad"), o.getLong("boyut"), parcalar))
        }
        return Surum(j.getString("surum"), dosyalar)
    }

    /** Gereken boş yer (bayt) ve telefondaki boş yer. */
    fun yerYeterliMi(s: Surum): Pair<Long, Long> {
        val enBuyukParcali = s.dosyalar.filter { it.parcalar.size > 1 }.maxOfOrNull { it.boyut } ?: 0L
        // Kurulu eski veri yeni gelenle değişeceği için onun yeri de sayılır
        val gereken = s.toplam + enBuyukParcali + PAY - depo.kuruluBoyut()
        val bos = StatFs(depo.klasor.absolutePath).availableBytes
        return gereken to bos
    }

    fun suruyor(): Boolean = ayar.getString("idler", null) != null

    fun bekleyenSurum(): String = ayar.getString("surum", "") ?: ""

    fun baslat(s: Surum, mobilVeri: Boolean) {
        iptal()
        indirmeKlasoru.listFiles()?.forEach { it.deleteRecursively() }
        val idler = JSONArray()
        val dosyalar = JSONArray()
        for (d in s.dosyalar) {
            val parcaAdlari = JSONArray()
            for (p in d.parcalar) {
                val istek = DownloadManager.Request(Uri.parse(p.url))
                    .setTitle("Barbaros Reis harita verisi")
                    .setDescription(aciklama(d.ad))
                    .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE)
                    .setDestinationInExternalFilesDir(context, "indirme", p.ad)
                    .setAllowedOverMetered(mobilVeri)
                    .setAllowedOverRoaming(false)
                idler.put(dm.enqueue(istek))
                parcaAdlari.put(p.ad)
            }
            dosyalar.put(JSONObject().put("ad", d.ad).put("parcalar", parcaAdlari))
        }
        ayar.edit()
            .putString("idler", idler.toString())
            .putString("dosyalar", dosyalar.toString())
            .putString("surum", s.surum)
            .putLong("toplam", s.toplam)
            .apply()
    }

    fun iptal() {
        idler().forEach { runCatching { dm.remove(it) } }
        ayar.edit().clear().apply()
    }

    private fun idler(): List<Long> {
        val j = ayar.getString("idler", null) ?: return emptyList()
        val a = JSONArray(j)
        return (0 until a.length()).map { a.getLong(it) }
    }

    fun durum(): Durum? {
        val idler = idler()
        if (idler.isEmpty()) return null
        var indirilen = 0L
        var toplam = 0L
        var tamamSayisi = 0
        var hata: String? = null
        var bekleme: String? = null
        var bulunan = 0
        dm.query(DownloadManager.Query().setFilterById(*idler.toLongArray()))?.use { c ->
            bulunan = c.count
            val iDurum = c.getColumnIndex(DownloadManager.COLUMN_STATUS)
            val iInen = c.getColumnIndex(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)
            val iToplam = c.getColumnIndex(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)
            val iNeden = c.getColumnIndex(DownloadManager.COLUMN_REASON)
            while (c.moveToNext()) {
                indirilen += c.getLong(iInen).coerceAtLeast(0)
                toplam += c.getLong(iToplam).coerceAtLeast(0)
                when (c.getInt(iDurum)) {
                    DownloadManager.STATUS_SUCCESSFUL -> tamamSayisi++
                    DownloadManager.STATUS_FAILED -> hata = "İndirme başarısız (kod ${c.getInt(iNeden)})"
                    DownloadManager.STATUS_PAUSED -> bekleme = when (c.getInt(iNeden)) {
                        DownloadManager.PAUSED_QUEUED_FOR_WIFI -> "Wi-Fi bekleniyor"
                        DownloadManager.PAUSED_WAITING_FOR_NETWORK -> "İnternet bekleniyor"
                        DownloadManager.PAUSED_WAITING_TO_RETRY -> "Bağlantı koptu, tekrar denenecek"
                        else -> "Bekliyor"
                    }
                }
            }
        }
        // İndirme bildirimden ya da "İndirilenler"den silindiyse sonsuza dek "İndiriliyor" kalmasın
        if (bulunan < idler.size && hata == null) hata = "İndirme yarıda silinmiş"
        val beklenen = ayar.getLong("toplam", 0L)
        return Durum(
            indirilen = indirilen,
            toplam = maxOf(toplam, beklenen),
            tamam = tamamSayisi == idler.size,
            hata = hata,
            bekleme = bekleme,
        )
    }

    /**
     * Arka planda: inen parçaları birleştirip yerine koyar.
     * Çağırmadan önce rota motoru ve arama veritabanı kapatılmalı.
     */
    fun kur(ilerleme: (String) -> Unit) {
        val dosyalar = JSONArray(ayar.getString("dosyalar", "[]"))
        val surum = ayar.getString("surum", "") ?: ""
        val kaynak = indirmeKlasoru
        for (i in 0 until dosyalar.length()) {
            val o = dosyalar.getJSONObject(i)
            val ad = o.getString("ad")
            val pa = o.getJSONArray("parcalar")
            val parcalar = (0 until pa.length()).map { File(kaynak, pa.getString(it)) }
            parcalar.forEach { require(it.exists()) { "Eksik parça: ${it.name}" } }
            ilerleme("Kuruluyor: ${aciklama(ad)}")

            if (ad == "stil.zip") {
                val zip = birlestir(parcalar, File(kaynak, "stil.zip.tam"))
                val yeni = File(depo.klasor, "stil.yeni").apply { deleteRecursively(); mkdirs() }
                ac(zip, yeni)
                zip.delete()
                depo.stil.deleteRecursively()
                check(yeni.renameTo(depo.stil)) { "Stil yerine konamadı" }
            } else {
                val hedef = File(depo.klasor, ad)
                val yeni = File(depo.klasor, "$ad.yeni")
                yeni.delete()
                if (parcalar.size == 1) {
                    check(parcalar[0].renameTo(yeni) || kopyala(parcalar[0], yeni)) { "$ad taşınamadı" }
                } else {
                    birlestir(parcalar, yeni)
                }
                hedef.delete()
                check(yeni.renameTo(hedef)) { "$ad yerine konamadı" }
            }
            parcalar.forEach { it.delete() }
        }
        depo.kuruluSurum = surum
        idler().forEach { runCatching { dm.remove(it) } }
        ayar.edit().clear().apply()
        kaynak.listFiles()?.forEach { it.deleteRecursively() }
    }

    private fun birlestir(parcalar: List<File>, hedef: File): File {
        if (parcalar.size == 1) return parcalar[0]
        FileOutputStream(hedef).use { cikis ->
            parcalar.forEach { p ->
                p.inputStream().use { it.copyTo(cikis, 1 shl 20) }
                p.delete() // yer açmak için hemen sil
            }
        }
        return hedef
    }

    private fun kopyala(a: File, b: File): Boolean = runCatching {
        a.inputStream().use { i -> FileOutputStream(b).use { i.copyTo(it, 1 shl 20) } }
        a.delete()
        true
    }.getOrDefault(false)

    private fun ac(zip: File, hedef: File) {
        val kok = hedef.canonicalPath + File.separator
        ZipInputStream(zip.inputStream().buffered()).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                val f = File(hedef, e.name)
                require(f.canonicalPath.startsWith(kok)) { "Geçersiz dosya adı" }
                if (e.isDirectory) f.mkdirs()
                else {
                    f.parentFile?.mkdirs()
                    FileOutputStream(f).use { z.copyTo(it) }
                }
            }
        }
    }

    private fun aciklama(ad: String) = when (ad) {
        "turkiye.pmtiles" -> "Türkiye haritası"
        "valhalla.tar" -> "Rota verisi"
        "arama.db" -> "Adres arama"
        "stil.zip" -> "Harita görünümü"
        else -> ad
    }
}
