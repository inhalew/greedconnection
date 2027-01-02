package com.greedconnection

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.content.ComponentCallbacks2
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.ConsoleMessage
import android.webkit.JsPromptResult
import android.webkit.JsResult
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.ProgressBar
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import java.io.ByteArrayInputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

class GameActivity : ComponentActivity() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var webview: WebView? = null
    private var server: asarserver? = null
    private var readerref: asarreader? = null
    private var customview: View? = null
    private var customcallback: WebChromeClient.CustomViewCallback? = null
    private var rootcontainer: FrameLayout? = null
    private var activedialog: AlertDialog? = null
    private var pendingjsresult: JsResult? = null
    private var pendingjsisalert = false
    private var playingactive = false
    private var usecutout = true
    private var audiostopped = false
    private var activesteamid = 0L

    private fun clearactivedialog() {
        val dlg = activedialog
        activedialog = null
        dlg?.dismiss()
        val res = pendingjsresult
        val isalert = pendingjsisalert
        pendingjsresult = null
        pendingjsisalert = false
        if (res != null) {
            if (isalert) res.confirm() else res.cancel()
        }
    }

    private fun clearcustomview() {
        val view = customview
        val cb = customcallback
        customview = null
        customcallback = null
        if (view != null) rootcontainer?.removeView(view)
        runCatching { cb?.onCustomViewHidden() }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as App
        val prefs = app.storage.loadsettings()
        usecutout = prefs.usecutout
        applyorientation(prefs.orientation)
        applyimmersive()
        if (prefs.keepawake) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }

        if (!app.steam.state.value.signedin || app.steam.state.value.owned != true || !gamefiles.isinstalled(this)) {
            finish()
            return
        }
        activesteamid = app.steam.state.value.steamid

        val root = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        val spinner = ProgressBar(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER
            )
        }
        root.addView(spinner)
        rootcontainer = root
        if (!usecutout) {
            ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
                val cut = insets.getInsets(WindowInsetsCompat.Type.displayCutout())
                view.setPadding(cut.left, cut.top, cut.right, cut.bottom)
                insets
            }
        }
        setContentView(root)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (customview != null) {
                    clearcustomview()
                    return
                }
                showexitdialog()
            }
        })

        scope.launch {
            val savedir = gamefiles.savedir(applicationContext, activesteamid)
            var opened: asarreader? = null
            val reader = try {
                withContext(Dispatchers.IO) {
                    coroutineScope {
                        val cloudjob = async {
                            withTimeoutOrNull(6000L) { app.steam.syncclouddown(savedir) }
                        }
                        val readerjob = async {
                            val r = runCatching { asarreader(gamefiles.asarfile(applicationContext)) }.getOrNull()
                            if (r != null) {
                                if (!isActive) {
                                    r.close()
                                    null
                                } else {
                                    opened = r
                                    r
                                }
                            } else {
                                null
                            }
                        }
                        cloudjob.await()
                        readerjob.await()
                    }
                }
            } catch (e: CancellationException) {
                opened?.close()
                throw e
            }
            if (isFinishing || isDestroyed) {
                reader?.close()
                return@launch
            }
            if (reader == null) {
                Toast.makeText(this@GameActivity, textfor(prefs.lang).errcorrupt, Toast.LENGTH_SHORT).show()
                finish()
                return@launch
            }
            readerref = reader
            app.steam.setplaying(true)
            playingactive = true
            mountwebview(root, spinner, reader, savedir, app.steam, prefs)
        }
    }

    private fun applyorientation(mode: orientmode) {
        requestedOrientation = when (mode) {
            orientmode.landscape -> ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
            orientmode.portrait -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            orientmode.auto -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun mountwebview(
        root: FrameLayout,
        spinner: ProgressBar,
        reader: asarreader,
        savedir: java.io.File,
        steam: steambridge,
        prefs: usersettings
    ) {
        val bridge = webbridge(
            context = applicationContext,
            reader = reader,
            savedir = savedir,
            steam = steam,
            onquit = { runOnUiThread { if (!isFinishing && !isDestroyed) finish() } },
            onachievement = { name ->
                runOnUiThread {
                    if (isDestroyed) return@runOnUiThread
                    val label = steam.state.value.achievements
                        .firstOrNull { it.title.equals(name, ignoreCase = true) }?.title ?: name
                    Toast.makeText(applicationContext, "Steam · $label", Toast.LENGTH_SHORT).show()
                }
            },
            onhaptic = {
                runOnUiThread {
                    if (!isDestroyed) {
                        rootcontainer?.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                    }
                }
            }
        )

        val srv = asarserver(reader) { html, tok -> bridge.injectshim(html, prefs, tok) }
        server = srv
        val allowedprefix = "http://127.0.0.1:${srv.port}/${srv.token}/"

        val wv = WebView(this).apply {
            setBackgroundColor(Color.BLACK)
            overScrollMode = View.OVER_SCROLL_NEVER
            isVerticalScrollBarEnabled = false
            isHorizontalScrollBarEnabled = false
            setOnLongClickListener { true }
            isLongClickable = false
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                mediaPlaybackRequiresUserGesture = false
                useWideViewPort = true
                loadWithOverviewMode = true
                textZoom = 100
                setSupportZoom(false)
                builtInZoomControls = false
                displayZoomControls = false
                allowFileAccess = false
                allowContentAccess = false
                mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                cacheMode = WebSettings.LOAD_DEFAULT
                userAgentString = "$userAgentString Electron/38.4.0"
            }
            addJavascriptInterface(bridge, "greednative")
            webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView, url: String) {
                    spinner.visibility = View.GONE
                }

                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    val target = request.url.toString()
                    if (target == "about:blank" || target.startsWith(allowedprefix)) {
                        return false
                    }
                    if (request.isForMainFrame && request.url.scheme.equals("https", ignoreCase = true)) {
                        bridge.openUrl(target)
                    }
                    return true
                }

                override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                    val target = request.url.toString()
                    if (target == "about:blank" ||
                        target.startsWith(allowedprefix) ||
                        target.startsWith("data:") ||
                        target.startsWith("blob:")
                    ) {
                        return null
                    }
                    return WebResourceResponse("text/plain", "utf-8", 403, "Forbidden", emptyMap(), ByteArrayInputStream(ByteArray(0)))
                }

                override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                    Log.w("greedweb", "renderer gone crash=${detail.didCrash()}")
                    audiostopped = true
                    webview = null
                    rootcontainer?.removeView(view)
                    runCatching {
                        view.removeJavascriptInterface("greednative")
                        view.destroy()
                    }
                    if (!isFinishing) {
                        val t = textfor((application as App).storage.loadsettings().lang)
                        val msg = if (detail.didCrash()) t.errcrash else t.errlowmem
                        Toast.makeText(applicationContext, msg, Toast.LENGTH_SHORT).show()
                        finish()
                    }
                    return true
                }
            }
            webChromeClient = object : WebChromeClient() {
                override fun getDefaultVideoPoster(): Bitmap = blankposter

                override fun onConsoleMessage(consoleMessage: ConsoleMessage): Boolean {
                    if (consoleMessage.messageLevel() == ConsoleMessage.MessageLevel.ERROR) {
                        Log.w("greedweb", "${consoleMessage.sourceId()}:${consoleMessage.lineNumber()} ${consoleMessage.message()}")
                    }
                    return true
                }

                override fun onJsAlert(view: WebView, url: String, message: String, result: JsResult): Boolean {
                    if (isFinishing || isDestroyed) {
                        result.confirm()
                        return true
                    }
                    clearactivedialog()
                    pendingjsresult = result
                    pendingjsisalert = true
                    val t = textfor((application as App).storage.loadsettings().lang)
                    val dlg = runCatching {
                        AlertDialog.Builder(this@GameActivity)
                            .setMessage(message.take(1000))
                            .setPositiveButton(t.btnconfirm) { dialog, _ ->
                                pendingjsresult = null
                                pendingjsisalert = false
                                activedialog = null
                                dialog.dismiss()
                                result.confirm()
                            }
                            .setOnCancelListener {
                                pendingjsresult = null
                                pendingjsisalert = false
                                activedialog = null
                                result.confirm()
                            }
                            .show()
                    }.getOrNull()
                    if (dlg == null) {
                        pendingjsresult = null
                        pendingjsisalert = false
                        result.confirm()
                    } else {
                        activedialog = dlg
                    }
                    return true
                }

                override fun onJsConfirm(view: WebView, url: String, message: String, result: JsResult): Boolean {
                    if (isFinishing || isDestroyed) {
                        result.cancel()
                        return true
                    }
                    clearactivedialog()
                    pendingjsresult = result
                    pendingjsisalert = false
                    val t = textfor((application as App).storage.loadsettings().lang)
                    val dlg = runCatching {
                        AlertDialog.Builder(this@GameActivity)
                            .setMessage(message.take(1000))
                            .setPositiveButton(t.btnconfirm) { dialog, _ ->
                                pendingjsresult = null
                                activedialog = null
                                dialog.dismiss()
                                result.confirm()
                            }
                            .setNegativeButton(t.btncancel) { dialog, _ ->
                                pendingjsresult = null
                                activedialog = null
                                dialog.dismiss()
                                result.cancel()
                            }
                            .setOnCancelListener {
                                pendingjsresult = null
                                activedialog = null
                                result.cancel()
                            }
                            .show()
                    }.getOrNull()
                    if (dlg == null) {
                        pendingjsresult = null
                        result.cancel()
                    } else {
                        activedialog = dlg
                    }
                    return true
                }

                override fun onJsPrompt(
                    view: WebView,
                    url: String,
                    message: String,
                    defaultValue: String,
                    result: JsPromptResult
                ): Boolean {
                    result.cancel()
                    return true
                }

                override fun onShowCustomView(view: View, callback: CustomViewCallback) {
                    clearcustomview()
                    customview = view
                    customcallback = callback
                    root.addView(view)
                }

                override fun onHideCustomView() {
                    clearcustomview()
                }
            }
        }

        webview = wv
        root.addView(wv, 0)
        wv.resumeTimers()
        wv.onResume()
        wv.loadUrl("${allowedprefix}index.html")
    }

    private fun showexitdialog() {
        if (isFinishing || isDestroyed) return
        val lang = (application as App).storage.loadsettings().lang
        val text = textfor(lang)
        clearactivedialog()
        activedialog = runCatching {
            AlertDialog.Builder(this)
                .setTitle(gametitle)
                .setMessage(text.exitconfirm)
                .setPositiveButton(text.btnexit) { dialog, _ ->
                    activedialog = null
                    dialog.dismiss()
                    finish()
                }
                .setNegativeButton(text.btncancel) { dialog, _ ->
                    activedialog = null
                    dialog.dismiss()
                }
                .setOnCancelListener {
                    activedialog = null
                }
                .show()
        }.getOrNull()
    }

    private fun applyimmersive() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val lp = window.attributes
            lp.layoutInDisplayCutoutMode = if (usecutout) {
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            } else {
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_NEVER
            }
            window.attributes = lp
        }
        val ctrl = WindowInsetsControllerCompat(window, window.decorView)
        ctrl.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        ctrl.hide(WindowInsetsCompat.Type.systemBars())
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) applyimmersive()
    }

    private fun stopaudio(teardown: Boolean) {
        val wv = webview ?: return
        if (!teardown) {
            if (!audiostopped) {
                audiostopped = true
                wv.evaluateJavascript("window.greedstopaudio&&window.greedstopaudio()", null)
            }
            return
        }
        audiostopped = true
        wv.onPause()
        wv.pauseTimers()
        wv.stopLoading()
    }

    override fun finish() {
        stopaudio(teardown = false)
        super.finish()
    }

    override fun onPause() {
        super.onPause()
        if (isFinishing) {
            stopaudio(teardown = false)
        } else {
            webview?.evaluateJavascript("window.greedpauseaudio&&window.greedpauseaudio(true)", null)
            webview?.onPause()
            webview?.pauseTimers()
        }
    }

    override fun onStop() {
        super.onStop()
        if (playingactive && !isFinishing) {
            val app = application as App
            if (app.storage.haspendingcloud()) {
                app.steam.synccloudup(gamefiles.savedir(applicationContext, activesteamid), immediate = true)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        applyimmersive()
        if (!audiostopped) {
            webview?.resumeTimers()
            webview?.onResume()
            webview?.evaluateJavascript("window.greedpauseaudio&&window.greedpauseaudio(false)", null)
        }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN ||
            level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW ||
            level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL
        ) {
            webview?.clearCache(false)
        }
    }

    override fun onDestroy() {
        clearactivedialog()
        clearcustomview()
        scope.cancel()
        val app = application as App
        if (playingactive) {
            app.steam.setplaying(false)
            app.steam.synccloudup(gamefiles.savedir(applicationContext, activesteamid), immediate = true)
        }
        stopaudio(teardown = true)
        webview?.let { wv ->
            rootcontainer?.removeView(wv)
            wv.clearCache(true)
            wv.clearHistory()
            wv.removeJavascriptInterface("greednative")
            wv.removeAllViews()
            wv.destroy()
        }
        webview = null
        server?.close()
        server = null
        readerref?.close()
        readerref = null
        super.onDestroy()
    }

    companion object {
        private val blankposter: Bitmap = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
    }
}
