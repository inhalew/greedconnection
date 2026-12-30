package com.greedconnection

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val app = application as App
        setContent {
            appmain(
                storage = app.storage,
                bridge = app.steam,
                onsystembars = { dark ->
                    val style = if (dark) {
                        SystemBarStyle.dark(Color.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                    }
                    enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
                }
            )
        }
    }

    override fun onResume() {
        super.onResume()
        downloadhub.refreshinstalled(this)
    }
}

@Composable
private fun appmain(
    storage: appstorage,
    bridge: steambridge,
    onsystembars: (Boolean) -> Unit
) {
    val context = LocalContext.current
    var settings by remember { mutableStateOf(storage.loadsettings()) }
    var langmenuopen by remember { mutableStateOf(false) }
    val steam by bridge.state.collectAsState()
    val download by downloadhub.state.collectAsState()
    var notifsgranted by remember {
        mutableStateOf(
            Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS
                ) == PackageManager.PERMISSION_GRANTED
        )
    }
    var pendingdownload by remember { mutableStateOf(false) }
    val lifecycleowner = LocalLifecycleOwner.current

    DisposableEffect(lifecycleowner, context) {
        val obs = LifecycleEventObserver { source, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                notifsgranted = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                    ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.POST_NOTIFICATIONS
                    ) == PackageManager.PERMISSION_GRANTED
            }
        }
        lifecycleowner.lifecycle.addObserver(obs)
        onDispose { lifecycleowner.lifecycle.removeObserver(obs) }
    }

    val darktheme = resolvedark(settings.theme)
    val text = remember(settings.lang) { textfor(settings.lang) }

    LaunchedEffect(darktheme) {
        onsystembars(darktheme)
    }

    val notiflauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        notifsgranted = granted
        storage.savenotifs(granted)
        settings = settings.copy(notifsenabled = granted)
        if (pendingdownload) {
            pendingdownload = false
            downloadhub.start(context)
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
                    download = download,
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
                            notiflauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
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
                        if (!notifsgranted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            pendingdownload = true
                            notiflauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            downloadhub.start(context)
                        }
                    },
                    onpause = { downloadhub.pause(context) },
                    oncancel = { downloadhub.cancel(context) },
                    onplay = {
                        if (steam.signedin && steam.owned == true && gamefiles.isinstalled(context)) {
                            context.startActivity(Intent(context, GameActivity::class.java))
                        }
                    },
                    onverify = { gamefiles.verify(context) },
                    onuninstall = { downloadhub.uninstall(context) },
                    onrefreshsteam = { bridge.refreshdata() },
                    onreconnect = { bridge.reconnect() },
                    onsignout = {
                        downloadhub.pause(context)
                        bridge.signout()
                    }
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
