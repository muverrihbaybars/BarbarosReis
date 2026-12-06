package com.bee.barbarosreis.veri

import android.content.Context
import java.io.File

/**
 * Telefon içi harita verisinin yeri ve durumu.
 *
 *   turkiye.pmtiles  harita çizimi
 *   valhalla.tar     rota motoru
 *   arama.db         adres arama
 *   stil/            gündüz/gece stili, yazı tipleri, semboller
 *
 * Hepsi uygulamanın kendi klasöründe durur (izin gerekmez, uygulama silinince silinir).
 */
class VeriDeposu(private val context: Context) {

    val klasor: File = (context.getExternalFilesDir("veri") ?: File(context.filesDir, "veri"))
        .apply { mkdirs() }

    val harita get() = File(klasor, "turkiye.pmtiles")
    val rota get() = File(klasor, "valhalla.tar")
    val arama get() = File(klasor, "arama.db")
    val stil get() = File(klasor, "stil")

    private val ayar get() = context.getSharedPreferences("veri", Context.MODE_PRIVATE)

    fun haritaVar() = harita.length() > 0 && File(stil, "gunduz.json").exists()
    fun rotaVar() = rota.length() > 0
    fun aramaVar() = arama.length() > 0
    fun hepsiVar() = haritaVar() && rotaVar() && aramaVar()
    fun hicYok() = !haritaVar() && !rotaVar() && !aramaVar()

    /** Kurulu verinin tarihi (ör. 20261207), yoksa boş. */
    var kuruluSurum: String
        get() = ayar.getString("surum", "") ?: ""
        set(v) { ayar.edit().putString("surum", v).apply() }

    /** Kurulu dosyaların toplam boyutu (bayt). */
    fun kuruluBoyut(): Long =
        listOf(harita, rota, arama).sumOf { it.length() } +
            (stil.walkTopDown().filter { it.isFile }.sumOf { it.length() })

    /**
     * Çevrimdışı harita stili (JSON). Yer tutucular gerçek dosya yollarıyla değiştirilir.
     * Veri yoksa null; o zaman internetteki stil kullanılır.
     */
    fun stilJson(gece: Boolean): String? {
        if (!haritaVar()) return null
        val f = File(stil, if (gece) "gece.json" else "gunduz.json")
            .takeIf { it.exists() } ?: File(stil, "gunduz.json")
        return f.readText()
            .replace("{{HARITA}}", harita.absolutePath)
            .replace("{{STIL}}", stil.absolutePath)
    }
}
