package com.example.banktv

import android.annotation.SuppressLint
import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient

class MainActivity : Activity() {

    private lateinit var webView: WebView
    private var pageReady = false

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Keep TV display awake during living-room play and prevent white flash
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.decorView.setBackgroundColor(Color.parseColor("#0B1120"))

        webView = WebView(this).apply {
            setBackgroundColor(Color.parseColor("#0B1120"))
            isVerticalScrollBarEnabled = false
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            isFocusable = true
            isFocusableInTouchMode = true

            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                mediaPlaybackRequiresUserGesture = false
                allowFileAccess = true
                allowContentAccess = false
                builtInZoomControls = false
                displayZoomControls = false
                setSupportZoom(false)
                useWideViewPort = true
                loadWithOverviewMode = true
                cacheMode = WebSettings.LOAD_NO_CACHE
            }

            webChromeClient = WebChromeClient()
            webViewClient = object : WebViewClient() {
                override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                    super.onPageStarted(view, url, favicon)
                    injectNativeBridgeFlag(view)
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    pageReady = true
                    injectNativeBridgeFlag(view)
                }
            }
        }

        setContentView(webView)
        hideSystemUi()
        webView.loadUrl("file:///android_asset/index.html")
    }

    private fun injectNativeBridgeFlag(view: WebView?) {
        view?.evaluateJavascript("window.__FIRE_TV_NATIVE_BRIDGE__ = true;", null)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val action = mapKeyCodeToAction(event.keyCode) ?: return super.dispatchKeyEvent(event)

        // Consume both ACTION_DOWN and ACTION_UP so WebView does not also fire DOM keydown/keyup
        if (event.action == KeyEvent.ACTION_DOWN) {
            val allowRepeat = action == "UP" || action == "DOWN" || action == "LEFT" || action == "RIGHT"
            if (event.repeatCount == 0 || allowRepeat) {
                dispatchToGame(action)
            }
        }
        return true
    }

    private fun mapKeyCodeToAction(keyCode: Int): String? {
        return when (keyCode) {
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
            KeyEvent.KEYCODE_MEDIA_PLAY -> "PLAY"

            KeyEvent.KEYCODE_DPAD_UP -> "UP"
            KeyEvent.KEYCODE_DPAD_DOWN -> "DOWN"
            KeyEvent.KEYCODE_DPAD_LEFT -> "LEFT"
            KeyEvent.KEYCODE_DPAD_RIGHT -> "RIGHT"

            KeyEvent.KEYCODE_DPAD_CENTER,
            KeyEvent.KEYCODE_ENTER,
            KeyEvent.KEYCODE_NUMPAD_ENTER -> "SELECT"

            KeyEvent.KEYCODE_BACK,
            KeyEvent.KEYCODE_ESCAPE -> "BACK"

            else -> null
        }
    }

    private fun dispatchToGame(action: String) {
        if (!pageReady) return
        val js = """
            (function() {
                window.__FIRE_TV_NATIVE_BRIDGE__ = true;
                window.__FIRE_TV_LAST_NATIVE_TS__ = Date.now();
                window.__FIRE_TV_LAST_NATIVE_ACTION__ = '$action';
                if (typeof window.fireTvKey === 'function') {
                    window.fireTvKey('$action');
                }
            })();
        """.trimIndent()
        webView.evaluateJavascript(js, null)
    }

    @Suppress("DEPRECATION")
    private fun hideSystemUi() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.setDecorFitsSystemWindows(false)
            window.insetsController?.let { controller ->
                controller.hide(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
                controller.systemBarsBehavior =
                    WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        } else {
            window.decorView.systemUiVisibility = (
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                    or View.SYSTEM_UI_FLAG_FULLSCREEN
                    or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                    or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                    or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                    or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                )
        }
    }

    override fun onResume() {
        super.onResume()
        webView.onResume()
        hideSystemUi()
    }

    override fun onPause() {
        webView.onPause()
        super.onPause()
    }

    override fun onDestroy() {
        webView.stopLoading()
        webView.destroy()
        super.onDestroy()
    }
}
