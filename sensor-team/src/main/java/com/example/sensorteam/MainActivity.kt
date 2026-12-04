package com.example.sensorteam

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.pm.PackageManager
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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class MainActivity : Activity() {
    private val positionScope = CoroutineScope(Dispatchers.Main.immediate)
    private val positionProvider by lazy {
        PositionProvider(WifiFingerprintScanner(applicationContext)::capture) {
            assets.open(FINGERPRINT_ASSET).bufferedReader().use { parseFingerprints(it.readText()) }
        }
    }
    private lateinit var mapView: WebView
    private lateinit var locateButton: Button
    private lateinit var mapStatus: TextView
    private var waitingForMap = true
    private var locating = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        mapView = WebView(this)
        mapStatus = TextView(this).apply { setText(R.string.map_loading) }
        locateButton = Button(this).apply {
            setText(R.string.locate)
            isEnabled = false
            setOnClickListener { requestPosition() }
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
                    requestPosition()
                }
                state == "\"error\"" || SystemClock.elapsedRealtime() >= deadline -> showMapError()
                else -> mapView.postDelayed({ checkMapReadiness(deadline) }, 100)
            }
        }
    }

    private fun requestPosition() {
        if (locating || isDestroyed || isFinishing) return
        locating = true
        locateButton.isEnabled = false
        if (hasFineLocation()) {
            locate()
        } else {
            requestPermissions(
                arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION),
                LOCATION_PERMISSION_REQUEST,
            )
        }
    }

    private fun hasFineLocation(): Boolean =
        checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray,
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != LOCATION_PERMISSION_REQUEST || isDestroyed || isFinishing) return
        if (hasFineLocation()) locate()
        else finishPosition(PositionResult.Failure(PositionError.PERMISSION))
    }

    private fun locate() {
        positionScope.launch { finishPosition(positionProvider.getCurrentPosition()) }
    }

    private fun finishPosition(result: PositionResult) {
        if (isDestroyed || isFinishing) return
        locating = false
        locateButton.isEnabled = true
        when (result) {
            is PositionResult.Success -> {
                val (u, v) = result.position
                mapView.evaluateJavascript("window.drawPosition($u, $v)", null)
            }
            is PositionResult.Failure -> {
                val message = when (result.reason) {
                    PositionError.PERMISSION -> R.string.position_permission
                    PositionError.WIFI_DISABLED -> R.string.position_wifi_disabled
                    PositionError.LOCATION_DISABLED -> R.string.position_location_disabled
                    PositionError.SCAN_REJECTED -> R.string.position_scan_rejected
                    PositionError.SCAN_TIMEOUT -> R.string.position_scan_timeout
                    PositionError.SCAN_UNAVAILABLE -> R.string.position_scan_unavailable
                    PositionError.DATASET -> R.string.position_dataset
                    PositionError.INSUFFICIENT_SIGNALS -> R.string.position_insufficient
                }
                AlertDialog.Builder(this)
                    .setTitle(R.string.position_failed)
                    .setMessage(message)
                    .setPositiveButton(android.R.string.ok, null)
                    .show()
            }
        }
    }

    private fun showMapError() {
        waitingForMap = false
        locateButton.isEnabled = false
        mapStatus.visibility = View.VISIBLE
        mapStatus.setText(R.string.map_error)
    }

    override fun onDestroy() {
        positionScope.cancel()
        waitingForMap = false
        (mapView.parent as LinearLayout).removeView(mapView)
        mapView.destroy()
        super.onDestroy()
    }

    private companion object {
        const val LOCATION_PERMISSION_REQUEST = 1
        const val MAP_URL = "https://appassets.androidplatform.net/assets/position-map.html"
    }
}
