package com.bee.barbarosreis.ses

import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.tanh

/**
 * Yönlendirme sesinin düzeyi, çıkışa göre ayrı: telefon hoparlörü, Bluetooth (araç), kablolu.
 * Araçta müzik açıkken komut daha yüksek, evde denerken daha kısık istenebilir.
 *
 * Kayıtlı seste kazanç PCM'e uygulanır (yükseltmede yumuşak sınırlayıcıyla, cızırtı olmaz).
 * Telefonun sesinde (TTS) yalnızca kısma yapılabilir; yükseltme orada Normal gibi duyulur.
 */
object SesDuzeyi {

    enum class Cikis(val ad: String) {
        HOPARLOR("Telefon hoparlörü"),
        BLUETOOTH("Bluetooth / araç"),
        KABLOLU("Kablolu / AUX"),
    }

    val adlar = arrayOf("Kısık", "Normal", "Yüksek", "Çok yüksek")
    private val desibel = doubleArrayOf(-6.0, 0.0, 4.0, 8.0)
    const val VARSAYILAN = 1

    fun db(duzey: Int): Double = desibel[duzey.coerceIn(desibel.indices)]

    /** Telefonun sesi (TTS) için 0..1 ses düzeyi. */
    fun ttsDuzey(duzey: Int): Float = 10.0.pow(minOf(0.0, db(duzey)) / 20.0).toFloat()

    /** Şu an sesin gideceği çıkış (Bluetooth bağlıysa o, kablo takılıysa o, yoksa hoparlör). */
    fun cikis(am: AudioManager): Cikis {
        val tipler = try {
            am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).map { it.type }.toSet()
        } catch (_: Exception) {
            emptySet()
        }
        val bt = mutableSetOf(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLUETOOTH_SCO)
        if (Build.VERSION.SDK_INT >= 31) {
            bt.add(AudioDeviceInfo.TYPE_BLE_HEADSET)
            bt.add(AudioDeviceInfo.TYPE_BLE_SPEAKER)
        }
        if (tipler.any { it in bt }) return Cikis.BLUETOOTH
        val kablo = setOf(
            AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
            AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_AUX_LINE, AudioDeviceInfo.TYPE_LINE_ANALOG,
        )
        if (tipler.any { it in kablo }) return Cikis.KABLOLU
        return Cikis.HOPARLOR
    }

    /**
     * PCM'e kazanç uygular. Yükseltmede tepe 0,7'yi geçen örnekler tanh ile yumuşatılır,
     * hiçbir örnek taşmaz. 0 dB'de dizinin kendisi döner.
     */
    fun uygula(x: ShortArray, kazancDb: Double): ShortArray {
        if (kazancDb == 0.0) return x
        val k = 10.0.pow(kazancDb / 20.0)
        val diz = 0.7
        return ShortArray(x.size) { i ->
            var y = x[i] / 32768.0 * k
            if (kazancDb > 0 && abs(y) > diz) {
                val fazla = abs(y) - diz
                y = Math.signum(y) * (diz + (1 - diz) * tanh(fazla / (1 - diz)))
            }
            (y * 32767.0).toInt().coerceIn(-32767, 32767).toShort()
        }
    }
}
