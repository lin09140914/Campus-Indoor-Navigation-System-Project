package com.example.sensorteam

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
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
import com.example.fingerprintlocalization.Position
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
    private var importButton: Button? = null
    private var replayExportButton: Button? = null
    private lateinit var mapStatus: TextView
    private var waitingForMap = true
    private var locating = false
    private var manualRequest = false
    private var permissionPending = false
    private var pendingExport: File? = null
    private var latestManualTrace: File? = null
    private var latestReplayTrace: File? = null
    private var importPending = false
    private var lastPosition: Position.Coordinates? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pendingExport = savedInstanceState?.getString("export_filename")
            ?.let { File(File(filesDir, "position-traces"), it) }
        latestManualTrace = savedInstanceState?.getString("latest_manual_trace")
            ?.let { File(File(filesDir, "position-traces"), it) }
        latestReplayTrace = savedInstanceState?.getString("latest_replay_trace")
            ?.let { File(File(filesDir, "position-traces"), it) }
        importPending = savedInstanceState?.getBoolean("import_pending") == true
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
            setOnClickListener { latestManualTrace?.let { startExport(it, EXPORT_REQUEST) } }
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
            if (offlineReplay != null) addView(createReplayControls())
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

    private fun createReplayControls() = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        importButton = Button(this@MainActivity).apply {
            setText(R.string.position_import)
            isEnabled = false
            setOnClickListener { startImport() }
            addView(this, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        }
        replayExportButton = Button(this@MainActivity).apply {
            setText(R.string.position_replay_export)
            isEnabled = false
            setOnClickListener { latestReplayTrace?.let { startExport(it, REPLAY_EXPORT_REQUEST) } }
            addView(this, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        }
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
                    drawLastPosition()
                    if (offlineReplay == null && pendingExport == null) requestPosition()
                    updateControls()
                }
                state == "\"error\"" || SystemClock.elapsedRealtime() >= deadline -> showMapError()
                else -> mapView.postDelayed({ checkMapReadiness(deadline) }, 100)
            }
        }
    }

    private fun requestPosition(manual: Boolean = false) {
        if (locating || importPending || pendingExport != null || isDestroyed || isFinishing) return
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

    private fun startImport() {
        importPending = true
        updateControls()
        try {
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "*/*" // Document providers can report CSV as text or generic binary.
            }, IMPORT_REQUEST)
        } catch (_: ActivityNotFoundException) {
            importPending = false
            updateControls()
            showImportError()
        }
    }

    private fun replayPosition(source: Uri) {
        val replay = offlineReplay ?: return
        latestReplayTrace = null
        locating = true
        updateControls()
        positionScope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    val csv = contentResolver.openInputStream(source)
                        ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                        ?: throw IOException("Could not open positioning CSV")
                    replay(this@MainActivity, csv, File(filesDir, "position-traces"))
                }
                latestReplayTrace = result.trace
                finishPosition(result)
            } catch (_: IOException) {
                showImportError()
            } catch (_: IllegalArgumentException) {
                showImportError()
            } catch (_: SecurityException) {
                showImportError()
            } finally {
                locating = false
                if (!isDestroyed && !isFinishing) updateControls()
            }
        }
    }

    private fun showImportError() {
        if (isDestroyed || isFinishing) return
        AlertDialog.Builder(this)
            .setTitle(R.string.position_failed)
            .setMessage(R.string.position_import_error)
            .setPositiveButton(android.R.string.ok, null)
            .show()
    }

    private fun drawLastPosition() {
        val point = lastPosition ?: return
        if (mapStatus.visibility == View.GONE) {
            mapView.evaluateJavascript("window.drawPosition(${point.x}, ${point.z})", null)
        }
    }

    private fun finishPosition(result: PositionResult) {
        if (isDestroyed || isFinishing) return
        locating = false
        if (manualRequest) latestManualTrace = result.trace
        manualRequest = false
        when (result) {
            is PositionResult.Success -> {
                lastPosition = result.position.position
                drawLastPosition()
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
        val ready = mapStatus.visibility == View.GONE && !locating && !importPending && pendingExport == null
        locateButton.isEnabled = ready
        exportButton.isEnabled = ready && latestManualTrace?.let { it.isFile && scanTraceFor(it).isFile } == true
        importButton?.isEnabled = ready
        replayExportButton?.isEnabled = ready && latestReplayTrace?.isFile == true
    }

    private fun scanTraceFor(file: File): File =
        file.resolveSibling("wifi-scan-${file.name.removePrefix("position-")}")

    private fun startExport(file: File, request: Int) {
        if (locating || pendingExport != null || isFinishing || isDestroyed) return
        pendingExport = file
        updateControls()
        try {
            startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                val live = request == EXPORT_REQUEST
                type = if (live) "application/zip" else "text/csv"
                putExtra(Intent.EXTRA_TITLE, if (live) "${file.nameWithoutExtension}.zip" else file.name)
            }, request)
        } catch (_: ActivityNotFoundException) {
            pendingExport = null
            updateControls()
            showExportError()
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == IMPORT_REQUEST) {
            importPending = false
            val source = data?.data
            if (resultCode == RESULT_OK && source != null) replayPosition(source)
            updateControls()
            return
        }
        if (requestCode != EXPORT_REQUEST && requestCode != REPLAY_EXPORT_REQUEST) return
        val file = pendingExport
        pendingExport = null
        updateControls()
        val destination = data?.data
        if (resultCode != RESULT_OK || destination == null || file == null) return
        positionScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val live = requestCode == EXPORT_REQUEST
                    val files = if (live) listOf(file, scanTraceFor(file)) else listOf(file)
                    if (files.any { !it.isFile }) throw IOException("Missing CSV trace")
                    val output = contentResolver.openOutputStream(destination, "wt")
                        ?: throw IOException("Could not open export destination")
                    if (live) {
                        ZipOutputStream(output).use { zip ->
                            for (csv in files) {
                                zip.putNextEntry(ZipEntry(csv.name))
                                csv.inputStream().use { it.copyTo(zip) }
                                zip.closeEntry()
                            }
                        }
                    } else {
                        output.use { stream -> file.inputStream().use { it.copyTo(stream) } }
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
        outState.putString("latest_replay_trace", latestReplayTrace?.name)
        outState.putBoolean("import_pending", importPending)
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
        const val IMPORT_REQUEST = 3
        const val REPLAY_EXPORT_REQUEST = 4
        const val MAP_URL = "https://appassets.androidplatform.net/assets/position-map.html"
    }
}
