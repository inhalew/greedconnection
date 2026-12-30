package com.greedconnection

import `in`.dragonbra.javasteam.base.ClientMsgProtobuf
import `in`.dragonbra.javasteam.enums.EMsg
import `in`.dragonbra.javasteam.enums.EOSType
import `in`.dragonbra.javasteam.enums.EPersonaState
import `in`.dragonbra.javasteam.enums.EResult
import `in`.dragonbra.javasteam.networking.steam3.ProtocolTypes
import `in`.dragonbra.javasteam.protobufs.steamclient.SteammessagesAuthSteamclient.EAuthSessionGuardType
import `in`.dragonbra.javasteam.protobufs.steamclient.SteammessagesClientserverUserstats.CMsgClientStoreUserStats2
import `in`.dragonbra.javasteam.protobufs.steamclient.SteammessagesCloudSteamclient.CCloud_BeginAppUploadBatch_Request
import `in`.dragonbra.javasteam.protobufs.steamclient.SteammessagesCloudSteamclient.CCloud_ClientBeginFileUpload_Request
import `in`.dragonbra.javasteam.protobufs.steamclient.SteammessagesCloudSteamclient.CCloud_ClientCommitFileUpload_Request
import `in`.dragonbra.javasteam.protobufs.steamclient.SteammessagesCloudSteamclient.CCloud_ClientFileDownload_Request
import `in`.dragonbra.javasteam.protobufs.steamclient.SteammessagesCloudSteamclient.CCloud_CompleteAppUploadBatch_Notification
import `in`.dragonbra.javasteam.protobufs.steamclient.SteammessagesCloudSteamclient.CCloud_EnumerateUserFiles_Request
import `in`.dragonbra.javasteam.protobufs.steamclient.SteammessagesPlayerSteamclient.CPlayer_GetAchievementsProgress_Request
import `in`.dragonbra.javasteam.protobufs.steamclient.SteammessagesPlayerSteamclient.CPlayer_GetGameAchievements_Request
import `in`.dragonbra.javasteam.protobufs.steamclient.SteammessagesPlayerSteamclient.CPlayer_GetOwnedGames_Request
import `in`.dragonbra.javasteam.protobufs.steamclient.SteammessagesPlayerSteamclient.CPlayer_GetTopAchievementsForGames_Request
import `in`.dragonbra.javasteam.rpc.service.Cloud
import `in`.dragonbra.javasteam.rpc.service.Player
import `in`.dragonbra.javasteam.steam.authentication.AuthSessionDetails
import `in`.dragonbra.javasteam.steam.authentication.AuthenticationException
import `in`.dragonbra.javasteam.steam.authentication.CredentialsAuthSession
import `in`.dragonbra.javasteam.steam.authentication.IAuthenticator
import `in`.dragonbra.javasteam.steam.authentication.IChallengeUrlChanged
import `in`.dragonbra.javasteam.steam.handlers.steamapps.GamePlayedInfo
import `in`.dragonbra.javasteam.steam.handlers.steamapps.License
import `in`.dragonbra.javasteam.steam.handlers.steamapps.PICSRequest
import `in`.dragonbra.javasteam.steam.handlers.steamapps.SteamApps
import `in`.dragonbra.javasteam.steam.handlers.steamapps.callback.LicenseListCallback
import `in`.dragonbra.javasteam.steam.handlers.steamfriends.SteamFriends
import `in`.dragonbra.javasteam.steam.handlers.steamunifiedmessages.SteamUnifiedMessages
import `in`.dragonbra.javasteam.steam.handlers.steamuser.LogOnDetails
import `in`.dragonbra.javasteam.steam.handlers.steamuser.SteamUser
import `in`.dragonbra.javasteam.steam.handlers.steamuser.callback.AccountInfoCallback
import `in`.dragonbra.javasteam.steam.handlers.steamuser.callback.LoggedOffCallback
import `in`.dragonbra.javasteam.steam.handlers.steamuser.callback.LoggedOnCallback
import `in`.dragonbra.javasteam.steam.handlers.steamuserstats.SteamUserStats
import `in`.dragonbra.javasteam.steam.steamclient.SteamClient
import `in`.dragonbra.javasteam.steam.steamclient.callbackmgr.CallbackManager
import `in`.dragonbra.javasteam.steam.steamclient.callbacks.ConnectedCallback
import `in`.dragonbra.javasteam.steam.steamclient.callbacks.DisconnectedCallback
import `in`.dragonbra.javasteam.steam.steamclient.configuration.SteamConfiguration
import `in`.dragonbra.javasteam.types.SteamID
import com.google.protobuf.ByteString
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.future.await
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.bouncycastle.jce.provider.BouncyCastleProvider
import java.security.Security
import java.util.EnumSet
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap

const val targetappid = 3054820

enum class connstate {
    offline,
    connecting,
    connected
}

sealed interface guardprompt {
    data object mobileconfirm : guardprompt
    data class devicecode(val wrong: Boolean) : guardprompt
    data class emailcode(val domain: String, val wrong: Boolean) : guardprompt
}

data class steamstate(
    val signedin: Boolean = false,
    val connection: connstate = connstate.offline,
    val accountname: String = "",
    val personaname: String = "",
    val steamid: Long = 0L,
    val owned: Boolean? = null,
    val playtimemins: Int? = null,
    val achdone: Int = 0,
    val achtotal: Int = 0,
    val achievements: List<achievemententry> = emptyList(),
    val cloudfiles: Int? = null,
    val installeddepot: Int = 0,
    val latestmanifest: Long = 0L,
    val updateavailable: Boolean = false,
    val qrurl: String? = null,
    val qrloading: Boolean = false,
    val guard: guardprompt? = null,
    val authbusy: Boolean = false,
    val errorkind: autherrorkind? = null,
    val errorraw: String? = null,
    val syncing: Boolean = false
)

