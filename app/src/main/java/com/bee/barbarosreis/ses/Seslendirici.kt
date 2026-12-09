package com.bee.barbarosreis.ses

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import java.util.Locale

/**
 * Sesli yönlendirme. Varsayılan: kayıtlı insancıl ses (yazgı-tts-1, kadın 1; [KayitliSes]);
 * kayıtta olmayan yol adları ve tercih edilirse bütün cümleler telefonun Türkçe sesiyle.
 * Konuşurken müzik kısılır (ducking), bitince eski seviyesine döner.
 */
class Seslendirici(context: Context, private val hazir: (Boolean) -> Unit) :
    TextToSpeech.OnInitListener {

    private val ayar = context.getSharedPreferences("ayar", Context.MODE_PRIVATE)
    private val onbellekKlasoru = context.cacheDir

    private val ses = context.getSystemService(AudioManager::class.java)
    private val nitelik = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()
    private val odak = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
        .setAudioAttributes(nitelik)
        .setOnAudioFocusChangeListener { }
        .build()

    private val tts = TextToSpeech(context.applicationContext, this)
    private var calisiyor = false
    private val sentezBekleyen = java.util.concurrent.ConcurrentHashMap<String, java.util.concurrent.CountDownLatch>()
    private val kayitli = KayitliSes(context, nitelik, { metin -> sentezle(metin) }) {
        SesDuzeyi.db(duzey(SesDuzeyi.cikis(ses)))
    }
    /** Çalınmayı bekleyen cümleler; hepsi bitince müzik eski sesine döner. */
    private val bekleyenler = HashSet<String>()
    private var sayac = 0
    var sessiz = false
        set(v) {
            field = v
            if (v) { tts.stop(); kayitli.durdur() }
        }

    override fun onInit(durum: Int) {
        if (durum != TextToSpeech.SUCCESS) {
            hazir(false); return
        }
        val tr = Locale("tr", "TR")
        val r = tts.setLanguage(tr)
        if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED) {
            hazir(false); return
        }
        enIyiSesiSec()
        tts.setAudioAttributes(nitelik)
        tts.setSpeechRate(1.0f)
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {}
            override fun onDone(utteranceId: String?) = bitti(utteranceId)
            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) = bitti(utteranceId)
            override fun onStop(utteranceId: String?, interrupted: Boolean) = bitti(utteranceId)
        })
        calisiyor = true
        hazir(true)
    }

    /** Türkçe sesler içinden internetsiz çalışan, en yüksek kaliteliyi seç. */
    private fun enIyiSesiSec() {
        try {
            val sesler = tts.voices ?: return
            val secilen = sesler
                .filter { it.locale.language == "tr" }
                .filter { it.features?.contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED) != true }
                .maxWithOrNull(
                    compareBy<Voice>({ if (it.isNetworkConnectionRequired) 0 else 1 }, { it.quality })
                )
            if (secilen != null) tts.voice = secilen
        } catch (_: Exception) {
        }
    }

    @Synchronized
    private fun bitti(id: String?) {
        if (id != null && id.startsWith("sentez-")) { sentezBekleyen.remove(id)?.countDown(); return }
        bekleyenler.remove(id)
        if (bekleyenler.isEmpty()) ses.abandonAudioFocusRequest(odak)
    }

    /** Telefonun sesiyle metni WAV'a yazar (yol adları için); KayitliSes'in iş parçacığında çağrılır. */
    private fun sentezle(metin: String): java.io.File? {
        if (!calisiyor) return null
        val id = "sentez-${System.nanoTime()}"
        val f = java.io.File(onbellekKlasoru, "$id.wav")
        val l = java.util.concurrent.CountDownLatch(1)
        sentezBekleyen[id] = l
        val r = tts.synthesizeToFile(metin, null, f, id)
        if (r == TextToSpeech.ERROR) { sentezBekleyen.remove(id); return null }
        if (!l.await(4, java.util.concurrent.TimeUnit.SECONDS)) { sentezBekleyen.remove(id); f.delete(); return null }
        return f.takeIf { it.length() > 44 }
    }

    /** Kayıtlı insancıl ses mi (varsayılan), telefonun sesi mi. */
    var kayitliSes: Boolean
        get() = kayitli.hazir && ayar.getString("ses", "kayitli") == "kayitli"
        set(v) { ayar.edit().putString("ses", if (v) "kayitli" else "telefon").apply() }

    val kayitliVar: Boolean get() = kayitli.hazir

    /** Şu an sesin gittiği çıkış (hoparlör / Bluetooth / kablolu). */
    fun cikis(): SesDuzeyi.Cikis = SesDuzeyi.cikis(ses)

    /** Bu çıkış için seçilen yönlendirme ses düzeyi (SesDuzeyi.adlar sırası). */
    fun duzey(c: SesDuzeyi.Cikis): Int = ayar.getInt("duzey_" + c.name, SesDuzeyi.VARSAYILAN)

    fun duzeyYaz(c: SesDuzeyi.Cikis, d: Int) = ayar.edit().putInt("duzey_" + c.name, d).apply()

    /** Kurulu bölge yol adı paketindeki ad sayısı. */
    val yolAdiSayisi: Int get() = kayitli.paketAdet

    /** Yol adı paketi kurulunca/silinince yeniden yükler. */
    fun paketiYenile() = kayitli.yenile()

    /** acil = true ise kuyruktaki eski cümleleri silip hemen konuşur. */
    fun konus(metin: String, acil: Boolean = false) {
        if (sessiz) return
        if (kayitliSes && kayitli.uygun(metin)) {
            if (acil) tts.stop()
            kayitli.konus(metin, acil) { telefonla(metin, false) }
            return
        }
        if (acil) kayitli.durdur()
        telefonla(metin, acil)
    }

    private fun telefonla(metin: String, acil: Boolean) {
        if (!calisiyor || sessiz) return
        // Kayıtlı ses çözülemezse buraya kendi iş parçacığından da gelinir
        val id = synchronized(this) { "br-${sayac++}" }
        synchronized(this) {
            // Silinen eski cümlelerin "durdu" haberi yeni cümle çalarken müziği açmasın
            if (acil) bekleyenler.clear()
            bekleyenler.add(id)
        }
        ses.requestAudioFocus(odak)
        val p = android.os.Bundle().apply {
            putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, SesDuzeyi.ttsDuzey(duzey(cikis())))
        }
        val r = tts.speak(
            metin,
            if (acil) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD,
            p,
            id
        )
        // Konuşma başlamadıysa müzik kısık kalmasın
        if (r == TextToSpeech.ERROR) {
            com.bee.barbarosreis.HataKaydi.yaz("SES", "Konuşma başlamadı: $metin")
            bitti(id)
        }
    }

    fun kapat() {
        kayitli.kapat()
        tts.stop()
        tts.shutdown()
        ses.abandonAudioFocusRequest(odak)
    }
}
