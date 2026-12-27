package com.example.banktv

import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.text.InputFilter
import android.text.InputType
import android.util.TypedValue
import android.view.KeyEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.LinearLayout
import org.json.JSONObject

class MainActivity : Activity() {

    private lateinit var webView: WebView
    private var pageReady = false
    private var activeTextDialog: AlertDialog? = null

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

            addJavascriptInterface(NativeTextBridge(), "FireTvNative")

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

    private inner class NativeTextBridge {
        @JavascriptInterface
        fun openNativeTextInput(title: String, currentValue: String, maxLength: Int) {
            runOnUiThread {
                showNativeTextDialog(title, currentValue, maxLength)
            }
        }
    }

    private fun showNativeTextDialog(title: String, currentValue: String, maxLength: Int) {
        activeTextDialog?.dismiss()
        val limit = if (maxLength > 0) maxLength else 16
        val dp = resources.displayMetrics.density
        val padH = (24 * dp).toInt()
        val padV = (12 * dp).toInt()

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(padH, padV, padH, padV)
        }

        val editText = EditText(this).apply {
            setText(currentValue)
            hint = "Enter player name"
            isSingleLine = true
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
            inputType = InputType.TYPE_CLASS_TEXT or
                InputType.TYPE_TEXT_FLAG_CAP_WORDS or
                InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            imeOptions = EditorInfo.IME_ACTION_DONE
            filters = arrayOf(InputFilter.LengthFilter(limit))
            if (Regex("^Player \\d+$").matches(currentValue)) {
                selectAll()
            } else {
                setSelection(currentValue.length)
            }
        }

        container.addView(
            editText,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        )

        var handled = false

        fun hideKeyboardAndRestore() {
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            imm?.hideSoftInputFromWindow(editText.windowToken, 0)
            hideSystemUi()
            webView.requestFocus()
        }

        fun submit(value: String) {
            if (handled) return
            handled = true
            hideKeyboardAndRestore()
            activeTextDialog?.dismiss()
            activeTextDialog = null
            val quoted = JSONObject.quote(value)
            webView.evaluateJavascript(
                "if (typeof window.fireTvNameResult === 'function') { window.fireTvNameResult($quoted); }",
                null
            )
        }

        fun cancel() {
            if (handled) return
            handled = true
            hideKeyboardAndRestore()
            activeTextDialog = null
            webView.evaluateJavascript(
                "if (typeof window.fireTvNameCancel === 'function') { window.fireTvNameCancel(); }",
                null
            )
        }

        val dialog = AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(title)
            .setView(container)
            .setPositiveButton("Save") { _, _ ->
                submit(editText.text?.toString() ?: "")
            }
            .setNegativeButton("Cancel") { _, _ ->
                cancel()
            }
            .setOnCancelListener {
                cancel()
            }
            .create()

        editText.setOnEditorActionListener { _, actionId, event ->
            val isDone = actionId == EditorInfo.IME_ACTION_DONE ||
                actionId == EditorInfo.IME_ACTION_GO ||
                actionId == EditorInfo.IME_ACTION_NEXT ||
                (event != null && event.keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_DOWN)
            if (isDone) {
                submit(editText.text?.toString() ?: "")
                true
            } else {
                false
            }
        }

        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE)
        activeTextDialog = dialog
        dialog.show()

        editText.postDelayed({
            if (!isFinishing && dialog.isShowing) {
                editText.requestFocus()
                val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
                imm?.showSoftInput(editText, InputMethodManager.SHOW_IMPLICIT)
            }
        }, 120)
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
        activeTextDialog?.dismiss()
        activeTextDialog = null
        webView.stopLoading()
        webView.destroy()
        super.onDestroy()
    }
}
