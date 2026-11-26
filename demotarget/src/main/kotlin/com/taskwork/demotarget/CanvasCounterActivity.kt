package com.taskwork.demotarget

import android.graphics.Color
import android.os.Bundle
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity

/**
 * WebView-backed canvas target. The counter is drawn only in pixels, so the
 * accessibility tree cannot provide the number that OCR must read.
 */
class CanvasCounterActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val web = WebView(this).apply {
            setBackgroundColor(Color.WHITE)
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            webViewClient = WebViewClient()
            loadUrl("file:///android_asset/canvas_counter.html")
        }
        setContentView(web)
    }
}