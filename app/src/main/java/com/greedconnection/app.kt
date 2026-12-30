package com.greedconnection

import android.app.Application

class App : Application() {
    lateinit var storage: appstorage
        private set
    lateinit var steam: steambridge
        private set

    override fun onCreate() {
        super.onCreate()
        storage = appstorage(this)
        steam = steambridge(storage, applicationContext)
        steam.restore(storage.loadsettings().lang)
        downloadhub.refreshinstalled(this)
    }
}
