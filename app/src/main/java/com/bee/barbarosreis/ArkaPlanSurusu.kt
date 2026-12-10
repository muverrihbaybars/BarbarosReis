package com.bee.barbarosreis

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import com.bee.barbarosreis.arama.Yer
import com.bee.barbarosreis.nav.Konum
import com.bee.barbarosreis.nav.Yonlendirici
import com.bee.barbarosreis.nav.YolculukKaydi
import com.bee.barbarosreis.rota.KarmaMotor
import com.bee.barbarosreis.rota.Nokta
import com.bee.barbarosreis.rota.Rota
import com.bee.barbarosreis.rota.ValhallaMotoru
import com.bee.barbarosreis.ses.Seslendirici
import com.bee.barbarosreis.veri.VeriDeposu
import java.util.concurrent.Executors

/**
 * Sürmekte olan yolculuğun ekrandan bağımsız özeti. Ekran her rota değişiminde yazar;
 * ekran kapanırsa hizmet yönlendirmeyi buradan devralır.
 */
object SurusOrtak {
    @Volatile var rota: Rota? = null
    @Volatile var hedef: Yer? = null
    @Volatile var kacin: List<Nokta> = emptyList()
    @Volatile var sessiz = false

    fun temizle() {
        rota = null; hedef = null; kacin = emptyList()
    }
}

/**
 * Ekransız yönlendirme: uygulamanın ekranı (Activity) sürüş sırasında kapanırsa
 * (son uygulamalardan kaydırma, HyperOS'un ekranı öldürmesi) hizmet bunu çalıştırır.
 * Kendi GPS'i, sesi ve yeniden hesabı vardır; bildirim yenilenmeye devam eder.
 * Ekran geri açılınca rota ekrana geri verilir.
 *
 * Bilerek yapılmayanlar (ekran açılınca geri gelir): harita, tünel tahmini, trafik yenileme.
 */
