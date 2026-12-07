package com.bee.barbarosreis

import android.content.Context
import android.os.Build
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Telefon içi hata günlüğü. Çökmeler ve önemli hatalar uygulamanın kendi klasöründeki
 * hata.log dosyasına yazılır; ⋮ → "Hata kaydı" ile görülür, kopyalanır, paylaşılır.
 * Konum yazılmaz. Dosya 256 KB'ı geçince eski yarısı silinir.
 */
object HataKaydi {

    private const val EN_FAZLA = 256 * 1024
    @Volatile private var dosya: File? = null
    private var surum = ""

    fun kur(c: Context) {
        if (dosya != null) return
        dosya = File(c.filesDir, "hata.log")
        surum = runCatching {
            c.packageManager.getPackageInfo(c.packageName, 0).versionName ?: ""
        }.getOrDefault("")
        val eski = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            yaz("ÇÖKME", "iş parçacığı: ${t.name}", e)
            eski?.uncaughtException(t, e)
        }
    }

    @Synchronized
    fun yaz(etiket: String, mesaj: String, e: Throwable? = null) {
        val f = dosya ?: return
        runCatching {
            val zaman = SimpleDateFormat("dd.MM HH:mm:ss", Locale("tr", "TR")).format(Date())
            val satir = buildString {
                append(zaman).append(" [").append(etiket).append("] ").append(mesaj).append('\n')
                if (e != null) {
                    val sw = StringWriter()
                    e.printStackTrace(PrintWriter(sw))
                    // Çok uzun yığınlar kısaltılır
                    append(sw.toString().lines().take(40).joinToString("\n")).append('\n')
                }
            }
            f.appendText(satir)
            if (f.length() > EN_FAZLA) {
                val metin = f.readText()
                f.writeText(metin.substring(metin.length / 2).substringAfter('\n'))
            }
        }
    }

    /** Görüntülenecek ve paylaşılacak metin: üstte sürüm ve telefon bilgisi. */
    @Synchronized
    fun oku(): String {
        val ust = "Barbaros Reis $surum · ${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE}\n\n"
        val f = dosya
        val govde = if (f != null && f.exists()) runCatching { f.readText() }.getOrDefault("") else ""
        return ust + govde.ifBlank { "Kayıtlı hata yok." }
    }

    val bos: Boolean
        get() = dosya?.let { !it.exists() || it.length() == 0L } ?: true

    @Synchronized
    fun temizle() {
        runCatching { dosya?.delete() }
    }
}
