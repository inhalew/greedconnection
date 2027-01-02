package com.greedconnection

import android.app.Application
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class App : Application() {
    val appscope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    lateinit var storage: appstorage
        private set
    lateinit var steam: steambridge
        private set

    override fun onCreate() {
        super.onCreate()
        storage = appstorage(this)
        steam = steambridge(storage, applicationContext)
        steam.restore(storage.loadsettings().lang)
        appscope.launch { downloadhub.refreshinstalled(applicationContext) }
    }
}
