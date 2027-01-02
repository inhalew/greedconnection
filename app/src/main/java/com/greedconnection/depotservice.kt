package com.greedconnection

import android.Manifest
import android.app.ActivityManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import `in`.dragonbra.javasteam.enums.EResult
import `in`.dragonbra.javasteam.steam.cdn.Client
import `in`.dragonbra.javasteam.steam.cdn.Server
import `in`.dragonbra.javasteam.steam.handlers.steamapps.PICSRequest
import `in`.dragonbra.javasteam.steam.handlers.steamapps.SteamApps
import `in`.dragonbra.javasteam.steam.handlers.steamcontent.SteamContent
import `in`.dragonbra.javasteam.types.ChunkData
import `in`.dragonbra.javasteam.types.DepotManifest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.future.await
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.BitSet
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

const val defaultdepotid = 3054824
const val downloadchannel = "greeddownload"
const val downloadnotifid = 3054

enum class dlphase {
    notinstalled,
    preparing,
    downloading,
    paused,
    waitingwifi,
    installed,
    error
}

data class downloadstate(
    val phase: dlphase = dlphase.notinstalled,
    val bytesdone: Long = 0L,
    val bytestotal: Long = 0L,
    val speedbps: Long = 0L,
    val errormsg: String? = null,
    val verifying: Boolean = false,
    val verifyresult: Boolean? = null
) {
    val progress: Float
        get() = if (bytestotal > 0L) (bytesdone.toFloat() / bytestotal.toFloat()).coerceIn(0f, 1f) else 0f
}

object gamefiles {
    val savelock = Any()
    @Volatile private var migratedsteamid = 0L

    fun gamedir(context: Context): File {
        val base = context.getExternalFilesDir("game") ?: File(context.filesDir, "game")
        if (!base.exists()) base.mkdirs()
        return base
    }

    fun savedir(context: Context, steamid: Long = 0L): File {
        val root = File(context.filesDir, "saves")
        val base = if (steamid > 0L) File(root, steamid.toString()) else root
        val sub = File(base, "_storage")
        if (!sub.exists()) sub.mkdirs()
        if (steamid > 0L && migratedsteamid != steamid) {
            synchronized(savelock) {
                if (migratedsteamid != steamid) {
                    val legacy = File(root, "_storage")
                    val hasnew = sub.listFiles()?.any { it.isFile && it.name.endsWith(".sav", ignoreCase = true) } == true
                    if (!hasnew && legacy.exists() && legacy.isDirectory) {
                        val oldfiles = legacy.listFiles()?.filter { it.isFile && it.name.endsWith(".sav", ignoreCase = true) }.orEmpty()
                        if (oldfiles.isNotEmpty()) {
                            for (src in oldfiles) {
                                val dst = File(sub, src.name)
                                runCatching {
                                    src.copyTo(dst, overwrite = false)
                                    dst.setLastModified(src.lastModified())
                                }
                            }
                            legacy.renameTo(File(root, "legacystorage"))
                        }
                    }
                    migratedsteamid = steamid
                }
            }
        }
        return base
    }

    fun asarfile(context: Context): File = File(gamedir(context), "app.asar")
    fun backupfile(context: Context): File = File(gamedir(context), "app.asar.bak")
    fun partfile(context: Context): File = File(gamedir(context), "app.asar.part")
    fun statefile(context: Context): File = File(gamedir(context), "app.asar.state")
    fun manifestfile(context: Context): File = File(gamedir(context), "app.asar.manifest")

    fun recoverbackup(context: Context) {
        val target = asarfile(context)
        val bak = backupfile(context)
        if (!target.exists() && !partfile(context).exists() && bak.exists() && bak.length() > 1024L * 1024L) {
            runCatching { bak.renameTo(target) }
        }
    }

    fun isinstalled(context: Context): Boolean {
        recoverbackup(context)
        val f = asarfile(context)
        return f.exists() && f.length() > 1024L * 1024L && !partfile(context).exists()
    }

    fun verifyfile(f: File): Boolean {
        if (!f.exists() || f.length() < 1024L * 1024L) return false
        return runCatching {
            asarreader(f).use { reader ->
                reader.exists("index.html") && reader.exists("electron_latest.js") && reader.filecount() > 10
            }
        }.getOrDefault(false)
    }

    fun verify(context: Context): Boolean = verifyfile(asarfile(context))

    fun uninstall(context: Context): Boolean {
        var ok = true
        for (f in listOf(asarfile(context), backupfile(context), partfile(context), statefile(context), manifestfile(context))) {
            if (f.exists() && !f.delete()) ok = false
        }
        return ok
    }
}

object downloadhub {
    private val mutablestate = MutableStateFlow(downloadstate())
    val state: StateFlow<downloadstate> = mutablestate.asStateFlow()
    private val statelock = Any()
    @Volatile internal var pauserequested = false
    @Volatile internal var transitionbusy = false

