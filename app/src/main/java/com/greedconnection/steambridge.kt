package com.greedconnection

import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.util.Log
import `in`.dragonbra.javasteam.base.ClientMsgProtobuf
import `in`.dragonbra.javasteam.base.IPacketMsg
import `in`.dragonbra.javasteam.enums.EMsg
import `in`.dragonbra.javasteam.enums.EOSType
import `in`.dragonbra.javasteam.enums.EPersonaState
import `in`.dragonbra.javasteam.enums.EResult
import `in`.dragonbra.javasteam.networking.steam3.ProtocolTypes
import `in`.dragonbra.javasteam.protobufs.steamclient.SteammessagesAuthSteamclient.EAuthSessionGuardType
import `in`.dragonbra.javasteam.protobufs.steamclient.SteammessagesClientserverUserstats.CMsgClientStoreUserStats2
import `in`.dragonbra.javasteam.protobufs.steamclient.SteammessagesClientserverUserstats.CMsgClientStoreUserStatsResponse
import `in`.dragonbra.javasteam.protobufs.steamclient.SteammessagesCloudSteamclient.CCloud_BeginAppUploadBatch_Request
import `in`.dragonbra.javasteam.protobufs.steamclient.SteammessagesCloudSteamclient.CCloud_ClientBeginFileUpload_Request
import `in`.dragonbra.javasteam.protobufs.steamclient.SteammessagesCloudSteamclient.CCloud_ClientCommitFileUpload_Request
import `in`.dragonbra.javasteam.protobufs.steamclient.SteammessagesCloudSteamclient.CCloud_ClientFileDownload_Request
import `in`.dragonbra.javasteam.protobufs.steamclient.SteammessagesCloudSteamclient.CCloud_CompleteAppUploadBatch_Notification
import `in`.dragonbra.javasteam.protobufs.steamclient.SteammessagesCloudSteamclient.CCloud_EnumerateUserFiles_Request
import `in`.dragonbra.javasteam.protobufs.steamclient.SteammessagesCloudSteamclient.CCloud_UserFile
import `in`.dragonbra.javasteam.protobufs.steamclient.SteammessagesPlayerSteamclient.CPlayer_GetAchievementsProgress_Request
import `in`.dragonbra.javasteam.protobufs.steamclient.SteammessagesPlayerSteamclient.CPlayer_GetGameAchievements_Request
import `in`.dragonbra.javasteam.protobufs.steamclient.SteammessagesPlayerSteamclient.CPlayer_GetGameAchievements_Response
import `in`.dragonbra.javasteam.protobufs.steamclient.SteammessagesPlayerSteamclient.CPlayer_GetOwnedGames_Request
import `in`.dragonbra.javasteam.protobufs.steamclient.SteammessagesPlayerSteamclient.CPlayer_GetTopAchievementsForGames_Request
import `in`.dragonbra.javasteam.rpc.service.Cloud
import `in`.dragonbra.javasteam.rpc.service.Player
import `in`.dragonbra.javasteam.steam.authentication.AuthSessionDetails
import `in`.dragonbra.javasteam.steam.authentication.AuthenticationException
import `in`.dragonbra.javasteam.steam.authentication.CredentialsAuthSession
import `in`.dragonbra.javasteam.steam.authentication.IAuthenticator
import `in`.dragonbra.javasteam.steam.authentication.IChallengeUrlChanged
import `in`.dragonbra.javasteam.steam.handlers.ClientMsgHandler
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
import `in`.dragonbra.javasteam.util.log.LogListener
import `in`.dragonbra.javasteam.util.log.LogManager
import com.google.protobuf.ByteString
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.URL
import java.security.MessageDigest
import java.security.Security
import java.util.EnumSet
import java.util.Locale
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ThreadLocalRandom
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.future.await
import kotlinx.coroutines.isActive
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.bouncycastle.jce.provider.BouncyCastleProvider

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
    @Volatile private var sessionscope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val sessiongen = AtomicInteger(0)
    private val mutablestate = MutableStateFlow(steamstate())
    val state: StateFlow<steamstate> = mutablestate.asStateFlow()

    @Volatile private var client: SteamClient? = null
    private val clientlock = Any()
    @Volatile private var loopjob: Job? = null
    @Volatile private var restorejob: Job? = null
    @Volatile private var authjob: Job? = null
    @Volatile private var qrjob: Job? = null
    @Volatile private var syncjob: Job? = null
    @Volatile private var clouddebouncejob: Job? = null
    @Volatile private var clouduploadjob: Job? = null
    @Volatile private var playjob: Job? = null
    @Volatile private var playstopjob: Job? = null
    @Volatile private var reconnectjob: Job? = null

    @Volatile private var connectedwait: CompletableDeferred<Boolean>? = null
    @Volatile private var logonwait: CompletableDeferred<LoggedOnCallback>? = null
    private val connectmutex = Mutex()
    private val cloudmutex = Mutex()
    private val cloudjoblock = Any()
    private val achmutex = Mutex()
    private val storestatswaits = ConcurrentHashMap<Long, CompletableDeferred<EResult>>()
    private val cloudshas = ConcurrentHashMap<String, String>()
    private val cloudmeta = ConcurrentHashMap<String, Pair<Long, Long>>()
    private val sentachbits = ConcurrentHashMap<Int, Int>()
    private val achschemacache = ConcurrentHashMap<String, List<CPlayer_GetGameAchievements_Response.Achievement>>()
    private var cryptoinit = false
    private var netcallbackregistered = false
    @Volatile private var cloudhttp: OkHttpClient? = null
    @Volatile private var cloudpendingdir: File? = null
    @Volatile private var cloudretried = false
    @Volatile private var playingflag = false
    @Volatile private var reconnectdelay = 3000L
    @Volatile private var elsewherecount = 0
    @Volatile private var licenses: List<License> = emptyList()
    @Volatile private var userlogout = false
    @Volatile private var currentlang = detectlang()

    @Volatile private var pendingcode: CompletableFuture<String>? = null
    @Volatile private var activesession: CredentialsAuthSession? = null
    @Volatile private var guardtype = EAuthSessionGuardType.k_EAuthSessionGuardType_DeviceCode

    @Synchronized
    private fun ensurecrypto() {
        if (!cryptoinit) {
            runCatching {
                Security.removeProvider(BouncyCastleProvider.PROVIDER_NAME)
                Security.addProvider(BouncyCastleProvider())
            }
            runCatching {
                LogManager.addListener(object : LogListener {
                    override fun onLog(clazz: Class<*>, message: String?, throwable: Throwable?) {}
                    override fun onError(clazz: Class<*>, message: String?, throwable: Throwable?) {
                        val err = throwable?.let { " (${it.javaClass.simpleName}: ${it.message})" }.orEmpty()
                        Log.w("greedsteam", "${clazz.simpleName}: ${message.orEmpty()}$err")
                    }
                })
            }
            cryptoinit = true
        }
    }

    @Synchronized
    private fun registernetworkcallback() {
        if (netcallbackregistered) return
        val cm = appctx.getSystemService(ConnectivityManager::class.java) ?: return
        val req = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()
        runCatching {
            cm.registerNetworkCallback(req, object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    val cur = mutablestate.value
                    if (cur.signedin && cur.connection == connstate.offline && !userlogout && elsewherecount < 2) {
                        reconnectdelay = 3000L
                        reconnect(manual = false)
                    }
                }
            })
            netcallbackregistered = true
        }
    }

    private fun getcloudhttp(steam: SteamClient): OkHttpClient {
        cloudhttp?.let { return it }
        val built = steam.configuration.httpClient.newBuilder()
            .followRedirects(false)
            .followSslRedirects(false)
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            .build()
        cloudhttp = built
        return built
    }

    private fun isnetworkavailable(): Boolean {
        val cm = appctx.getSystemService(ConnectivityManager::class.java) ?: return true
        val net = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(net) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    private suspend inline fun <T> safecatch(block: () -> T): Result<T> {
        return try {
            Result.success(block())
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Result.failure(e)
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            Result.failure(t)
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

    private fun resolveinstalledstate(targetdepot: Int): Triple<Boolean, Int, Boolean> {
        val installed = gamefiles.isinstalled(appctx)
        var instdepot = storage.loadinstalleddepot()
        if (instdepot == 0 && installed) {
            instdepot = defaultdepotid
            storage.saveinstalleddepot(instdepot)
        }
        val langmismatch = installed && instdepot > 0 && instdepot != targetdepot
        return Triple(installed, instdepot, langmismatch)
    }

    fun restore(lang: applang) {
        currentlang = lang
        registernetworkcallback()
        val gen = sessiongen.get()
        val preview = storage.loadsessionpreview()
        val saveddepot = storage.loadinstalleddepot()
        if (preview != null) {
            mutablestate.update {
                it.copy(
                    signedin = true,
                    connection = connstate.connecting,
                    accountname = preview.accountname,
                    personaname = preview.personaname,
                    steamid = preview.steamid,
                    owned = preview.owned,
                    playtimemins = preview.playtimemins,
                    achdone = preview.achdone,
                    achtotal = preview.achtotal,
                    cloudfiles = preview.cloudfiles,
                    installeddepot = saveddepot
                )
            }
        }
        restorejob?.cancel()
        restorejob = scope.launch {
            ensurecrypto()
            if (sessiongen.get() != gen || userlogout || authjob?.isActive == true || qrjob?.isActive == true) {
                return@launch
            }
            val (_, instdepot, langmismatch) = resolveinstalledstate(currentlang.depotid)
            val saved = storage.loadsession()
            if (sessiongen.get() != gen || userlogout || authjob?.isActive == true || qrjob?.isActive == true) {
                return@launch
            }
            if (saved == null) {
                if (preview != null) storage.clearsession(sync = true)
                mutablestate.update {
                    steamstate(installeddepot = instdepot, updateavailable = langmismatch)
                }
                return@launch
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
            reconnect(manual = false)
        }
    }

    fun ongamelangchanged() {
        val gen = sessiongen.get()
        val targetdepot = currentlang.depotid
        scope.launch {
            val (installed, instdepot, langmismatch) = resolveinstalledstate(targetdepot)
            mutablestate.update {
                it.copy(
                    installeddepot = instdepot,
                    updateavailable = langmismatch
                )
            }
            if (installed && !langmismatch && mutablestate.value.connection == connstate.connected && sessiongen.get() == gen) {
                checklatestmanifest(gen)
            }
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
        Log.i("greedsteam", "playing active=$active")
    }

    fun setplaying(active: Boolean, exitsavedir: File? = null) {
        playingflag = active
        playjob?.cancel()
        playjob = null
        playstopjob?.cancel()
        playstopjob = null
        if (active) {
            playjob = sessionscope.launch {
                val initsteam = client
                if (initsteam != null && initsteam.isConnected && mutablestate.value.connection == connstate.connected) {
                    safecatch { sendplaying(initsteam, true) }
                } else if (mutablestate.value.signedin && !userlogout && reconnectjob?.isActive != true) {
                    reconnect(manual = false)
                }
                var ticks = 0
                while (isActive && playingflag) {
                    delay(45000L)
                    if (!playingflag) break
                    ticks += 1
                    val steam = client
                    if (steam == null || !steam.isConnected || mutablestate.value.connection != connstate.connected) {
                        if (mutablestate.value.signedin && !userlogout && reconnectjob?.isActive != true && elsewherecount < 2) {
                            schedulereconnect()
                        }
                    } else if (ticks % 6 == 0) {
                        safecatch { sendplaying(steam, true) }
                    }
                }
            }
        } else {
            val gen = sessiongen.get()
            playstopjob = sessionscope.launch {
                safecatch {
                    if (sessiongen.get() != gen) return@launch
                    if (exitsavedir != null && storage.loadsettings().cloudsaves) {
                        synccloudup(exitsavedir, immediate = true)
                        val upload = synchronized(cloudjoblock) { clouduploadjob }
                        withTimeoutOrNull(15000) { upload?.join() }
                    }
                    if (sessiongen.get() != gen || playingflag) return@launch
                    val steam = client ?: return@launch
                    sendplaying(steam, false)
                    delay(1500)
                    if (sessiongen.get() == gen && !playingflag) {
                        refreshdata()
                    }
                }
            }
        }
    }

    fun unlockachievement(achname: String) {
        if (achname.isBlank()) return
        val gen = sessiongen.get()
        storage.addpendingachievement(achname)
        sessionscope.launch {
            if (sessiongen.get() != gen) return@launch
            val stored = storeachievements(listOf(achname), gen)
            if (stored.isNotEmpty() && sessiongen.get() == gen) {
                for (name in stored) storage.removependingachievement(name)
                delay(800)
                if (sessiongen.get() == gen) refreshdata()
            }
        }
    }

    private suspend fun storeachievements(names: Collection<String>, gen: Int): Set<String> {
        if (names.isEmpty()) return emptySet()
        return achmutex.withLock {
            safecatch {
                if (sessiongen.get() != gen) return@safecatch emptySet()
                val steam = client ?: return@safecatch emptySet()
                val sid = mutablestate.value.steamid
                if (!steam.isConnected || sid == 0L) return@safecatch emptySet()
                val userstats = steam.getHandler(SteamUserStats::class.java) ?: return@safecatch emptySet()
                val cb = withTimeout(10000) { userstats.getUserStats(targetappid, SteamID(sid)).await() }
                if (cb.result != EResult.OK) return@safecatch emptySet()
                val schema = cb.schemaKeyValues ?: return@safecatch emptySet()
                val statnodes = schema["stats"].children
                if (statnodes.isEmpty()) return@safecatch emptySet()
                val wanted = names.associateBy { it.lowercase(Locale.ROOT) }
                val updates = HashMap<Int, Int>()
                val matched = HashSet<String>()
                for (statnode in statnodes) {
                    val statid = statnode.name?.toIntOrNull() ?: continue
                    if (statid < 0) continue
                    val bits = statnode["bits"].children
                    for (bitnode in bits) {
                        val bname = bitnode["name"].value ?: continue
                        val orig = wanted[bname.lowercase(Locale.ROOT)] ?: continue
                        val bitindex = bitnode["bit"].value?.toIntOrNull() ?: bitnode.name?.toIntOrNull() ?: -1
                        if (bitindex !in 0..31) continue
                        val prev = updates[statid]
                            ?: ((cb.stats.firstOrNull { it.statId == statid }?.statValue ?: 0) or (sentachbits[statid] ?: 0))
                        updates[statid] = prev or (1 shl bitindex)
                        matched.add(orig)
                    }
                }
                if (matched.isEmpty()) return@safecatch emptySet()
                if (sessiongen.get() != gen) return@safecatch emptySet()
                var changed = false
                val msg = ClientMsgProtobuf<CMsgClientStoreUserStats2.Builder>(
                    CMsgClientStoreUserStats2::class.java,
                    EMsg.ClientStoreUserStats2
                )
                msg.body.gameId = targetappid.toLong()
                msg.body.settorSteamId = sid
                msg.body.setteeSteamId = sid
                msg.body.crcStats = cb.crcStats
                msg.body.explicitReset = false
                for ((statid, value) in updates) {
                    val serverval = cb.stats.firstOrNull { it.statId == statid }?.statValue ?: 0
                    val merged = value or serverval
                    if (merged != serverval) {
                        changed = true
                        msg.body.addStats(
                            CMsgClientStoreUserStats2.Stats.newBuilder()
                                .setStatId(statid)
                                .setStatValue(merged)
                                .build()
                        )
                    }
                }
                if (changed) {
                    val jobid = steam.getNextJobID()
                    msg.sourceJobID = jobid
                    val waiter = CompletableDeferred<EResult>()
                    storestatswaits[jobid.value] = waiter
                    try {
                        steam.send(msg)
                        val resp = withTimeout(10000) { waiter.await() }
                        if (resp != EResult.OK) {
                            Log.w("greedsteam", "store stats rejected: $resp")
                            return@safecatch emptySet()
                        }
                    } finally {
                        storestatswaits.remove(jobid.value, waiter)
                    }
                }
                for ((statid, value) in updates) {
                    val serverval = cb.stats.firstOrNull { it.statId == statid }?.statValue ?: 0
                    sentachbits[statid] = value or serverval
                }
                matched
            }.getOrDefault(emptySet())
        }
    }

    private suspend fun flushpending(gen: Int) {
        if (sessiongen.get() != gen) return
        val pendingach = storage.loadpendingachievements()
        if (pendingach.isNotEmpty()) {
            val done = storeachievements(pendingach, gen)
            if (sessiongen.get() == gen) {
                for (name in done) storage.removependingachievement(name)
            }
        }
        val sid = mutablestate.value.steamid
        if (sessiongen.get() == gen && sid > 0L && !playingflag && storage.haspendingcloud()) {
            synccloudup(gamefiles.savedir(appctx, sid), immediate = true)
        }
    }

    private fun validatecloudurl(usehttps: Boolean, host: String?, path: String?): URL? {
        if (!usehttps) return null
        val h = host?.trim().orEmpty()
        val p = path.orEmpty()
        if (h.isEmpty() || p.isEmpty() || !p.startsWith("/")) return null
        if (!cloudhostregex.matches(h)) return null
        if (p.any { it == '\r' || it == '\n' || it == '\u0000' }) return null
        return runCatching { URL("https://$h$p") }.getOrNull()
    }

    private suspend fun enumerateallcloud(cloud: Cloud): List<CCloud_UserFile>? {
        val out = ArrayList<CCloud_UserFile>()
        var start = 0
        while (start < 2000) {
            val req = CCloud_EnumerateUserFiles_Request.newBuilder()
                .setAppid(targetappid)
                .setCount(100)
                .setStartIndex(start)
                .build()
            val resp = withTimeout(10000) { cloud.enumerateUserFiles(req).await() }
            if (resp.result != EResult.OK) return if (out.isEmpty()) null else out
            val batch = resp.body.filesList
            if (batch.isEmpty()) break
            out.addAll(batch)
            if (batch.size < 100) break
            start += batch.size
        }
        return out
    }

    private fun fileshabytes(file: File): ByteArray? {
        return runCatching {
            val md = MessageDigest.getInstance("SHA-1")
            val buf = ByteArray(65536)
            FileInputStream(file).use { input ->
                while (true) {
                    val n = input.read(buf)
                    if (n <= 0) break
                    md.update(buf, 0, n)
                }
            }
            md.digest()
        }.getOrNull()
    }

    private fun fileshahex(file: File): String? = fileshabytes(file)?.tohex()

    private fun normalizecloudkey(raw: String): String {
        val clean = raw.replace('\\', '/').removePrefix("%AppInstallDir%/").removePrefix("./").trimStart('/')
        val base = clean.substringAfterLast('/')
        return if (clean.startsWith("_storage/")) clean else "_storage/$base"
    }

    suspend fun syncclouddown(savedir: File) {
        if (!storage.loadsettings().cloudsaves) return
        val gen = sessiongen.get()
        cloudmutex.withLock {
            if (sessiongen.get() != gen) return
            val steam = client ?: return
            if (!steam.isConnected || mutablestate.value.connection != connstate.connected) return
            val unified = steam.getHandler(SteamUnifiedMessages::class.java) ?: return
            val cloud = unified.createService(Cloud::class.java) ?: return
            val http = getcloudhttp(steam)
            safecatch {
                val files = enumerateallcloud(cloud) ?: return
                for (rf in files) {
                    if (sessiongen.get() != gen) return
                    val rel = rf.filename.replace('\\', '/').trimStart('/')
                    val sha = rf.fileSha.orEmpty().lowercase(Locale.ROOT)
                    if (!rel.endsWith(".sav", ignoreCase = true)) continue
                    val local = resolvecloudlocal(savedir, rel) ?: continue
                    val cachekey = "_storage/${local.name}"
                    val remotems = rf.timestamp * 1000L
                    if (local.exists()) {
                        val mtime = local.lastModified()
                        val flen = local.length()
                        val cached = cloudmeta[cachekey]
                        if (sha.length == 40 && cloudshas[cachekey] == sha && cached != null && cached.first == flen && cached.second == mtime) {
                            continue
                        }
                        val localsha = fileshahex(local)
                        if (sha.length == 40 && localsha == sha) {
                            cloudshas[cachekey] = sha
                            cloudmeta[cachekey] = flen to mtime
                            continue
                        }
                        if (mtime >= remotems - 2000L) {
                            continue
                        }
                    }
                    safecatch {
                        val dlreq = CCloud_ClientFileDownload_Request.newBuilder()
                            .setAppid(targetappid)
                            .setFilename(rf.filename)
                            .build()
                        val dlresp = withTimeout(10000) { cloud.clientFileDownload(dlreq).await() }
                        if (dlresp.result != EResult.OK) return@safecatch
                        val dl = dlresp.body
                        if (dl.isExplicitDelete || dl.encrypted) return@safecatch
                        val url = validatecloudurl(dl.useHttps, dl.urlHost, dl.urlPath) ?: return@safecatch
                        val reqb = Request.Builder().url(url).get()
                        for (hdr in dl.requestHeadersList) {
                            reqb.addHeader(hdr.name, hdr.value)
                        }
                        val call = http.newCall(reqb.build())
                        val cancelhandle = currentCoroutineContext().job.invokeOnCompletion {
                            runCatching { call.cancel() }
                        }
                        val tmp = File(local.parentFile ?: savedir, "${local.name}.tmp")
                        try {
                            call.execute().use { resp ->
                                if (resp.isSuccessful) {
                                    val body = resp.body
                                    local.parentFile?.mkdirs()
                                    val md = MessageDigest.getInstance("SHA-1")
                                    var totalread = 0L
                                    var oversize = false
                                    val buf = ByteArray(32768)
                                    FileOutputStream(tmp).use { fos ->
                                        body.byteStream().use { input ->
                                            while (true) {
                                                val n = input.read(buf)
                                                if (n <= 0) break
                                                totalread += n.toLong()
                                                if (totalread > maxcloudsize) {
                                                    oversize = true
                                                    break
                                                }
                                                md.update(buf, 0, n)
                                                fos.write(buf, 0, n)
                                            }
                                        }
                                        if (!oversize) fos.flush()
                                    }
                                    val dlsha = md.digest().tohex()
                                    val shamatch = sha.length != 40 || dlsha == sha
                                    if (!oversize && shamatch && sessiongen.get() == gen) {
                                        synchronized(gamefiles.savelock) {
                                            if (!tmp.renameTo(local)) {
                                                tmp.copyTo(local, overwrite = true)
                                                tmp.delete()
                                            }
                                            local.setLastModified(remotems)
                                        }
                                        cloudshas[cachekey] = dlsha
                                        cloudmeta[cachekey] = local.length() to local.lastModified()
                                    } else {
                                        tmp.delete()
                                    }
                                }
                            }
                        } finally {
                            cancelhandle.dispose()
                            if (tmp.exists()) tmp.delete()
                        }
                    }
                }
            }.onFailure {
                Log.w("greedcloud", "clouddown failed: ${it.javaClass.simpleName}")
            }
        }
    }

    private fun triggercloudupload(gen: Int) {
        synchronized(cloudjoblock) {
            if (clouduploadjob?.isActive == true) return
            val job = sessionscope.launch(start = CoroutineStart.LAZY) {
                try {
                    runcloudupload(gen)
                } finally {
                    val rerun = synchronized(cloudjoblock) {
                        clouduploadjob = null
                        sessiongen.get() == gen && cloudpendingdir != null
                    }
                    if (rerun) triggercloudupload(gen)
                }
            }
            clouduploadjob = job
            job.start()
        }
    }

    fun markclouddirty() {
        if (!storage.loadsettings().cloudsaves) return
        storage.setpendingcloud(true)
    }

    fun synccloudup(savedir: File, immediate: Boolean = false) {
        if (!storage.loadsettings().cloudsaves) return
        val gen = sessiongen.get()
        storage.setpendingcloud(true)
        cloudpendingdir = savedir
        cloudretried = false
        clouddebouncejob?.cancel()
        if (immediate) {
            clouddebouncejob = null
            triggercloudupload(gen)
        } else {
            clouddebouncejob = sessionscope.launch {
                delay(4000L)
                triggercloudupload(gen)
            }
        }
    }

    private suspend fun runcloudupload(gen: Int) {
        cloudmutex.withLock {
            while (sessiongen.get() == gen) {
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
                val http = getcloudhttp(steam)
                if (cloudshas.isEmpty()) {
                    safecatch {
                        val list = enumerateallcloud(cloud).orEmpty()
                        for (rf in list) {
                            val key = normalizecloudkey(rf.filename)
                            val sha = rf.fileSha.orEmpty().lowercase(Locale.ROOT)
                            if (sha.isNotEmpty()) cloudshas[key] = sha
                        }
                    }
                }
                val storagedir = File(savedir, "_storage")
                val savfiles = storagedir.listFiles()?.filter { it.isFile && it.name.endsWith(".sav", ignoreCase = true) }.orEmpty()
                if (savfiles.isEmpty()) {
                    if (sessiongen.get() == gen) storage.setpendingcloud(false)
                    continue
                }
                val nowms = System.currentTimeMillis()
                val candidates = mutableListOf<Pair<String, File>>()
                for (f in savfiles) {
                    if (sessiongen.get() != gen) return
                    val cloudname = "_storage/${f.name}"
                    val mtime = f.lastModified()
                    val flen = f.length()
                    if (!f.exists() || flen > maxcloudsize) continue
                    val cached = cloudmeta[cloudname]
                    if (cached != null && cached.first == flen && cached.second == mtime && nowms - mtime >= 2000L && cloudshas[cloudname] != null) {
                        continue
                    }
                    val shabytes = fileshabytes(f) ?: continue
                    val hex = shabytes.tohex()
                    if (cloudshas[cloudname] == hex) {
                        cloudmeta[cloudname] = flen to mtime
                        continue
                    }
                    candidates.add(cloudname to f)
                }
                if (candidates.isEmpty()) {
                    if (sessiongen.get() == gen) storage.setpendingcloud(false)
                    continue
                }
                var batchid = 0L
                var attempted = 0
                var okcount = 0
                var failed = false
                try {
                    val batchreq = CCloud_BeginAppUploadBatch_Request.newBuilder()
                        .setAppid(targetappid)
                        .setMachineName("Greed Connection")
                        .addAllFilesToUpload(candidates.map { it.first })
                        .build()
                    val batchresp = withTimeout(10000) { cloud.beginAppUploadBatch(batchreq).await() }
                    if (batchresp.result != EResult.OK) {
                        failed = true
                    } else {
                        batchid = batchresp.body.batchId
                        if (batchid == 0L) {
                            failed = true
                        }
                    }
                    if (!failed) {
                        val octet = "application/octet-stream".toMediaType()
                        for ((cloudname, file) in candidates) {
                            if (sessiongen.get() != gen) break
                            val snapshot = synchronized(gamefiles.savelock) {
                                if (!file.exists() || file.length() > maxcloudsize) null
                                else file.readBytes() to file.lastModified()
                            } ?: continue
                            attempted += 1
                            val data = snapshot.first
                            val mtime = snapshot.second
                            val stamp = mtime / 1000L
                            val sha = MessageDigest.getInstance("SHA-1").digest(data)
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
                            val beginrpc = safecatch {
                                withTimeout(10000) { cloud.clientBeginFileUpload(beginreq).await() }
                            }.getOrNull()
                            if (beginrpc == null || beginrpc.result != EResult.OK) continue
                            var allblocks = true
                            try {
                                for (blk in beginrpc.body.blockRequestsList) {
                                    if (sessiongen.get() != gen) {
                                        allblocks = false
                                        break
                                    }
                                    val url = validatecloudurl(blk.useHttps, blk.urlHost, blk.urlPath)
                                    val off = blk.blockOffset
                                    val blen = blk.blockLength
                                    if (url == null || off < 0L || blen <= 0 || off > data.size.toLong() - blen.toLong()) {
                                        allblocks = false
                                        break
                                    }
                                    val body = data.toRequestBody(octet, off.toInt(), blen)
                                    val reqb = Request.Builder().url(url).put(body)
                                    for (hdr in blk.requestHeadersList) {
                                        reqb.addHeader(hdr.name, hdr.value)
                                    }
                                    val call = http.newCall(reqb.build())
                                    val cancelhandle = currentCoroutineContext().job.invokeOnCompletion {
                                        runCatching { call.cancel() }
                                    }
                                    try {
                                        call.execute().use { resp ->
                                            if (!resp.isSuccessful) allblocks = false
                                        }
                                    } finally {
                                        cancelhandle.dispose()
                                    }
                                    if (!allblocks) break
                                }
                            } catch (e: TimeoutCancellationException) {
                                currentCoroutineContext().ensureActive()
                                allblocks = false
                            } catch (e: CancellationException) {
                                throw e
                            } catch (t: Throwable) {
                                Log.w("greedcloud", "upload block failed: ${t.javaClass.simpleName}")
                                allblocks = false
                            }
                            val commitreq = CCloud_ClientCommitFileUpload_Request.newBuilder()
                                .setAppid(targetappid)
                                .setFilename(cloudname)
                                .setFileSha(ByteString.copyFrom(sha))
                                .setTransferSucceeded(allblocks)
                                .build()
                            val commitrpc = safecatch {
                                withTimeout(10000) { cloud.clientCommitFileUpload(commitreq).await() }
                            }.getOrNull()
                            if (allblocks && commitrpc?.result == EResult.OK && sessiongen.get() == gen) {
                                cloudshas[cloudname] = sha.tohex()
                                cloudmeta[cloudname] = data.size.toLong() to mtime
                                okcount += 1
                            }
                        }
                    }
                } catch (e: TimeoutCancellationException) {
                    currentCoroutineContext().ensureActive()
                    Log.w("greedcloud", "upload batch timeout")
                    failed = true
                } catch (e: CancellationException) {
                    throw e
                } catch (t: Throwable) {
                    Log.w("greedcloud", "upload batch failed: ${t.javaClass.simpleName}")
                    failed = true
                } finally {
                    if (batchid != 0L) {
                        withContext(NonCancellable) {
                            runCatching {
                                val done = CCloud_CompleteAppUploadBatch_Notification.newBuilder()
                                    .setAppid(targetappid)
                                    .setBatchId(batchid)
                                    .setBatchEresult(if (!failed && okcount == attempted) 1 else 2)
                                    .build()
                                cloud.completeAppUploadBatch(done)
                            }
                        }
                    }
                }
                if (sessiongen.get() == gen) {
                    if (!failed && okcount == attempted) {
                        if (cloudpendingdir == null) {
                            storage.setpendingcloud(false)
                        }
                        mutablestate.update { it.copy(cloudfiles = maxOf(it.cloudfiles ?: 0, cloudshas.size)) }
                        if (!playingflag) refreshdata()
                    } else if (!cloudretried && cloudpendingdir == null) {
                        cloudretried = true
                        cloudpendingdir = savedir
                        clouddebouncejob?.cancel()
                        clouddebouncejob = sessionscope.launch {
                            delay(15000L)
                            triggercloudupload(gen)
                        }
                        break
                    }
                }
            }
        }
    }

    private fun resolvecloudlocal(savedir: File, rel: String): File? {
        if (rel.indexOf('\u0000') >= 0) return null
        val clean = rel.replace('\\', '/').removePrefix("%AppInstallDir%/").removePrefix("./").trimStart('/')
        val segs = clean.split('/')
        if (segs.any { it == ".." || it.isEmpty() }) return null
        val base = File(savedir, "_storage").canonicalFile
        val candidate = if (clean.startsWith("_storage/")) {
            File(savedir, clean).canonicalFile
        } else {
            File(base, segs.last()).canonicalFile
        }
        if (!candidate.toPath().startsWith(base.toPath()) || candidate == base) return null
        return candidate
    }

    private fun ensureclient(): SteamClient {
        ensurecrypto()
        synchronized(clientlock) {
            val existing = client
            if (existing != null) return existing

            val config = SteamConfiguration.create { builder ->
                builder.withProtocolTypes(EnumSet.of(ProtocolTypes.WEB_SOCKET, ProtocolTypes.TCP))
            }
            val steam = SteamClient(config)
            steam.addHandler(object : ClientMsgHandler() {
                override fun handleMsg(packetMsg: IPacketMsg) {
                    if (packetMsg.msgType != EMsg.ClientStoreUserStatsResponse) return
                    val resp = ClientMsgProtobuf<CMsgClientStoreUserStatsResponse.Builder>(
                        CMsgClientStoreUserStatsResponse::class.java,
                        packetMsg
                    )
                    val res = EResult.from(resp.body.eresult) ?: EResult.Fail
                    storestatswaits.remove(resp.targetJobID.value)?.complete(res)
                }
            })
            val mgr = CallbackManager(steam)

            mgr.subscribe(ConnectedCallback::class.java) {
                Log.i("greedsteam", "cm connected")
                connectedwait?.complete(true)
            }

            mgr.subscribe(DisconnectedCallback::class.java) { cb ->
                Log.w("greedsteam", "cm disconnected user=${cb.isUserInitiated}")
                if (!cb.isUserInitiated) connectedwait?.complete(false)
                logonwait?.cancel()
                val wasonline = mutablestate.value.signedin
                mutablestate.update { it.copy(connection = connstate.offline) }
                if (wasonline && !userlogout && !cb.isUserInitiated && elsewherecount < 2) {
                    schedulereconnect()
                }
            }

            mgr.subscribe(LoggedOnCallback::class.java) { cb ->
                Log.i("greedsteam", "logon result=${cb.result}")
                logonwait?.complete(cb)
            }

            mgr.subscribe(LoggedOffCallback::class.java) { cb ->
                Log.w("greedsteam", "logged off result=${cb.result}")
                val wasonline = mutablestate.value.signedin
                mutablestate.update { it.copy(connection = connstate.offline) }
                if (wasonline && !userlogout) {
                    if (cb.result == EResult.LoggedInElsewhere) {
                        elsewherecount += 1
                        if (elsewherecount >= 2) return@subscribe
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
                    val gen = sessiongen.get()
                    sessionscope.launch { checkpicsownership(gen) }
                }
            }

            client = steam
            loopjob = scope.launch {
                while (isActive) {
                    try {
                        mgr.runWaitCallbackAsync()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (t: Throwable) {
                        Log.w("greedsteam", "callback loop error: ${t.javaClass.simpleName}")
                        delay(250)
                    }
                }
            }
            return steam
        }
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
        restorejob?.cancel()
        pendingcode?.cancel(true)
        pendingcode = null
        stopqr()
        authjob?.cancel()
        val job = scope.launch(start = CoroutineStart.LAZY) {
            val myjob = currentCoroutineContext().job
            userlogout = false
            elsewherecount = 0
            mutablestate.update {
                it.copy(authbusy = true, errorkind = null, errorraw = null, guard = null)
            }
            try {
                val steam = connectmutex.withLock { connectcmunlocked() }
                val authenticator = object : IAuthenticator {
                    override fun acceptDeviceConfirmation(): CompletableFuture<Boolean> {
                        guardtype = EAuthSessionGuardType.k_EAuthSessionGuardType_DeviceCode
                        mutablestate.update { it.copy(guard = guardprompt.mobileconfirm) }
                        return CompletableFuture.completedFuture(true)
                    }

                    override fun getDeviceCode(previousCodeWasIncorrect: Boolean): CompletableFuture<String> {
                        val future = CompletableFuture<String>()
                        pendingcode = future
                        guardtype = EAuthSessionGuardType.k_EAuthSessionGuardType_DeviceCode
                        mutablestate.update { it.copy(guard = guardprompt.devicecode(previousCodeWasIncorrect)) }
                        return future
                    }

                    override fun getEmailCode(email: String?, previousCodeWasIncorrect: Boolean): CompletableFuture<String> {
                        val future = CompletableFuture<String>()
                        pendingcode = future
                        guardtype = EAuthSessionGuardType.k_EAuthSessionGuardType_EmailCode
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
                if (!storage.savetokens(acct, poll.refreshToken, poll.newGuardData.orEmpty())) {
                    throw IllegalStateException("keystoreerror")
                }
                mutablestate.update { it.copy(guard = null) }
                connectmutex.withLock {
                    val ready = connectcmunlocked()
                    logonwithrefresh(ready, acct, poll.refreshToken)
                }
            } catch (e: TimeoutCancellationException) {
                Log.w("greedsteam", "signin timeout")
                if (authjob == myjob) {
                    activesession = null
                    mutablestate.update {
                        it.copy(authbusy = false, guard = null, errorkind = autherrorkind.network, errorraw = null)
                    }
                }
            } catch (e: CancellationException) {
                if (authjob == myjob) {
                    activesession = null
                    mutablestate.update { it.copy(authbusy = false, guard = null) }
                }
            } catch (e: Throwable) {
                Log.w("greedsteam", "signin failed: ${e.javaClass.simpleName}: ${e.message}")
                if (authjob == myjob) {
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
        authjob = job
        job.start()
    }

    fun submitguardcode(code: String) {
        val cleaned = code.trim().uppercase(Locale.ROOT)
        if (cleaned.isEmpty()) return
        val pending = pendingcode
        if (pending != null) {
            pendingcode = null
            mutablestate.update { it.copy(guard = null) }
            pending.complete(cleaned)
            return
        }
        val session = activesession ?: return
        val kind = guardtype
        scope.launch {
            safecatch {
                session.sendSteamGuardCode(cleaned, kind).await()
                mutablestate.update { it.copy(guard = null) }
            }.onFailure {
                val prompt = if (kind == EAuthSessionGuardType.k_EAuthSessionGuardType_EmailCode) {
                    guardprompt.emailcode("", true)
                } else {
                    guardprompt.devicecode(true)
                }
                mutablestate.update { it.copy(guard = prompt) }
            }
        }
    }

    fun usecodeinstead() {
        guardtype = EAuthSessionGuardType.k_EAuthSessionGuardType_DeviceCode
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
        restorejob?.cancel()
        pendingcode?.cancel(true)
        pendingcode = null
        authjob?.cancel()
        qrjob?.cancel()
        val job = scope.launch(start = CoroutineStart.LAZY) {
            val myjob = currentCoroutineContext().job
            userlogout = false
            elsewherecount = 0
            mutablestate.update {
                it.copy(qrloading = true, qrurl = null, authbusy = false, errorkind = null, errorraw = null)
            }
            try {
                val steam = connectmutex.withLock { connectcmunlocked() }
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
                    if (!storage.savetokens(acct, poll.refreshToken, poll.newGuardData.orEmpty())) {
                        throw IllegalStateException("keystoreerror")
                    }
                    mutablestate.update { it.copy(qrurl = null, qrloading = false, authbusy = true) }
                    connectmutex.withLock {
                        val ready = connectcmunlocked()
                        logonwithrefresh(ready, acct, poll.refreshToken)
                    }
                } finally {
                    session.challengeUrlChanged = null
                }
            } catch (e: TimeoutCancellationException) {
                if (qrjob == myjob) {
                    mutablestate.update {
                        it.copy(qrloading = false, qrurl = null, authbusy = false, errorkind = autherrorkind.network, errorraw = null)
                    }
                }
            } catch (e: CancellationException) {
                if (qrjob == myjob) {
                    mutablestate.update { it.copy(qrloading = false, authbusy = false) }
                }
            } catch (e: Throwable) {
                if (qrjob == myjob) {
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
        qrjob = job
        job.start()
    }

    fun stopqr() {
        qrjob?.cancel()
        qrjob = null
        mutablestate.update {
            if (it.signedin) it.copy(qrloading = false, qrurl = null)
            else it.copy(qrloading = false, qrurl = null, authbusy = false)
        }
    }

    private fun schedulereconnect() {
        if (userlogout || !mutablestate.value.signedin || elsewherecount >= 2) return
        if (reconnectjob?.isActive == true) return
        reconnectjob = scope.launch {
            val basewait = reconnectdelay
            reconnectdelay = (reconnectdelay * 2L).coerceAtMost(300_000L)
            val jitter = ThreadLocalRandom.current().nextLong(-basewait / 5L, basewait / 5L + 1L)
            delay((basewait + jitter).coerceAtLeast(1000L))
            if (!isnetworkavailable()) return@launch
            if (mutablestate.value.signedin && mutablestate.value.connection == connstate.offline && !userlogout) {
                reconnect(manual = false)
            }
        }
    }

    fun reconnect(manual: Boolean = true) {
        if (!manual && userlogout) return
        if (authjob?.isActive == true || qrjob?.isActive == true) return
        if (manual) userlogout = false
        reconnectjob?.cancel()
        reconnectjob = null
        val job = scope.launch(start = CoroutineStart.LAZY) {
            val myjob = currentCoroutineContext().job
            val saved = storage.loadsession()
            if (saved == null || (!manual && userlogout)) return@launch
            mutablestate.update { it.copy(connection = connstate.connecting, errorkind = null, errorraw = null) }
            try {
                connectmutex.withLock {
                    if (client?.isConnected == true && mutablestate.value.connection == connstate.connected) {
                        return@withLock
                    }
                    val steam = connectcmunlocked()
                    logonwithrefresh(steam, saved.accountname, saved.refreshtoken)
                }
            } catch (e: TimeoutCancellationException) {
                Log.w("greedsteam", "reconnect timeout")
                if (authjob == myjob) {
                    mutablestate.update {
                        it.copy(
                            connection = connstate.offline,
                            authbusy = false,
                            errorkind = autherrorkind.network,
                            errorraw = null
                        )
                    }
                    if (mutablestate.value.signedin && !userlogout) {
                        schedulereconnect()
                    }
                }
            } catch (e: CancellationException) {
                if (authjob == myjob) {
                    mutablestate.update { it.copy(connection = connstate.offline) }
                }
            } catch (e: Throwable) {
                Log.w("greedsteam", "reconnect failed: ${e.javaClass.simpleName}: ${e.message}")
                if (authjob == myjob) {
                    val cur = mutablestate.value
                    if (!cur.signedin && cur.errorkind == autherrorkind.expired) {
                        mutablestate.update { it.copy(connection = connstate.offline, authbusy = false) }
                        return@launch
                    }
                    val mapped = maperror(e)
                    mutablestate.update {
                        it.copy(
                            connection = connstate.offline,
                            authbusy = false,
                            errorkind = mapped.first,
                            errorraw = mapped.second
                        )
                    }
                    if (mutablestate.value.signedin && !userlogout && mapped.first != autherrorkind.expired) {
                        schedulereconnect()
                    }
                }
            }
        }
        authjob = job
        job.start()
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
                loginID = storage.loadloginid(),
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
                clearsessionstate()
                mutablestate.update {
                    steamstate(errorkind = autherrorkind.expired)
                }
                throw AuthenticationException(result.result.name, result.result)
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
        elsewherecount = 0
        reconnectjob?.cancel()
        reconnectjob = null
        persistcache()
        if (playingflag) {
            safecatch { sendplaying(steam, true) }
        }
        val gen = sessiongen.get()
        sessionscope.launch { flushpending(gen) }
        refreshdata()
    }

    fun refreshdata() {
        val steam = client ?: return
        val cur = mutablestate.value
        if (!cur.signedin || cur.connection != connstate.connected || cur.steamid == 0L) return
        val gen = sessiongen.get()

        syncjob?.cancel()
        val job = sessionscope.launch(start = CoroutineStart.LAZY) {
            val myjob = currentCoroutineContext().job
            mutablestate.update { it.copy(syncing = true) }
            try {
                val unified = steam.getHandler(SteamUnifiedMessages::class.java)
                val player = unified?.createService(Player::class.java)
                val cloud = unified?.createService(Cloud::class.java)
                val langname = currentlang.steamname

                var ownedresult: Boolean? = null
                var playtimemins = mutablestate.value.playtimemins
                var achdone = mutablestate.value.achdone
                var achtotal = mutablestate.value.achtotal
                var entries = mutablestate.value.achievements
                var cloudf: Int? = mutablestate.value.cloudfiles

                coroutineScope {
                    val ownedjob = async {
                        if (player == null) return@async null to playtimemins
                        var own: Boolean? = null
                        var mins = playtimemins
                        var picsattempted = false
                        safecatch {
                            val req = CPlayer_GetOwnedGames_Request.newBuilder()
                                .setSteamid(cur.steamid)
                                .setIncludeAppinfo(true)
                                .setIncludePlayedFreeGames(true)
                                .addAppidsFilter(targetappid)
                                .build()
                            val resp = withTimeout(10000) { player.getOwnedGames(req).await() }
                            val match = resp.body.gamesList.firstOrNull { it.appid == targetappid }
                            if (match != null) {
                                own = true
                                mins = match.playtimeForever
                            } else if (resp.result == EResult.OK) {
                                picsattempted = true
                                own = checkpicsownership(gen)
                            }
                        }
                        if (own == null && !picsattempted) own = checkpicsownership(gen)
                        own to mins
                    }

                    val progjob = async {
                        if (player == null) return@async achdone to achtotal
                        var d = achdone
                        var t = achtotal
                        safecatch {
                            val progreq = CPlayer_GetAchievementsProgress_Request.newBuilder()
                                .setSteamid(cur.steamid)
                                .setLanguage(langname)
                                .addAppids(targetappid)
                                .build()
                            val progresp = withTimeout(10000) { player.getAchievementsProgress(progreq).await() }
                            if (progresp.result == EResult.OK) {
                                val proggame = progresp.body.achievementProgressList.firstOrNull { it.appid == targetappid }
                                if (proggame != null) {
                                    d = proggame.unlocked
                                    t = proggame.total
                                }
                            }
                        }
                        d to t
                    }

                    val achjob = async {
                        if (player == null) return@async null
                        safecatch {
                            val schema = achschemacache[langname] ?: run {
                                val schemareq = CPlayer_GetGameAchievements_Request.newBuilder()
                                    .setAppid(targetappid)
                                    .setLanguage(langname)
                                    .build()
                                val sresp = withTimeout(10000) { player.getGameAchievements(schemareq).await() }
                                if (sresp.result != EResult.OK) return@safecatch null
                                val fetched = sresp.body.achievementsList
                                if (fetched.isNotEmpty()) achschemacache[langname] = fetched
                                fetched
                            }
                            val topreq = CPlayer_GetTopAchievementsForGames_Request.newBuilder()
                                .setSteamid(cur.steamid)
                                .setLanguage(langname)
                                .setMaxAchievements(200)
                                .addAppids(targetappid)
                                .build()
                            val topresp = withTimeout(10000) { player.getTopAchievementsForGames(topreq).await() }
                            if (topresp.result != EResult.OK) return@safecatch null
                            val unlockednames = topresp.body.gamesList.firstOrNull { it.appid == targetappid }
                                ?.achievementsList
                                ?.map { it.name }
                                ?.toSet()
                                .orEmpty()
                            schema to unlockednames
                        }.getOrNull()
                    }

                    val cloudjob = async {
                        if (cloud == null) return@async cloudf
                        var res = cloudf
                        safecatch {
                            val creq = CCloud_EnumerateUserFiles_Request.newBuilder()
                                .setAppid(targetappid)
                                .setCount(100)
                                .setStartIndex(0)
                                .build()
                            val cresp = withTimeout(10000) { cloud.enumerateUserFiles(creq).await() }
                            if (cresp.result == EResult.OK) res = cresp.body.totalFiles
                        }
                        res
                    }

                    val manifestjob = async { checklatestmanifest(gen) }

                    val ownres = ownedjob.await()
                    ownedresult = ownres.first
                    playtimemins = ownres.second
                    val progres = progjob.await()
                    achdone = progres.first
                    achtotal = progres.second
                    val achres = achjob.await()
                    if (achres != null && achres.first.isNotEmpty()) {
                        val (schema, unlockednames) = achres
                        entries = schema.map { item ->
                            val isunlocked = item.internalName in unlockednames || item.localizedName in unlockednames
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
                    cloudf = cloudjob.await()
                    manifestjob.await()
                }

                if (sessiongen.get() != gen) return@launch
                mutablestate.update {
                    it.copy(
                        owned = if (it.owned == true) true else (ownedresult ?: it.owned),
                        playtimemins = playtimemins,
                        achdone = achdone,
                        achtotal = achtotal,
                        achievements = entries,
                        cloudfiles = cloudf
                    )
                }
                persistcache()
            } finally {
                if (sessiongen.get() == gen && syncjob == myjob) {
                    mutablestate.update { it.copy(syncing = false) }
                }
            }
        }
        syncjob = job
        job.start()
    }

    private suspend fun checklatestmanifest(gen: Int) {
        if (sessiongen.get() != gen) return
        val steam = client ?: return
        val apps = steam.getHandler(SteamApps::class.java) ?: return
        val targetlang = currentlang
        safecatch {
            val resolved = resolvedepotmanifest(apps, targetlang, fallbackdefault = false)
            if (sessiongen.get() != gen) return
            val latest = resolved?.second ?: 0L
            val (isinst, instdepot, langmismatch) = resolveinstalledstate(targetlang.depotid)
            if (latest != 0L) {
                var installed = storage.loadinstalledmanifest()
                if (installed == 0L && isinst && !langmismatch) {
                    storage.saveinstalledmanifest(latest)
                    installed = latest
                }
                val hasupdate = langmismatch || (isinst && installed != 0L && installed != latest)
                mutablestate.update {
                    it.copy(
                        installeddepot = instdepot,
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
                updateavailable = depotid != currentlang.depotid
            )
        }
    }

    private suspend fun checkpicsownership(gen: Int): Boolean? {
        if (sessiongen.get() != gen) return null
        val steam = client ?: return null
        val apps = steam.getHandler(SteamApps::class.java) ?: return null
        val currentlicenses = licenses
        if (currentlicenses.isEmpty()) return null
        return safecatch {
            var found = false
            val batches = currentlicenses.chunked(64)
            for (group in batches.chunked(3)) {
                if (sessiongen.get() != gen) return null
                val hits = coroutineScope {
                    group.map { batch ->
                        async {
                            if (sessiongen.get() != gen) return@async false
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
                                        return@async true
                                    }
                                }
                            }
                            false
                        }
                    }.awaitAll()
                }
                if (hits.any { it }) {
                    found = true
                    break
                }
            }
            if (found && sessiongen.get() == gen) {
                mutablestate.update { it.copy(owned = true) }
            }
            found
        }.getOrNull()
    }

    private fun clearsessionstate() {
        playingflag = false
        sessiongen.incrementAndGet()
        val oldsession = sessionscope
        sessionscope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        oldsession.cancel()
        playjob = null
        playstopjob = null
        syncjob = null
        clouddebouncejob = null
        synchronized(cloudjoblock) {
            clouduploadjob = null
            cloudpendingdir = null
        }
        cloudretried = false
        cloudshas.clear()
        cloudmeta.clear()
        sentachbits.clear()
        storestatswaits.values.forEach { it.cancel() }
        storestatswaits.clear()
        licenses = emptyList()
    }

    fun signout() {
        userlogout = true
        elsewherecount = 0
        restorejob?.cancel()
        restorejob = null
        reconnectjob?.cancel()
        reconnectjob = null
        authjob?.cancel()
        qrjob?.cancel()
        clearsessionstate()
        pendingcode?.cancel(true)
        pendingcode = null
        activesession = null
        connectedwait?.cancel()
        connectedwait = null
        logonwait?.cancel()
        logonwait = null
        val curclient: SteamClient?
        val curloop: Job?
        synchronized(clientlock) {
            curclient = client
            curloop = loopjob
            loopjob = null
            client = null
            cloudhttp = null
        }
        curloop?.cancel()
        val prev = mutablestate.value
        mutablestate.value = steamstate(
            installeddepot = prev.installeddepot,
            updateavailable = prev.updateavailable
        )
        scope.launch {
            storage.clearsession(sync = true)
            runCatching {
                curclient?.getHandler(SteamUser::class.java)?.logOff()
                curclient?.disconnect()
            }
        }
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

    companion object {
        private val cloudhostregex = Regex("^[A-Za-z0-9.-]+$")
        private const val maxcloudsize = 32L * 1024L * 1024L
    }
}

internal suspend fun resolvedepotmanifest(
    apps: SteamApps,
    targetlang: applang,
    fallbackdefault: Boolean
): Pair<Int, Long>? {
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
        if (fallbackdefault) {
            val preferred = depots[defaultdepotid.toString()]["manifests"]["public"]["gid"].value?.toULongOrNull()?.toLong()
            if (preferred != null) return defaultdepotid to preferred
        }
    }
    return null
}
