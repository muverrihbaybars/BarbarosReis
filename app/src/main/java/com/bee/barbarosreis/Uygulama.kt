package com.bee.barbarosreis

import android.app.Application

/** Uygulama açılır açılmaz hata günlüğü kurulur; ilk ekrandan önceki çökmeler de yazılsın. */
class Uygulama : Application() {
    override fun onCreate() {
        super.onCreate()
        HataKaydi.kur(this)
    }
}
