package com.example.sensorteam

import android.app.Activity
import android.os.Bundle
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.webkit.WebViewAssetLoader

class MainActivity : Activity() {
    private val positionProvider = PositionProvider()
    private lateinit var mapView: WebView
    private lateinit var locateButton: Button
    private lateinit var mapStatus: TextView
    private var waitingForMap = true

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        mapView = WebView(this)
        mapStatus = TextView(this).apply { setText(R.string.map_loading) }
        locateButton = Button(this).apply {
            setText(R.string.locate)
            isEnabled = false
            setOnClickListener { drawPosition() }
        }
        val screen = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(mapStatus)
            addView(mapView, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
            addView(locateButton, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        }
        ViewCompat.setOnApplyWindowInsetsListener(screen) { view, windowInsets ->
            val insets = windowInsets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            view.setPadding(insets.left, insets.top, insets.right, insets.bottom)
            windowInsets
        }
        setContentView(screen)
        loadMap()
    }

    private fun loadMap() {
        val assets = WebViewAssetLoader.Builder()
            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(this))
            .build()

        mapView.settings.apply {
            javaScriptEnabled = true
            allowFileAccess = false
            allowContentAccess = false
        }
        mapView.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest) =
                assets.shouldInterceptRequest(request.url)

            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) =
                request.url.toString() != MAP_URL

            override fun onPageFinished(view: WebView, url: String) {
                if (url == MAP_URL) checkMapReadiness(SystemClock.elapsedRealtime() + 5_000)
            }

            override fun onReceivedError(
                view: WebView,
                request: WebResourceRequest,
                error: WebResourceError,
            ) {
                if (request.isForMainFrame) showMapError()
            }
        }
        mapView.loadUrl(MAP_URL)
    }

    private fun checkMapReadiness(deadline: Long) {
        if (!waitingForMap) return
        mapView.evaluateJavascript("window.mapState") { state ->
            if (!waitingForMap) return@evaluateJavascript
            when {
                state == "\"ready\"" -> {
                    waitingForMap = false
                    mapStatus.visibility = View.GONE
                    drawPosition()
                    locateButton.isEnabled = true
                }
                state == "\"error\"" || SystemClock.elapsedRealtime() >= deadline -> showMapError()
                else -> mapView.postDelayed({ checkMapReadiness(deadline) }, 100)
            }
        }
    }

    private fun drawPosition() {
        val position = positionProvider.getCurrentPosition()
        mapView.evaluateJavascript("window.drawPosition(${position.u}, ${position.v})", null)
    }

    private fun showMapError() {
        waitingForMap = false
        locateButton.isEnabled = false
        mapStatus.visibility = View.VISIBLE
        mapStatus.setText(R.string.map_error)
    }

    override fun onDestroy() {
        waitingForMap = false
        (mapView.parent as LinearLayout).removeView(mapView)
        mapView.destroy()
        super.onDestroy()
    }

    private companion object {
        const val MAP_URL = "https://appassets.androidplatform.net/assets/position-map.html"
    }
}