class steambridge(private val storage: appstorage, private val appctx: android.content.Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutablestate = MutableStateFlow(steamstate())
    val state: StateFlow<steamstate> = mutablestate.asStateFlow()

    @Volatile private var client: SteamClient? = null
    @Volatile private var manager: CallbackManager? = null
    private var loopjob: Job? = null
    private var authjob: Job? = null
    private var qrjob: Job? = null
    private var syncjob: Job? = null
    private var clouddebouncejob: Job? = null
    private var playjob: Job? = null
    private var reconnectjob: Job? = null

    @Volatile private var connectedwait: CompletableDeferred<Boolean>? = null
    @Volatile private var logonwait: CompletableDeferred<LoggedOnCallback>? = null
    private val connectmutex = Mutex()
    private val cloudmutex = Mutex()
    private val cloudshas = ConcurrentHashMap<String, String>()
    @Volatile private var cloudpendingdir: File? = null
    @Volatile private var playingflag = false
    @Volatile private var reconnectdelay = 3000L
    @Volatile private var licenses: List<License> = emptyList()
    @Volatile private var userlogout = false
    @Volatile private var currentlang = detectlang()

    @Volatile private var pendingcode: CompletableFuture<String>? = null
    @Volatile private var activesession: CredentialsAuthSession? = null

    init {
        initcrypto()
    }

    private fun initcrypto() {
        runCatching {
            Security.removeProvider(BouncyCastleProvider.PROVIDER_NAME)
            Security.addProvider(BouncyCastleProvider())
        }
    }

    fun setlang(lang: applang) {
        val changed = currentlang != lang
        currentlang = lang
        ongamelangchanged()
        if (changed && mutablestate.value.signedin && mutablestate.value.connection == connstate.connected) {
            refreshdata()
        }
    }

    fun restore(lang: applang) {
        currentlang = lang
        var instdepot = storage.loadinstalleddepot()
        if (instdepot == 0 && gamefiles.isinstalled(appctx)) {
            instdepot = defaultdepotid
            storage.saveinstalleddepot(instdepot)
        }
        val targetdepot = lang.depotid
        val langmismatch = gamefiles.isinstalled(appctx) && instdepot > 0 && instdepot != targetdepot
        val saved = storage.loadsession()
        if (saved == null) {
            mutablestate.update { it.copy(installeddepot = instdepot, updateavailable = langmismatch) }
            return
        }
        mutablestate.update {
            it.copy(
                signedin = true,
                connection = connstate.connecting,
                accountname = saved.accountname,
                personaname = saved.personaname,
                steamid = saved.steamid,
                owned = saved.owned,
                playtimemins = saved.playtimemins,
                achdone = saved.achdone,
                achtotal = saved.achtotal,
                cloudfiles = saved.cloudfiles,
                installeddepot = instdepot,
                updateavailable = langmismatch
            )
        }
        reconnect()
    }

    fun ongamelangchanged() {
        var instdepot = storage.loadinstalleddepot()
        if (instdepot == 0 && gamefiles.isinstalled(appctx)) {
            instdepot = defaultdepotid
            storage.saveinstalleddepot(instdepot)
        }
        val targetdepot = currentlang.depotid
        val installed = gamefiles.isinstalled(appctx)
        val langmismatch = installed && instdepot > 0 && instdepot != targetdepot
        mutablestate.update {
            it.copy(
                installeddepot = instdepot,
                updateavailable = langmismatch
            )
        }
        if (installed && !langmismatch && mutablestate.value.connection == connstate.connected) {
            scope.launch { checklatestmanifest() }
        }
    }

    fun markuninstalled() {
        mutablestate.update { it.copy(installeddepot = 0, updateavailable = false) }
    }

    fun clearerror() {
        mutablestate.update { it.copy(errorkind = null, errorraw = null) }
    }

    fun savekey(): String {
        val sid = mutablestate.value.steamid
        if (sid == 0L) return ""
        return SteamID(sid).accountID.toString()
    }

    suspend fun ensureconnectedclient(): SteamClient {
        val cur = client
        if (cur != null && cur.isConnected && mutablestate.value.connection == connstate.connected) {
            return cur
        }
        return connectmutex.withLock {
            val ready = client
            if (ready != null && ready.isConnected && mutablestate.value.connection == connstate.connected) {
                return@withLock ready
            }
            val saved = storage.loadsession() ?: throw IllegalStateException("Not signed in to Steam")
            val steam = connectcmunlocked()
            logonwithrefresh(steam, saved.accountname, saved.refreshtoken)
            steam
        }
    }

    private fun sendplaying(steam: SteamClient, active: Boolean) {
        if (!steam.isConnected || mutablestate.value.connection != connstate.connected) return
        val apps = steam.getHandler(SteamApps::class.java) ?: return
        if (active) {
            steam.getHandler(SteamFriends::class.java)?.setPersonaState(EPersonaState.Online)
            val owner = SteamID(mutablestate.value.steamid).accountID.toInt()
            apps.notifyGamesPlayed(
                listOf(
                    GamePlayedInfo(
                        gameId = targetappid.toLong(),
                        processId = android.os.Process.myPid(),
                        ownerId = owner,
                        gameBuildId = 0
                    )
                ),
                EOSType.AndroidUnknown
            )
        } else {
            apps.notifyGamesPlayed(emptyList(), EOSType.AndroidUnknown)
        }
    }

    fun setplaying(active: Boolean) {
        playingflag = active
        playjob?.cancel()
        playjob = null
        if (active) {
            scope.launch {
                val steam = client
                if (steam != null && steam.isConnected && mutablestate.value.connection == connstate.connected) {
                    runCatching { sendplaying(steam, true) }
                } else if (mutablestate.value.signedin && !userlogout) {
                    reconnect()
                }
            }
            playjob = scope.launch {
                var ticks = 0
                while (isActive && playingflag) {
                    delay(45000L)
                    if (!playingflag) break
                    ticks += 1
                    val steam = client
                    if (steam == null || !steam.isConnected || mutablestate.value.connection != connstate.connected) {
                        if (mutablestate.value.signedin && !userlogout) {
                            reconnect()
                        }
                    } else if (ticks % 6 == 0) {
                        runCatching { sendplaying(steam, true) }
                    }
                }
            }
        } else {
            scope.launch {
                runCatching {
                    val steam = client ?: return@launch
                    sendplaying(steam, false)
                    delay(1500)
                    refreshdata()
                }
            }
        }
    }

    fun unlockachievement(achname: String) {
        if (achname.isBlank()) return
        storage.addpendingachievement(achname)
        scope.launch {
            if (storeachievement(achname)) {
                storage.removependingachievement(achname)
                delay(800)
                refreshdata()
            }
        }
    }

    private suspend fun storeachievement(achname: String): Boolean {
        return runCatching {
            val steam = client ?: return false
            val sid = mutablestate.value.steamid
            if (!steam.isConnected || sid == 0L) return false
            val userstats = steam.getHandler(SteamUserStats::class.java) ?: return false
            val cb = withTimeout(10000) { userstats.getUserStats(targetappid, SteamID(sid)).await() }
            if (cb.result != EResult.OK) return false
            val schema = cb.schemaKeyValues ?: return false
            var statid = -1
            var bitindex = -1
            for (statnode in schema["stats"].children) {
                val bits = statnode["bits"].children
                for (bitnode in bits) {
                    val name = bitnode["name"].value
                    if (name.equals(achname, ignoreCase = true)) {
                        statid = statnode.name?.toIntOrNull() ?: -1
                        bitindex = bitnode.name?.toIntOrNull() ?: -1
                        break
                    }
                }
                if (statid >= 0) break
            }
            if (statid < 0 || bitindex < 0) return true
            val existing = cb.stats.firstOrNull { it.statId == statid }?.statValue ?: 0
            val updated = existing or (1 shl bitindex)
            if (updated == existing) return true
            val msg = ClientMsgProtobuf<CMsgClientStoreUserStats2.Builder>(
                CMsgClientStoreUserStats2::class.java,
                EMsg.ClientStoreUserStats2
            )
            msg.body.gameId = targetappid.toLong()
            msg.body.settorSteamId = sid
            msg.body.setteeSteamId = sid
            msg.body.crcStats = cb.crcStats
            msg.body.explicitReset = false
            msg.body.addStats(
                CMsgClientStoreUserStats2.Stats.newBuilder()
                    .setStatId(statid)
                    .setStatValue(updated)
                    .build()
            )
            steam.send(msg)
            true
        }.getOrDefault(false)
    }

    private suspend fun flushpending() {
        val pendingach = storage.loadpendingachievements()
        for (name in pendingach) {
            if (storeachievement(name)) {
                storage.removependingachievement(name)
            }
        }
        if (storage.haspendingcloud()) {
            synccloudup(gamefiles.savedir(appctx), immediate = true)
        }
    }

    suspend fun syncclouddown(savedir: File) {
        if (!storage.loadsettings().cloudsaves) return
        val steam = client ?: return
        if (!steam.isConnected || mutablestate.value.connection != connstate.connected) return
        val unified = steam.getHandler(SteamUnifiedMessages::class.java) ?: return
        val cloud = unified.createService(Cloud::class.java) ?: return
        runCatching {
            val enumreq = CCloud_EnumerateUserFiles_Request.newBuilder()
                .setAppid(targetappid)
                .setCount(100)
                .setStartIndex(0)
                .build()
            val files = withTimeout(10000) { cloud.enumerateUserFiles(enumreq).await() }.body.filesList
            for (rf in files) {
                val rel = rf.filename.replace('\\', '/').trimStart('/')
                val sha = rf.fileSha.orEmpty().lowercase()
                if (sha.isNotEmpty()) {
                    cloudshas[rel] = sha
                }
                if (!rel.endsWith(".sav", ignoreCase = true)) continue
                val local = resolvecloudlocal(savedir, rel)
                val remotems = rf.timestamp * 1000L
                if (local.exists() && local.lastModified() >= remotems - 2000L) continue
                val dlreq = CCloud_ClientFileDownload_Request.newBuilder()
                    .setAppid(targetappid)
                    .setFilename(rf.filename)
                    .build()
                val dl = withTimeout(10000) { cloud.clientFileDownload(dlreq).await() }.body
                if (dl.urlHost.isNullOrBlank() || dl.urlPath.isNullOrBlank()) continue
                val scheme = if (dl.useHttps) "https" else "http"
                val conn = (URL("$scheme://${dl.urlHost}${dl.urlPath}").openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 10000
                    readTimeout = 15000
                    for (hdr in dl.requestHeadersList) {
                        setRequestProperty(hdr.name, hdr.value)
                    }
                }
                try {
                    if (conn.responseCode in 200..299) {
                        val bytes = conn.inputStream.use { it.readBytes() }
                        synchronized(gamefiles.savelock) {
                            val parent = local.parentFile
                            parent?.mkdirs()
                            val tmp = File(parent ?: savedir, "${local.name}.tmp")
                            tmp.writeBytes(bytes)
                            if (!tmp.renameTo(local)) {
                                tmp.copyTo(local, overwrite = true)
                                tmp.delete()
                            }
                            local.setLastModified(remotems)
                        }
                    }
                } finally {
                    conn.disconnect()
                }
            }
        }
    }

    private fun hexsha(bytes: ByteArray): String {
        val sb = StringBuilder(bytes.size * 2)
        for (b in bytes) {
            val v = b.toInt() and 0xFF
            sb.append("0123456789abcdef"[v ushr 4])
            sb.append("0123456789abcdef"[v and 0x0F])
        }
        return sb.toString()
    }

    fun synccloudup(savedir: File, immediate: Boolean = false) {
        if (!storage.loadsettings().cloudsaves) return
        storage.setpendingcloud(true)
        cloudpendingdir = savedir
        clouddebouncejob?.cancel()
        clouddebouncejob = scope.launch {
            if (!immediate) delay(12000L)
            runcloudupload()
        }
    }

    private suspend fun runcloudupload() {
        cloudmutex.withLock {
            while (true) {
                val savedir = cloudpendingdir ?: break
                cloudpendingdir = null
                val steam = client ?: run {
                    cloudpendingdir = savedir
                    return
                }
                if (!steam.isConnected || mutablestate.value.connection != connstate.connected) {
                    cloudpendingdir = savedir
                    return
                }
                val unified = steam.getHandler(SteamUnifiedMessages::class.java) ?: return
                val cloud = unified.createService(Cloud::class.java) ?: return
                if (cloudshas.isEmpty()) {
                    runCatching {
                        val enumreq = CCloud_EnumerateUserFiles_Request.newBuilder()
                            .setAppid(targetappid)
                            .setCount(100)
                            .setStartIndex(0)
                            .build()
                        val resp = withTimeout(10000) { cloud.enumerateUserFiles(enumreq).await() }
                        if (resp.result == EResult.OK) {
                            for (rf in resp.body.filesList) {
                                val rel = rf.filename.replace('\\', '/').trimStart('/')
                                val sha = rf.fileSha.orEmpty().lowercase()
                                if (sha.isNotEmpty()) cloudshas[rel] = sha
                            }
                        }
                    }
                }
                val storagedir = File(savedir, "_storage")
                val savfiles = storagedir.listFiles()?.filter { it.isFile && it.name.endsWith(".sav") }.orEmpty()
                if (savfiles.isEmpty()) {
                    storage.setpendingcloud(false)
                    continue
                }
                val toupload = mutableListOf<Triple<String, ByteArray, Pair<Long, ByteArray>>>()
                for (f in savfiles) {
                    val pair = synchronized(gamefiles.savelock) {
                        if (!f.exists()) null else f.readBytes() to (f.lastModified() / 1000L)
                    } ?: continue
                    val data = pair.first
                    val stamp = pair.second
                    val sha = MessageDigest.getInstance("SHA-1").digest(data)
                    val hex = hexsha(sha)
                    val cloudname = "_storage/${f.name}"
                    if (cloudshas[cloudname] == hex) continue
                    toupload.add(Triple(cloudname, data, stamp to sha))
                }
                if (toupload.isEmpty()) {
                    storage.setpendingcloud(false)
                    continue
                }
                withContext(NonCancellable) {
                    var batchid = 0L
                    var okcount = 0
                    try {
                        val batchreq = CCloud_BeginAppUploadBatch_Request.newBuilder()
                            .setAppid(targetappid)
                            .setMachineName("Greed Connection")
                            .addAllFilesToUpload(toupload.map { it.first })
                            .build()
                        val batchresp = withTimeout(10000) { cloud.beginAppUploadBatch(batchreq).await() }
                        if (batchresp.result != EResult.OK) return@withContext
                        batchid = batchresp.body.batchId
                        if (batchid == 0L) return@withContext
                        for (item in toupload) {
                            val cloudname = item.first
                            val data = item.second
                            val stamp = item.third.first
                            val sha = item.third.second
                            val beginreq = CCloud_ClientBeginFileUpload_Request.newBuilder()
                                .setAppid(targetappid)
                                .setFilename(cloudname)
                                .setFileSize(data.size)
                                .setRawFileSize(data.size)
                                .setFileSha(ByteString.copyFrom(sha))
                                .setTimeStamp(stamp)
                                .setPlatformsToSync(-1)
                                .setUploadBatchId(batchid)
                                .build()
                            val beginrpc = withTimeout(10000) { cloud.clientBeginFileUpload(beginreq).await() }
                            if (beginrpc.result != EResult.OK) continue
                            var allblocks = true
                            try {
                                for (blk in beginrpc.body.blockRequestsList) {
                                    val scheme = if (blk.useHttps) "https" else "http"
                                    val start = blk.blockOffset.toInt()
                                    val len = blk.blockLength.coerceAtMost(data.size - start)
                                    val conn = (URL("$scheme://${blk.urlHost}${blk.urlPath}").openConnection() as HttpURLConnection).apply {
                                        requestMethod = "PUT"
                                        doOutput = true
                                        setFixedLengthStreamingMode(len)
                                        connectTimeout = 10000
                                        readTimeout = 20000
                                        setRequestProperty("Content-Type", "application/octet-stream")
                                        for (hdr in blk.requestHeadersList) {
                                            setRequestProperty(hdr.name, hdr.value)
                                        }
                                    }
                                    try {
                                        conn.outputStream.use { it.write(data, start, len) }
                                        if (conn.responseCode !in 200..299) allblocks = false
                                    } finally {
                                        conn.disconnect()
                                    }
                                    if (!allblocks) break
                                }
                            } catch (t: Throwable) {
                                allblocks = false
                            }
                            val commitreq = CCloud_ClientCommitFileUpload_Request.newBuilder()
                                .setAppid(targetappid)
                                .setFilename(cloudname)
                                .setFileSha(ByteString.copyFrom(sha))
                                .setTransferSucceeded(allblocks)
                                .build()
                            val commitrpc = runCatching {
                                withTimeout(10000) { cloud.clientCommitFileUpload(commitreq).await() }
                            }.getOrNull()
                            if (allblocks && commitrpc?.result == EResult.OK) {
                                cloudshas[cloudname] = hexsha(sha)
                                okcount += 1
                            }
                        }
                    } catch (t: Throwable) {
                    } finally {
                        if (batchid != 0L) {
                            runCatching {
                                val done = CCloud_CompleteAppUploadBatch_Notification.newBuilder()
                                    .setAppid(targetappid)
                                    .setBatchId(batchid)
                                    .setBatchEresult(if (okcount == toupload.size) 1 else 2)
                                    .build()
                                cloud.completeAppUploadBatch(done)
                            }
                        }
                    }
                    if (okcount == toupload.size) {
                        if (cloudpendingdir == null) {
                            storage.setpendingcloud(false)
                        }
                        refreshdata()
                    }
                }
            }
        }
    }

    private fun resolvecloudlocal(savedir: File, rel: String): File {
        val clean = rel.removePrefix("%AppInstallDir%/").removePrefix("./")
        return if (clean.startsWith("_storage/")) {
            File(savedir, clean)
        } else {
            File(File(savedir, "_storage"), File(clean).name)
        }
    }

    @Synchronized
    private fun ensureclient(): SteamClient {
        val existing = client
        if (existing != null) return existing

        val config = SteamConfiguration.create { builder ->
            builder.withProtocolTypes(EnumSet.of(ProtocolTypes.WEB_SOCKET, ProtocolTypes.TCP))
        }
        val steam = SteamClient(config)
        val mgr = CallbackManager(steam)

        mgr.subscribe(ConnectedCallback::class.java) {
            connectedwait?.complete(true)
        }

        mgr.subscribe(DisconnectedCallback::class.java) { cb ->
            connectedwait?.complete(false)
            logonwait?.cancel()
            val wasonline = mutablestate.value.signedin
            mutablestate.update { it.copy(connection = connstate.offline) }
            if (wasonline && !userlogout && !cb.isUserInitiated) {
                schedulereconnect()
            }
        }

        mgr.subscribe(LoggedOnCallback::class.java) { cb ->
            logonwait?.complete(cb)
        }

        mgr.subscribe(LoggedOffCallback::class.java) { cb ->
            val wasonline = mutablestate.value.signedin
            mutablestate.update { it.copy(connection = connstate.offline) }
            if (wasonline && !userlogout) {
                if (cb.result == EResult.LoggedInElsewhere) {
                    reconnectdelay = 8000L
                }
                schedulereconnect()
            }
        }

        mgr.subscribe(AccountInfoCallback::class.java) { cb ->
            val persona = cb.personaName.orEmpty().trim()
            if (persona.isNotEmpty()) {
                mutablestate.update { it.copy(personaname = persona) }
                persistcache()
            }
        }

        mgr.subscribe(LicenseListCallback::class.java) { cb ->
            licenses = cb.licenseList
            if (mutablestate.value.signedin && mutablestate.value.connection == connstate.connected && mutablestate.value.owned != true) {
                scope.launch { checkpicsownership() }
            }
        }

        client = steam
        manager = mgr
        loopjob = scope.launch {
            while (isActive) {
                try {
                    mgr.runWaitCallbackAsync()
                } catch (e: CancellationException) {
                    throw e
                } catch (t: Throwable) {
                    delay(250)
                }
            }
        }
        return steam
    }

    private suspend fun connectcm(): SteamClient {
        return connectmutex.withLock { connectcmunlocked() }
    }

    private suspend fun connectcmunlocked(): SteamClient {
        val steam = ensureclient()
        if (steam.isConnected) return steam
        connectedwait = null
        runCatching { steam.disconnect() }
        delay(100)
        val waiter = CompletableDeferred<Boolean>()
        connectedwait = waiter
        steam.connect()
        val ok = withTimeout(15000) { waiter.await() }
        if (!ok || !steam.isConnected) {
            throw IllegalStateException("cmconnectfailed")
        }
        return steam
    }

    fun signinpassword(rawuser: String, rawpass: String) {
        val user = rawuser.trim()
        if (user.isEmpty() || rawpass.isEmpty()) {
            mutablestate.update { it.copy(errorkind = autherrorkind.emptyfields, errorraw = null) }
            return
        }
        stopqr()
        authjob?.cancel()
        authjob = scope.launch {
            userlogout = false
            mutablestate.update {
                it.copy(authbusy = true, errorkind = null, errorraw = null, guard = null)
            }
            try {
                val steam = connectcm()
                val authenticator = object : IAuthenticator {
                    override fun acceptDeviceConfirmation(): CompletableFuture<Boolean> {
                        mutablestate.update { it.copy(guard = guardprompt.mobileconfirm) }
                        return CompletableFuture.completedFuture(true)
                    }

                    override fun getDeviceCode(previousCodeWasIncorrect: Boolean): CompletableFuture<String> {
                        val future = CompletableFuture<String>()
                        pendingcode = future
                        mutablestate.update { it.copy(guard = guardprompt.devicecode(previousCodeWasIncorrect)) }
                        return future
                    }

                    override fun getEmailCode(email: String?, previousCodeWasIncorrect: Boolean): CompletableFuture<String> {
                        val future = CompletableFuture<String>()
                        pendingcode = future
                        mutablestate.update {
                            it.copy(guard = guardprompt.emailcode(email.orEmpty(), previousCodeWasIncorrect))
                        }
                        return future
                    }
                }

                val details = AuthSessionDetails().apply {
                    username = user
                    password = rawpass
                    clientOSType = EOSType.AndroidUnknown
                    deviceFriendlyName = "Greed Connection"
                    persistentSession = true
                    guardData = storage.loadguarddata().ifEmpty { null }
                    this.authenticator = authenticator
                }

                val session = steam.authentication.beginAuthSessionViaCredentials(details).await()
                activesession = session
                val poll = session.pollingWaitForResult(this).await()
                activesession = null
                val acct = poll.accountName.ifEmpty { user }
                storage.savetokens(acct, poll.refreshToken, poll.accessToken, poll.newGuardData.orEmpty())
                mutablestate.update { it.copy(guard = null) }
                logonwithrefresh(steam, acct, poll.refreshToken)
            } catch (e: CancellationException) {
                activesession = null
                mutablestate.update { it.copy(authbusy = false, guard = null) }
            } catch (e: Throwable) {
                activesession = null
                val mapped = maperror(e)
                mutablestate.update {
                    it.copy(
                        authbusy = false,
                        guard = null,
                        errorkind = mapped.first,
                        errorraw = mapped.second
                    )
                }
            }
        }
    }

    fun submitguardcode(code: String) {
        val cleaned = code.trim().uppercase()
        if (cleaned.isEmpty()) return
        val pending = pendingcode
        if (pending != null) {
            pendingcode = null
            mutablestate.update { it.copy(guard = null) }
            pending.complete(cleaned)
            return
        }
        val session = activesession ?: return
        scope.launch {
            runCatching {
                session.sendSteamGuardCode(cleaned, EAuthSessionGuardType.k_EAuthSessionGuardType_DeviceCode).await()
                mutablestate.update { it.copy(guard = null) }
            }.onFailure {
                mutablestate.update { it.copy(guard = guardprompt.devicecode(true)) }
            }
        }
    }

    fun usecodeinstead() {
        mutablestate.update { it.copy(guard = guardprompt.devicecode(false)) }
    }

    fun cancelguard() {
        pendingcode?.cancel(true)
        pendingcode = null
        activesession = null
        authjob?.cancel()
        mutablestate.update { it.copy(authbusy = false, guard = null, errorkind = null, errorraw = null) }
    }

    fun startqr() {
        if (mutablestate.value.signedin) return
        authjob?.cancel()
        qrjob?.cancel()
        qrjob = scope.launch {
            userlogout = false
            mutablestate.update {
                it.copy(qrloading = true, qrurl = null, errorkind = null, errorraw = null)
            }
            try {
                val steam = connectcm()
                val details = AuthSessionDetails().apply {
                    clientOSType = EOSType.AndroidUnknown
                    deviceFriendlyName = "Greed Connection"
                    persistentSession = true
                }
                val session = steam.authentication.beginAuthSessionViaQR(details).await()
                try {
                    mutablestate.update { it.copy(qrloading = false, qrurl = session.challengeUrl) }
                    session.challengeUrlChanged = IChallengeUrlChanged { updated ->
                        val nexturl = updated?.challengeUrl
                        if (nexturl != null) {
                            mutablestate.update { it.copy(qrurl = nexturl) }
                        }
                    }
                    val poll = session.pollingWaitForResult(this).await()
                    val acct = poll.accountName
                    storage.savetokens(acct, poll.refreshToken, poll.accessToken, poll.newGuardData.orEmpty())
                    mutablestate.update { it.copy(qrurl = null, qrloading = false, authbusy = true) }
                    logonwithrefresh(steam, acct, poll.refreshToken)
                } finally {
                    session.challengeUrlChanged = null
                }
            } catch (e: CancellationException) {
                mutablestate.update { it.copy(qrloading = false) }
            } catch (e: Throwable) {
                val mapped = maperror(e)
                mutablestate.update {
                    it.copy(
                        qrloading = false,
                        qrurl = null,
                        authbusy = false,
                        errorkind = mapped.first,
                        errorraw = mapped.second
                    )
                }
            }
        }
    }

    fun stopqr() {
        qrjob?.cancel()
        qrjob = null
        mutablestate.update { it.copy(qrloading = false, qrurl = null) }
    }

    private fun schedulereconnect() {
        if (userlogout || !mutablestate.value.signedin) return
        if (reconnectjob?.isActive == true) return
        reconnectjob = scope.launch {
            val waitms = reconnectdelay
            reconnectdelay = (reconnectdelay * 2L).coerceAtMost(30000L)
            delay(waitms)
            if (mutablestate.value.signedin && mutablestate.value.connection == connstate.offline && !userlogout) {
                reconnect()
            }
        }
    }

    fun reconnect() {
        val saved = storage.loadsession() ?: return
        if (authjob?.isActive == true) return
        reconnectjob?.cancel()
        reconnectjob = null
        authjob = scope.launch {
            userlogout = false
            mutablestate.update { it.copy(connection = connstate.connecting, errorkind = null, errorraw = null) }
            try {
                connectmutex.withLock {
                    if (client?.isConnected == true && mutablestate.value.connection == connstate.connected) {
                        return@withLock
                    }
                    val steam = connectcmunlocked()
                    logonwithrefresh(steam, saved.accountname, saved.refreshtoken)
                }
            } catch (e: CancellationException) {
                mutablestate.update { it.copy(connection = connstate.offline) }
            } catch (e: Throwable) {
                val mapped = maperror(e)
                mutablestate.update {
                    it.copy(
                        connection = connstate.offline,
                        authbusy = false,
                        errorkind = mapped.first,
                        errorraw = mapped.second
                    )
                }
                if (mutablestate.value.signedin && !userlogout) {
                    schedulereconnect()
                }
            }
        }
    }

    private suspend fun logonwithrefresh(steam: SteamClient, account: String, refreshtoken: String) {
        val steamuser = steam.getHandler(SteamUser::class.java)
            ?: throw IllegalStateException("nosteamuser")
        val waiter = CompletableDeferred<LoggedOnCallback>()
        logonwait = waiter
        steamuser.logOn(
            LogOnDetails(
                username = account,
                accessToken = refreshtoken,
                loginID = 0x47524544,
                shouldRememberPassword = true,
                clientOSType = EOSType.AndroidUnknown,
                machineName = "Greed Connection"
            )
        )
        val result = withTimeout(15000) { waiter.await() }
        if (result.result != EResult.OK) {
            if (result.result == EResult.Expired ||
                result.result == EResult.InvalidPassword ||
                result.result == EResult.AccessDenied ||
                result.result == EResult.AccountLogonDenied
            ) {
                storage.clearsession()
                mutablestate.update {
                    steamstate(errorkind = autherrorkind.expired)
                }
                return
            }
            throw AuthenticationException(result.result.name, result.result)
        }

        val sid = result.clientSteamID?.convertToUInt64() ?: 0L
        val friends = steam.getHandler(SteamFriends::class.java)
        friends?.setPersonaState(EPersonaState.Online)
        val persona = friends?.getPersonaName()?.takeIf { it.isNotBlank() }
            ?: mutablestate.value.personaname.ifBlank { account }

        mutablestate.update {
            it.copy(
                signedin = true,
                connection = connstate.connected,
                accountname = account,
                personaname = persona,
                steamid = sid,
                authbusy = false,
                guard = null,
                errorkind = null,
                errorraw = null
            )
        }
        reconnectdelay = 3000L
        reconnectjob?.cancel()
        reconnectjob = null
        persistcache()
        if (playingflag) {
            runCatching { sendplaying(steam, true) }
        }
        scope.launch { flushpending() }
        refreshdata()
    }

    fun refreshdata() {
        val steam = client ?: return
        val cur = mutablestate.value
        if (!cur.signedin || cur.connection != connstate.connected || cur.steamid == 0L) return

        syncjob?.cancel()
        syncjob = scope.launch {
            mutablestate.update { it.copy(syncing = true) }
            try {
                val unified = steam.getHandler(SteamUnifiedMessages::class.java)
                val player = unified?.createService(Player::class.java)
                val cloud = unified?.createService(Cloud::class.java)
                val langname = currentlang.steamname

                var ownedresult: Boolean? = null
                var playtimemins = mutablestate.value.playtimemins

                if (player != null) {
                    runCatching {
                        val req = CPlayer_GetOwnedGames_Request.newBuilder()
                            .setSteamid(cur.steamid)
                            .setIncludeAppinfo(true)
                            .setIncludePlayedFreeGames(true)
                            .addAppidsFilter(targetappid)
                            .build()
                        val resp = withTimeout(10000) { player.getOwnedGames(req).await() }
                        val match = resp.body.gamesList.firstOrNull { it.appid == targetappid }
                        if (match != null) {
                            ownedresult = true
                            playtimemins = match.playtimeForever
                        } else if (resp.result == EResult.OK) {
                            ownedresult = checkpicsownership() ?: false
                        }
                    }
                }
                if (ownedresult == null) {
                    ownedresult = checkpicsownership()
                }
                if (player != null) {

                    var achdone = mutablestate.value.achdone
                    var achtotal = mutablestate.value.achtotal
                    var entries = mutablestate.value.achievements

                    runCatching {
                        val progreq = CPlayer_GetAchievementsProgress_Request.newBuilder()
                            .setSteamid(cur.steamid)
                            .setLanguage(langname)
                            .addAppids(targetappid)
                            .build()
                        val proggame = withTimeout(10000) { player.getAchievementsProgress(progreq).await() }
                            .body.achievementProgressList.firstOrNull { it.appid == targetappid }
                        if (proggame != null) {
                            achdone = proggame.unlocked
                            achtotal = proggame.total
                        }
                    }

                    runCatching {
                        val schemareq = CPlayer_GetGameAchievements_Request.newBuilder()
                            .setAppid(targetappid)
                            .setLanguage(langname)
                            .build()
                        val schema = withTimeout(10000) { player.getGameAchievements(schemareq).await() }
                            .body.achievementsList

                        val topreq = CPlayer_GetTopAchievementsForGames_Request.newBuilder()
                            .setSteamid(cur.steamid)
                            .setLanguage(langname)
                            .setMaxAchievements(200)
                            .addAppids(targetappid)
                            .build()
                        val unlockednames = withTimeout(10000) { player.getTopAchievementsForGames(topreq).await() }
                            .body.gamesList.firstOrNull { it.appid == targetappid }
                            ?.achievementsList
                            ?.map { it.name }
                            ?.toSet()
                            .orEmpty()

                        if (schema.isNotEmpty()) {
                            entries = schema.map { item ->
                                val isunlocked = item.localizedName in unlockednames || item.internalName in unlockednames
                                achievemententry(
                                    title = item.localizedName.ifBlank { item.internalName },
                                    detail = item.localizedDesc,
                                    unlocked = isunlocked,
                                    hidden = item.hidden
                                )
                            }.sortedByDescending { it.unlocked }
                            if (achtotal == 0) achtotal = entries.size
                            if (achdone == 0 && unlockednames.isNotEmpty()) achdone = unlockednames.size
                        }
                    }

                    mutablestate.update {
                        it.copy(
                            owned = ownedresult ?: it.owned,
                            playtimemins = playtimemins,
                            achdone = achdone,
                            achtotal = achtotal,
                            achievements = entries
                        )
                    }
                }

                if (cloud != null) {
                    runCatching {
                        val creq = CCloud_EnumerateUserFiles_Request.newBuilder()
                            .setAppid(targetappid)
                            .setCount(100)
                            .setStartIndex(0)
                            .build()
                        val cresp = withTimeout(10000) { cloud.enumerateUserFiles(creq).await() }
                        if (cresp.result == EResult.OK) {
                            mutablestate.update { it.copy(cloudfiles = cresp.body.totalFiles) }
                        }
                    }
                }

                checklatestmanifest()
                persistcache()
            } finally {
                mutablestate.update { it.copy(syncing = false) }
            }
        }
    }

    private suspend fun checklatestmanifest() {
        val steam = client ?: return
        val apps = steam.getHandler(SteamApps::class.java) ?: return
        val targetlang = storage.loadsettings().lang
        runCatching {
            val tokens = withTimeout(10000) { apps.picsGetAccessTokens(targetappid, null).await() }
            val token = tokens.appTokens[targetappid] ?: 0L
            val info = withTimeout(12000) {
                apps.picsGetProductInfo(PICSRequest(targetappid, token), null).await()
            }
            var latest = 0L
            for (cb in info.results) {
                val appinfo = cb.apps[targetappid] ?: continue
                val depots = appinfo.keyValues["depots"]
                latest = depots[targetlang.depotid.toString()]["manifests"]["public"]["gid"].value?.toLongOrNull() ?: 0L
                if (latest == 0L) {
                    for (child in depots.children) {
                        val cfg = child["config"]
                        val dlang = cfg["language"].value
                        val os = cfg["oslist"].value
                        if (dlang.equals(targetlang.depotlang, ignoreCase = true) && (os == null || os.equals("windows", ignoreCase = true))) {
                            val gid = child["manifests"]["public"]["gid"].value?.toLongOrNull()
                            if (gid != null) {
                                latest = gid
                                break
                            }
                        }
                    }
                }
                if (latest > 0L) break
            }
            val isinst = gamefiles.isinstalled(appctx)
            var instdepot = storage.loadinstalleddepot()
            if (instdepot == 0 && isinst) {
                instdepot = defaultdepotid
                storage.saveinstalleddepot(instdepot)
            }
            val langmismatch = isinst && instdepot > 0 && instdepot != targetlang.depotid
            if (latest > 0L) {
                var installed = storage.loadinstalledmanifest()
                if (installed == 0L && isinst && !langmismatch) {
                    storage.saveinstalledmanifest(latest)
                    installed = latest
                }
                val hasupdate = langmismatch || (isinst && installed > 0L && installed != latest)
                mutablestate.update {
                    it.copy(
                        installeddepot = instdepot,
                        latestmanifest = latest,
                        updateavailable = hasupdate
                    )
                }
            } else {
                mutablestate.update {
                    it.copy(
                        installeddepot = instdepot,
                        updateavailable = langmismatch
                    )
                }
            }
        }
    }

    fun markmanifestinstalled(depotid: Int, gid: Long) {
        storage.saveinstalleddepot(depotid)
        storage.saveinstalledmanifest(gid)
        mutablestate.update {
            it.copy(
                installeddepot = depotid,
                latestmanifest = gid,
                updateavailable = false
            )
        }
    }

    private suspend fun checkpicsownership(): Boolean? {
        val steam = client ?: return null
        val apps = steam.getHandler(SteamApps::class.java) ?: return null
        val currentlicenses = licenses
        if (currentlicenses.isEmpty()) return null
        return runCatching {
            var found = false
            for (batch in currentlicenses.chunked(64)) {
                val pkgrequests = batch.map { lic ->
                    PICSRequest(lic.packageID, lic.accessToken)
                }
                val resultset = withTimeout(12000) {
                    apps.picsGetProductInfo(emptyList(), pkgrequests).await()
                }
                for (cb in resultset.results) {
                    for (pkg in cb.packages.values) {
                        val appids = pkg.keyValues["appids"].children
                        if (appids.any { it.value?.toIntOrNull() == targetappid }) {
                            found = true
                            break
                        }
                    }
                    if (found) break
                }
                if (found) break
            }
            if (found) {
                mutablestate.update { it.copy(owned = true) }
            }
            found
        }.getOrNull()
    }

    fun signout() {
        userlogout = true
        playingflag = false
        playjob?.cancel()
        playjob = null
        reconnectjob?.cancel()
        reconnectjob = null
        authjob?.cancel()
        qrjob?.cancel()
        syncjob?.cancel()
        clouddebouncejob?.cancel()
        cloudpendingdir = null
        cloudshas.clear()
        pendingcode?.cancel(true)
        pendingcode = null
        activesession = null
        licenses = emptyList()
        runCatching {
            client?.getHandler(SteamUser::class.java)?.logOff()
            client?.disconnect()
        }
        storage.clearsession()
        mutablestate.value = steamstate()
    }

    private fun persistcache() {
        val s = mutablestate.value
        if (!s.signedin) return
        storage.saveprofile(
            steamid = s.steamid,
            personaname = s.personaname,
            owned = s.owned,
            playtimemins = s.playtimemins,
            achdone = s.achdone,
            achtotal = s.achtotal,
            cloudfiles = s.cloudfiles
        )
    }

    private fun maperror(err: Throwable): Pair<autherrorkind, String?> {
        val cause = err.cause ?: err
        if (cause is CancellationException) return autherrorkind.cancelled to null
        if (cause is AuthenticationException) {
            return when (cause.result) {
                EResult.InvalidPassword,
                EResult.AccountNotFound,
                EResult.InvalidLoginAuthCode,
                EResult.TwoFactorCodeMismatch -> autherrorkind.invalidcreds to null
                EResult.RateLimitExceeded,
                EResult.AccountLoginDeniedThrottle -> autherrorkind.ratelimit to null
                EResult.Expired -> autherrorkind.expired to null
                else -> autherrorkind.generic to cause.result?.name
            }
        }
        val msg = cause.message.orEmpty()
        if (msg.contains("cmconnectfailed", ignoreCase = true) ||
            msg.contains("timeout", ignoreCase = true) ||
            msg.contains("unable to resolve host", ignoreCase = true) ||
            msg.contains("connect", ignoreCase = true)
        ) {
            return autherrorkind.network to null
        }
        return autherrorkind.generic to msg.take(64).ifBlank { null }
    }
}
