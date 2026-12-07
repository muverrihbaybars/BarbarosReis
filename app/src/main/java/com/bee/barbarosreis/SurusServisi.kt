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

/**
 * Sürüş sırasında çalışan ön plan hizmeti. Ekran kapalıyken ya da başka uygulamaya
 * geçilince Android konum güncellemelerini kısmasın, sesli yönlendirme sürsün diye.
 * Bildirimde sıradaki manevra görünür; dokununca uygulama açılır.
 */
class SurusServisi : Service() {

    companion object {
        private const val KANAL = "surus"
        private const val NO = 7
        private const val BITIR = "com.bee.barbarosreis.BITIR"

        @Volatile var calisiyor = false
            private set

        fun baslat(c: Context, baslik: String, metin: String) {
            val i = Intent(c, SurusServisi::class.java)
                .putExtra("baslik", baslik).putExtra("metin", metin)
            runCatching { ContextCompat.startForegroundService(c, i) }
        }

        /** Hizmet çalışıyorsa bildirimi yeniler. */
        fun guncelle(c: Context, baslik: String, metin: String) {
            if (!calisiyor) return
            val nm = c.getSystemService(NotificationManager::class.java) ?: return
            runCatching { nm.notify(NO, bildirim(c, baslik, metin)) }
        }

        fun durdur(c: Context) {
            runCatching { c.stopService(Intent(c, SurusServisi::class.java)) }
        }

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
            val bitir = PendingIntent.getActivity(
                c, 1,
                Intent(c, MainActivity::class.java).setAction(BITIR)
                    .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            return NotificationCompat.Builder(c, KANAL)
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
                .build()
        }

        fun bitirIstegiMi(i: Intent?) = i?.action == BITIR
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val b = bildirim(
            this,
            intent?.getStringExtra("baslik") ?: "Barbaros Reis",
            intent?.getStringExtra("metin") ?: "Yolculuk sürüyor"
        )
        val tur = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)
            ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION else 0
        val s = runCatching { ServiceCompat.startForeground(this, NO, b, tur) }
        if (s.isFailure) {
            stopSelf()
            return START_NOT_STICKY
        }
        calisiyor = true
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        calisiyor = false
        super.onDestroy()
    }
}
