package com.bee.barbarosreis.harita

import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.sin

/**
 * Güneşin ufuktan yüksekliği (derece). İnternetsiz, konum ve saatten hesaplanır.
 * Haritanın gece/gündüz görünümüne kendiliğinden geçmesi için.
 */
object Gunes {

    /** Güneş ufkun 3° altına inince gece (gün batımından ~15 dk sonra). */
    fun geceMi(lat: Double, lon: Double, zamanMs: Long = System.currentTimeMillis()): Boolean =
        yukseklik(lat, lon, zamanMs) < -3.0

    fun yukseklik(lat: Double, lon: Double, zamanMs: Long): Double {
        val r = PI / 180.0
        // 2000-01-01 12:00 UT'den bu yana geçen gün
        val n = zamanMs / 86_400_000.0 - 10957.5
        val l = (280.460 + 0.9856474 * n) % 360.0
        val g = ((357.528 + 0.9856003 * n) % 360.0) * r
        val boylam = (l + 1.915 * sin(g) + 0.020 * sin(2 * g)) * r
        val egim = (23.439 - 0.0000004 * n) * r
        val dek = asin(sin(egim) * sin(boylam))
        val sagAcik = kotlin.math.atan2(cos(egim) * sin(boylam), cos(boylam))
        // Greenwich yıldız zamanı → yerel saat açısı
        val gmst = (18.697374558 + 24.06570982441908 * n) % 24.0
        val saatAcisi = ((gmst * 15.0 + lon) * r) - sagAcik
        val y = asin(sin(lat * r) * sin(dek) + cos(lat * r) * cos(dek) * cos(saatAcisi))
        return y / r
    }
}
