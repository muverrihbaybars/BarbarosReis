package com.bee.barbarosreis

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.content.ComponentName
import android.widget.PopupMenu
import com.bee.barbarosreis.arama.Kayitlar
import com.bee.barbarosreis.harita.Gunes
import com.bee.barbarosreis.harita.HataBildirimi
import androidx.constraintlayout.widget.ConstraintSet
import android.location.Location
import android.os.Bundle
import android.os.Looper
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import android.util.TypedValue
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.Lifecycle
import com.bee.barbarosreis.arama.AdresArama
import com.bee.barbarosreis.arama.Yer
import com.bee.barbarosreis.databinding.ActivityMainBinding
import com.bee.barbarosreis.nav.Komutlar
import com.bee.barbarosreis.nav.Simulasyon
import com.bee.barbarosreis.nav.Yonlendirici
import com.bee.barbarosreis.nav.YolculukKaydi
import com.bee.barbarosreis.rota.Nokta
import com.bee.barbarosreis.rota.KarmaMotor
import com.bee.barbarosreis.rota.ValhallaMotoru
import com.bee.barbarosreis.rota.Rota
import com.bee.barbarosreis.rota.Serit
import android.graphics.Typeface
import android.view.Gravity
import com.bee.barbarosreis.rota.RotaMotoru
import com.bee.barbarosreis.ses.Seslendirici
import com.bee.barbarosreis.ses.SesDuzeyi
import com.bee.barbarosreis.arama.YerelArama
import com.bee.barbarosreis.veri.Indirici
import com.bee.barbarosreis.veri.VeriDeposu
import com.bee.barbarosreis.veri.VeriPenceresi
import com.bee.barbarosreis.trafik.RotaOlayi
import com.bee.barbarosreis.trafik.RotaTrafigi
import com.bee.barbarosreis.trafik.TomTom
import com.bee.barbarosreis.trafik.TrafikAyar
import com.bee.barbarosreis.trafik.TrafikOlayi
import com.bee.barbarosreis.trafik.TrafikPlani
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.RasterLayer
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.RasterSource
import org.maplibre.android.style.sources.TileSet
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.location.LocationComponentActivationOptions
import org.maplibre.android.location.LocationComponentOptions
import org.maplibre.android.location.engine.LocationEngine
import org.maplibre.android.location.engine.LocationEngineCallback
import org.maplibre.android.location.engine.LocationEngineRequest
import org.maplibre.android.location.engine.LocationEngineResult
import org.maplibre.android.location.modes.CameraMode
import org.maplibre.android.location.modes.RenderMode
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.roundToInt

/**
 * Barbaros Reis — harita, adres arama, rota, Türkçe sesli yönlendirme,
 * rotadan çıkınca yeniden hesap, deneme sürüşü. Harita verisi telefona indirildiyse
 * harita, rota ve arama internetsiz çalışır; indirilmediyse internetten gelir.
 */
class MainActivity : AppCompatActivity(), Yonlendirici.Dinleyici {

    private companion object {
        const val AKIS = "trafik-akis"
        const val TRAFIK_ARALIK = 5 * 60 * 1000L
        /** Tünel tahmininin en fazla gidebileceği yol (m); Türkiye'nin en uzun tünelleri ~15 km. */
        const val TUNEL_EN_FAZLA = 16_000.0
    }

    private enum class Mod { SERBEST, ONIZLEME, SURUS }

    private lateinit var b: ActivityMainBinding
    private var map: MapLibreMap? = null
    private var takipte = true
    private var konumMotoruCalisiyor = false
    private var konumIstegi: LocationEngineRequest? = null
    private var yonYukari = true // true: gidiş yönü yukarı, false: kuzey yukarı

    private var mod = Mod.SERBEST
    private var sonKonum: Location? = null
    private var hedef: Yer? = null
    private var rota: Rota? = null
    private var hesaplaniyor = false
    private var simulasyon: Simulasyon? = null
    private var gercekMotor: LocationEngine? = null

    private lateinit var depo: VeriDeposu
    private lateinit var indirici: Indirici
    @Volatile private var valhalla: ValhallaMotoru? = null
    private val motor = KarmaMotor({ valhalla })
    private val isci = Executors.newSingleThreadExecutor()
    private val veriIscisi = Executors.newSingleThreadExecutor()
    private var veriSorulduMu = false
    private lateinit var kayitlar: Kayitlar
    private var aktifGece: Boolean? = null
    private var sonGeceKontrol = 0L
    private var sonBildirim = ""
    private val yonlendirici = Yonlendirici(this)
    private lateinit var seslendirici: Seslendirici
    // Yarım kalan yolculuk (uygulama arka planda kapatılırsa)
    private lateinit var yolculukKaydi: YolculukKaydi
    private var devamHedefi: Yer? = null
    private var otoBasla = false
    private var devamSoruldu = false

    // v0.8: hata bildirme, genel bakış, araç ekranı, yatay düzen
    private lateinit var hataBildirimi: HataBildirimi
    private val bildirimIscisi = Executors.newSingleThreadExecutor()
    private var bildirmede = false
    private var genelBakista = false
    private var aracModu = false
    private var dugmeIlkYukseklik = 0
    private val genelBakisBitir = Runnable { if (genelBakista) takibeGec() }

    /** Sürüşte büyük yazı ve düğmeler (varsayılan açık). */
    private var buyukEkran: Boolean
        get() = getSharedPreferences("ayar", MODE_PRIVATE).getBoolean("buyuk", true)
        set(v) { getSharedPreferences("ayar", MODE_PRIVATE).edit().putBoolean("buyuk", v).apply() }

    private var rotaKaynagi: GeoJsonSource? = null
    private var hedefKaynagi: GeoJsonSource? = null
    private var olayCizgiKaynagi: GeoJsonSource? = null
    private var olayNoktaKaynagi: GeoJsonSource? = null

    // 4. aşama: trafik ve yol durumu (TomTom)
    private lateinit var trafikAyar: TrafikAyar
    private val trafikIscisi = Executors.newSingleThreadExecutor()
    private var rotaOlaylari: List<RotaOlayi> = emptyList()
    private var hamOlaylar: List<TrafikOlayi> = emptyList()
    private val kapaliBilinen = ArrayList<Nokta>()
    private val soylenenOlaylar = HashSet<String>()
    private var trafikSorguluyor = false
    private var trafikBilinen = false
    private var trafikHatasiGosterildi = false
    private var sonIlerleme = 0.0
    // Tünel tahmini: GPS kesilince son hızla rota boyunca ilerleme
    private var sonIyiKonumZamani = 0L
    private var tabanIlerleme = 0.0
    private var tabanHiz = 0f
    private var tahminde = false
    private val tunelBekcisi = object : Runnable {
        override fun run() {
            if (mod != Mod.SURUS || simulasyon != null) return
            tuneliDenetle()
            b.root.postDelayed(this, 1000)
        }
    }

    private val trafikYenileyici = object : Runnable {
        override fun run() {
            if (mod != Mod.SURUS) return
            trafigiYenile()
            b.root.postDelayed(this, TRAFIK_ARALIK)
        }
    }

    private val izinIste = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { sonuc ->
        if (sonuc.values.any { it }) konumuBaslat()
        else Toast.makeText(this, R.string.izin_yok, Toast.LENGTH_LONG).show()
    }

    /** Bildirim izni (Android 13+): ekran kapalıyken sıradaki dönüş bildirimde görünsün. */
    private val bildirimIzniIste = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    private val konumDinleyici = object : LocationEngineCallback<LocationEngineResult> {
        override fun onSuccess(result: LocationEngineResult?) {
            val k = result?.lastLocation ?: return
            if (simulasyon != null) return
            konumIsle(k)
        }
        override fun onFailure(exception: Exception) {
            HataKaydi.yaz("GPS", "Konum alınamadı", exception)
            b.dogruluk.text = getString(R.string.gps_yok)
        }
    }

    private val bitirDinleyici: () -> Unit = {
        runOnUiThread {
            if (isDestroyed) return@runOnUiThread
            if (mod == Mod.SURUS) surusuBitir()
            else { SurusOrtak.temizle(); SurusServisi.durdur(this) } // hizmet sahipsiz kalmasın
        }
    }

    /** Varıştan 8 sn sonra sürüşü bitirir; bu arada yeni sürüş başlarsa iptal edilir. */
    private val varisBitir = Runnable { if (mod == Mod.SURUS) surusuBitir() }

    private val geri = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() {
            when {
                bildirmede -> bildirmeyiKapat()
                b.sonucKart.visibility == View.VISIBLE -> sonuclariKapat()
                mod == Mod.SURUS -> surusuBitir()
                mod == Mod.ONIZLEME -> onizlemeyiKapat()
            }
            geriyiGuncelle()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        MapLibre.getInstance(this)
        b = ActivityMainBinding.inflate(layoutInflater)
        setContentView(b.root)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onBackPressedDispatcher.addCallback(this, geri)

        seslendirici = Seslendirici(this) { tamam ->
            if (!tamam) runOnUiThread { turkceSesYok() }
        }

        depo = VeriDeposu(this)
        indirici = Indirici(this, depo)
        trafikAyar = TrafikAyar(this)
        kayitlar = Kayitlar(this)
        yolculukKaydi = YolculukKaydi(this)
        HataKaydi.kur(this)
        yerelVeriyiAc()

        b.mapView.onCreate(savedInstanceState)
        b.mapView.getMapAsync { m ->
            map = m
            m.cameraPosition = CameraPosition.Builder()
                .target(LatLng(40.8438, 31.1565)).zoom(11.0).build()
            m.uiSettings.isCompassEnabled = true
            m.uiSettings.setCompassMargins(0, 560, 32, 0)
            m.uiSettings.isAttributionEnabled = true
            m.uiSettings.isLogoEnabled = false
            stiliYukle { konumIzniKontrol(); devamiSor() }
            m.addOnCameraMoveStartedListener { neden ->
                if (neden == MapLibreMap.OnCameraMoveStartedListener.REASON_API_GESTURE) {
                    takibiBirak()
                    if (genelBakista) {
                        // Kullanıcı rotaya bakıyor: yola dönüşü ertele
                        b.root.removeCallbacks(genelBakisBitir)
                        b.root.postDelayed(genelBakisBitir, 15_000)
                    }
                }
            }
            m.addOnMapLongClickListener { p ->
                if (mod != Mod.SURUS && !bildirmede) haritadanHedefSec(Nokta(p.latitude, p.longitude))
                true
            }
            duzeniUygula()
        }

        hataBildirimi = HataBildirimi(this)
        dugmeIlkYukseklik = b.anaDugme.minHeight
        b.genelBakisDugmesi.setOnClickListener { if (genelBakista) takibeGec() else genelBakis() }
        b.bildirDugmesi.setOnClickListener { bildirimPenceresi() }
        b.bildirVazgec.setOnClickListener { bildirmeyiKapat() }
        duzeniUygula()

        b.takipDugmesi.setOnClickListener { takibeGec() }
        b.yonDugmesi.setOnClickListener { yonModunuDegistir() }

        b.aramaKutusu.setOnEditorActionListener { _, eylem, _ ->
            if (eylem == EditorInfo.IME_ACTION_SEARCH) { ara(); true } else false
        }
        b.aramaKutusu.doAfterTextChanged {
            b.aramaTemizle.visibility = if (it.isNullOrEmpty()) View.GONE else View.VISIBLE
            if (it.isNullOrEmpty() && b.aramaKutusu.hasFocus()) kisayollariGoster()
        }
        b.aramaKutusu.setOnFocusChangeListener { _, odak ->
            if (odak && b.aramaKutusu.text.isNullOrEmpty() && mod != Mod.SURUS) kisayollariGoster()
        }
        b.kaydetDugmesi.setOnClickListener { kaydetPenceresi() }
        b.aramaTemizle.setOnClickListener {
            b.aramaKutusu.setText("")
            sonuclariKapat()
        }

        b.anaDugme.setOnClickListener {
            if (mod == Mod.SURUS) surusuBitir() else surusuBaslat(deneme = false)
        }
        b.denemeDugmesi.setOnClickListener {
            val s = simulasyon
            if (s != null) {
                val h = s.hiziDegistir()
                b.denemeDugmesi.text = h
            } else {
                surusuBaslat(deneme = true)
            }
        }
        b.iptalDugmesi.setOnClickListener { onizlemeyiKapat() }
        b.veriDugmesi.setOnClickListener { menuyuAc(it) }
        b.trafikDugmesi.setOnClickListener { trafikDugmesineBasildi() }
        b.trafikDugmesi.setOnLongClickListener { anahtarPenceresi(); true }
        trafikDugmesiniGuncelle()
        if (SurusServisi.bitirIstegiMi(intent)) {
            SurusServisi.durdur(this)
            yolculukKaydi.sil()
        }
        // Bildirimden "Bitir": ekran açıkken sürüşü ekran bitirir
        SurusServisi.bitirDinleyici = bitirDinleyici
        b.sesDugmesi.setOnClickListener {
            seslendirici.sessiz = !seslendirici.sessiz
            SurusOrtak.sessiz = seslendirici.sessiz
            sesDugmesiniYaz()
        }
    }