class ArkaPlanSurusu(
    private val c: Context,
    hedef: Yer,
    rota: Rota?,
    private val kacin: List<Nokta>,
    ilkSessiz: Boolean,
    /** Varışta ya da hedef olmadan bitince hizmeti kapatmak için. */
    private val bitti: () -> Unit,
) : Yonlendirici.Dinleyici, LocationListener {

    var hedef: Yer = hedef
        private set
    var rota: Rota? = rota
        private set

    private val ana = Handler(Looper.getMainLooper())
    private val isci = Executors.newSingleThreadExecutor()
    private val yonlendirici = Yonlendirici(this)
    private val kayit = YolculukKaydi(c)
    private val depo = VeriDeposu(c)
    @Volatile private var valhalla: ValhallaMotoru? = null
    private val motor = KarmaMotor({ valhalla })
    private var seslendirici: Seslendirici? = null
    private var hesaplaniyor = false
    private var sonDeneme = -15_000L
    private var sonKonum: Location? = null
    private var kapandi = false
    private var sonBildirim = ""
    private val lm = c.getSystemService(LocationManager::class.java)

    fun basla() {
        HataKaydi.yaz("YOLCULUK", if (rota != null) "Ekran kapandı; yönlendirme arka planda sürüyor"
            else "Yolculuk arka planda yeniden başlatıldı (rota bekleniyor)")
        val s = Seslendirici(c) { tamam ->
            if (!tamam) HataKaydi.yaz("SES", "Arka planda Türkçe ses açılamadı")
        }
        s.sessiz = sessizDurum
        seslendirici = s
        rota?.let { yonlendirici.baslat(it, ilk = false) }
        konumuAc()
    }

    /**
     * Bildirimden açılıp kapatılabilir. Ayrı tutulur: ekran geri alınca (seslendirici kapanmışken)
     * de son seçim okunabilsin; yoksa bildirimden "Sessiz" yapılan yolculuk ekranda sesli sürerdi.
     */
    private var sessizDurum = ilkSessiz

    var sessiz: Boolean
        get() = sessizDurum
        set(v) { sessizDurum = v; seslendirici?.sessiz = v }

    @SuppressLint("MissingPermission")
    private fun konumuAc() {
        val izin = ContextCompat.checkSelfPermission(c, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
        if (!izin || lm == null) {
            HataKaydi.yaz("GPS", "Arka planda konum izni yok; yönlendirme durdu")
            bitti(); return
        }
        runCatching {
            lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, this, Looper.getMainLooper())
        }.onFailure { HataKaydi.yaz("GPS", "Arka planda GPS açılamadı", it) }
        // GPS ilk konumu bulana kadar ağ konumu rotayı başlatabilsin
        if (rota == null) runCatching {
            lm.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 2000L, 0f, this, Looper.getMainLooper())
        }
    }

    override fun onLocationChanged(k: Location) {
        if (kapandi) return
        sonKonum = k
        kayit.dokun()
        if (rota == null) {
            // İnternet ve telefon içi veri yoksa her saniye yeniden denenip hata kaydı dolmasın
            val simdi = android.os.SystemClock.elapsedRealtime()
            if (!hesaplaniyor && simdi - sonDeneme >= 15_000) {
                sonDeneme = simdi
                yeniRota(Konum.den(k), ilkRota = true)
            }
            return
        }
        // Ağ konumu yönlendirmeye karışmasın
        if (k.provider == LocationManager.NETWORK_PROVIDER) return
        yonlendirici.konumGeldi(k)
    }

    @Deprecated("Deprecated in Java")
    override fun onStatusChanged(provider: String?, status: Int, extras: android.os.Bundle?) {}
    override fun onProviderEnabled(provider: String) {}
    override fun onProviderDisabled(provider: String) {
        if (provider == LocationManager.GPS_PROVIDER) HataKaydi.yaz("GPS", "Konum (GPS) kapatıldı")
    }

    // ------------------------------------------------ Yonlendirici.Dinleyici

    override fun konus(metin: String, acil: Boolean) {
        seslendirici?.konus(metin, acil)
    }

    override fun ekranGuncelle(durum: Yonlendirici.Durum) {
        val (baslik, metin, anahtar) = SurusServisi.bildirimYazisi(durum, 0.0)
        if (anahtar == sonBildirim) return
        sonBildirim = anahtar
        SurusServisi.guncelle(c, baslik, metin)
    }

    override fun rotadanCikildi(konum: Konum) {
        if (hesaplaniyor) return
        seslendirici?.konus("Rota yeniden hesaplanıyor.", true)
        yeniRota(konum, ilkRota = false)
    }

    override fun varildi() {
        ana.postDelayed({
            if (kapandi) return@postDelayed
            kayit.sil()
            SurusOrtak.temizle()
            bitti()
        }, 8000)
    }

    // ------------------------------------------------ Rota

    private fun yeniRota(konum: Konum, ilkRota: Boolean) {
        hesaplaniyor = true
        val bas = Nokta(konum.lat, konum.lon)
        val yon = if ((konum.hiz ?: 0f) > 3f) konum.yon else null
        val h = hedef.nokta
        isci.execute {
            if (valhalla == null && depo.rotaVar()) {
                valhalla = runCatching { ValhallaMotoru(c.applicationContext, depo.rota) }
                    .onFailure { HataKaydi.yaz("VERI", "Arka planda rota motoru açılamadı", it) }
                    .getOrNull()
            }
            val s = runCatching { motor.hesapla(bas, h, yon, kacin) }
            ana.post {
                hesaplaniyor = false
                if (kapandi) return@post
                s.onSuccess { r ->
                    rota = r
                    SurusOrtak.rota = r
                    yonlendirici.baslat(r, ilk = ilkRota)
                    if (ilkRota) runCatching { lm?.removeUpdates(this); konumuAc() }
                    sonKonum?.let { if (it.provider != LocationManager.NETWORK_PROVIDER) yonlendirici.konumGeldi(it) }
                }.onFailure {
                    HataKaydi.yaz("ROTA", if (ilkRota) "Arka planda rota alınamadı" else "Arka planda yeniden hesap başarısız", it)
                }
            }
        }
    }

    /** Yönlendirmeyi bırakır (ekran devraldı ya da yolculuk bitti). */
    fun kapat() {
        if (kapandi) return
        kapandi = true
        ana.removeCallbacksAndMessages(null)
        runCatching { lm?.removeUpdates(this) }
        yonlendirici.bitir()
        seslendirici?.kapat()
        seslendirici = null
        val v = valhalla
        valhalla = null
        isci.execute { v?.kapat() }
        isci.shutdown()
    }
}