    fun refreshinstalled(context: Context) {
        synchronized(statelock) {
            if (transitionbusy) return
            val cur = mutablestate.value.phase
            if (cur == dlphase.preparing || cur == dlphase.downloading || cur == dlphase.paused || cur == dlphase.waitingwifi) {
                return
            }
            gamefiles.recoverbackup(context)
            val f = gamefiles.asarfile(context)
            val len = f.length()
            if (f.exists() && len > 1024L * 1024L && !gamefiles.partfile(context).exists()) {
                mutablestate.update {
                    it.copy(
                        phase = dlphase.installed,
                        bytesdone = len,
                        bytestotal = len,
                        speedbps = 0L,
                        errormsg = null
                    )
                }
            } else {
                val part = gamefiles.partfile(context)
                val st = gamefiles.statefile(context)
                if (part.exists() && st.exists() && st.length() > 16) {
                    val info = readstatepreview(st)
                    if (info != null) {
                        mutablestate.update {
                            it.copy(
                                phase = dlphase.paused,
                                bytesdone = info.first,
                                bytestotal = info.second,
                                speedbps = 0L
                            )
                        }
                        return
                    }
                }
                mutablestate.update {
                    it.copy(
                        phase = dlphase.notinstalled,
                        bytesdone = 0L,
                        bytestotal = 0L,
                        speedbps = 0L
                    )
                }
            }
        }
    }

    fun update(transform: (downloadstate) -> downloadstate) {
        mutablestate.update(transform)
    }

    fun consumeverifyresult() {
        mutablestate.update { it.copy(verifyresult = null) }
    }

    fun verifyasync(context: Context) {
        if (mutablestate.value.verifying) return
        val app = context.applicationContext as? App ?: return
        mutablestate.update { it.copy(verifying = true, verifyresult = null) }
        app.appscope.launch {
            val ok = gamefiles.verify(context.applicationContext)
            mutablestate.update { it.copy(verifying = false, verifyresult = ok) }
        }
    }

    private fun readstatepreview(file: File): Pair<Long, Long>? {
        return runCatching {
            RandomAccessFile(file, "r").use { raf ->
                val done = raf.readLong()
                val total = raf.readLong()
                if (total > 0L && done in 0L..total) done to total else null
            }
        }.getOrNull()
    }

    fun start(context: Context) {
        pauserequested = false
        val intent = Intent(context, depotservice::class.java).setAction(depotservice.actionstart)
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }.onFailure { err ->
            Log.w("greeddl", "start service failed: ${err.javaClass.simpleName}")
            mutablestate.update {
                it.copy(
                    phase = dlphase.error,
                    speedbps = 0L,
                    errormsg = "Cannot start background download right now"
                )
            }
        }
    }

    fun pause(context: Context) {
        val cur = mutablestate.value.phase
        if (cur != dlphase.preparing && cur != dlphase.downloading && cur != dlphase.waitingwifi) return
        pauserequested = true
        if (cur == dlphase.waitingwifi) {
            mutablestate.update { it.copy(phase = dlphase.paused, speedbps = 0L) }
            return
        }
        val sent = runCatching {
            context.startService(Intent(context, depotservice::class.java).setAction(depotservice.actionpause))
            true
        }.getOrDefault(false)
        if (!sent) {
            mutablestate.update { it.copy(phase = dlphase.paused, speedbps = 0L) }
        }
    }

    fun cancel(context: Context) {
        val cur = mutablestate.value.phase
        val haspartial = gamefiles.partfile(context).exists() || gamefiles.statefile(context).exists()
        if ((cur == dlphase.notinstalled || cur == dlphase.installed) && !haspartial) return
        runCatching {
            context.startService(Intent(context, depotservice::class.java).setAction(depotservice.actioncancel))
        }.onFailure {
            val app = context.applicationContext as? App
            app?.appscope?.launch {
                transitionbusy = true
                try {
                    gamefiles.partfile(context.applicationContext).delete()
                    gamefiles.statefile(context.applicationContext).delete()
                } finally {
                    transitionbusy = false
                }
                refreshinstalled(context.applicationContext)
            }
        }
    }

    fun uninstall(context: Context, ondone: ((Boolean) -> Unit)? = null) {
        val app = context.applicationContext as? App
        val active = mutablestate.value.phase in setOf(dlphase.preparing, dlphase.downloading, dlphase.waitingwifi)
        if (active) {
            val sent = runCatching {
                context.startService(Intent(context, depotservice::class.java).setAction(depotservice.actionuninstall))
                true
            }.getOrDefault(false)
            if (sent) {
                ondone?.invoke(true)
                return
            }
        }
        app?.appscope?.launch {
            transitionbusy = true
            val ok = try {
                val deleted = gamefiles.uninstall(context.applicationContext)
                app.storage.saveinstalledmanifest(0L)
                app.storage.saveinstalleddepot(0)
                app.steam.markuninstalled()
                mutablestate.update {
                    it.copy(phase = dlphase.notinstalled, bytesdone = 0L, bytestotal = 0L, speedbps = 0L, errormsg = null)
                }
                deleted
            } finally {
                transitionbusy = false
            }
            ondone?.invoke(ok)
        }
    }
}

