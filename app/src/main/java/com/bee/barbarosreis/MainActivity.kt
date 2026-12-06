package com.bee.barbarosreis

import android.Manifest
import android.annotation.SuppressLint
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Bundle
import android.os.Looper
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.bee.barbarosreis.databinding.ActivityMainBinding
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.location.LocationComponentActivationOptions
import org.maplibre.android.location.LocationComponentOptions
import org.maplibre.android.location.engine.LocationEngineCallback
import org.maplibre.android.location.engine.LocationEngineRequest
import org.maplibre.android.location.engine.LocationEngineResult
import org.maplibre.android.location.modes.CameraMode
import org.maplibre.android.location.modes.RenderMode
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.Style
import kotlin.math.roundToInt

/**
 * Barbaros Reis — 1. aşama: harita, mavi nokta, takip modu.
 * Test haritası internetten gelir (OpenFreeMap). Çevrimdışı harita 3. aşamada.
 */
class MainActivity : AppCompatActivity() {

    private lateinit var b: ActivityMainBinding
    private var map: MapLibreMap? = null
    private var takipte = true
    private var konumMotoruCalisiyor = false

    private val izinIste = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { sonuc ->
        if (sonuc.values.any { it }) konumuBaslat()
        else Toast.makeText(this, R.string.izin_yok, Toast.LENGTH_LONG).show()
    }

    private val konumDinleyici = object : LocationEngineCallback<LocationEngineResult> {
        override fun onSuccess(result: LocationEngineResult?) {
            val k = result?.lastLocation ?: return
            val kmh = if (k.hasSpeed()) (k.speed * 3.6f).roundToInt() else 0
            b.hiz.text = kmh.toString()
            b.dogruluk.text = getString(R.string.dogruluk, k.accuracy.roundToInt())
        }
        override fun onFailure(exception: Exception) {
            b.dogruluk.text = getString(R.string.gps_yok)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        MapLibre.getInstance(this)
        b = ActivityMainBinding.inflate(layoutInflater)
        setContentView(b.root)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        b.mapView.onCreate(savedInstanceState)
        b.mapView.getMapAsync { m ->
            map = m
            // Başlangıç: Düzce
            m.cameraPosition = CameraPosition.Builder()
                .target(LatLng(40.8438, 31.1565)).zoom(11.0).build()
            m.uiSettings.isCompassEnabled = true
            m.uiSettings.setCompassMargins(0, 220, 32, 0)
            m.uiSettings.isAttributionEnabled = true
            m.uiSettings.isLogoEnabled = false
            m.setStyle(Style.Builder().fromUri(haritaStili())) { konumIzniKontrol() }
            m.addOnCameraMoveStartedListener { neden ->
                if (neden == MapLibreMap.OnCameraMoveStartedListener.REASON_API_GESTURE) {
                    takibiBirak()
                }
            }
        }

        b.takipDugmesi.setOnClickListener { takibeGec() }
        b.yonDugmesi.setOnClickListener { yonModunuDegistir() }
    }

    private fun gece(): Boolean =
        (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES

    private fun haritaStili(): String =
        if (gece()) "https://tiles.openfreemap.org/styles/dark"
        else "https://tiles.openfreemap.org/styles/liberty"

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
        takibeGec()

        if (!konumMotoruCalisiyor) {
            lc.locationEngine?.requestLocationUpdates(istek, konumDinleyici, Looper.getMainLooper())
            konumMotoruCalisiyor = true
        }
    }

    private var yonYukari = true // true: gidiş yönü yukarı, false: kuzey yukarı

    private fun takibeGec() {
        val m = map ?: return
        if (!m.locationComponent.isLocationComponentActivated) return
        takipte = true
        val lc = m.locationComponent
        lc.cameraMode = if (yonYukari) CameraMode.TRACKING_GPS else CameraMode.TRACKING_GPS_NORTH
        lc.zoomWhileTracking(16.5)
        lc.tiltWhileTracking(if (yonYukari) 45.0 else 0.0)
        b.takipDugmesi.hide()
    }

    private fun takibiBirak() {
        takipte = false
        b.takipDugmesi.show()
    }

    private fun yonModunuDegistir() {
        yonYukari = !yonYukari
        b.yonDugmesi.text = getString(if (yonYukari) R.string.yon_gidis else R.string.yon_kuzey)
        if (takipte) takibeGec()
    }

    override fun onStart() { super.onStart(); b.mapView.onStart() }
    override fun onResume() { super.onResume(); b.mapView.onResume() }
    override fun onPause() { b.mapView.onPause(); super.onPause() }
    override fun onStop() { b.mapView.onStop(); super.onStop() }
    override fun onLowMemory() { super.onLowMemory(); b.mapView.onLowMemory() }
    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState); b.mapView.onSaveInstanceState(outState)
    }
    override fun onDestroy() {
        if (konumMotoruCalisiyor) {
            map?.locationComponent?.locationEngine?.removeLocationUpdates(konumDinleyici)
        }
        b.mapView.onDestroy()
        super.onDestroy()
    }
}
