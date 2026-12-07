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
 * Geçici ses: telefonun Türkçe yapay sesi (2. aşama).
 * Konuşurken müzik kısılır (ducking), bitince eski seviyesine döner.
 * 3. aşamada sabit komutlar kayıtlı insancıl seslerle değişecek.
 */
class Seslendirici(context: Context, private val hazir: (Boolean) -> Unit) :
    TextToSpeech.OnInitListener {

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
    /** Çalınmayı bekleyen cümleler; hepsi bitince müzik eski sesine döner. */
    private val bekleyenler = HashSet<String>()
    private var sayac = 0
    var sessiz = false
        set(v) {
            field = v
            if (v) tts.stop()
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
        bekleyenler.remove(id)
        if (bekleyenler.isEmpty()) ses.abandonAudioFocusRequest(odak)
    }

    /** acil = true ise kuyruktaki eski cümleleri silip hemen konuşur. */
    fun konus(metin: String, acil: Boolean = false) {
        if (!calisiyor || sessiz) return
        val id = "br-${sayac++}"
        synchronized(this) {
            // Silinen eski cümlelerin "durdu" haberi yeni cümle çalarken müziği açmasın
            if (acil) bekleyenler.clear()
            bekleyenler.add(id)
        }
        ses.requestAudioFocus(odak)
        val r = tts.speak(
            metin,
            if (acil) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD,
            null,
            id
        )
        // Konuşma başlamadıysa müzik kısık kalmasın
        if (r == TextToSpeech.ERROR) {
            com.bee.barbarosreis.HataKaydi.yaz("SES", "Konuşma başlamadı: $metin")
            bitti(id)
        }
    }

    fun kapat() {
        tts.stop()
        tts.shutdown()
        ses.abandonAudioFocusRequest(odak)
    }
}
