package com.greedconnection

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        val app = application as App
        val initpref = app.storage.loadsettings().theme
        val sysdark = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        val initdark = when (initpref) {
            themepref.dark -> true
            themepref.light -> false
            themepref.system -> sysdark
        }
        val initstyle = if (initdark) {
            SystemBarStyle.dark(Color.TRANSPARENT)
        } else {
            SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
        }
        enableEdgeToEdge(statusBarStyle = initstyle, navigationBarStyle = initstyle)
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching { window.setHideOverlayWindows(!app.steam.state.value.signedin) }
        }
        setContent {
            appmain(
                activity = this,
                storage = app.storage,
                bridge = app.steam,
                initdark = initdark,
                onsystembars = { dark ->
                    val style = if (dark) {
                        SystemBarStyle.dark(Color.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                    }
                    enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
                },
                onhideoverlays = { hide ->
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        runCatching { window.setHideOverlayWindows(hide) }
                    }
                }
            )
        }
    }

    override fun onResume() {
        super.onResume()
        val app = application as App
        app.appscope.launch { downloadhub.refreshinstalled(applicationContext) }
    }
}

@Composable
private fun appmain(
    activity: ComponentActivity,
    storage: appstorage,
    bridge: steambridge,
    initdark: Boolean,
    onsystembars: (Boolean) -> Unit,
    onhideoverlays: (Boolean) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var settings by remember { mutableStateOf(storage.loadsettings()) }
    var langmenuopen by rememberSaveable { mutableStateOf(false) }
    val steam by bridge.state.collectAsStateWithLifecycle()
    var notifsgranted by remember {
        mutableStateOf(
            Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS
                ) == PackageManager.PERMISSION_GRANTED
        )
    }
    var pendingdownload by rememberSaveable { mutableStateOf(false) }
    var notifasked by remember { mutableStateOf(storage.loadnotifasked()) }
    var notifdenials by remember { mutableStateOf(storage.loadnotifdenials()) }
    var launching by remember { mutableStateOf(false) }
    var snackmessage by remember { mutableStateOf<String?>(null) }
    val lifecycleowner = LocalLifecycleOwner.current

    DisposableEffect(lifecycleowner, context) {
        val obs = LifecycleEventObserver { source, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                launching = false
                val nowgranted = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                    ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.POST_NOTIFICATIONS
                    ) == PackageManager.PERMISSION_GRANTED
                if (nowgranted && !notifsgranted) {
                    notifdenials = 0
                    storage.savenotifdenials(0)
                    storage.savenotifs(true)
                    settings = settings.copy(notifsenabled = true)
                }
                notifsgranted = nowgranted
            }
        }
        lifecycleowner.lifecycle.addObserver(obs)
        onDispose { lifecycleowner.lifecycle.removeObserver(obs) }
    }

    val darktheme = resolvedark(settings.theme)
    val text = remember(settings.lang) { textfor(settings.lang) }
    var applieddark by remember { mutableStateOf(initdark) }

    LaunchedEffect(darktheme) {
        if (darktheme != applieddark) {
            applieddark = darktheme
            onsystembars(darktheme)
        }
    }

    LaunchedEffect(steam.signedin) {
        onhideoverlays(!steam.signedin)
    }

    val notiflauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        notifasked = true
        storage.savenotifasked(true)
        if (granted) {
            notifdenials = 0
            storage.savenotifdenials(0)
        } else {
            notifdenials += 1
            storage.savenotifdenials(notifdenials)
        }
        notifsgranted = granted
        storage.savenotifs(granted)
        settings = settings.copy(notifsenabled = granted)
        if (pendingdownload) {
            pendingdownload = false
            val cur = bridge.state.value
            if (cur.signedin && cur.owned == true) {
                downloadhub.start(context)
            }
        }
    }

    apptheme(darktheme = darktheme) {
        Box(modifier = Modifier.fillMaxSize()) {
            if (!steam.signedin) {
                loginscreen(
                    lang = settings.lang,
                    text = text,
                    steam = steam,
                    onopenlang = { langmenuopen = !langmenuopen },
                    onclearerror = { bridge.clearerror() },
                    onsignin = { u, p -> bridge.signinpassword(u, p) },
                    onstartqr = { bridge.startqr() },
                    onstopqr = { bridge.stopqr() },
                    onsubmitcode = { code -> bridge.submitguardcode(code) },
                    onusecode = { bridge.usecodeinstead() },
                    oncancelguard = { bridge.cancelguard() }
                )
            } else {
                launcherscreen(
                    settings = settings,
                    text = text,
                    steam = steam,
                    notifsgranted = notifsgranted,
                    onopenlang = { langmenuopen = !langmenuopen },
                    onchangetheme = { picked ->
                        storage.savetheme(picked)
                        settings = settings.copy(theme = picked)
                    },
                    onchangeaspect = { picked ->
                        storage.saveaspect(picked)
                        settings = settings.copy(aspect = picked)
                    },
                    onchangeres = { picked ->
                        storage.saveresolution(picked)
                        settings = settings.copy(resolution = picked)
                    },
                    onchangeorient = { picked ->
                        storage.saveorientation(picked)
                        settings = settings.copy(orientation = picked)
                    },
                    onchangescale = { pct ->
                        storage.savescale(pct)
                        settings = settings.copy(scalepercent = pct)
                    },
                    ontogglecutout = { want ->
                        storage.savecutout(want)
                        settings = settings.copy(usecutout = want)
                    },
                    ontoggleawake = { want ->
                        storage.savekeepawake(want)
                        settings = settings.copy(keepawake = want)
                    },
                    ontogglememsaver = { want ->
                        storage.savememorysaver(want)
                        settings = settings.copy(memorysaver = want)
                    },
                    ontogglegestures = { want ->
                        storage.savetouchgestures(want)
                        settings = settings.copy(touchgestures = want)
                    },
                    ontogglenotifs = { want ->
                        if (want && !notifsgranted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            val perm = Manifest.permission.POST_NOTIFICATIONS
                            if (notifdenials >= 2 && !ActivityCompat.shouldShowRequestPermissionRationale(activity, perm)) {
                                runCatching {
                                    val i = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                        .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                                    context.startActivity(i)
                                }
                            } else {
                                notiflauncher.launch(perm)
                            }
                        } else {
                            storage.savenotifs(want)
                            settings = settings.copy(notifsenabled = want)
                        }
                    },
                    ontogglewifionly = { want ->
                        storage.savewifionly(want)
                        settings = settings.copy(wifionly = want)
                    },
                    ontogglecloudsaves = { want ->
                        storage.savecloudsaves(want)
                        settings = settings.copy(cloudsaves = want)
                    },
                    oninstall = {
                        if (!steam.signedin || steam.owned != true) return@launcherscreen
                        if (!notifsgranted && !notifasked && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            pendingdownload = true
                            notiflauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            downloadhub.start(context)
                        }
                    },
                    onpause = { downloadhub.pause(context) },
                    oncancel = { downloadhub.cancel(context) },
                    onplay = {
                        if (launching || !steam.signedin || steam.owned != true) return@launcherscreen
                        launching = true
                        scope.launch {
                            val ok = withContext(Dispatchers.IO) { gamefiles.isinstalled(context) }
                            val cur = bridge.state.value
                            if (!cur.signedin || cur.owned != true) {
                                launching = false
                                return@launch
                            }
                            if (ok) {
                                runCatching {
                                    context.startActivity(Intent(context, GameActivity::class.java))
                                }.onFailure {
                                    launching = false
                                    snackmessage = text.snackverifyfail
                                }
                            } else {
                                launching = false
                                withContext(Dispatchers.IO) { downloadhub.refreshinstalled(context) }
                                snackmessage = text.snackverifyfail
                            }
                        }
                    },
                    onverify = { downloadhub.verifyasync(context) },
                    onconsumeverify = { downloadhub.consumeverifyresult() },
                    onuninstall = { cb -> downloadhub.uninstall(context, cb) },
                    onrefreshsteam = { bridge.refreshdata() },
                    onreconnect = { bridge.reconnect(manual = true) },
                    onsignout = {
                        downloadhub.cancel(context)
                        bridge.signout()
                    },
                    snackmessage = snackmessage,
                    onconsumesnack = { snackmessage = null }
                )
            }

            langmenuoverlay(
                visible = langmenuopen,
                darktheme = darktheme,
                current = settings.lang,
                topoffset = 56,
                onselect = { picked ->
                    storage.savelang(picked)
                    settings = settings.copy(lang = picked)
                    bridge.setlang(picked)
                },
                ondismiss = { langmenuopen = false }
            )
        }
    }
}
