package com.bee.barbarosreis

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.bee.barbarosreis.nav.Komutlar
import com.bee.barbarosreis.nav.Yonlendirici
import com.bee.barbarosreis.nav.YolculukKaydi
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Sürüş sırasında çalışan ön plan hizmeti. Ekran kapalıyken ya da başka uygulamaya
 * geçilince Android konum güncellemelerini kısmasın, sesli yönlendirme sürsün diye.
 * Bildirimde sıradaki manevra görünür; dokununca uygulama açılır.
 *
 * v0.10: Uygulamanın ekranı sürüşte kapanırsa (son uygulamalardan kaydırma, HyperOS)
 * yönlendirmeyi hizmet devralır ([ArkaPlanSurusu]); ekran açılınca geri verir.
 * Telefon uygulamayı tümden öldürüp hizmeti yeniden başlatırsa, kayıtlı hedefe yeni
 * rota alıp yönlendirmeye kendiliğinden devam eder.
 */
class SurusServisi : Service() {

    companion object {
        private const val KANAL = "surus"
        private const val NO = 7
        private const val BITIR = "com.bee.barbarosreis.BITIR"
        private const val DEVRAL = "com.bee.barbarosreis.DEVRAL"
        private const val SES = "com.bee.barbarosreis.SES"

        @Volatile var calisiyor = false
            private set

        /** Ekran kapalıyken yönlendirmeyi yürüten (yoksa null). */
        @Volatile var arkaPlan: ArkaPlanSurusu? = null
            private set

        /** Bildirimden "Bitir"e basılınca ekran açıksa ona haber verilir. */
        @Volatile var bitirDinleyici: (() -> Unit)? = null

        private var sonBaslik = "Barbaros Reis"
        private var sonMetin = "Yolculuk sürüyor"

        fun baslat(c: Context, baslik: String, metin: String) {
            val i = Intent(c, SurusServisi::class.java)
                .putExtra("baslik", baslik).putExtra("metin", metin)
            runCatching { ContextCompat.startForegroundService(c, i) }
        }

        /** Ekran kapanıyor: yönlendirmeyi hizmet sürdürsün. */
        fun devral(c: Context) {
            if (!calisiyor || SurusOrtak.hedef == null) return
            runCatching { c.startService(Intent(c, SurusServisi::class.java).setAction(DEVRAL)) }
                .onFailure { HataKaydi.yaz("YOLCULUK", "Hizmet yönlendirmeyi devralamadı", it) }
        }

        /** Ekran geri geldi: arka plandaki yönlendirmeyi bırak, rotayı ekrana ver. */
        fun geriAl(): ArkaPlanSurusu? {
            val a = arkaPlan ?: return null
            arkaPlan = null
            a.kapat()
            HataKaydi.yaz("YOLCULUK", "Ekran açıldı; yönlendirme ekrana geri alındı")
            return a
        }

        /** Hizmet çalışıyorsa bildirimi yeniler. */
        fun guncelle(c: Context, baslik: String, metin: String) {
            sonBaslik = baslik; sonMetin = metin
            if (!calisiyor) return
            val nm = c.getSystemService(NotificationManager::class.java) ?: return
            runCatching { nm.notify(NO, bildirim(c, baslik, metin)) }
        }

        fun durdur(c: Context) {
            runCatching { c.stopService(Intent(c, SurusServisi::class.java)) }
        }

        /** Bildirim başlığı, metni ve "değişti mi" anahtarı (varış saati dakikada bir oynamasın diye hariç). */
        fun bildirimYazisi(d: Yonlendirici.Durum, gecikme: Double): Triple<String, String, String> {
            val baslik = listOf(d.mesafe, d.komut).filter { it.isNotBlank() }.joinToString(" · ")
            val metin = buildString {
                if (d.hizSiniri > 0) append("Sınır ").append(d.hizSiniri).append(if (d.asim) " ⚠ · " else " · ")
                if (d.yolAdi.isNotBlank()) append(d.yolAdi).append(" · ")
                if (d.kalanMesafe > 0) append("kalan ").append(Komutlar.mesafeYazi(d.kalanMesafe))
                    .append(" · varış ").append(varisSaati(d.kalanSure + gecikme))
            }
            return Triple("${d.ok} $baslik".trim(), metin, baslik + metin.substringBefore(" · varış"))
        }

        fun varisSaati(sn: Double): String =
            SimpleDateFormat("HH:mm", Locale("tr", "TR"))
                .format(Date(System.currentTimeMillis() + (sn * 1000).toLong()))

        private fun bildirim(c: Context, baslik: String, metin: String): Notification {
            val nm = c.getSystemService(NotificationManager::class.java)
            if (nm?.getNotificationChannel(KANAL) == null) {
                nm?.createNotificationChannel(
                    NotificationChannel(KANAL, "Sürüş", NotificationManager.IMPORTANCE_LOW).apply {
                        description = "Yolculuk sırasında sıradaki dönüş"
                        setShowBadge(false)
                    }
                )
            }
            val ac = PendingIntent.getActivity(
                c, 0,
                Intent(c, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            // "Bitir" uygulamayı açmadan hizmete gider
            val bitir = PendingIntent.getService(
                c, 1, Intent(c, SurusServisi::class.java).setAction(BITIR),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            val b = NotificationCompat.Builder(c, KANAL)
                .setSmallIcon(R.drawable.ic_konum)
                .setContentTitle(baslik)
                .setContentText(metin)
                .setColor(0xFFE0A458.toInt())
                .setContentIntent(ac)
                .addAction(0, "Bitir", bitir)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setSilent(true)
                .setCategory(NotificationCompat.CATEGORY_NAVIGATION)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            // Ekran kapalıyken (arka plan yönlendirmesi) sesi bildirimden aç/kapat
            arkaPlan?.let { a ->
                val ses = PendingIntent.getService(
                    c, 2, Intent(c, SurusServisi::class.java).setAction(SES),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                )
                b.addAction(0, if (a.sessiz) "Sesi aç" else "Sessiz", ses)
            }
            return b.build()
        }

        fun bitirIstegiMi(i: Intent?) = i?.action == BITIR
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            BITIR -> { bitir(); return START_NOT_STICKY }
            DEVRAL -> { arkaPlanaGec(); return START_STICKY }
            SES -> {
                arkaPlan?.let { it.sessiz = !it.sessiz; SurusOrtak.sessiz = it.sessiz }
                guncelle(this, sonBaslik, sonMetin)
                return START_STICKY
            }
        }
        if (intent == null) {
            // Telefon uygulamayı öldürüp hizmeti yeniden başlattı: kayıtlı yolculuğa dön
            if (!onPlana(sonBaslik, "Yolculuk sürüyor")) return START_NOT_STICKY
            val y = YolculukKaydi(this).yarimKalan()
            if (y == null) { stopSelf(); return START_NOT_STICKY }
            HataKaydi.kur(this)
            SurusOrtak.hedef = y
            SurusOrtak.rota = null
            guncelle(this, y.baslik, "Yolculuk sürüyor · rota alınıyor")
            arkaPlanaGec()
            return START_STICKY
        }
        sonBaslik = intent.getStringExtra("baslik") ?: "Barbaros Reis"
        sonMetin = intent.getStringExtra("metin") ?: "Yolculuk sürüyor"
        if (!onPlana(sonBaslik, sonMetin)) return START_NOT_STICKY
        // Yeniden başlarsa yolculuğa dönebilsin (sadece sürüş sürerken)
        return START_STICKY
    }

    private fun onPlana(baslik: String, metin: String): Boolean {
        val b = bildirim(this, baslik, metin)
        val tur = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)
            ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION else 0
        val s = runCatching { ServiceCompat.startForeground(this, NO, b, tur) }
        if (s.isFailure) {
            HataKaydi.yaz("YOLCULUK", "Ön plan hizmeti başlatılamadı", s.exceptionOrNull())
            stopSelf()
            return false
        }
        calisiyor = true
        return true
    }

    private fun arkaPlanaGec() {
        if (arkaPlan != null) return
        val h = SurusOrtak.hedef ?: run { stopSelf(); return }
        val a = ArkaPlanSurusu(this, h, SurusOrtak.rota, SurusOrtak.kacin, SurusOrtak.sessiz) {
            arkaPlan?.kapat(); arkaPlan = null
            stopSelf()
        }
        arkaPlan = a
        a.basla()
        if (arkaPlan === a) guncelle(this, sonBaslik, sonMetin) // "Sessiz" düğmesi görünsün
    }

    private fun bitir() {
        YolculukKaydi(this).sil()
        val dinleyici = bitirDinleyici
        if (arkaPlan == null && dinleyici != null) {
            // Ekran açık ve sürüşü o yürütüyor: o bitirsin (hizmeti de o durdurur)
            dinleyici()
        } else {
            // Yönlendirme arka planda (ekran açılmış olsa bile henüz devralmadıysa) burada biter
            arkaPlan?.kapat()
            arkaPlan = null
            SurusOrtak.temizle()
            stopSelf()
        }
    }

    /** Son uygulamalardan kaydırıldı: ekran kapanmadan önce devral. */
    override fun onTaskRemoved(rootIntent: Intent?) {
        if (arkaPlan == null && SurusOrtak.hedef != null && YolculukKaydi(this).yarimKalan() != null) {
            HataKaydi.yaz("YOLCULUK", "Uygulama son uygulamalardan kapatıldı")
            arkaPlanaGec()
        }
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        arkaPlan?.kapat()
        arkaPlan = null
        calisiyor = false
        super.onDestroy()
    }
}
