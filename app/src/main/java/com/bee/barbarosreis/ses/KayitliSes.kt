package com.bee.barbarosreis.ses

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.os.SystemClock
import android.util.LruCache
import com.bee.barbarosreis.HataKaydi
import org.json.JSONObject
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.LinkedBlockingQueue
import kotlin.math.sqrt

/**
 * Kayıtlı insancıl ses (yazgı-tts-1, kadın 1): sabit komutlar assets/ses klasöründeki ogg dosyalarından'dan çalınır,
 * kayıtta olmayan kısımlar (yol adları) [sentez] ile telefonun sesinden alınıp araya eklenir.
 * Hepsi tek bir AudioTrack'e yazılır; böylece cümle tek parça, aynı ses düzeyinde duyulur.
 */
class KayitliSes(
    context: Context,
    private val nitelik: AudioAttributes,
    /** Telefonun sesiyle metni WAV dosyasına yazar; olmazsa null. Çağıran iş parçacığını bekletir. */
    private val sentez: (String) -> File?,
    /** Çalarken uygulanacak kazanç (dB); çıkışa göre ayrı ses düzeyi ([SesDuzeyi]). */
    private val kazancDb: () -> Double = { 0.0 },
) {
    private val c = context.applicationContext
    private val ses = c.getSystemService(AudioManager::class.java)
    private val odak = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
        .setAudioAttributes(nitelik)
        .setOnAudioFocusChangeListener { }
        .build()

    private val temel: Map<String, String> = try {
        val j = JSONObject(c.assets.open("ses/dizin.json").bufferedReader().use { it.readText() })
        val a = j.getJSONArray("parcalar")
        val m = HashMap<String, String>()
        for (i in 0 until a.length()) {
            val p = a.getJSONArray(i)
            m[p.getString(0)] = p.getString(1)
        }
        m
    } catch (e: Exception) {
        HataKaydi.yaz("SES", "Kayıtlı ses dizini açılamadı: ${e.message}")
        emptyMap()
    }

    /** Kurulu yol adı sayısı (paket yoksa 0). */
    @Volatile var paketAdet = 0
        private set

    /** Sabit komutlar + kuruluysa bölge yol adı paketi ([SesPaketi]). */
    @Volatile var parcalayici: Parcalayici = olustur()
        private set

    private fun olustur(): Parcalayici {
        val paket = if (temel.isEmpty()) emptyMap() else try {
            SesPaketi.dizin(c)
        } catch (e: Exception) {
            HataKaydi.yaz("SES", "Yol adı paketi açılamadı: ${e.message}")
            emptyMap()
        }
        paketAdet = paket.values.toSet().size
        return Parcalayici(Parcalayici.birlestir(temel, paket))
    }

    /** Yol adı paketi kurulunca ya da silinince çağrılır. */
    fun yenile() {
        Thread({
            parcalayici = olustur()
            onbellek.evictAll()
        }, "SesPaketi").start()
    }

    val hazir: Boolean get() = !parcalayici.bos

    private class Is(val metin: String, val nesil: Int, val yedek: () -> Unit)

    private val kuyruk = LinkedBlockingQueue<Is>()
    @Volatile private var nesil = 0
    private val onbellek = object : LruCache<String, ShortArray>(1_500_000) {
        override fun sizeOf(key: String, value: ShortArray) = value.size
    }
    private var iz: AudioTrack? = null

    private val isci = Thread({ calis() }, "KayitliSes").apply { isDaemon = true; start() }

    /** Bu cümle kayıtlı sesle söylenebilir mi (en az bir parça kayıtlı)? */
    fun uygun(metin: String): Boolean = hazir && parcalayici.parcala(metin).any { it is Parcalayici.Parca.Kayit }

    /** yedek: cümle hazırlanamazsa (dosya çözülemezse) telefonun sesiyle söyletmek için. */
    fun konus(metin: String, acil: Boolean, yedek: () -> Unit) {
        if (acil) durdur()
        kuyruk.add(Is(metin, nesil, yedek))
    }

    fun durdur() {
        nesil++
        kuyruk.clear()
        try { iz?.pause(); iz?.flush() } catch (_: Exception) {}
    }

    fun kapat() {
        durdur()
        isci.interrupt()
    }

    // ------------------------------------------------------------------ İşçi

    private fun calis() {
        try {
            while (true) {
                val i = kuyruk.take()
                if (i.nesil != nesil) continue
                val pcm = hazirla(i.metin)
                if (i.nesil != nesil) continue
                if (pcm == null) { i.yedek(); continue }
                ses.requestAudioFocus(odak)
                cal(SesDuzeyi.uygula(pcm, kazancDb()), i.nesil)
                if (kuyruk.isEmpty()) ses.abandonAudioFocusRequest(odak)
            }
        } catch (_: InterruptedException) {
        } finally {
            try { iz?.release() } catch (_: Exception) {}
            ses.abandonAudioFocusRequest(odak)
        }
    }

    private fun hazirla(metin: String): ShortArray? {
        val parcalar = parcalayici.parcala(metin)
        val parcaPcm = ArrayList<ShortArray>()
        val araliklar = ArrayList<Int>()
        for (p in parcalar) {
            val pcm = when (p) {
                is Parcalayici.Parca.Kayit -> kayit(p.dosya) ?: return null
                is Parcalayici.Parca.Metin -> sentez(p.metin)?.let { wavOku(it) }?.let { esitle(it) }
                    ?: run { HataKaydi.yaz("SES", "Telefon sesiyle okunamadı: ${p.metin}"); null }
            } ?: continue
            parcaPcm.add(pcm)
            // Parçalar arası doğal duraklama: cümle sonunda uzun, cümle içinde kısa
            araliklar.add(if (p.noktaIle) ORAN * 30 / 100 else ORAN * 9 / 100)
        }
        if (parcaPcm.isEmpty()) return null
        var toplam = 0
        parcaPcm.forEachIndexed { k, a -> toplam += a.size + if (k < parcaPcm.size - 1) araliklar[k] else 0 }
        val cikti = ShortArray(toplam + ORAN / 10)
        var y = 0
        parcaPcm.forEachIndexed { k, a ->
            System.arraycopy(a, 0, cikti, y, a.size)
            y += a.size + if (k < parcaPcm.size - 1) araliklar[k] else 0
        }
        return cikti
    }

    private fun cal(pcm: ShortArray, n: Int) {
        val t = iz ?: AudioTrack.Builder()
            .setAudioAttributes(nitelik)
            .setAudioFormat(
                AudioFormat.Builder().setSampleRate(ORAN)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build()
            )
            .setBufferSizeInBytes(maxOf(AudioTrack.getMinBufferSize(ORAN, AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT), ORAN / 5 * 2))
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build().also { iz = it }
        val bas = t.playbackHeadPosition
        t.play()
        var k = 0
        while (k < pcm.size) {
            if (n != nesil) return
            val w = t.write(pcm, k, minOf(2048, pcm.size - k))
            if (w <= 0) break
            k += w
        }
        // Çalınıp bitene kadar bekle (odak erken bırakılırsa müzik ses sürerken açılır)
        val bitis = SystemClock.elapsedRealtime() + pcm.size * 1000L / ORAN + 1500
        while (n == nesil && SystemClock.elapsedRealtime() < bitis &&
            (t.playbackHeadPosition - bas) < pcm.size) {
            Thread.sleep(20)
        }
        if (n == nesil && kuyruk.isEmpty()) t.pause()
    }

    // ------------------------------------------------------------------ Ses dosyaları

    private fun kayit(dosya: String): ShortArray? {
        onbellek.get(dosya)?.let { return it }
        return try {
            if (dosya.startsWith(SesPaketi.ONEK)) {
                val f = java.io.File(SesPaketi.klasor(c), dosya.removePrefix(SesPaketi.ONEK))
                val ex = MediaExtractor()
                try {
                    ex.setDataSource(f.absolutePath)
                    coz(ex)
                } finally {
                    ex.release()
                }
            } else c.assets.openFd("ses/$dosya").use { fd ->
                val ex = MediaExtractor()
                try {
                    ex.setDataSource(fd.fileDescriptor, fd.startOffset, fd.length)
                    coz(ex)
                } finally {
                    ex.release()
                }
            }?.also { onbellek.put(dosya, it) }
        } catch (e: Exception) {
            HataKaydi.yaz("SES", "Kayıt açılamadı: $dosya (${e.message})")
            null
        }
    }

    /** Ogg Opus -> 24 kHz tek kanal PCM. */
    private fun coz(ex: MediaExtractor): ShortArray? {
        if (ex.trackCount == 0) return null
        ex.selectTrack(0)
        val bicim = ex.getTrackFormat(0)
        val mime = bicim.getString(MediaFormat.KEY_MIME) ?: return null
        val kod = MediaCodec.createDecoderByType(mime)
        val cikis = ArrayList<Short>(48000)
        var oran = bicim.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        var kanal = bicim.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        try {
            kod.configure(bicim, null, null, 0)
            kod.start()
            val bilgi = MediaCodec.BufferInfo()
            var girdiBitti = false
            var bitti = false
            val sinir = SystemClock.elapsedRealtime() + 3000
            while (!bitti && SystemClock.elapsedRealtime() < sinir) {
                if (!girdiBitti) {
                    val gi = kod.dequeueInputBuffer(5000)
                    if (gi >= 0) {
                        val buf = kod.getInputBuffer(gi)!!
                        val n = ex.readSampleData(buf, 0)
                        if (n < 0) {
                            kod.queueInputBuffer(gi, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            girdiBitti = true
                        } else {
                            kod.queueInputBuffer(gi, 0, n, ex.sampleTime, 0)
                            ex.advance()
                        }
                    }
                }
                val ci = kod.dequeueOutputBuffer(bilgi, 5000)
                if (ci == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val f = kod.outputFormat
                    oran = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    kanal = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                } else if (ci >= 0) {
                    val ob = kod.getOutputBuffer(ci)!!.order(ByteOrder.LITTLE_ENDIAN)
                    ob.position(bilgi.offset); ob.limit(bilgi.offset + bilgi.size)
                    val sb = ob.asShortBuffer()
                    while (sb.remaining() >= kanal) {
                        var t = 0
                        repeat(kanal) { t += sb.get() }
                        cikis.add((t / kanal).toShort())
                    }
                    kod.releaseOutputBuffer(ci, false)
                    if (bilgi.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) bitti = true
                }
            }
        } finally {
            try { kod.stop() } catch (_: Exception) {}
            kod.release()
        }
        if (cikis.isEmpty()) return null
        return yenidenOrnekle(cikis.toShortArray(), oran)
    }

    /** Telefon sesinin yazdığı WAV (PCM 16) -> 24 kHz. */
    private fun wavOku(f: File): ShortArray? = try {
        val b = RandomAccessFile(f, "r").use { r -> ByteArray(r.length().toInt()).also { r.readFully(it) } }
        val bb = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN)
        var p = 12
        var oran = 22050
        var kanal = 1
        var veri: ShortArray? = null
        while (p + 8 <= b.size) {
            val ad = String(b, p, 4, Charsets.US_ASCII)
            val boy = bb.getInt(p + 4)
            if (ad == "fmt ") {
                kanal = bb.getShort(p + 10).toInt()
                oran = bb.getInt(p + 12)
            } else if (ad == "data") {
                val n = minOf(boy, b.size - p - 8) / 2 / kanal
                veri = ShortArray(n) { i ->
                    var t = 0
                    for (k in 0 until kanal) t += bb.getShort(p + 8 + (i * kanal + k) * 2)
                    (t / kanal).toShort()
                }
                break
            }
            p += 8 + boy + (boy and 1)
        }
        veri?.takeIf { it.isNotEmpty() }?.let { kirp(yenidenOrnekle(it, oran)) }
    } catch (e: Exception) {
        null
    } finally {
        f.delete()
    }

    private fun yenidenOrnekle(x: ShortArray, oran: Int): ShortArray {
        if (oran == ORAN) return x
        val adim = oran.toDouble() / ORAN
        val n = (x.size / adim).toInt()
        // 48 -> 24 kHz'de ikili ortalama (basit alçak geçiren), diğerlerinde doğrusal ara değer
        return ShortArray(n) { i ->
            val s = i * adim
            val a = s.toInt()
            if (adim >= 2.0) {
                var t = 0; var m = 0
                for (k in a until minOf(x.size, a + adim.toInt())) { t += x[k]; m++ }
                (t / maxOf(1, m)).toShort()
            } else {
                val f = s - a
                val v0 = x[minOf(a, x.size - 1)]
                val v1 = x[minOf(a + 1, x.size - 1)]
                (v0 + (v1 - v0) * f).toInt().toShort()
            }
        }
    }

    /** Baştaki ve sondaki sessizliği kırpar. */
    private fun kirp(x: ShortArray): ShortArray {
        val esik = 400
        var a = 0
        while (a < x.size && kotlin.math.abs(x[a].toInt()) < esik) a++
        var b = x.size - 1
        while (b > a && kotlin.math.abs(x[b].toInt()) < esik) b--
        if (a >= b) return x
        val bas = maxOf(0, a - ORAN / 50)
        val son = minOf(x.size, b + ORAN / 25)
        return x.copyOfRange(bas, son)
    }

    /** Telefon sesini kayıtların düzeyine (-19 dBFS) getirir. */
    private fun esitle(x: ShortArray): ShortArray {
        var t = 0.0; var n = 0
        for (v in x) if (kotlin.math.abs(v.toInt()) > 300) { t += v.toDouble() * v; n++ }
        if (n == 0) return x
        val rms = sqrt(t / n)
        var k = 3670.0 / rms
        val tepe = x.maxOf { kotlin.math.abs(it.toInt()) }.coerceAtLeast(1)
        k = minOf(k, 29000.0 / tepe)
        return ShortArray(x.size) { (x[it] * k).toInt().coerceIn(-32768, 32767).toShort() }
    }

    companion object {
        const val ORAN = 24000
    }
}