    // ---------------------------------------------------------------- Harita

    private fun telefonGece(): Boolean =
        (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES

    /** Harita görünümü tercihi: "oto" (güneşe göre), "gunduz", "gece". */
    private var gorunum: String
        get() = getSharedPreferences("ayar", MODE_PRIVATE).getString("gorunum", "oto") ?: "oto"
        set(v) { getSharedPreferences("ayar", MODE_PRIVATE).edit().putString("gorunum", v).apply() }

    /** Harita koyu mu olsun? Otomatikte konumdaki gün batımına bakılır; konum yoksa telefonun modu. */
    private fun gece(): Boolean = when (gorunum) {
        "gunduz" -> false
        "gece" -> true
        else -> {
            val k = sonKonum ?: map?.locationComponent?.let {
                if (it.isLocationComponentActivated) it.lastKnownLocation else null
            }
            if (k != null) Gunes.geceMi(k.latitude, k.longitude) else telefonGece()
        }
    }

    /** Gün batınca / doğunca haritayı değiştirir (dakikada bir bakılır). */
    private fun geceyiDenetle(zorla: Boolean = false) {
        val simdi = System.currentTimeMillis()
        if (!zorla && simdi - sonGeceKontrol < 60_000) return
        sonGeceKontrol = simdi
        val g = gece()
        if (aktifGece != null && aktifGece != g) stiliYukle()
    }

    override fun onConfigurationChanged(yeni: Configuration) {
        super.onConfigurationChanged(yeni)
        geceyiDenetle(zorla = true)
        duzeniUygula()
    }

    private fun internetStili(): String =
        if (aktifGece ?: gece()) "https://tiles.openfreemap.org/styles/dark"
        else "https://tiles.openfreemap.org/styles/liberty"

    /** Telefonda harita verisi varsa çevrimdışı stil, yoksa internetteki stil. */
    private fun stiliYukle(sonra: () -> Unit = {}) {
        val m = map ?: return
        val g = gece()
        aktifGece = g
        val yerelStil = runCatching { depo.stilJson(g) }.getOrNull()
        val kurucu = if (yerelStil != null) Style.Builder().fromJson(yerelStil)
        else Style.Builder().fromUri(internetStili())
        m.setStyle(kurucu) { stil ->
            rotaKatmanlariniKur(stil)
            rota?.let { rotayiCiz(it) }
            hedefiCiz(hedef)
            sonra()
        }
    }

    // ---------------------------------------------------------------- Telefon içi veri

    /** Rota motorunu ve arama dizinini (varsa) açar. */
    private fun yerelVeriyiAc() {
        veriIscisi.execute {
            if (depo.rotaVar() && valhalla == null) {
                valhalla = runCatching { ValhallaMotoru(applicationContext, depo.rota).also { it.isit() } }
                    .onFailure { HataKaydi.yaz("VERI", "Telefon içi rota motoru açılamadı", it) }
                    .getOrNull()
            }
            if (depo.aramaVar() && AdresArama.yerel == null) {
                AdresArama.yerel = runCatching { YerelArama(depo.arama) }
                    .onFailure { HataKaydi.yaz("VERI", "Telefon içi arama açılamadı", it) }
                    .getOrNull()
            }
        }
    }

    private fun yerelVeriyiKapat() {
        val v = valhalla
        valhalla = null
        val y = AdresArama.yerel
        AdresArama.yerel = null
        // Süren bir rota hesabı bitsin diye aynı iş parçacıklarında kapat
        isci.execute { v?.kapat(); y?.kapat() }
    }

    private fun veriPenceresi() {
        VeriPenceresi(
            this, depo, indirici, veriIscisi,
            kurulumOncesi = {
                yerelVeriyiKapat()
                // Harita dosyası değişeceği için geçici olarak internet stiline geç
                map?.setStyle(Style.Builder().fromUri(internetStili())) { rotaKatmanlariniKur(it) }
            },
            kurulumSonrasi = {
                yerelVeriyiAc()
                stiliYukle()
            },
        ).goster()
    }

    /** İlk açılışta veri yoksa bir kez sor; indirme bitmişse kurulumu başlat. */
    private fun veriDurumunuKontrolEt() {
        if (indirici.suruyor()) {
            veriIscisi.execute {
                val tamam = indirici.durum()?.tamam == true
                if (tamam) runOnUiThread { if (!isFinishing) veriPenceresi() }
            }
            return
        }
        val ayar = getSharedPreferences("veri", MODE_PRIVATE)
        if (!veriSorulduMu && depo.hicYok() && !ayar.getBoolean("soruldu", false)) {
            veriSorulduMu = true
            ayar.edit().putBoolean("soruldu", true).apply()
            veriPenceresi()
        }
    }

    /** Rota çizgisi ve hedef işareti (konum okunun altında kalsın diye önce eklenir). */
    private fun rotaKatmanlariniKur(stil: Style) {
        akisKatmaniniKur(stil)
        val bos = FeatureCollection.fromFeatures(arrayOf<Feature>())
        val rk = GeoJsonSource("rota", bos)
        val hk = GeoJsonSource("hedef", bos)
        val ock = GeoJsonSource("olay-cizgi", bos)
        val onk = GeoJsonSource("olay-nokta", bos)
        stil.addSource(rk)
        stil.addSource(hk)
        stil.addSource(ock)
        stil.addSource(onk)
        stil.addLayer(
            LineLayer("rota-kenar", "rota").withProperties(
                PropertyFactory.lineColor("#0B2545"),
                PropertyFactory.lineWidth(11f),
                PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
            )
        )
        stil.addLayer(
            LineLayer("rota-cizgi", "rota").withProperties(
                PropertyFactory.lineColor("#3D8BFD"),
                PropertyFactory.lineWidth(7f),
                PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
            )
        )
        stil.addLayer(
            LineLayer("olay-cizgi", "olay-cizgi").withProperties(
                PropertyFactory.lineColor(Expression.get("renk")),
                PropertyFactory.lineWidth(6f),
                PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
            )
        )
        stil.addLayer(
            CircleLayer("olay-nokta", "olay-nokta").withProperties(
                PropertyFactory.circleColor(Expression.get("renk")),
                PropertyFactory.circleRadius(7f),
                PropertyFactory.circleStrokeColor("#FFFFFF"),
                PropertyFactory.circleStrokeWidth(2f),
            )
        )
        stil.addLayer(
            CircleLayer("hedef-nokta", "hedef").withProperties(
                PropertyFactory.circleColor("#E0A458"),
                PropertyFactory.circleRadius(9f),
                PropertyFactory.circleStrokeColor("#0B2545"),
                PropertyFactory.circleStrokeWidth(3f),
            )
        )
        rotaKaynagi = rk
        hedefKaynagi = hk
        olayCizgiKaynagi = ock
        olayNoktaKaynagi = onk
        olaylariCiz()
    }

    private fun rotayiCiz(r: Rota?) {
        val k = rotaKaynagi ?: return
        if (r == null) {
            k.setGeoJson(FeatureCollection.fromFeatures(arrayOf<Feature>()))
            return
        }
        val cizgi = LineString.fromLngLats(r.noktalar.map { Point.fromLngLat(it.lon, it.lat) })
        k.setGeoJson(Feature.fromGeometry(cizgi))
    }

    private fun hedefiCiz(y: Yer?) {
        val k = hedefKaynagi ?: return
        if (y == null) k.setGeoJson(FeatureCollection.fromFeatures(arrayOf<Feature>()))
        else k.setGeoJson(Feature.fromGeometry(Point.fromLngLat(y.nokta.lon, y.nokta.lat)))
    }

    // ---------------------------------------------------------------- Konum

    private fun konumIzniKontrol() {
        val ince = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
        if (ince == PackageManager.PERMISSION_GRANTED) konumuBaslat()
        else izinIste.launch(
            arrayOf(
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION
            )
        )
    }

    @SuppressLint("MissingPermission")
    private fun konumuBaslat() {
        val m = map ?: return
        val style = m.style ?: return
        val istek = LocationEngineRequest.Builder(1000)
            .setPriority(LocationEngineRequest.PRIORITY_HIGH_ACCURACY)
            .setFastestInterval(500)
            .build()
        val gorunum = LocationComponentOptions.builder(this)
            .pulseEnabled(false)
            .accuracyAlpha(0.15f)
            .build()
        val lc = m.locationComponent
        lc.activateLocationComponent(
            LocationComponentActivationOptions.builder(this, style)
                .locationComponentOptions(gorunum)
                .useDefaultLocationEngine(true)
                .locationEngineRequest(istek)
                .build()
        )
        lc.isLocationComponentEnabled = true
        lc.renderMode = RenderMode.GPS
        gercekMotor = lc.locationEngine
        konumIstegi = istek
        takibeGec()
        konumGuncellemeleriniAc()
    }

    @SuppressLint("MissingPermission")
    private fun konumGuncellemeleriniAc() {
        if (konumMotoruCalisiyor) return
        val motor = gercekMotor ?: return
        val istek = konumIstegi ?: return
        val izin = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
        if (!izin) return
        motor.requestLocationUpdates(istek, konumDinleyici, Looper.getMainLooper())
        konumMotoruCalisiyor = true
    }

    /** Sürüş yokken uygulama arka plana geçince GPS boşuna çalışıp pili bitirmesin. */
    private fun konumGuncellemeleriniKapat() {
        if (!konumMotoruCalisiyor) return
        gercekMotor?.removeLocationUpdates(konumDinleyici)
        konumMotoruCalisiyor = false
    }

    private fun konumIsle(k: Location) {
        val tahmin = k.provider == Yonlendirici.TAHMIN
        val iyi = !k.hasAccuracy() || k.accuracy <= 50f
        if (mod == Mod.SURUS && simulasyon == null && !tahmin) {
            if (tahminde && !iyi) {
                // Tünelde gelen kötü konum tahmini bozmasın
                b.dogruluk.text = getString(R.string.dogruluk, k.accuracy.roundToInt())
                return
            }
            if (iyi) {
                if (tahminde) tahminde = false
                sonIyiKonumZamani = SystemClock.elapsedRealtime()
            }
        }
        sonKonum = k
        val kmh = if (k.hasSpeed()) (k.speed * 3.6f).roundToInt() else 0
        b.hiz.text = kmh.toString()
        b.dogruluk.text = if (tahmin) getString(R.string.tunel_tahmini)
            else getString(R.string.dogruluk, k.accuracy.roundToInt())
        if (mod == Mod.SERBEST && devamHedefi != null) devamEt()
        if (mod == Mod.SURUS) {
            if (simulasyon == null) yolculukKaydi.dokun()
            yonlendirici.konumGeldi(k)
            if (!tahmin && iyi) {
                if (yonlendirici.rotada) {
                    tabanIlerleme = yonlendirici.ilerlemeMetre
                    tabanHiz = if (k.hasSpeed()) k.speed else 0f
                } else {
                    // Rotadan çıkıldı: eski rota üzerindeki son yerden tahmin yapılmasın
                    tabanHiz = 0f
                }
            }
            // Ok: rotaya oturtulmuş konum; rotadan uzaksa ham konum
            val lc = map?.locationComponent
            if (lc != null && lc.isLocationComponentActivated) {
                lc.forceLocationUpdate(yonlendirici.oturtulmus ?: k)
            }
        }
        geceyiDenetle()
    }

    /**
     * GPS 3 saniyedir iyi konum vermiyorsa (tünel, köprü altı, kapalı otopark)
     * ve son konum rotadaysa, son hızla rota boyunca ilerlemeyi tahmin eder.
     */
    private fun tuneliDenetle() {
        val r = rota ?: return
        if (sonIyiKonumZamani == 0L) return
        val gecen = (SystemClock.elapsedRealtime() - sonIyiKonumZamani) / 1000.0
        if (gecen < 3.0 || tabanHiz < 4f) return // ~15 km/sa altında tahmin yok
        val yol = tabanHiz * gecen
        if (yol > TUNEL_EN_FAZLA || gecen > 20 * 60) {
            if (tahminde) {
                tahminde = false
                b.dogruluk.text = getString(R.string.gps_yok)
            }
            return
        }
        val s = tabanIlerleme + yol
        if (s >= r.toplam - 30) return
        tahminde = true
        konumIsle(Yonlendirici.rotadaKonum(r, s, tabanHiz, 30f, Yonlendirici.TAHMIN))
    }

    private fun takibeGec() {
        if (genelBakista) {
            genelBakista = false
            b.root.removeCallbacks(genelBakisBitir)
            b.genelBakisDugmesi.text = getString(R.string.rotayi_gor)
        }
        val m = map ?: return
        if (!m.locationComponent.isLocationComponentActivated) return
        takipte = true
        val lc = m.locationComponent
        kameraDolgusu()
        lc.cameraMode = if (yonYukari) CameraMode.TRACKING_GPS else CameraMode.TRACKING_GPS_NORTH
        lc.zoomWhileTracking(16.5)
        lc.tiltWhileTracking(if (yonYukari) 45.0 else 0.0)
        b.takipDugmesi.hide()
    }

    private fun takibiBirak() {
        takipte = false
        if (!bildirmede) b.takipDugmesi.show()
    }

    private fun yonModunuDegistir() {
        yonYukari = !yonYukari
        b.yonDugmesi.text = getString(if (yonYukari) R.string.yon_gidis else R.string.yon_kuzey)
        if (takipte) takibeGec()
    }

    private fun simdikiNokta(): Nokta? {
        val k = sonKonum ?: map?.locationComponent?.let {
            if (it.isLocationComponentActivated) it.lastKnownLocation else null
        } ?: return null
        return Nokta(k.latitude, k.longitude)
    }

    // ---------------------------------------------------------------- Arama

    private fun ara() {
        val q = b.aramaKutusu.text.toString().trim()
        if (q.length < 2) return
        klavyeyiKapat()
        yukleniyor(true)
        val yakin = simdikiNokta()
        arkaPlanda({ AdresArama.ara(q, yakin) }) { sonuc ->
            yukleniyor(false)
            sonuc.onSuccess { sonuclariGoster(it) }
                .onFailure {
                    HataKaydi.yaz("ARAMA", "Arama başarısız", it)
                    hata(if (AdresArama.yerel != null) "Arama yapılamadı."
                    else "Arama yapılamadı. İnternet bağlantısını kontrol et ya da haritayı telefona indir (⋮).")
                }
        }
    }

    private fun sonuclariGoster(liste: List<Yer>) {
        val kap = b.sonucListesi
        kap.removeAllViews()
        if (liste.isEmpty()) {
            kap.addView(satir("Sonuç bulunamadı", "Başka bir yazım dene ya da haritada uzun bas", null))
        } else {
            liste.forEach { y -> kap.addView(satir(y.baslik, y.ayrinti, y)) }
        }
        b.sonucKart.visibility = View.VISIBLE
        geriyiGuncelle()
    }

    private fun satir(baslik: String, ayrinti: String, yer: Yer?): View {
        val dp = { v: Int -> TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics).toInt() }
        val l = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(10), dp(16), dp(10))
            val tv = TypedValue()
            context.theme.resolveAttribute(android.R.attr.selectableItemBackground, tv, true)
            setBackgroundResource(tv.resourceId)
            isClickable = true
        }
        l.addView(TextView(this).apply {
            text = baslik
            textSize = 16f
            setTextColor(ContextCompat.getColor(context, R.color.yazi))
        })
        if (ayrinti.isNotBlank()) l.addView(TextView(this).apply {
            text = ayrinti
            textSize = 13f
            setTextColor(ContextCompat.getColor(context, R.color.yazi_soluk))
        })
        if (yer != null) l.setOnClickListener {
            sonuclariKapat()
            hedefSec(yer)
        }
        return l
    }

    private fun sonuclariKapat() {
        b.sonucKart.visibility = View.GONE
        klavyeyiKapat()
        geriyiGuncelle()
    }

    private fun klavyeyiKapat() {
        getSystemService(InputMethodManager::class.java)
            ?.hideSoftInputFromWindow(b.aramaKutusu.windowToken, 0)
        b.aramaKutusu.clearFocus()
    }

    private fun haritadanHedefSec(n: Nokta) {
        val gecici = Yer("Seçilen nokta", "", n)
        hedefSec(gecici)
        arkaPlanda({ AdresArama.tersAra(n) }) { s ->
            val y = s.getOrNull() ?: return@arkaPlanda
            if (hedef === gecici) {
                hedef = y
                if (mod == Mod.ONIZLEME) b.altBaslik.text = y.baslik
            }
        }
    }

    // ---------------------------------------------------------------- Rota

    private fun hedefSec(y: Yer) {
        val bas = simdikiNokta()
        if (bas == null) {
            otoBasla = false
            hata("Konumun henüz bulunamadı. Biraz bekle, sonra tekrar dene.")
            return
        }
        hedef = y
        hedefiCiz(y)
        yukleniyor(true)
        // Araç hareket ediyorsa ilk rota gidiş yönünden başlasın (geri dönüş istemesin)
        val k = sonKonum
        val yon = if (k != null && k.hasBearing() && k.hasSpeed() && k.speed > 3f) k.bearing else null
        arkaPlanda({ motor.hesapla(bas, y.nokta, yon) }) { s ->
            yukleniyor(false)
            val oto = otoBasla
            otoBasla = false
            s.onSuccess { r ->
                onizlemeGoster(r)
                if (oto) surusuBaslat(deneme = false)
            }.onFailure {
                HataKaydi.yaz("ROTA", "Rota hesaplanamadı → ${y.baslik}", it)
                hata("Rota hesaplanamadı: ${it.message ?: "bağlantı hatası"}")
            }
        }
    }

    private fun onizlemeGoster(r: Rota) {
        rota = r
        mod = Mod.ONIZLEME
        rotayiCiz(r)
        b.aramaKart.visibility = View.VISIBLE
        b.manevraKart.visibility = View.GONE
        b.altKart.visibility = View.VISIBLE
        b.altBaslik.text = hedef?.baslik ?: ""
        trafigiSifirla()
        onizlemeBilgisiniYaz()
        trafigiYenile()
        b.anaDugme.text = getString(R.string.yola_cik)
        b.denemeDugmesi.text = getString(R.string.deneme)
        b.denemeDugmesi.visibility = View.VISIBLE
        b.iptalDugmesi.visibility = View.VISIBLE
        b.sesDugmesi.visibility = View.GONE
        b.genelBakisDugmesi.visibility = View.GONE
        b.kaydetDugmesi.visibility = View.VISIBLE
        geriyiGuncelle()

        // Tüm rotayı ekrana sığdır
        val m = map ?: return
        if (m.locationComponent.isLocationComponentActivated) {
            m.locationComponent.cameraMode = CameraMode.NONE
        }
        takibiBirak()
        kameraySigdir(r)
    }

    private fun kameraySigdir(r: Rota) {
        val m = map ?: return
        val sinir = LatLngBounds.Builder()
            .includes(r.noktalar.map { LatLng(it.lat, it.lon) })
            .build()
        if (yatay()) {
            // Paneller solda: rota sağ tarafa sığdırılır
            val sol = panelGenisligi() + dp(24)
            m.animateCamera(CameraUpdateFactory.newLatLngBounds(sinir, sol, 60, 80, 60), 800)
        } else {
            val ust = b.ustAlan.height + 60
            val alt = b.altKart.height.coerceAtLeast(400) + 60
            m.animateCamera(CameraUpdateFactory.newLatLngBounds(sinir, 80, ust, 80, alt), 800)
        }
    }

    private fun onizlemeyiKapat() {
        mod = Mod.SERBEST
        rota = null
        hedef = null
        trafigiSifirla()
        rotayiCiz(null)
        hedefiCiz(null)
        b.altKart.visibility = View.GONE
        geriyiGuncelle()
        takibeGec()
    }

    @SuppressLint("MissingPermission")
    private fun surusuBaslat(deneme: Boolean, ilk: Boolean = true) {
        val r = rota ?: return
        // Arka planda süren bir yönlendirme kaldıysa iki ses aynı anda konuşmasın
        SurusServisi.geriAl()
        // Önceki yolculuğun varış sonrası "bitir"i yeni yolculuğu kapatmasın
        b.root.removeCallbacks(varisBitir)
        mod = Mod.SURUS
        b.aramaKart.visibility = View.GONE
        b.sonucKart.visibility = View.GONE
        b.manevraKart.visibility = View.VISIBLE
        b.manevraMesafe.text = ""
        b.manevraMetni.text = "Rota hazır"
        b.yolAdi.text = hedef?.baslik ?: ""
        b.anaDugme.text = getString(R.string.bitir)
        b.iptalDugmesi.visibility = View.GONE
        b.sesDugmesi.visibility = View.VISIBLE
        sesDugmesiniYaz()
        b.genelBakisDugmesi.visibility = View.VISIBLE
        b.genelBakisDugmesi.text = getString(R.string.rotayi_gor)
        b.kaydetDugmesi.visibility = View.GONE
        aracEkrani(buyukEkran)
        if (!deneme) hedef?.let { kayitlar.sonaEkle(it); yolculukKaydi.kaydet(it) }
        bildirimIzniniSor()
        sonBildirim = ""
        SurusServisi.baslat(this, hedef?.baslik ?: "Barbaros Reis", "Yolculuk başladı")
        val gecikme = RotaTrafigi.kalanGecikme(rotaOlaylari, 0.0)
        b.altBaslik.text = Komutlar.sureYazi(r.sure + gecikme)
        b.altBilgi.text = "${Komutlar.mesafeYazi(r.toplam)} · varış ${varisSaati(r.sure + gecikme)}" +
            trafikEki(gecikme)
        sonIlerleme = 0.0
        soylenenOlaylar.clear()

        yonlendirici.baslat(r, ilk = ilk)
        if (!deneme) ortagiYaz() else SurusOrtak.temizle()
        b.root.removeCallbacks(trafikYenileyici)
        b.root.postDelayed(trafikYenileyici, TRAFIK_ARALIK)
        yonYukari = true
        b.yonDugmesi.text = getString(R.string.yon_gidis)
        takibeGec()

        // Sürüşte oku biz çizeriz (yola oturtulmuş konumla)
        val lc = map?.locationComponent
        if (lc != null && lc.isLocationComponentActivated) lc.locationEngine = null
        tahminde = false
        sonIyiKonumZamani = 0L
        tabanHiz = 0f
        tabanIlerleme = 0.0
        b.root.removeCallbacks(tunelBekcisi)

        if (deneme) {
            val s = Simulasyon(r) { k -> konumIsle(k) }
            simulasyon = s
            b.denemeDugmesi.visibility = View.VISIBLE
            b.denemeDugmesi.text = s.etiket
            s.basla()
        } else {
            b.denemeDugmesi.visibility = View.GONE
            sonKonum?.let { konumIsle(it) }
            b.root.postDelayed(tunelBekcisi, 1000)
        }
        geriyiGuncelle()
    }

    private fun surusuBitir() {
        val gercekti = simulasyon == null
        SurusServisi.durdur(this)
        SurusOrtak.temizle()
        yolculukKaydi.sil()
        b.root.removeCallbacks(trafikYenileyici)
        b.root.removeCallbacks(tunelBekcisi)
        b.root.removeCallbacks(varisBitir)
        tahminde = false
        simulasyon?.dur()
        simulasyon = null
        val lc = map?.locationComponent
        if (lc != null && lc.isLocationComponentActivated) {
            lc.locationEngine = gercekMotor
            sonKonum?.let { lc.forceLocationUpdate(it) }
        }
        yonlendirici.bitir()
        b.root.removeCallbacks(genelBakisBitir)
        genelBakista = false
        b.genelBakisDugmesi.visibility = View.GONE
        aracEkrani(false)
        b.hizSiniri.visibility = View.GONE
        seritleriGoster(null)
        b.hiz.setTextColor(ContextCompat.getColor(this, R.color.yazi))
        b.manevraKart.visibility = View.GONE
        b.aramaKart.visibility = View.VISIBLE
        onizlemeyiKapat()
        // Varışta arka planda bittiyse GPS'i de kapat
        if (!lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) konumGuncellemeleriniKapat()
        else if (gercekti) b.root.postDelayed({ if (mod != Mod.SURUS && !isDestroyed) pilAyariniSor(ilkSefer = true) }, 1500)
    }

    /** Ekran kapanırsa hizmet yönlendirmeyi buradan devralır. */
    private fun ortagiYaz() {
        SurusOrtak.rota = rota
        SurusOrtak.hedef = hedef
        SurusOrtak.kacin = kapaliBilinen.toList()
        SurusOrtak.sessiz = seslendirici.sessiz
    }

    /**
     * Sürüşte rota değişti (yeniden hesap ya da trafik): yönlendirmeyi yeni rotaya geçirir.
     * Tünel tahmininin dayanağı da yeni rotaya göre kurulur; yoksa GPS kesilince ok eski
     * rotanın metresiyle yeni rotada yanlış yere sıçrardı.
     */
    private fun yeniRotayaGec(r: Rota) {
        yonlendirici.baslat(r, ilk = false)
        if (simulasyon == null) ortagiYaz()
        sonKonum?.let { yonlendirici.konumGeldi(it) }
        if (yonlendirici.rotada) tabanIlerleme = yonlendirici.ilerlemeMetre else tabanHiz = 0f
    }

    private fun varisSaati(sn: Double): String =
        SimpleDateFormat("HH:mm", Locale("tr", "TR"))
            .format(Date(System.currentTimeMillis() + (sn * 1000).toLong()))

    // ------------------------------------------------- Yonlendirici.Dinleyici

    override fun konus(metin: String, acil: Boolean) = seslendirici.konus(metin, acil)

    override fun ekranGuncelle(durum: Yonlendirici.Durum) {
        b.okIsareti.text = durum.ok
        b.manevraMesafe.text = durum.mesafe
        b.manevraMetni.text = durum.komut
        b.yolAdi.text = durum.yolAdi
        b.yolAdi.visibility = if (durum.yolAdi.isBlank()) View.GONE else View.VISIBLE
        hizSiniriniGoster(durum.hizSiniri, durum.asim)
        seritleriGoster(durum.seritler)
        val r = rota
        if (durum.kalanMesafe <= 0 || r == null) bildirimiGuncelle(durum, 0.0)
        if (durum.kalanMesafe > 0 && r != null) {
            sonIlerleme = (r.toplam - durum.kalanMesafe).coerceAtLeast(0.0)
            val gecikme = RotaTrafigi.kalanGecikme(rotaOlaylari, sonIlerleme)
            bildirimiGuncelle(durum, gecikme)
            b.altBaslik.text = Komutlar.sureYazi(durum.kalanSure + gecikme)
            b.altBilgi.text = "${Komutlar.mesafeYazi(durum.kalanMesafe)} · varış ${varisSaati(durum.kalanSure + gecikme)}" +
                trafikEki(gecikme)
            // İlerideki kaza, kapalı yol, çalışma, yoğunluk için sesli uyarı
            val hiz = sonKonum?.let { if (it.hasSpeed()) it.speed.toDouble() else 0.0 } ?: 0.0
            // Manevra komutlarının söylendiği bölgede (yaklaşık son 12 saniye / 250 m) trafik uyarısı
            // bekletilir; manevradan sonra söylenir. Böylece "sağa dönün" ile üst üste binmez.
            val manevraYakin = durum.manevraUzaklik < maxOf(250.0, hiz * 12)
            if (!manevraYakin) RotaTrafigi.siradakiUyari(rotaOlaylari, sonIlerleme, hiz, soylenenOlaylar)?.let { o ->
                soylenenOlaylar.add(o.anahtar)
                RotaTrafigi.soz(o)?.let { seslendirici.konus(it, false) }
            }
        }
    }

    private var sonSeritler: List<Serit>? = null

    /** Hız sınırı levhası; aşınca hız yazısı kırmızı olur. */
    private fun hizSiniriniGoster(sinir: Int, asim: Boolean) {
        if (mod != Mod.SURUS || sinir == 0) {
            b.hizSiniri.visibility = View.GONE
        } else {
            b.hizSiniri.visibility = View.VISIBLE
            b.hizSiniri.text = if (sinir < 0) "∞" else sinir.toString()
            b.hizSiniri.textSize = (if (sinir >= 100) 20f else 24f) * (if (aracModu) 1.25f else 1f)
        }
        b.hiz.setTextColor(if (asim && mod == Mod.SURUS) 0xFFFF6B6B.toInt() else ContextCompat.getColor(this, R.color.yazi))
    }

    /** Şerit okları: uygun şeritler altın, diğerleri soluk. */
    private fun seritleriGoster(seritler: List<Serit>?) {
        if (seritler === sonSeritler) return
        sonSeritler = seritler
        val satir = b.seritSatiri
        satir.removeAllViews()
        if (seritler == null || mod != Mod.SURUS) {
            satir.visibility = View.GONE
            return
        }
        val genislik = (if (seritler.size > 6) 36 else 46) * resources.displayMetrics.density
        seritler.forEachIndexed { i, s ->
            if (i > 0) {
                satir.addView(View(this).apply {
                    setBackgroundColor(0x55FFFFFF)
                    layoutParams = LinearLayout.LayoutParams((1 * resources.displayMetrics.density).toInt().coerceAtLeast(1), (28 * resources.displayMetrics.density).toInt())
                })
            }
            satir.addView(TextView(this).apply {
                text = Komutlar.seritOku(s)
                gravity = Gravity.CENTER
                textSize = 26f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(if (s.uygun) ContextCompat.getColor(this@MainActivity, R.color.altin) else 0x66FFFFFF)
                layoutParams = LinearLayout.LayoutParams(genislik.toInt(), LinearLayout.LayoutParams.WRAP_CONTENT)
            })
        }
        satir.visibility = View.VISIBLE
    }

    override fun rotadanCikildi(konum: com.bee.barbarosreis.nav.Konum) {
        val y = hedef ?: return
        if (hesaplaniyor) return
        hesaplaniyor = true
        seslendirici.konus("Rota yeniden hesaplanıyor.", true)
        b.manevraMetni.text = "Rota yeniden hesaplanıyor…"
        val bas = Nokta(konum.lat, konum.lon)
        val yon = if ((konum.hiz ?: 0f) > 3f) konum.yon else null
        val kacin = kapaliBilinen.toList()
        arkaPlanda({ motor.hesapla(bas, y.nokta, yon, kacin) }) { s ->
            hesaplaniyor = false
            // Bu arada sürüş bitip başka hedefe yeni sürüş başladıysa eski hedefin rotası kullanılmaz
            if (mod != Mod.SURUS || hedef !== y) return@arkaPlanda
            s.onSuccess { r ->
                rota = r
                rotayiCiz(r)
                // Elimizdeki olayları yeni rotaya oturt (yeni istek atmadan)
                rotaOlaylari = RotaTrafigi.oturt(r, hamOlaylar)
                olaylariCiz()
                yeniRotayaGec(r)
            }.onFailure {
                HataKaydi.yaz("ROTA", "Yeniden hesap başarısız", it)
                b.manevraMetni.text = "Rota alınamadı, tekrar denenecek"
            }
        }
    }

    override fun varildi() {
        simulasyon?.dur()
        b.root.removeCallbacks(varisBitir)
        b.root.postDelayed(varisBitir, 8000)
    }

    // ---------------------------------------------------------------- Trafik (4. aşama)

    private fun trafigiSifirla() {
        rotaOlaylari = emptyList()
        hamOlaylar = emptyList()
        kapaliBilinen.clear()
        soylenenOlaylar.clear()
        trafikBilinen = false
        olaylariCiz()
    }

    private fun trafikEki(gecikme: Double): String {
        if (!trafikAyar.hazir) return ""
        if (!trafikBilinen) return if (trafikSorguluyor) " · trafik soruluyor…" else ""
        val y = RotaTrafigi.gecikmeYazi(gecikme)
        return if (y.isEmpty()) " · trafik akıcı" else " · trafik $y"
    }

    private fun onizlemeBilgisiniYaz() {
        val r = rota ?: return
        val g = RotaTrafigi.kalanGecikme(rotaOlaylari, 0.0)
        val olaySayisi = rotaOlaylari.count { RotaTrafigi.soz(it) != null }
        val olayYazi = if (olaySayisi > 0) {
            val ilk = rotaOlaylari.first { RotaTrafigi.soz(it) != null }
            "\n⚠ " + RotaTrafigi.kisaAd(ilk.olay.tur) +
                (if (olaySayisi > 1) " ve ${olaySayisi - 1} olay daha" else "")
        } else ""
        b.altBilgi.text = "${Komutlar.mesafeYazi(r.toplam)} · ${Komutlar.sureYazi(r.sure + g)} · " +
            "varış ${varisSaati(r.sure + g)}${trafikEki(g)}$olayYazi"
    }

    /** TomTom'dan rotadaki olayları al; kapalı yol ya da ciddi yoğunluk varsa rotayı değiştir. */
    private fun trafigiYenile() {
        if (!trafikAyar.hazir || trafikSorguluyor) return
        val r = rota ?: return
        val h = hedef ?: return
        val surus = mod == Mod.SURUS
        val k = sonKonum
        val simdi = if (surus && k != null) Nokta(k.latitude, k.longitude) else r.noktalar.first()
        val yon = if (surus && k != null && k.hasBearing() && k.speed > 3f) k.bearing else null
        val ilerleme = if (surus) sonIlerleme else 0.0
        val kacin = kapaliBilinen.toList()
        val anahtar = trafikAyar.anahtar
        trafikSorguluyor = true
        if (mod == Mod.ONIZLEME) onizlemeBilgisiniYaz()
        trafikIscisi.execute {
            val s = runCatching {
                TrafikPlani.degerlendir(anahtar, motor, r, h.nokta, simdi, yon, ilerleme, kacin)
            }
            runOnUiThread {
                trafikSorguluyor = false
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (mod == Mod.SERBEST) return@runOnUiThread
                if (rota !== r) {
                    // Bu sırada rota değişti: yenisi için sor
                    trafigiYenile()
                    return@runOnUiThread
                }
                s.onSuccess { trafigiUygula(r, it) }
                    .onFailure { e ->
                        HataKaydi.yaz("TRAFIK", "Trafik sorgusu başarısız", e)
                        if (mod == Mod.ONIZLEME) onizlemeBilgisiniYaz()
                        if ((e.message ?: "").contains("403") && !trafikHatasiGosterildi) {
                            trafikHatasiGosterildi = true
                            hata("TomTom anahtarı kabul edilmedi. Trafik düğmesine uzun basıp anahtarı kontrol et.")
                        }
                    }
            }
        }
    }

    private fun trafigiUygula(eski: Rota, s: TrafikPlani.Sonuc) {
        trafikBilinen = true
        hamOlaylar = s.hamOlaylar
        // Aynı kapalı yol her 5 dakikada yeniden bildirilir; listeye bir kez girsin
        // (rota isteği en çok 40 nokta taşır, tekrarlar yeni kapalı yolları dışarıda bırakmasın)
        for (n in s.kapaliNoktalar) {
            if (kapaliBilinen.none { com.bee.barbarosreis.rota.Geo.mesafe(it, n) < 100 }) kapaliBilinen.add(n)
        }
        if (mod == Mod.SURUS && simulasyon == null) SurusOrtak.kacin = kapaliBilinen.toList()
        var olaylar = s.olaylar
        if (s.rota !== eski && mod == Mod.SURUS && simulasyon != null) {
            // Deneme sürüşü eski rotada ilerliyor; rotayı değiştirme, sadece uyar
            olaylar = RotaTrafigi.oturt(eski, s.hamOlaylar)
            s.mesaj?.let { Toast.makeText(this, "Gerçek sürüşte: $it", Toast.LENGTH_LONG).show() }
        } else if (s.rota !== eski) {
            rota = s.rota
            rotayiCiz(s.rota)
            if (mod == Mod.SURUS) {
                sonIlerleme = 0.0
                yeniRotayaGec(s.rota)
            } else {
                kameraySigdir(s.rota)
            }
        }
        val rotaDegisti = rota === s.rota && s.rota !== eski
        rotaOlaylari = olaylar
        olaylariCiz()
        if (rotaDegisti) s.mesaj?.let { m ->
            if (mod == Mod.SURUS) seslendirici.konus(m, false)
            Toast.makeText(this, m, Toast.LENGTH_LONG).show()
        }
        if (mod == Mod.SURUS) sonKonum?.let { yonlendirici.konumGeldi(it) }
        else onizlemeBilgisiniYaz()
    }

    private fun olaylariCiz() {
        val ck = olayCizgiKaynagi ?: return
        val nk = olayNoktaKaynagi ?: return
        val cizgiler = ArrayList<Feature>()
        val noktalar = ArrayList<Feature>()
        for (o in rotaOlaylari) {
            val renk = RotaTrafigi.renk(o.olay)
            val n = o.olay.noktalar
            if (n.size >= 2) {
                val f = Feature.fromGeometry(LineString.fromLngLats(n.map { Point.fromLngLat(it.lon, it.lat) }))
                f.addStringProperty("renk", renk)
                cizgiler.add(f)
            }
            val p = Feature.fromGeometry(Point.fromLngLat(n.first().lon, n.first().lat))
            p.addStringProperty("renk", renk)
            noktalar.add(p)
        }
        ck.setGeoJson(FeatureCollection.fromFeatures(cizgiler))
        nk.setGeoJson(FeatureCollection.fromFeatures(noktalar))
    }

    /** TomTom trafik akış renklerini haritaya ekler (yazıların altına). */
    private fun akisKatmaniniKur(stil: Style) {
        if (!trafikAyar.hazir || !trafikAyar.katmanAcik) return
        if (stil.getSource(AKIS) != null) return
        val kareler = TileSet("2.2.0", TomTom.akisKaresi(trafikAyar.anahtar, aktifGece ?: gece()))
        stil.addSource(RasterSource(AKIS, kareler, 256))
        val katman = RasterLayer(AKIS, AKIS).withProperties(PropertyFactory.rasterOpacity(0.9f))
        val ilkYazi = stil.layers.firstOrNull { it is SymbolLayer }?.id
        if (ilkYazi != null) stil.addLayerBelow(katman, ilkYazi) else stil.addLayer(katman)
    }

    private fun akisKatmaniniKaldir(stil: Style) {
        stil.removeLayer(AKIS)
        stil.removeSource(AKIS)
    }

    private fun trafikDugmesiniGuncelle() {
        b.trafikDugmesi.text = getString(
            when {
                !trafikAyar.hazir -> R.string.trafik
                trafikAyar.katmanAcik -> R.string.trafik_acik
                else -> R.string.trafik_kapali
            }
        )
    }

    private fun trafikDugmesineBasildi() {
        if (!trafikAyar.hazir) {
            anahtarPenceresi()
            return
        }
        trafikAyar.katmanAcik = !trafikAyar.katmanAcik
        map?.style?.let { st -> if (trafikAyar.katmanAcik) akisKatmaniniKur(st) else akisKatmaniniKaldir(st) }
        trafikDugmesiniGuncelle()
    }

    private fun anahtarPenceresi() {
        val dp = { v: Int -> TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics).toInt() }
        val kutu = EditText(this).apply {
            setText(trafikAyar.anahtar)
            hint = "TomTom API anahtarı"
            isSingleLine = true
            textSize = 15f
        }
        val kap = LinearLayout(this).apply {
            setPadding(dp(22), dp(4), dp(22), 0)
            addView(kutu, LinearLayout.LayoutParams(-1, -2))
        }
        MaterialAlertDialogBuilder(this)
            .setTitle("Trafik bilgisi (TomTom)")
            .setMessage(
                "Trafik renkleri, kaza, yol çalışması ve kapalı yol uyarıları TomTom'dan gelir.\n\n" +
                    "1. developer.tomtom.com'da ücretsiz hesap aç.\n" +
                    "2. Panelde \"API Keys\" bölümündeki anahtarı kopyala.\n" +
                    "3. Buraya yapıştırıp Kaydet'e bas.\n\n" +
                    "Anahtar sadece bu telefonda saklanır. Silmek için kutuyu boşaltıp kaydet."
            )
            .setView(kap)
            .setPositiveButton("Kaydet") { _, _ ->
                trafikAyar.anahtar = kutu.text.toString()
                trafikAyar.katmanAcik = true
                trafikHatasiGosterildi = false
                map?.style?.let { st ->
                    akisKatmaniniKaldir(st)
                    akisKatmaniniKur(st)
                }
                trafikDugmesiniGuncelle()
                if (trafikAyar.hazir) trafigiYenile() else trafigiSifirla()
            }
            .setNeutralButton("Siteyi aç") { _, _ ->
                runCatching {
                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://developer.tomtom.com/")))
                }
            }
            .setNegativeButton("Vazgeç", null)
            .show()
    }

    // ---------------------------------------------------------------- Ekran kapalıyken

    private fun bildirimIzniniSor() {
        if (Build.VERSION.SDK_INT < 33) return
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED) return
        val ayar = getSharedPreferences("ayar", MODE_PRIVATE)
        if (ayar.getBoolean("bildirim_soruldu", false)) return
        ayar.edit().putBoolean("bildirim_soruldu", true).apply()
        bildirimIzniIste.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    /** Bildirimde sıradaki manevra; sadece yazı değişince yenilenir. */
    private fun bildirimiGuncelle(d: Yonlendirici.Durum, gecikme: Double) {
        val (baslik, metin, anahtar) = SurusServisi.bildirimYazisi(d, gecikme)
        if (anahtar == sonBildirim) return
        sonBildirim = anahtar
        SurusServisi.guncelle(this, baslik, metin)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (SurusServisi.bitirIstegiMi(intent) && mod == Mod.SURUS) surusuBitir()
    }

    // ---------------------------------------------------------------- Menü, Ev / İş

    private fun menuyuAc(v: View) {
        val p = PopupMenu(this, v)
        p.menu.add(0, 1, 0, "Çevrimdışı harita")
        p.menu.add(0, 2, 1, "Harita görünümü: " + when (gorunum) {
            "gunduz" -> "Gündüz"; "gece" -> "Gece"; else -> "Otomatik"
        })
        p.menu.add(0, 3, 2, "Trafik anahtarı")
        p.menu.add(0, 4, 3, "Ev ve İş adresleri")
        p.menu.add(0, 5, 4, "Sürüşte büyük düğmeler: " + if (buyukEkran) "açık" else "kapalı")
        p.menu.add(0, 6, 5, "Haritada hata bildir")
        if (hataBildirimi.gonderilenler.isNotEmpty() || hataBildirimi.bekleyenSayisi > 0) {
            p.menu.add(0, 7, 6, "Bildirimlerim")
        }
        p.menu.add(0, 8, 7, if (HataKaydi.bos) "Hata kaydı" else "Hata kaydı •")
        p.menu.add(0, 9, 8, "Arka planda çalışma" + if (pilKisitli()) " •" else "")
        p.menu.add(0, 10, 9, "Sesli yönlendirme: " + if (seslendirici.kayitliSes) "Yazgı" else "Telefonun sesi")
        p.menu.add(0, 11, 10, "Ses düzeyi: " + SesDuzeyi.adlar[seslendirici.duzey(seslendirici.cikis()).coerceIn(SesDuzeyi.adlar.indices)].lowercase(java.util.Locale("tr", "TR")))
        p.setOnMenuItemClickListener {
            when (it.itemId) {
                1 -> veriPenceresi()
                2 -> gorunumPenceresi()
                3 -> anahtarPenceresi()
                4 -> evIsBilgisi()
                5 -> {
                    buyukEkran = !buyukEkran
                    Toast.makeText(this, if (buyukEkran) "Sürüşte büyük yazı ve düğmeler" else "Sürüşte normal boyut", Toast.LENGTH_SHORT).show()
                }
                6 -> bildirmeyeBasla()
                7 -> bildirimlerim()
                8 -> hataKaydiPenceresi()
                9 -> pilAyariniSor(ilkSefer = false)
                10 -> sesPenceresi()
                11 -> sesDuzeyiPenceresi()
            }
            true
        }
        p.show()
    }

    private fun sesPenceresi() {
        if (!seslendirici.kayitliVar) {
            Toast.makeText(this, "Kayıtlı ses bu sürümde açılamadı; telefonun sesi kullanılıyor", Toast.LENGTH_LONG).show()
            return
        }
        val secenekler = arrayOf("Yazgı (kadın, insancıl ses)", "Telefonun Türkçe sesi")
        MaterialAlertDialogBuilder(this)
            .setTitle("Sesli yönlendirme")
            .setSingleChoiceItems(secenekler, if (seslendirici.kayitliSes) 0 else 1) { d, i ->
                seslendirici.kayitliSes = i == 0
                d.dismiss()
                if (!seslendirici.sessiz) seslendirici.konus("300 metre sonra sağa dönün. Sağdaki iki şeridi kullanın.", true)
            }
            .setNeutralButton("Yol adları" + if (seslendirici.yolAdiSayisi > 0) " ✓" else "") { _, _ -> yolAdlariPenceresi() }
            .setNegativeButton("Kapat", null)
            .show()
    }

    /** Yönlendirme sesinin düzeyi; şu anki çıkış (hoparlör / Bluetooth / kablolu) için ayrı saklanır. */
    private fun sesDuzeyiPenceresi() {
        val c = seslendirici.cikis()
        MaterialAlertDialogBuilder(this)
            .setTitle("Ses düzeyi: ${c.ad}")
            .setSingleChoiceItems(SesDuzeyi.adlar, seslendirici.duzey(c)) { _, i ->
                seslendirici.duzeyYaz(c, i)
                if (!seslendirici.sessiz) seslendirici.konus("300 metre sonra sağa dönün.", true)
            }
            .setPositiveButton("Tamam", null)
            .setNeutralButton("Bilgi") { _, _ ->
                MaterialAlertDialogBuilder(this)
                    .setTitle("Ses düzeyi")
                    .setMessage(
                        "Telefon hoparlörü, Bluetooth (araç) ve kablolu çıkış için ayrı ayrı saklanır; " +
                            "araca bağlanınca araçtaki düzey kendiliğinden kullanılır. Değiştirmek için o çıkış " +
                            "bağlıyken bu pencereyi açın.\n\n\"Yüksek\" ve \"Çok yüksek\" Yazgı sesinde müziğin üstüne " +
                            "çıkar; telefonun Türkçe sesinde yalnızca kısma çalışır. Genel ses, telefonun ses tuşlarıyla."
                    )
                    .setPositiveButton("Tamam", null)
                    .show()
            }
            .show()
    }

    /** Bölge yol adı ses paketi: adlar da Yazgı sesiyle söylenir. */
    private fun yolAdlariPenceresi() {
        val paket = com.bee.barbarosreis.ses.SesPaketi(this)
        val mb = { b: Long -> String.format(java.util.Locale("tr", "TR"), "%.0f MB", b / 1048576.0) }
        var secilen: com.bee.barbarosreis.ses.SesPaketi.Bilgi? = null
        val pencere = MaterialAlertDialogBuilder(this)
            .setTitle("Yol adları Yazgı sesiyle")
            .setMessage(
                (if (paket.kurulu)
                    "Kurulu: ${seslendirici.yolAdiSayisi} yol adı (${paket.kuruluBolge}), ${mb(paket.boyut())}.\n\n"
                else "Şimdi yol adları telefonun sesiyle okunuyor (bir cümlede iki ses).\n\n") +
                    "Paket, bölgedeki yol adlarını da Yazgı sesiyle söyletir. Pakette olmayan adlar telefonun sesiyle okunur.\n\nDenetleniyor…"
            )
            .setPositiveButton("İndir") { _, _ -> secilen?.let { yolAdlariniIndir(paket, it) } }
            .setNegativeButton("Kapat", null)
            .apply { if (paket.kurulu) setNeutralButton("Sil") { _, _ ->
                paket.sil(); seslendirici.paketiYenile()
                Toast.makeText(this@MainActivity, "Yol adı paketi silindi", Toast.LENGTH_SHORT).show()
            } }
            .show()
        pencere.getButton(android.content.DialogInterface.BUTTON_POSITIVE)?.visibility = View.GONE
        Thread {
            val bilgi = try { paket.bilgiGetir() } catch (e: Exception) {
                HataKaydi.yaz("SES", "Yol adı paketi bilgisi alınamadı: ${e.message}"); null
            }
            runOnUiThread {
                if (isFinishing || isDestroyed || !pencere.isShowing) return@runOnUiThread
                val bas = if (paket.kurulu)
                    "Kurulu: ${seslendirici.yolAdiSayisi} yol adı (${paket.kuruluBolge}), ${mb(paket.boyut())}.\n\n"
                else "Şimdi yol adları telefonun sesiyle okunuyor (bir cümlede iki ses).\n\n"
                when {
                    bilgi == null -> pencere.setMessage(bas + "Paket bilgisi alınamadı (internet yok ya da paket henüz hazır değil).")
                    paket.kurulu && paket.kuruluSurum >= bilgi.surum -> pencere.setMessage(bas + "Paket güncel.")
                    else -> {
                        pencere.setMessage(bas + (if (paket.kurulu) "Yeni sürüm var: " else "") +
                            "${bilgi.adet} yol adı (${bilgi.bolge}), ${mb(bilgi.boyut)}. Wi-Fi önerilir.")
                        secilen = bilgi
                        pencere.getButton(android.content.DialogInterface.BUTTON_POSITIVE)?.apply {
                            text = if (paket.kurulu) "Güncelle" else "İndir"
                            visibility = View.VISIBLE
                        }
                    }
                }
            }
        }.start()
    }

    private fun yolAdlariniIndir(paket: com.bee.barbarosreis.ses.SesPaketi, bilgi: com.bee.barbarosreis.ses.SesPaketi.Bilgi) {
        val iptal = java.util.concurrent.atomic.AtomicBoolean(false)
        val ilerleme = MaterialAlertDialogBuilder(this)
            .setTitle("Yol adları indiriliyor")
            .setMessage("Başlıyor…")
            .setCancelable(false)
            .setNegativeButton("Vazgeç") { _, _ -> iptal.set(true) }
            .show()
        Thread {
            val hata = try {
                paket.indirKur(bilgi, { n, t ->
                    runOnUiThread {
                        if (ilerleme.isShowing) ilerleme.setMessage(
                            if (t > 0) "%${n * 100 / t}  (${n / 1048576} / ${t / 1048576} MB)" else "${n / 1048576} MB"
                        )
                    }
                }, { iptal.get() })
                null
            } catch (e: com.bee.barbarosreis.ses.SesPaketi.Iptal) {
                ""
            } catch (e: Exception) {
                HataKaydi.yaz("SES", "Yol adı paketi indirilemedi: ${e.message}")
                e.message ?: "bilinmeyen hata"
            }
            if (hata == null) seslendirici.paketiYenile()
            runOnUiThread {
                if (ilerleme.isShowing) ilerleme.dismiss()
                if (isFinishing || isDestroyed) return@runOnUiThread
                when {
                    hata == null -> {
                        Toast.makeText(this, "${bilgi.adet} yol adı kuruldu", Toast.LENGTH_LONG).show()
                        val ornek = try {
                            com.bee.barbarosreis.ses.SesPaketi.dizin(this).keys.firstOrNull { it.contains(' ') && !it.any(Char::isDigit) }
                        } catch (_: Exception) { null } ?: "Atatürk Caddesi"
                        if (!seslendirici.sessiz) b.root.postDelayed({
                            seslendirici.konus("200 metre sonra sağa dönün. $ornek.", true)
                        }, 1500)
                    }
                    hata.isNotEmpty() -> Toast.makeText(this, "İndirilemedi: $hata", Toast.LENGTH_LONG).show()
                }
            }
        }.start()
    }

    private fun gorunumPenceresi() {
        val secenekler = arrayOf("Otomatik (gün batımına göre)", "Hep gündüz", "Hep gece")
        val kodlar = arrayOf("oto", "gunduz", "gece")
        MaterialAlertDialogBuilder(this)
            .setTitle("Harita görünümü")
            .setSingleChoiceItems(secenekler, kodlar.indexOf(gorunum).coerceAtLeast(0)) { d, i ->
                gorunum = kodlar[i]
                d.dismiss()
                if (gece() != aktifGece) stiliYukle()
            }
            .setNegativeButton("Vazgeç", null)
            .show()
    }

    private fun evIsBilgisi() {
        val ev = kayitlar.ev?.baslik ?: "kayıtlı değil"
        val is_ = kayitlar.is_?.baslik ?: "kayıtlı değil"
        MaterialAlertDialogBuilder(this)
            .setTitle("Ev ve İş")
            .setMessage(
                "🏠 Ev: $ev\n💼 İş: $is_\n\n" +
                    "Kaydetmek için yeri arayıp seç (ya da haritada uzun bas), " +
                    "sonra alttaki kartta ☆ işaretine dokun."
            )
            .setPositiveButton("Tamam", null)
            .apply {
                if (kayitlar.ev != null || kayitlar.is_ != null) setNeutralButton("Sil") { _, _ ->
                    kayitlar.ev = null; kayitlar.is_ = null
                    Toast.makeText(this@MainActivity, "Ev ve İş silindi", Toast.LENGTH_SHORT).show()
                }
            }
            .show()
    }

    private fun kaydetPenceresi() {
        val y = hedef ?: return
        MaterialAlertDialogBuilder(this)
            .setTitle(y.baslik)
            .setItems(arrayOf("🏠 Ev olarak kaydet", "💼 İş olarak kaydet")) { _, i ->
                if (i == 0) kayitlar.ev = y else kayitlar.is_ = y
                Toast.makeText(this, if (i == 0) "Ev kaydedildi" else "İş kaydedildi", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Vazgeç", null)
            .show()
    }

    /** Arama kutusu boşken: Ev, İş ve son gidilen yerler. */
    private fun kisayollariGoster() {
        val kap = b.sonucListesi
        kap.removeAllViews()
        val ev = kayitlar.ev
        val is_ = kayitlar.is_
        val sonlar = kayitlar.sonlar
        if (ev == null && is_ == null && sonlar.isEmpty()) {
            b.sonucKart.visibility = View.GONE
            return
        }
        ev?.let { kap.addView(satir("🏠  Ev", it.baslik, it)) }
        is_?.let { kap.addView(satir("💼  İş", it.baslik, it)) }
        sonlar.forEach { y ->
            val s = satir("🕘  ${y.baslik}", y.ayrinti, y)
            s.setOnLongClickListener {
                MaterialAlertDialogBuilder(this)
                    .setTitle(y.baslik)
                    .setMessage("Son gidilenlerden silinsin mi?")
                    .setPositiveButton("Sil") { _, _ -> kayitlar.sondanSil(y); kisayollariGoster() }
                    .setNegativeButton("Vazgeç", null)
                    .show()
                true
            }
            kap.addView(s)
        }
        b.sonucKart.visibility = View.VISIBLE
        geriyiGuncelle()
    }

    // ---------------------------------------------------------------- Yatay düzen, araç ekranı (v0.8)

    private fun yatay(): Boolean =
        resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

    /** Yatayda soldaki panellerin genişliği (px). */
    private fun panelGenisligi(): Int =
        dp(minOf(420f, resources.configuration.screenWidthDp * 0.46f).roundToInt())

    /**
     * Dikeyde paneller üstte ve altta tam genişlik; yatayda (araç tutucusu) soldaki sütunda,
     * harita ve ok sağda kalır. Hız göstergesi yatayda sağ alta geçer.
     */
    private fun duzeniUygula() {
        val y = yatay()
        val m = dp(12)
        val cs = ConstraintSet()
        cs.clone(b.root)
        for (id in intArrayOf(R.id.ustAlan, R.id.altKart, R.id.bildirKart)) {
            if (y) {
                cs.constrainWidth(id, panelGenisligi())
                cs.clear(id, ConstraintSet.END)
            } else {
                cs.constrainWidth(id, 0)
                cs.connect(id, ConstraintSet.END, ConstraintSet.PARENT_ID, ConstraintSet.END, m)
            }
        }
        if (y) {
            cs.connect(R.id.yonDugmesi, ConstraintSet.TOP, ConstraintSet.PARENT_ID, ConstraintSet.TOP, m)
            cs.clear(R.id.hizPaneli, ConstraintSet.START)
            cs.connect(R.id.hizPaneli, ConstraintSet.END, ConstraintSet.PARENT_ID, ConstraintSet.END, m)
            cs.connect(R.id.hizPaneli, ConstraintSet.BOTTOM, ConstraintSet.PARENT_ID, ConstraintSet.BOTTOM, m)
            cs.clear(R.id.hizSiniri, ConstraintSet.START)
            cs.connect(R.id.hizSiniri, ConstraintSet.END, R.id.hizPaneli, ConstraintSet.START, m)
            cs.connect(R.id.hizSiniri, ConstraintSet.BOTTOM, R.id.hizPaneli, ConstraintSet.BOTTOM, 0)
            cs.connect(R.id.takipDugmesi, ConstraintSet.BOTTOM, R.id.hizPaneli, ConstraintSet.TOP, m)
        } else {
            cs.connect(R.id.yonDugmesi, ConstraintSet.TOP, R.id.ustAlan, ConstraintSet.BOTTOM, dp(8))
            cs.clear(R.id.hizPaneli, ConstraintSet.END)
            cs.connect(R.id.hizPaneli, ConstraintSet.START, ConstraintSet.PARENT_ID, ConstraintSet.START, m)
            cs.connect(R.id.hizPaneli, ConstraintSet.BOTTOM, R.id.altKart, ConstraintSet.TOP, m)
            cs.clear(R.id.hizSiniri, ConstraintSet.END)
            cs.connect(R.id.hizSiniri, ConstraintSet.START, ConstraintSet.PARENT_ID, ConstraintSet.START, m)
            cs.connect(R.id.hizSiniri, ConstraintSet.BOTTOM, R.id.hizPaneli, ConstraintSet.TOP, dp(8))
            cs.connect(R.id.takipDugmesi, ConstraintSet.BOTTOM, R.id.altKart, ConstraintSet.TOP, m)
        }
        cs.applyTo(b.root)
        map?.uiSettings?.setCompassMargins(0, if (y) dp(120) else 560, 32, 0)
        // Boyutlar yerleşince kamerayı yeniden ayarla
        b.root.post {
            if (takipte) kameraDolgusu()
            else if (mod == Mod.ONIZLEME) rota?.let { kameraySigdir(it) }
        }
    }

    /**
     * Takipte okun ekrandaki yeri. Sürüşte (gidiş yönü yukarı) ok aşağı alınır, ileri yol daha
     * çok görünür; yatayda ok sol paneldeki kartların sağına kayar.
     */
    private fun kameraDolgusu() {
        val lc = map?.locationComponent ?: return
        if (!lc.isLocationComponentActivated) return
        val h = b.root.height.toDouble()
        val sol = if (yatay() && mod == Mod.SURUS) (panelGenisligi() + dp(12)).toDouble() else 0.0
        val ust = when {
            mod != Mod.SURUS || !yonYukari || h <= 0 -> 0.0
            yatay() -> h * 0.30
            else -> h * 0.38
        }
        lc.paddingWhileTracking(doubleArrayOf(sol, ust, 0.0, 0.0), 600)
    }

    /** Sürüşte büyük yazı ve düğmeler (araç tutucusunda kolay okuma ve dokunma). */
    private fun aracEkrani(acik: Boolean) {
        aracModu = acik
        val f = if (acik) 1f else 0f
        fun boy(normal: Float, buyuk: Float) = normal + (buyuk - normal) * f
        b.okIsareti.textSize = boy(48f, 64f)
        b.okIsareti.layoutParams = b.okIsareti.layoutParams.apply { width = dp(if (acik) 82 else 64) }
        b.manevraMesafe.textSize = boy(30f, 40f)
        b.manevraMetni.textSize = boy(18f, 23f)
        b.yolAdi.textSize = boy(15f, 18f)
        b.hiz.textSize = boy(40f, 52f)
        b.altBaslik.textSize = boy(20f, 26f)
        b.altBilgi.textSize = boy(15f, 18f)
        val yukseklik = if (acik) dp(64) else dugmeIlkYukseklik
        for (d in listOf(b.anaDugme, b.genelBakisDugmesi, b.sesDugmesi, b.denemeDugmesi)) {
            d.textSize = boy(14f, 18f)
            d.minHeight = yukseklik
            d.minimumHeight = yukseklik
        }
        for (d in listOf(b.yonDugmesi, b.trafikDugmesi)) {
            d.textSize = boy(12f, 15f)
            d.minHeight = if (acik) dp(56) else dugmeIlkYukseklik
            d.minimumHeight = d.minHeight
        }
        val levha = dp(if (acik) 76 else 62)
        b.hizSiniri.layoutParams = b.hizSiniri.layoutParams.apply { width = levha; height = levha }
    }

    private fun sesDugmesiniYaz() {
        b.sesDugmesi.text = if (seslendirici.sessiz) "🔇" else "🔊"
        b.sesDugmesi.contentDescription = getString(if (seslendirici.sessiz) R.string.ses_kapali else R.string.ses_acik)
    }

    /** Sürüşte bütün rotayı gösterir; 12 sn sonra (ya da "Yola dön" ile) takibe döner. */
    private fun genelBakis() {
        val r = rota ?: return
        val lc = map?.locationComponent
        if (lc != null && lc.isLocationComponentActivated) lc.cameraMode = CameraMode.NONE
        takibiBirak()
        genelBakista = true
        b.genelBakisDugmesi.text = getString(R.string.yola_don)
        kameraySigdir(r)
        b.root.removeCallbacks(genelBakisBitir)
        b.root.postDelayed(genelBakisBitir, 12_000)
    }

    // ---------------------------------------------------------------- Haritada hata bildirme (v0.8)

    private fun bildirmeyeBasla() {
        sonuclariKapat()
        bildirmede = true
        val lc = map?.locationComponent
        if (lc != null && lc.isLocationComponentActivated) lc.cameraMode = CameraMode.NONE
        takipte = false
        b.takipDugmesi.hide()
        b.altKart.visibility = View.GONE
        b.nisangah.visibility = View.VISIBLE
        b.bildirKart.visibility = View.VISIBLE
        geriyiGuncelle()
    }

    private fun bildirmeyiKapat() {
        bildirmede = false
        b.nisangah.visibility = View.GONE
        b.bildirKart.visibility = View.GONE
        if (mod == Mod.ONIZLEME) b.altKart.visibility = View.VISIBLE
        geriyiGuncelle()
        if (mod == Mod.SERBEST) takibeGec() else b.takipDugmesi.show()
    }

    private fun bildirimPenceresi() {
        val m = map ?: return
        val ekran = android.graphics.PointF(b.mapView.width / 2f, b.mapView.height / 2f)
        val p = m.projection.fromScreenLocation(ekran)
        val nokta = Nokta(p.latitude, p.longitude)
        val secim = android.widget.RadioGroup(this)
        HataBildirimi.TURLER.forEachIndexed { i, (ad, _) ->
            secim.addView(android.widget.RadioButton(this).apply {
                id = 1000 + i
                text = ad
                textSize = 16f
                minHeight = dp(44)
            })
        }
        val kutu = EditText(this).apply {
            hint = "Ne yanlış? (isteğe bağlı) Örn: köprü yapıldı, sınır 50 değil 70"
            textSize = 15f
            minLines = 2
            maxLines = 4
        }
        val kap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(4), dp(22), 0)
            addView(secim)
            addView(kutu, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
            addView(TextView(this@MainActivity).apply {
                text = "Bildirim OpenStreetMap'e herkese açık not olarak gider; adın ve konum " +
                    "geçmişin gitmez, sadece bu nokta ve yazdığın. Gönüllüler düzeltince " +
                    "sonraki aylık harita güncellemesiyle uygulamaya gelir."
                textSize = 12f
                setPadding(0, dp(8), 0, 0)
            })
        }
        val pencere = MaterialAlertDialogBuilder(this)
            .setTitle("Bu noktada ne yanlış?")
            .setView(android.widget.ScrollView(this).apply { addView(kap) })
            .setPositiveButton("Gönder", null)
            .setNegativeButton("Vazgeç", null)
            .create()
        pencere.setOnShowListener {
            pencere.getButton(android.content.DialogInterface.BUTTON_POSITIVE).setOnClickListener {
                val tur = secim.checkedRadioButtonId - 1000
                if (tur !in HataBildirimi.TURLER.indices) {
                    Toast.makeText(this, "Önce hata türünü seç.", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                pencere.dismiss()
                bildirimiGonder(nokta, tur, kutu.text.toString())
            }
        }
        pencere.show()
    }

    private fun bildirimiGonder(n: Nokta, tur: Int, aciklama: String) {
        val surum = runCatching { packageManager.getPackageInfo(packageName, 0).versionName }
            .getOrNull() ?: "?"
        val metin = HataBildirimi.metin(tur, aciklama, surum)
        val baslik = HataBildirimi.TURLER[tur].first
        bildirmeyiKapat()
        Toast.makeText(this, "Bildirim gönderiliyor…", Toast.LENGTH_SHORT).show()
        bildirimIscisi.execute {
            val id = hataBildirimi.gonder(n, baslik, metin)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (id != null) {
                    Toast.makeText(this, "Teşekkürler, bildirim gönderildi (not #$id).", Toast.LENGTH_LONG).show()
                } else {
                    Toast.makeText(this, "İnternet yok ya da OSM'ye ulaşılamadı. Bildirim saklandı; bağlantı gelince kendiliğinden gönderilecek.", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun bekleyenBildirimleriGonder() {
        if (!::hataBildirimi.isInitialized || hataBildirimi.bekleyenSayisi == 0) return
        bildirimIscisi.execute {
            val giden = hataBildirimi.bekleyenleriGonder()
            if (giden > 0) runOnUiThread {
                if (!isFinishing) Toast.makeText(this, "Bekleyen $giden harita bildirimi gönderildi.", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun bildirimlerim() {
        val liste = hataBildirimi.gonderilenler
        val bekleyen = hataBildirimi.bekleyenSayisi
        val bicim = SimpleDateFormat("dd.MM HH:mm", Locale("tr", "TR"))
        val satirlar = liste.map { "${bicim.format(Date(it.zaman))} · ${it.baslik} · #${it.id}" }.toTypedArray()
        MaterialAlertDialogBuilder(this)
            .setTitle(if (bekleyen > 0) "Bildirimlerim ($bekleyen gönderilmeyi bekliyor)" else "Bildirimlerim")
            .setItems(satirlar) { _, i ->
                runCatching {
                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(HataBildirimi.notAdresi(liste[i].id))))
                }
            }
            .setPositiveButton("Tamam", null)
            .apply { if (liste.isEmpty()) setMessage("Henüz gönderilen yok. İnternet gelince gönderilecek.") }
            .show()
    }

    // ---------------------------------------------------------------- Hata kaydı

    private fun hataKaydiPenceresi() {
        val metin = HataKaydi.oku()
        val yazi = TextView(this).apply {
            text = if (metin.length > 12_000) "…\n" + metin.takeLast(12_000) else metin
            textSize = 12f
            setTextIsSelectable(true)
            typeface = Typeface.MONOSPACE
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.yazi))
            setPadding(dp(20), dp(8), dp(20), dp(8))
        }
        val kaydirici = android.widget.ScrollView(this).apply { addView(yazi) }
        MaterialAlertDialogBuilder(this)
            .setTitle("Hata kaydı")
            .setView(kaydirici)
            .setPositiveButton("Paylaş") { _, _ ->
                val i = Intent(Intent.ACTION_SEND).setType("text/plain")
                    .putExtra(Intent.EXTRA_SUBJECT, "Barbaros Reis hata kaydı")
                    .putExtra(Intent.EXTRA_TEXT, metin.takeLast(90_000))
                runCatching { startActivity(Intent.createChooser(i, "Hata kaydını paylaş")) }
            }
            .setNeutralButton("Temizle") { _, _ ->
                HataKaydi.temizle()
                Toast.makeText(this, "Hata kaydı temizlendi.", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Kapat", null)
            .show()
        // En yeni kayıtlar altta: sona kaydır
        kaydirici.post { kaydirici.fullScroll(View.FOCUS_DOWN) }
    }

    // ---------------------------------------------------------------- Yarım kalan yolculuk

    /** Uygulama sürüş sırasında kapatıldıysa (HyperOS, bölünmüş ekran) devam etmeyi sorar. */
    private fun devamiSor() {
        if (devamSoruldu || mod != Mod.SERBEST) return
        devamSoruldu = true
        if (geriAl()) return
        val y = yolculukKaydi.yarimKalan() ?: return
        HataKaydi.yaz("YOLCULUK", "Yarım kalan yolculuk bulundu (uygulama sürüşte kapanmış)")
        MaterialAlertDialogBuilder(this)
            .setTitle("Yolculuğa devam et?")
            .setMessage("Uygulama sürüş sırasında kapandı.\nHedef: ${y.baslik}")
            .setPositiveButton("Devam et") { _, _ ->
                devamHedefi = y
                if (sonKonum != null) devamEt()
                else Toast.makeText(this, "Konum bekleniyor…", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Hayır") { _, _ -> yolculukKaydi.sil() }
            .setCancelable(false)
            .show()
    }

    /**
     * Ekran kapalıyken yönlendirmeyi hizmet yürütüyorduysa rotayı ondan alır ve sürüşü
     * soru sormadan sürdürür. Hizmet henüz rota bulamadıysa hedefe yeni rota alınır.
     */
    private fun geriAl(): Boolean {
        val a = SurusServisi.geriAl() ?: return false
        val y = a.hedef
        val r = a.rota
        seslendirici.sessiz = a.sessiz
        if (r == null) {
            devamHedefi = y
            if (sonKonum != null) devamEt()
            return true
        }
        hedef = y
        rota = r
        trafigiSifirla()
        hedefiCiz(y)
        rotayiCiz(r)
        surusuBaslat(deneme = false, ilk = false)
        return true
    }

    // ---------------------------------------------------------------- Pil tasarrufu (HyperOS)

    private fun xiaomi(): Boolean =
        Build.MANUFACTURER.equals("Xiaomi", true) || Build.BRAND.equals("Redmi", true) ||
            Build.BRAND.equals("POCO", true)

    /** Android'in pil iyileştirmesi bu uygulamayı kısıtlıyor mu? */
    private fun pilKisitli(): Boolean {
        val pm = getSystemService(PowerManager::class.java) ?: return false
        return !pm.isIgnoringBatteryOptimizations(packageName)
    }

    /**
     * HyperOS pil tasarrufu sürüşte hizmeti kapatabilir. İlk gerçek sürüşten sonra bir kez,
     * sonra da ⋮ → "Arka planda çalışma" ile istenince sorulur.
     */
    private fun pilAyariniSor(ilkSefer: Boolean) {
        val ayar = getSharedPreferences("ayar", MODE_PRIVATE)
        if (ilkSefer && (ayar.getBoolean("pil_soruldu", false) || !pilKisitli())) return
        ayar.edit().putBoolean("pil_soruldu", true).apply()
        val kisitli = pilKisitli()
        val metin = buildString {
            append(
                if (kisitli) "Telefon pil tasarrufu için Barbaros Reis'i arka planda durdurabilir; " +
                    "o zaman ekran kapalıyken sesli yönlendirme kesilir.\n\n"
                else "Pil kısıtlaması kapalı. \n\n"
            )
            if (xiaomi()) append(
                "Xiaomi / HyperOS'ta iki ayar gerekir:\n" +
                    "1) Pil tasarrufu → \"Kısıtlama yok\"\n" +
                    "2) Otomatik başlatma → açık"
            ) else append("Pil iyileştirmesinden muaf tutmanız önerilir.")
        }
        val d = MaterialAlertDialogBuilder(this)
            .setTitle("Arka planda çalışma")
            .setMessage(metin)
            .setPositiveButton(if (kisitli) "Pil ayarı" else "Uygulama ayarları") { _, _ -> pilAyariniAc(kisitli) }
            .setNegativeButton("Sonra", null)
        if (xiaomi()) d.setNeutralButton("Otomatik başlatma") { _, _ -> otomatikBaslatmayiAc() }
        d.show()
    }

    @SuppressLint("BatteryLife")
    private fun pilAyariniAc(kisitli: Boolean) {
        val denenecek = buildList {
            if (kisitli) add(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
            if (xiaomi()) add(
                Intent("miui.intent.action.HIDDEN_APPS_CONFIG_ACTIVITY")
                    .putExtra("package_name", packageName)
                    .putExtra("package_label", getString(R.string.app_name))
            )
            add(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        }
        ayarAc(denenecek)
    }

    private fun otomatikBaslatmayiAc() {
        ayarAc(listOf(
            Intent().setComponent(ComponentName(
                "com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity")),
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")),
        ))
    }

    private fun ayarAc(denenecek: List<Intent>) {
        for (i in denenecek) {
            if (runCatching { startActivity(i) }.isSuccess) return
        }
        hata("Ayar açılamadı. Ayarlar → Uygulamalar → Barbaros Reis")
    }

    /** Konum geldikten sonra kaydedilen hedefe yeni rota alıp sürüşü kendiliğinden başlatır. */
    private fun devamEt() {
        val y = devamHedefi ?: return
        devamHedefi = null
        if (mod != Mod.SERBEST) return
        otoBasla = true
        hedefSec(y)
    }

    // ---------------------------------------------------------------- Yardımcılar

    private fun <T> arkaPlanda(is_: () -> T, sonra: (Result<T>) -> Unit) {
        isci.execute {
            val s = runCatching(is_)
            runOnUiThread { if (!isFinishing && !isDestroyed) sonra(s) }
        }
    }

    private fun yukleniyor(v: Boolean) {
        b.yukleniyor.visibility = if (v) View.VISIBLE else View.GONE
    }

    private fun hata(m: String) = Toast.makeText(this, m, Toast.LENGTH_LONG).show()

    private fun geriyiGuncelle() {
        geri.isEnabled = mod != Mod.SERBEST || bildirmede || b.sonucKart.visibility == View.VISIBLE
    }

    private fun dp(v: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics).toInt()

    private fun turkceSesYok() {
        Toast.makeText(
            this,
            "Telefonda Türkçe ses paketi yok. Açılan ekrandan Türkçe sesi indir.",
            Toast.LENGTH_LONG
        ).show()
        try {
            startActivity(Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA))
        } catch (_: Exception) {
        }
    }

    // ---------------------------------------------------------------- Yaşam döngüsü

    override fun onStart() {
        super.onStart()
        b.mapView.onStart()
        konumGuncellemeleriniAc()
    }
    override fun onResume() {
        super.onResume()
        b.mapView.onResume()
        if (mod != Mod.SURUS) veriDurumunuKontrolEt()
        bekleyenBildirimleriGonder()
    }
    override fun onPause() { b.mapView.onPause(); super.onPause() }
    override fun onStop() {
        b.mapView.onStop()
        if (mod != Mod.SURUS) konumGuncellemeleriniKapat()
        super.onStop()
    }
    override fun onLowMemory() { super.onLowMemory(); b.mapView.onLowMemory() }
    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState); b.mapView.onSaveInstanceState(outState)
    }
    override fun onDestroy() {
        if (SurusServisi.bitirDinleyici === bitirDinleyici) SurusServisi.bitirDinleyici = null
        // Sürüş sürerken ekran kapanıyorsa (kaydırma, HyperOS) yönlendirmeyi hizmet devralsın
        if (mod == Mod.SURUS && simulasyon == null && SurusOrtak.hedef != null) {
            ortagiYaz()
            SurusServisi.devral(this)
        } else {
            SurusServisi.durdur(this)
        }
        simulasyon?.dur()
        konumGuncellemeleriniKapat()
        b.root.removeCallbacks(tunelBekcisi)
        seslendirici.kapat()
        isci.shutdownNow()
        trafikIscisi.shutdownNow()
        bildirimIscisi.shutdown()
        b.root.removeCallbacks(trafikYenileyici)
        b.root.removeCallbacks(genelBakisBitir)
        b.root.removeCallbacks(varisBitir)
        veriIscisi.shutdown()
        b.mapView.onDestroy()
        super.onDestroy()
    }
}
