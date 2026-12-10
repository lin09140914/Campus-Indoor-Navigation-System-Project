package com.example.sensorteam

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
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
import com.example.fingerprintlocalization.PositionError
import com.example.fingerprintlocalization.PositionProvider
import com.example.fingerprintlocalization.PositionResult
import java.io.File
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : Activity() {
    private val positionScope = CoroutineScope(Dispatchers.Main.immediate)
    private val positionProvider by lazy {
        PositionProvider.create(this, File(filesDir, "position-traces")) {
            Log.e("SensorTeam", "Could not save positioning CSV", it)
        }
    }
    private lateinit var mapView: WebView
    private lateinit var locateButton: Button
    private lateinit var exportButton: Button
    private lateinit var mapStatus: TextView
    private var waitingForMap = true
    private var locating = false
    private var manualRequest = false
    private var permissionPending = false
    private var pendingExport: File? = null
    private var latestManualTrace: File? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pendingExport = savedInstanceState?.getString("export_filename")
            ?.let { File(File(filesDir, "position-traces"), it) }
        latestManualTrace = savedInstanceState?.getString("latest_manual_trace")
            ?.let { File(File(filesDir, "position-traces"), it) }
        permissionPending = savedInstanceState?.getBoolean("permission_pending") == true
        locating = permissionPending
        manualRequest = savedInstanceState?.getBoolean("manual_request") == true
        mapView = WebView(this)
        mapStatus = TextView(this).apply { setText(R.string.map_loading) }
        locateButton = Button(this).apply {
            setText(R.string.locate)
            isEnabled = false
            setOnClickListener { requestPosition(manual = true) }
        }
        exportButton = Button(this).apply {
            setText(R.string.position_export)
            isEnabled = false
            setOnClickListener { latestManualTrace?.let(::startExport) }
        }
        val controls = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(locateButton, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            addView(exportButton, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        }
        val screen = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(mapStatus)
            addView(mapView, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
            addView(controls, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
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
                    if (pendingExport == null) requestPosition()
                    updateControls()
                }
                state == "\"error\"" || SystemClock.elapsedRealtime() >= deadline -> showMapError()
                else -> mapView.postDelayed({ checkMapReadiness(deadline) }, 100)
            }
        }
    }

    private fun requestPosition(manual: Boolean = false) {
        if (locating || pendingExport != null || isDestroyed || isFinishing) return
        locating = true
        manualRequest = manual
        if (manual) latestManualTrace = null
        updateControls()
        if (hasFineLocation()) {
            locate()
        } else {
            permissionPending = true
            requestPermissions(PositionProvider.REQUIRED_PERMISSIONS, LOCATION_PERMISSION_REQUEST)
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
        permissionPending = false
        if (hasFineLocation()) locate()
        else finishPosition(PositionResult.Failure(PositionError.PERMISSION))
    }

    private fun locate() {
        positionScope.launch { finishPosition(positionProvider.getCurrentPosition()) }
    }

    private fun finishPosition(result: PositionResult) {
        if (isDestroyed || isFinishing) return
        locating = false
        if (manualRequest) latestManualTrace = result.trace
        manualRequest = false
        when (result) {
            is PositionResult.Success -> {
                // eng5_LOCAL_PENDING x/z are 1F SVG viewBox units.
                val u = result.position.position.x
                val v = result.position.position.z
                mapView.evaluateJavascript("window.drawPosition($u, $v)", null)
                // export?.let(::offerExport)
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
        updateControls()
    }

    private fun updateControls() {
        val ready = mapStatus.visibility == View.GONE && !locating && pendingExport == null
        locateButton.isEnabled = ready
        exportButton.isEnabled = ready && latestManualTrace != null
    }

    private fun startExport(file: File) {
        if (locating || pendingExport != null || isFinishing || isDestroyed) return
        pendingExport = file
        updateControls()
        try {
            startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "application/zip"
                putExtra(Intent.EXTRA_TITLE, "${file.nameWithoutExtension}.zip")
            }, EXPORT_REQUEST)
        } catch (_: ActivityNotFoundException) {
            pendingExport = null
            updateControls()
            showExportError()
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != EXPORT_REQUEST) return
        val file = pendingExport
        pendingExport = null
        updateControls()
        val destination = data?.data
        if (resultCode != RESULT_OK || destination == null || file == null) return
        positionScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val scanFile = file.resolveSibling("wifi-scan-${file.nameWithoutExtension.removePrefix("position-")}.csv")
                    if (!file.isFile || !scanFile.isFile) throw IOException("Missing positioning or scan CSV")
                    val output = contentResolver.openOutputStream(destination, "wt")
                        ?: throw IOException("Could not open export destination")
                    ZipOutputStream(output).use { zip ->
                        for (csv in listOf(file, scanFile)) {
                            zip.putNextEntry(ZipEntry(csv.name))
                            csv.inputStream().use { it.copyTo(zip) }
                            zip.closeEntry()
                        }
                    }
                }
            } catch (_: IOException) {
                showExportError()
            } catch (_: SecurityException) {
                showExportError()
            }
        }
    }

    private fun showExportError() {
        if (isFinishing || isDestroyed) return
        AlertDialog.Builder(this)
            .setMessage(R.string.position_export_error)
            .setPositiveButton(android.R.string.ok, null)
            .show()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("export_filename", pendingExport?.name)
        outState.putString("latest_manual_trace", latestManualTrace?.name)
        outState.putBoolean("permission_pending", permissionPending)
        outState.putBoolean("manual_request", manualRequest)
    }

    private fun showMapError() {
        waitingForMap = false
        mapStatus.visibility = View.VISIBLE
        updateControls()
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
        const val EXPORT_REQUEST = 2
        const val MAP_URL = "https://appassets.androidplatform.net/assets/position-map.html"
    }
}