class depotservice : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var workerjob: Job? = null
    private var cleanupjob: Job? = null
    private val cancelled = AtomicBoolean(false)
    private val paused = AtomicBoolean(false)
    private var activewakelock: PowerManager.WakeLock? = null
    private var activewifilock: WifiManager.WifiLock? = null
    private var lastnotiftime = 0L
    private var notifmgr: NotificationManager? = null
    private var contentpi: PendingIntent? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        notifmgr = getSystemService(NotificationManager::class.java)
        val openintent = Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        contentpi = PendingIntent.getActivity(
            this,
            0,
            openintent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        ensurechannel()
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        paused.set(true)
        downloadhub.pauserequested = true
        val prev = workerjob
        workerjob = null
        prev?.cancel()
        downloadhub.update {
            if (it.phase == dlphase.downloading || it.phase == dlphase.preparing) {
                it.copy(phase = dlphase.paused, speedbps = 0L)
            } else {
                it
            }
        }
        notifydone("Devil Connection", "Download paused by system")
        releasewakelock()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf(startId)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            actionpause -> {
                paused.set(true)
                downloadhub.pauserequested = true
                val hadactive = workerjob?.isActive == true
                val prev = workerjob
                workerjob = null
                prev?.cancel()
                val oldcleanup = cleanupjob
                cleanupjob = scope.launch {
                    downloadhub.transitionbusy = true
                    try {
                        runCatching { oldcleanup?.join() }
                        runCatching { prev?.join() }
                        val haspartial = gamefiles.partfile(this@depotservice).exists() && !gamefiles.isinstalled(this@depotservice)
                        if (hadactive || haspartial) {
                            downloadhub.update { it.copy(phase = dlphase.paused, speedbps = 0L) }
                        }
                    } finally {
                        downloadhub.transitionbusy = false
                    }
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
            }

            actioncancel -> {
                cancelled.set(true)
                paused.set(false)
                val prev = workerjob
                workerjob = null
                prev?.cancel()
                val oldcleanup = cleanupjob
                cleanupjob = scope.launch {
                    downloadhub.transitionbusy = true
                    try {
                        runCatching { oldcleanup?.join() }
                        runCatching { prev?.join() }
                        gamefiles.partfile(this@depotservice).delete()
                        gamefiles.statefile(this@depotservice).delete()
                        val existing = gamefiles.asarfile(this@depotservice)
                        val len = existing.length()
                        if (gamefiles.isinstalled(this@depotservice)) {
                            downloadhub.update {
                                it.copy(
                                    phase = dlphase.installed,
                                    bytesdone = len,
                                    bytestotal = len,
                                    speedbps = 0L,
                                    errormsg = null
                                )
                            }
                        } else {
                            downloadhub.update {
                                it.copy(
                                    phase = dlphase.notinstalled,
                                    bytesdone = 0L,
                                    bytestotal = 0L,
                                    speedbps = 0L,
                                    errormsg = null
                                )
                            }
                        }
                    } finally {
                        downloadhub.transitionbusy = false
                    }
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
            }

            actionuninstall -> {
                cancelled.set(true)
                paused.set(false)
                val prev = workerjob
                workerjob = null
                prev?.cancel()
                val oldcleanup = cleanupjob
                cleanupjob = scope.launch {
                    downloadhub.transitionbusy = true
                    try {
                        runCatching { oldcleanup?.join() }
                        runCatching { prev?.join() }
                        gamefiles.uninstall(this@depotservice)
                        val app = application as? App
                        app?.storage?.saveinstalledmanifest(0L)
                        app?.storage?.saveinstalleddepot(0)
                        app?.steam?.markuninstalled()
                        downloadhub.update {
                            it.copy(
                                phase = dlphase.notinstalled,
                                bytesdone = 0L,
                                bytestotal = 0L,
                                speedbps = 0L,
                                errormsg = null
                            )
                        }
                    } finally {
                        downloadhub.transitionbusy = false
                    }
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
            }

            else -> {
                cancelled.set(false)
                paused.set(false)
                downloadhub.pauserequested = false
                startforegroundnotif(buildnotif("Preparing download...", 0, true))
                if (workerjob?.isActive != true) {
                    val waitcleanup = cleanupjob
                    val prev = workerjob
                    workerjob = scope.launch {
                        runCatching { waitcleanup?.join() }
                        runCatching { prev?.join() }
                        if (!cancelled.get() && !paused.get()) {
                            rundownload()
                        }
                    }
                }
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        cancelled.set(true)
        workerjob?.cancel()
        cleanupjob?.cancel()
        scope.cancel()
        releasewakelock()
        super.onDestroy()
    }

    private fun acquirelocks() {
        releasewakelock()
        val pm = getSystemService(PowerManager::class.java)
        val wl = pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "greedconnection:dl")
        activewakelock = wl
        runCatching { wl?.acquire(3L * 60L * 60L * 1000L) }
        val wm = applicationContext.getSystemService(WifiManager::class.java)
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            WifiManager.WIFI_MODE_FULL_LOW_LATENCY
        } else {
            @Suppress("DEPRECATION")
            WifiManager.WIFI_MODE_FULL_HIGH_PERF
        }
        val wifilock = runCatching { wm?.createWifiLock(mode, "greedconnection:wifi") }.getOrNull()
        activewifilock = wifilock
        runCatching { wifilock?.acquire() }
    }

    private fun releasewakelock() {
        val wl = activewakelock
        activewakelock = null
        if (wl?.isHeld == true) runCatching { wl.release() }
        val wf = activewifilock
        activewifilock = null
        if (wf?.isHeld == true) runCatching { wf.release() }
    }

    private fun ensurechannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(
                downloadchannel,
                "Game Downloads",
                NotificationManager.IMPORTANCE_LOW
            )
            notifmgr?.createNotificationChannel(ch)
        }
    }

    private fun startforegroundnotif(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(downloadnotifid, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(downloadnotifid, notification)
        }
    }

    private fun canpostnotif(): Boolean {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
    }

    private fun buildnotif(subtitle: String, percent: Int, indeterminate: Boolean): Notification {
        return NotificationCompat.Builder(this, downloadchannel)
            .setSmallIcon(R.drawable.iclauncherfg)
            .setContentTitle("Devil Connection")
            .setContentText(subtitle)
            .setContentIntent(contentpi)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setProgress(100, percent.coerceIn(0, 100), indeterminate)
            .build()
    }

    private fun notifyprogress(subtitle: String, percent: Int, indeterminate: Boolean, force: Boolean = false) {
        val now = SystemClock.elapsedRealtime()
        if (!force && now - lastnotiftime < 600L) return
        lastnotiftime = now
        if (!canpostnotif()) return
        runCatching {
            notifmgr?.notify(downloadnotifid, buildnotif(subtitle, percent, indeterminate))
        }
    }

    private fun notifydone(title: String, subtitle: String) {
        if (!canpostnotif()) return
        val n = NotificationCompat.Builder(this, downloadchannel)
            .setSmallIcon(R.drawable.iclauncherfg)
            .setContentTitle(title)
            .setContentText(subtitle)
            .setContentIntent(contentpi)
            .setAutoCancel(true)
            .build()
        runCatching {
            notifmgr?.notify(downloadnotifid + 1, n)
        }
    }

    private fun isonwifi(): Boolean {
        val cm = getSystemService(ConnectivityManager::class.java) ?: return false
        val net = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(net) ?: return false
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
        ) {
            return true
        }
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    }

    private fun isstopped(): Boolean = cancelled.get() || paused.get() || downloadhub.pauserequested

    private fun verifyfilesha(file: File, expected: ByteArray): Boolean {
        if (expected.isEmpty()) return true
        val md = MessageDigest.getInstance("SHA-1")
        val buf = ByteArray(1024 * 1024)
        FileInputStream(file).use { input ->
            while (true) {
                if (isstopped()) return false
                val n = input.read(buf)
                if (n <= 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().contentEquals(expected)
    }

    private fun writemanifestatomic(manifest: DepotManifest, target: File) {
        val tmp = File(target.parentFile, "${target.name}.tmp")
        try {
            FileOutputStream(tmp).use { fos ->
                manifest.serialize(fos)
                fos.flush()
                fos.fd.sync()
            }
            if (!tmp.renameTo(target)) {
                target.delete()
                if (!tmp.renameTo(target)) {
                    tmp.delete()
                }
            }
        } catch (t: Throwable) {
            tmp.delete()
            Log.w("greeddl", "manifest save failed: ${t.javaClass.simpleName}")
        }
    }

    private fun chooseworkercount(): Int {
        val am = getSystemService(ActivityManager::class.java) ?: return 8
        val mi = ActivityManager.MemoryInfo()
        am.getMemoryInfo(mi)
        val lowram = am.isLowRamDevice || (mi.totalMem in 1L until 4_500_000_000L)
        return if (lowram) 6 else 8
    }

    private suspend fun rundownload() {
        val app = application as App
        var origmaxreq = -1
        var origmaxhost = -1
        var dispatchref: okhttp3.Dispatcher? = null
        try {
            if (app.storage.loadsettings().wifionly && !isonwifi()) {
                downloadhub.update { it.copy(phase = dlphase.waitingwifi, speedbps = 0L) }
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return
            }

            downloadhub.update { it.copy(phase = dlphase.preparing, errormsg = null, speedbps = 0L) }
            notifyprogress("Connecting to Steam CDN...", 0, true, force = true)

            val steam = app.steam.ensureconnectedclient()
            if (app.steam.state.value.owned != true) {
                throw IllegalStateException("License not verified in Steam library")
            }

            val apps = steam.getHandler(SteamApps::class.java)
                ?: throw IllegalStateException("SteamApps unavailable")
            val content = steam.getHandler(SteamContent::class.java)
                ?: throw IllegalStateException("SteamContent unavailable")

            val targetlang = app.storage.loadsettings().lang
            val (depotid, manifestgid) = resolvemanifest(apps, targetlang)
            val keycb = withTimeout(15000) { apps.getDepotDecryptionKey(depotid, targetappid).await() }
            if (keycb.result != EResult.OK || keycb.depotKey.isEmpty()) {
                throw IllegalStateException("Depot key failed: ${keycb.result}")
            }
            val depotkey = keycb.depotKey

            val servers = withTimeout(15000) {
                content.getServersForSteamPipe(parentScope = scope).await()
            }.filter { !it.steamChinaOnly && (it.type == "SteamCache" || it.type == "CDN") }
                .sortedBy { it.weightedLoad }
            if (servers.isEmpty()) {
                throw IllegalStateException("No Steam CDN servers available")
            }
            val fastservers = servers.take(4)

            val disp = steam.configuration.httpClient.dispatcher
            dispatchref = disp
            origmaxreq = disp.maxRequests
            origmaxhost = disp.maxRequestsPerHost
            disp.maxRequests = maxOf(origmaxreq, 64)
            disp.maxRequestsPerHost = maxOf(origmaxhost, 16)

            val reqcode = withTimeout(15000) {
                content.getManifestRequestCode(depotid, targetappid, manifestgid, "public", null, scope).await()
            }

            val cdn = Client(steam)
            val manifest = downloadmanifestretry(cdn, depotid, manifestgid, reqcode, servers, depotkey)
            val asarentry = manifest.files.firstOrNull {
                it.fileName.replace('\\', '/').endsWith("resources/app.asar", ignoreCase = true)
            } ?: throw IllegalStateException("app.asar not found in depot manifest")

            val chunks = asarentry.chunks
            val totalsize = asarentry.totalSize
            if (totalsize <= 0L || chunks.isEmpty()) {
                throw IllegalStateException("Invalid archive manifest")
            }
            for (c in chunks) {
                if (c.uncompressedLength !in 1..16_777_216 || c.offset < 0L || c.offset > totalsize - c.uncompressedLength.toLong()) {
                    throw IllegalStateException("Invalid chunk bounds in manifest")
                }
            }

            val existing = gamefiles.asarfile(this)
            val oldmanifestfile = gamefiles.manifestfile(this)
            val part = gamefiles.partfile(this)
            val stfile = gamefiles.statefile(this)
            val completed = loadbitset(stfile, manifestgid, chunks.size)

            if (completed.isEmpty && part.exists()) {
                part.delete()
            }

            acquirelocks()
            try {
                if (completed.isEmpty && existing.exists() && oldmanifestfile.exists()) {
                    val freebefore = part.parentFile?.usableSpace ?: Long.MAX_VALUE
                    if (freebefore < totalsize + 128L * 1024L * 1024L) {
                        throw IllegalStateException("Not enough storage (${formatgb(freebefore)} GB free)")
                    }
                    notifyprogress("Reusing unchanged game files...", 0, true, force = true)
                    applydelta(existing, oldmanifestfile, part, totalsize, chunks, completed)
                    if (isstopped()) throw CancellationException()
                }

                val initialbytes = AtomicLong(0L)
                for (i in chunks.indices) {
                    if (completed.get(i)) initialbytes.addAndGet(chunks[i].uncompressedLength.toLong())
                }

                val needed = (totalsize - initialbytes.get()).coerceAtLeast(0L) + 128L * 1024L * 1024L
                val avail = part.parentFile?.usableSpace ?: Long.MAX_VALUE
                if (avail < needed) {
                    throw IllegalStateException("Not enough storage (${formatgb(avail)} GB free)")
                }

                val workercount = chooseworkercount()
                val failcounts = ConcurrentHashMap<String, AtomicInteger>()

                val raf = RandomAccessFile(part, "rw")
                try {
                    if (raf.length() < totalsize) {
                        raf.setLength(totalsize)
                    }
                    val channel = raf.channel
                    val bitlock = Any()
                    val donebytes = AtomicLong(initialbytes.get())
                    val queueidx = AtomicInteger(0)
                    val serveridx = AtomicInteger(0)
                    val worklist = chunks.indices.filter { !completed.get(it) }

                    downloadhub.update {
                        it.copy(
                            phase = dlphase.downloading,
                            bytesdone = donebytes.get(),
                            bytestotal = totalsize,
                            speedbps = 0L
                        )
                    }

                    val speedjob = scope.launch {
                        val samples = ArrayDeque<Pair<Long, Long>>()
                        val startnow = SystemClock.elapsedRealtime()
                        samples.addLast(startnow to donebytes.get())
                        var tick = 0
                        while (isActive) {
                            delay(500)
                            tick += 1
                            val nowt = SystemClock.elapsedRealtime()
                            val nowb = donebytes.get()
                            samples.addLast(nowt to nowb)
                            while (samples.size > 2 && nowt - samples.first().first > 4000L) {
                                samples.removeFirst()
                            }
                            val first = samples.first()
                            val dt = (nowt - first.first).coerceAtLeast(250L)
                            val bps = ((nowb - first.second).coerceAtLeast(0L) * 1000L) / dt
                            val pct = if (totalsize > 0L) ((nowb * 100L) / totalsize).toInt() else 0
                            val mb = bps / (1024.0 * 1024.0)
                            val gb = nowb / (1024.0 * 1024.0 * 1024.0)
                            val totgb = totalsize / (1024.0 * 1024.0 * 1024.0)
                            downloadhub.update {
                                it.copy(
                                    phase = dlphase.downloading,
                                    bytesdone = nowb,
                                    bytestotal = totalsize,
                                    speedbps = bps
                                )
                            }
                            notifyprogress(
                                String.format(Locale.US, "%.2f / %.2f GB · %.1f MB/s", gb, totgb, mb),
                                pct,
                                false
                            )
                            if (tick % 20 == 0 && !cancelled.get()) {
                                val snap = synchronized(bitlock) { completed.clone() as BitSet }
                                runCatching { channel.force(false) }
                                savebitset(stfile, manifestgid, chunks.size, nowb, totalsize, snap)
                            }
                        }
                    }

                    try {
                        coroutineScope {
                            val workers = List(workercount) {
                                async(Dispatchers.IO) {
                                    var buffer = ByteArray(1024 * 1024)
                                    while (isActive && !isstopped()) {
                                        if (app.storage.loadsettings().wifionly && !isonwifi()) {
                                            throw wifirequiredexception()
                                        }
                                        val pos = queueidx.getAndIncrement()
                                        if (pos >= worklist.size) break
                                        val ci = worklist[pos]
                                        val chunk = chunks[ci]
                                        val dest = when {
                                            chunk.uncompressedLength <= buffer.size -> buffer
                                            chunk.uncompressedLength <= 4 * 1024 * 1024 -> {
                                                buffer = ByteArray(chunk.uncompressedLength)
                                                buffer
                                            }
                                            else -> ByteArray(chunk.uncompressedLength)
                                        }
                                        val written = downloadchunkretry(
                                            cdn,
                                            depotid,
                                            chunk,
                                            fastservers,
                                            servers,
                                            failcounts,
                                            serveridx,
                                            dest,
                                            depotkey
                                        )
                                        if (written <= 0 || written > dest.size || chunk.offset + written.toLong() > totalsize) {
                                            throw IllegalStateException("Corrupted chunk length")
                                        }
                                        val bb = ByteBuffer.wrap(dest, 0, written)
                                        var filepos = chunk.offset
                                        while (bb.hasRemaining()) {
                                            val n = channel.write(bb, filepos)
                                            filepos += n.toLong()
                                        }
                                        donebytes.addAndGet(written.toLong())
                                        synchronized(bitlock) {
                                            completed.set(ci)
                                        }
                                    }
                                }
                            }
                            workers.awaitAll()
                        }
                    } finally {
                        speedjob.cancel()
                        if (!cancelled.get()) {
                            val snap = synchronized(bitlock) { completed.clone() as BitSet }
                            runCatching { channel.force(false) }
                            savebitset(stfile, manifestgid, chunks.size, donebytes.get(), totalsize, snap)
                        }
                    }
                    if (isstopped()) throw CancellationException()
                    if (completed.cardinality() < chunks.size || raf.length() < totalsize) {
                        throw IllegalStateException("Incomplete archive download")
                    }
                    channel.force(true)
                } finally {
                    raf.close()
                }

                if (isstopped()) throw CancellationException()
                notifyprogress("Verifying game archive...", 100, true, force = true)
                val shaok = verifyfilesha(part, asarentry.fileHash)
                if (isstopped()) throw CancellationException()
                if (!shaok || !gamefiles.verifyfile(part)) {
                    part.delete()
                    stfile.delete()
                    throw IllegalStateException("Game archive verification failed")
                }
            } finally {
                releasewakelock()
            }

            val target = gamefiles.asarfile(this)
            val bak = gamefiles.backupfile(this)
            if (bak.exists()) bak.delete()
            val movedold = target.exists() && target.renameTo(bak)
            if (target.exists() && !movedold) {
                throw IllegalStateException("Failed to prepare existing app.asar")
            }
            if (!part.renameTo(target)) {
                if (movedold) bak.renameTo(target)
                throw IllegalStateException("Failed to finalize app.asar")
            }
            if (bak.exists()) bak.delete()

            stfile.delete()
            writemanifestatomic(manifest, gamefiles.manifestfile(this))
            app.steam.markmanifestinstalled(depotid, manifestgid)

            downloadhub.update {
                it.copy(
                    phase = dlphase.installed,
                    bytesdone = totalsize,
                    bytestotal = totalsize,
                    speedbps = 0L,
                    errormsg = null
                )
            }
            stopForeground(STOP_FOREGROUND_REMOVE)
            notifydone("Devil Connection", "Installation complete")
            stopSelf()
        } catch (e: CancellationException) {
            throw e
        } catch (e: wifirequiredexception) {
            downloadhub.update { it.copy(phase = dlphase.waitingwifi, speedbps = 0L) }
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        } catch (e: Throwable) {
            downloadhub.update {
                it.copy(
                    phase = dlphase.error,
                    speedbps = 0L,
                    errormsg = e.message?.take(120) ?: "Download failed"
                )
            }
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        } finally {
            if (dispatchref != null && origmaxreq > 0 && origmaxhost > 0) {
                runCatching {
                    dispatchref.maxRequests = origmaxreq
                    dispatchref.maxRequestsPerHost = origmaxhost
                }
            }
        }
    }

    private suspend fun downloadmanifestretry(
        cdn: Client,
        depotid: Int,
        manifestgid: Long,
        reqcode: Long,
        servers: List<Server>,
        depotkey: ByteArray
    ): DepotManifest {
        var lasterr: Exception? = null
        val limit = minOf(6, servers.size)
        for (i in 0 until limit) {
            try {
                return withTimeout(10000) {
                    cdn.downloadManifestFuture(depotid, manifestgid, reqcode, servers[i], depotkey).await()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                lasterr = e
            }
        }
        throw lasterr ?: IllegalStateException("Manifest download failed")
    }

    private suspend fun downloadchunkretry(
        cdn: Client,
        depotid: Int,
        chunk: ChunkData,
        fastservers: List<Server>,
        allservers: List<Server>,
        failcounts: ConcurrentHashMap<String, AtomicInteger>,
        serveridx: AtomicInteger,
        dest: ByteArray,
        depotkey: ByteArray
    ): Int {
        var lasterr: Exception? = null
        for (attempt in 0 until 6) {
            val basepool = if (attempt < 3) fastservers else allservers
            val healthy = basepool.filter { (failcounts[it.host.orEmpty()]?.get() ?: 0) < 4 }
            val pool = if (healthy.isNotEmpty()) healthy else allservers
            val srv = pool[(serveridx.getAndIncrement() and 0x7FFFFFFF) % pool.size]
            val hostkey = srv.host.orEmpty()
            try {
                val res = withTimeout(20000) {
                    cdn.downloadDepotChunkFuture(depotid, chunk, srv, dest, depotkey).await()
                }
                failcounts[hostkey]?.set(0)
                return res
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                lasterr = e
                failcounts.computeIfAbsent(hostkey) { AtomicInteger(0) }.incrementAndGet()
                delay(250L * (attempt + 1))
            }
        }
        throw lasterr ?: IllegalStateException("Chunk download failed")
    }

    private suspend fun resolvemanifest(apps: SteamApps, targetlang: applang): Pair<Int, Long> {
        val tokens = withTimeout(12000) { apps.picsGetAccessTokens(targetappid, null).await() }
        val token = tokens.appTokens[targetappid] ?: 0L
        val info = withTimeout(15000) {
            apps.picsGetProductInfo(PICSRequest(targetappid, token), null).await()
        }
        for (cb in info.results) {
            val appinfo = cb.apps[targetappid] ?: continue
            val depots = appinfo.keyValues["depots"]
            val byid = depots[targetlang.depotid.toString()]["manifests"]["public"]["gid"].value?.toULongOrNull()?.toLong()
            if (byid != null) return targetlang.depotid to byid
            for (child in depots.children) {
                val id = child.name?.toIntOrNull() ?: continue
                val cfg = child["config"]
                val dlang = cfg["language"].value
                val os = cfg["oslist"].value
                if (dlang.equals(targetlang.depotlang, ignoreCase = true) && (os == null || os.equals("windows", ignoreCase = true))) {
                    val gid = child["manifests"]["public"]["gid"].value?.toULongOrNull()?.toLong() ?: continue
                    return id to gid
                }
            }
            val preferred = depots[defaultdepotid.toString()]["manifests"]["public"]["gid"].value?.toULongOrNull()?.toLong()
            if (preferred != null) return defaultdepotid to preferred
        }
        throw IllegalStateException("Could not resolve depot manifest")
    }

    private fun applydelta(
        existing: File,
        oldmanifestfile: File,
        part: File,
        totalsize: Long,
        newchunks: List<ChunkData>,
        completed: BitSet
    ) {
        try {
            val oldmanifest = oldmanifestfile.inputStream().use { DepotManifest.deserialize(it) }
            val oldentry = oldmanifest.files.firstOrNull {
                it.fileName.replace('\\', '/').endsWith("resources/app.asar", ignoreCase = true)
            } ?: return
            val oldmap = HashMap<String, ChunkData>(oldentry.chunks.size)
            for (oc in oldentry.chunks) {
                val oid = oc.chunkID ?: continue
                oldmap[chunkkey(oid)] = oc
            }
            val md = MessageDigest.getInstance("SHA-1")
            var buf = ByteArray(2 * 1024 * 1024)
            var copiedbytes = 0L
            var lastemit = 0L
            RandomAccessFile(existing, "r").use { src ->
                RandomAccessFile(part, "rw").use { dst ->
                    if (dst.length() < totalsize) dst.setLength(totalsize)
                    val schan = src.channel
                    val dchan = dst.channel
                    val srclen = src.length()
                    for (i in newchunks.indices) {
                        if (isstopped()) break
                        val nc = newchunks[i]
                        val nid = nc.chunkID ?: continue
                        val match = oldmap[chunkkey(nid)] ?: continue
                        val len = nc.uncompressedLength
                        if (match.uncompressedLength != len || len !in 1..16_777_216) continue
                        if (match.offset < 0L || match.offset > srclen - len.toLong()) continue
                        if (buf.size < len) buf = ByteArray(len)
                        val rbb = ByteBuffer.wrap(buf, 0, len)
                        var rpos = match.offset
                        while (rbb.hasRemaining()) {
                            val n = schan.read(rbb, rpos)
                            if (n <= 0) break
                            rpos += n.toLong()
                        }
                        if (rbb.hasRemaining()) continue
                        md.reset()
                        md.update(buf, 0, len)
                        if (!md.digest().contentEquals(nid)) continue
                        val wbb = ByteBuffer.wrap(buf, 0, len)
                        var wpos = nc.offset
                        while (wbb.hasRemaining()) {
                            val n = dchan.write(wbb, wpos)
                            if (n <= 0) break
                            wpos += n.toLong()
                        }
                        if (!wbb.hasRemaining()) {
                            completed.set(i)
                            copiedbytes += len.toLong()
                            val now = SystemClock.elapsedRealtime()
                            if (now - lastemit >= 500L) {
                                lastemit = now
                                val pct = if (totalsize > 0L) ((copiedbytes * 100L) / totalsize).toInt().coerceIn(0, 100) else 0
                                downloadhub.update {
                                    it.copy(
                                        phase = dlphase.preparing,
                                        bytesdone = copiedbytes,
                                        bytestotal = totalsize,
                                        speedbps = 0L
                                    )
                                }
                                notifyprogress("Reusing unchanged files ($pct%)...", pct, false)
                            }
                        }
                    }
                    runCatching { dchan.force(false) }
                }
            }
        } catch (t: Throwable) {
            Log.w("greeddl", "delta apply failed: ${t.javaClass.simpleName}")
        }
    }

    private fun chunkkey(id: ByteArray): String {
        val sb = StringBuilder(id.size * 2)
        for (b in id) {
            val v = b.toInt() and 0xFF
            sb.append("0123456789abcdef"[v ushr 4])
            sb.append("0123456789abcdef"[v and 0x0F])
        }
        return sb.toString()
    }

    private fun loadbitset(file: File, manifestgid: Long, count: Int): BitSet {
        if (!file.exists() || count <= 0) return BitSet(count.coerceAtLeast(0))
        return runCatching {
            RandomAccessFile(file, "r").use { raf ->
                if (raf.length() < 28L) return BitSet(count)
                raf.readLong()
                raf.readLong()
                val savedgid = raf.readLong()
                val savedcount = raf.readInt()
                if (savedgid != manifestgid || savedcount != count) return BitSet(count)
                val maxbytes = (count + 7) / 8 + 16
                val tail = raf.length() - raf.filePointer
                if (tail < 0L || tail > maxbytes.toLong()) return BitSet(count)
                val bytes = ByteArray(tail.toInt())
                raf.readFully(bytes)
                BitSet.valueOf(bytes)
            }
        }.getOrDefault(BitSet(count))
    }

    private fun savebitset(file: File, manifestgid: Long, count: Int, done: Long, total: Long, bits: BitSet) {
        val tmp = File(file.parentFile, "${file.name}.tmp")
        try {
            RandomAccessFile(tmp, "rw").use { raf ->
                raf.seek(0L)
                raf.writeLong(done)
                raf.writeLong(total)
                raf.writeLong(manifestgid)
                raf.writeInt(count)
                val raw = bits.toByteArray()
                raf.write(raw)
                raf.setLength(raf.filePointer)
                raf.fd.sync()
            }
            if (!tmp.renameTo(file)) {
                file.delete()
                if (!tmp.renameTo(file)) tmp.delete()
            }
        } catch (t: Throwable) {
            tmp.delete()
            Log.w("greeddl", "state save failed: ${t.javaClass.simpleName}")
        }
    }

    companion object {
        const val actionstart = "com.greedconnection.dlstart"
        const val actionpause = "com.greedconnection.dlpause"
        const val actioncancel = "com.greedconnection.dlcancel"
        const val actionuninstall = "com.greedconnection.dluninstall"
    }
}

private class wifirequiredexception : Exception()
