package com.bee.barbarosreis.veri

import android.app.Activity
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import com.bee.barbarosreis.R
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.util.Locale
import java.util.concurrent.ExecutorService

/**
 * "Çevrimdışı harita" penceresi: durum, indir, ilerleme, kurulum.
 * kurulumOncesi: rota motoru / arama kapatılır; kurulumSonrasi: harita ve motor yeniden açılır.
 */
class VeriPenceresi(
    private val a: Activity,
    private val depo: VeriDeposu,
    private val indirici: Indirici,
    private val isci: ExecutorService,
    private val kurulumOncesi: () -> Unit,
    private val kurulumSonrasi: () -> Unit,
) {
    private val ana = Handler(Looper.getMainLooper())
    private var pencere: AlertDialog? = null
    private lateinit var metin: TextView
    private lateinit var cubuk: ProgressBar
    private var surum: Indirici.Surum? = null
    private var kuruluyor = false

    private val yoklayici = object : Runnable {
        override fun run() {
            if (pencere?.isShowing != true) return
            yokla()
            ana.postDelayed(this, 1000)
        }
    }

    fun goster() {
        val dp = { v: Int ->
            TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), a.resources.displayMetrics).toInt()
        }
        metin = TextView(a).apply {
            textSize = 15f
            setTextColor(ContextCompat.getColor(a, R.color.yazi))
            setLineSpacing(0f, 1.15f)
        }
        cubuk = ProgressBar(a, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 1000
            visibility = android.view.View.GONE
        }
        val kap = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(8), dp(24), dp(0))
            addView(metin)
            addView(cubuk, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(14) })
        }
        pencere = MaterialAlertDialogBuilder(a)
            .setTitle("Çevrimdışı harita")
            .setView(kap)
            .setPositiveButton("Kapat", null)
            .setNegativeButton("-", null)
            .setNeutralButton("Kapat", null)
            .show()
        dugme(AlertDialog.BUTTON_NEGATIVE, null) {}
        dugme(AlertDialog.BUTTON_NEUTRAL, null) {}
        dugme(AlertDialog.BUTTON_POSITIVE, "Kapat") { pencere?.dismiss() }
        metin.text = "Durum kontrol ediliyor…"
        if (indirici.suruyor()) ana.post(yoklayici) else sunucuyaSor()
    }

    private fun sunucuyaSor() {
        isci.execute {
            val s = runCatching { indirici.surumuGetir() }
            ana.post {
                if (pencere?.isShowing != true) return@post
                s.onSuccess { surum = it; teklifEt(it) }
                    .onFailure {
                        metin.text = kuruluYazi() + "\n\nSunucuya ulaşılamadı. İnternet bağlantısını kontrol et."
                    }
            }
        }
    }

    private fun kuruluYazi(): String {
        val k = depo.kuruluSurum
        return if (depo.hicYok() || k.isBlank()) "Telefonda harita verisi yok. Şu an harita, rota ve arama internetten geliyor."
        else "Telefondaki veri: ${tarih(k)} (${gb(depo.kuruluBoyut())})" +
            (if (depo.hepsiVar()) "\nHarita, rota ve arama internetsiz çalışıyor." else "\nBazı dosyalar eksik.")
    }

    private fun teklifEt(s: Indirici.Surum) {
        val (gereken, bos) = indirici.yerYeterliMi(s)
        val guncel = depo.hepsiVar() && depo.kuruluSurum == s.surum
        val sb = StringBuilder(kuruluYazi())
        sb.append("\n\nSunucudaki veri: ${tarih(s.surum)}, toplam ${gb(s.toplam)}")
        s.dosyalar.forEach { sb.append("\n  • ${ad(it.ad)}: ${gb(it.boyut)}") }
        sb.append("\nTelefondaki boş yer: ${gb(bos)}")
        val d = pencere ?: return
        if (guncel) {
            sb.append("\n\nVerin güncel.")
            metin.text = sb
            return
        }
        if (gereken > bos) {
            sb.append("\n\nYer yetmiyor: en az ${gb(gereken)} boş yer gerekli.")
            metin.text = sb
            return
        }
        sb.append("\n\nİndirme arka planda sürer; uygulamayı kapatsan da devam eder.")
        metin.text = sb
        dugme(AlertDialog.BUTTON_POSITIVE, "Wi-Fi ile indir") { basla(s, false) }
        dugme(AlertDialog.BUTTON_NEGATIVE, "Mobil veriyle") { basla(s, true) }
        dugme(AlertDialog.BUTTON_NEUTRAL, "Kapat") { d.dismiss() }
    }

    /** Düğmeyi ayarlar; yazı null ise gizler. Tıklama pencereyi kendiliğinden kapatmaz. */
    private fun dugme(hangi: Int, yazi: String?, tik: () -> Unit) {
        val b = pencere?.getButton(hangi) ?: return
        if (yazi == null) {
            b.visibility = android.view.View.GONE
            return
        }
        b.visibility = android.view.View.VISIBLE
        b.text = yazi
        b.setOnClickListener { tik() }
    }

    private fun basla(s: Indirici.Surum, mobil: Boolean) {
        runCatching { indirici.baslat(s, mobil) }
            .onFailure {
                metin.text = "İndirme başlatılamadı: ${it.message}"
                return
            }
        indiriliyorDugmeleri()
        ana.post(yoklayici)
    }

    private var dugmelerAyarli = false

    private fun indiriliyorDugmeleri() {
        val d = pencere ?: return
        dugmelerAyarli = true
        dugme(AlertDialog.BUTTON_POSITIVE, "Arka planda sürsün") { d.dismiss() }
        dugme(AlertDialog.BUTTON_NEGATIVE, "İptal et") {
            indirici.iptal()
            d.dismiss()
        }
        dugme(AlertDialog.BUTTON_NEUTRAL, null) {}
    }

    private fun yokla() {
        if (kuruluyor) return
        val du = indirici.durum() ?: return
        if (::cubuk.isInitialized) {
            cubuk.visibility = android.view.View.VISIBLE
            cubuk.progress = if (du.toplam > 0) (du.indirilen * 1000 / du.toplam).toInt() else 0
        }
        if (!dugmelerAyarli) indiriliyorDugmeleri()
        when {
            du.hata != null -> metin.text = "${du.hata}\n\nİptal edip yeniden deneyebilirsin."
            du.tamam -> kur()
            else -> {
                val yuzde = if (du.toplam > 0) du.indirilen * 100 / du.toplam else 0
                metin.text = "İndiriliyor: ${gb(du.indirilen)} / ${gb(du.toplam)} (%$yuzde)" +
                    (du.bekleme?.let { "\n$it" } ?: "") +
                    "\n\nPencereyi kapatabilirsin; indirme bildirimde görünür."
            }
        }
    }

    private fun kur() {
        kuruluyor = true
        metin.text = "İndirme bitti. Kuruluyor…"
        dugme(AlertDialog.BUTTON_NEGATIVE, null) {}
        dugme(AlertDialog.BUTTON_POSITIVE, null) {}
        pencere?.setCancelable(false)
        kurulumOncesi()
        isci.execute {
            val s = runCatching { indirici.kur { m -> ana.post { metin.text = m } } }
            ana.post {
                kuruluyor = false
                kurulumSonrasi()
                if (pencere?.isShowing == true) {
                    metin.text = s.fold(
                        { "Hazır! Harita, rota ve arama artık internetsiz çalışıyor." },
                        { "Kurulum yarım kaldı: ${it.message}" }
                    )
                    cubuk.visibility = android.view.View.GONE
                    pencere?.setCancelable(true)
                    dugme(AlertDialog.BUTTON_POSITIVE, "Tamam") { pencere?.dismiss() }
                }
            }
        }
    }

    private fun gb(b: Long): String =
        if (b >= 1L shl 30) String.format(Locale("tr", "TR"), "%.1f GB", b / (1L shl 30).toDouble())
        else String.format(Locale("tr", "TR"), "%d MB", b / (1L shl 20))

    private fun tarih(s: String): String =
        if (s.length == 8) "${s.substring(6, 8)}.${s.substring(4, 6)}.${s.substring(0, 4)}" else s

    private fun ad(d: String) = when (d) {
        "turkiye.pmtiles" -> "Türkiye haritası"
        "valhalla.tar" -> "Rota verisi"
        "arama.db" -> "Adres arama"
        "stil.zip" -> "Harita görünümü"
        else -> d
    }
}
