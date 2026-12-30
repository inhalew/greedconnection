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
import android.webkit.JsResult
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.ProgressBar
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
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
    private var playingactive = false
    private var usecutout = true
    private var audiostopped = false

    private fun clearactivedialog() {
        activedialog?.dismiss()
        activedialog = null
        pendingjsresult?.cancel()
        pendingjsresult = null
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
        setContentView(root)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (customview != null) {
                    customcallback?.onCustomViewHidden()
                    return
                }
                showexitdialog()
            }
        })

        scope.launch {
            val savedir = gamefiles.savedir(applicationContext)
            val reader = withContext(Dispatchers.IO) {
                withTimeoutOrNull(6000L) { app.steam.syncclouddown(savedir) }
                runCatching { asarreader(gamefiles.asarfile(applicationContext)) }.getOrNull()
            }
            if (isFinishing || isDestroyed) {
                reader?.close()
                return@launch
            }
            if (reader == null) {
                Toast.makeText(this@GameActivity, "Game archive corrupted", Toast.LENGTH_SHORT).show()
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
            onquit = { runOnUiThread { finish() } },
            onachievement = { name ->
                runOnUiThread {
                    val label = steam.state.value.achievements
                        .firstOrNull { it.title.equals(name, ignoreCase = true) }?.title ?: name
                    Toast.makeText(applicationContext, "Steam · $label", Toast.LENGTH_SHORT).show()
                }
            },
            onhaptic = {
                runOnUiThread {
                    root.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                }
            }
        )

        val srv = asarserver(reader) { html -> bridge.injectshim(html, prefs) }
        server = srv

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
                cacheMode = WebSettings.LOAD_NO_CACHE
                userAgentString = "$userAgentString Electron/38.4.0"
            }
            addJavascriptInterface(bridge, "greednative")
            webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView, url: String) {
                    spinner.visibility = View.GONE
                }

                override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                    if (!isFinishing) finish()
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
                        result.cancel()
                        return true
                    }
                    clearactivedialog()
                    pendingjsresult = result
                    activedialog = AlertDialog.Builder(this@GameActivity)
                        .setMessage(message)
                        .setPositiveButton("OK") { dialog, which ->
                            pendingjsresult = null
                            dialog.dismiss()
                            result.confirm()
                        }
                        .setOnCancelListener {
                            pendingjsresult = null
                            result.confirm()
                        }
                        .show()
                    return true
                }

                override fun onJsConfirm(view: WebView, url: String, message: String, result: JsResult): Boolean {
                    if (isFinishing || isDestroyed) {
                        result.cancel()
                        return true
                    }
                    clearactivedialog()
                    pendingjsresult = result
                    activedialog = AlertDialog.Builder(this@GameActivity)
                        .setMessage(message)
                        .setPositiveButton("OK") { dialog, which ->
                            pendingjsresult = null
                            dialog.dismiss()
                            result.confirm()
                        }
                        .setNegativeButton("Cancel") { dialog, which ->
                            pendingjsresult = null
                            dialog.dismiss()
                            result.cancel()
                        }
                        .setOnCancelListener {
                            pendingjsresult = null
                            result.cancel()
                        }
                        .show()
                    return true
                }

                override fun onShowCustomView(view: View, callback: CustomViewCallback) {
                    customview = view
                    customcallback = callback
                    root.addView(view)
                }

                override fun onHideCustomView() {
                    customview?.let { root.removeView(it) }
                    customview = null
                    customcallback?.onCustomViewHidden()
                    customcallback = null
                }
            }
        }

        webview = wv
        root.addView(wv, 0)
        wv.resumeTimers()
        wv.onResume()
        wv.loadUrl("http://127.0.0.1:${srv.port}/index.html")
    }

    private fun showexitdialog() {
        val lang = (application as App).storage.loadsettings().lang
        val text = textfor(lang)
        clearactivedialog()
        activedialog = AlertDialog.Builder(this)
            .setTitle("Devil Connection")
            .setMessage(text.exitconfirm)
            .setPositiveButton(text.btnexit) { dialog, which ->
                dialog.dismiss()
                finish()
            }
            .setNegativeButton(text.btncancel) { dialog, which ->
                dialog.dismiss()
            }
            .show()
    }

    private fun applyimmersive() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes.layoutInDisplayCutoutMode = if (usecutout) {
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            } else {
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_NEVER
            }
        }
        val ctrl = WindowInsetsControllerCompat(window, window.decorView)
        ctrl.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        ctrl.hide(WindowInsetsCompat.Type.systemBars())
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) applyimmersive()
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) {
            webview?.clearCache(false)
        }
    }

    private fun stopaudio() {
        if (audiostopped) return
        audiostopped = true
        webview?.let { wv ->
            wv.evaluateJavascript("window.greedstopaudio&&window.greedstopaudio()", null)
            wv.onPause()
            wv.stopLoading()
            wv.loadUrl("about:blank")
        }
    }

    override fun finish() {
        stopaudio()
        super.finish()
    }

    override fun onPause() {
        super.onPause()
        if (isFinishing) {
            stopaudio()
        } else {
            webview?.evaluateJavascript("window.greedpauseaudio&&window.greedpauseaudio(true)", null)
            webview?.onPause()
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

    override fun onDestroy() {
        clearactivedialog()
        scope.cancel()
        val app = application as App
        if (playingactive) {
            app.steam.setplaying(false)
            app.steam.synccloudup(gamefiles.savedir(applicationContext), immediate = true)
        }
        stopaudio()
        webview?.let { wv ->
            rootcontainer?.removeView(wv)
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
