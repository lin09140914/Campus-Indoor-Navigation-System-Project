package com.example.campusindoornavigation

import android.app.Activity
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.os.Bundle
import android.util.Log
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import com.example.campusindoornavigation.routing.RouteJson
import com.example.fingerprintlocalization.PositionError
import com.example.fingerprintlocalization.PositionProvider
import com.example.fingerprintlocalization.PositionResult
import com.example.fingerprintlocalization.PositionTraceReplay
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs

/**
 * Debug-only check that `:app` can call the positioning library. Not product UI.
 *
 * Launch from the "定位測試" debug launcher icon or with
 * `adb shell am start -n com.example.campusindoornavigation/.PositionDebugActivity`.
 * Each result is also logged under the `PositionDebug` tag.
 */
class PositionDebugActivity : Activity() {
    private val scope = CoroutineScope(Dispatchers.Main.immediate)
    private val provider by lazy { PositionProvider.create(this) }
    private lateinit var output: TextView
    private lateinit var locate: Button
    private lateinit var replaySelector: Spinner
    private lateinit var replaySelected: Button
    private var savedTraces: List<Pair<String, PositionTraceReplay>> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        output = TextView(this).apply {
            typeface = Typeface.MONOSPACE
            setPadding(32, 32, 32, 32)
            text = "Locate scans live Wi-Fi. Choose a saved 1F scan below to replay its Wi-Fi signals."
        }
        locate = Button(this).apply {
            text = "Locate"
            setOnClickListener { requestPosition() }
        }
        replaySelector = Spinner(this).apply { isEnabled = false }
        replaySelected = Button(this).apply {
            text = "Replay selected"
            isEnabled = false
            setOnClickListener { replaySelectedTrace() }
        }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            fitsSystemWindows = true
            addView(locate, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            addView(replaySelector, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            addView(replaySelected, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            addView(ScrollView(context).apply { addView(output) }, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        })
        loadSavedTraces()
    }

    private fun loadSavedTraces() {
        scope.launch {
            val traces = try {
                withContext(Dispatchers.IO) {
                    val names = assets.list("").orEmpty()
                        .filter { it.startsWith("position-") && it.endsWith(".csv") }
                    require(names.size == 11) { "Expected 11 CSV traces in the debug APK; found ${names.size}" }
                    names.map { name ->
                        val csv = assets.open(name).bufferedReader().use { it.readText() }
                        name to PositionTraceReplay.fromCsv(this@PositionDebugActivity, csv)
                    }.sortedBy { it.second.recordedAtUtc }
                }
            } catch (error: Exception) {
                output.text = "Cannot load saved scans: ${error.message}"
                return@launch
            }
            savedTraces = traces
            val localTime = DateTimeFormatter.ofPattern("MM/dd HH:mm:ss")
                .withZone(ZoneId.of("Asia/Taipei"))
            val labels = traces.mapIndexed { index, (name, trace) ->
                val time = localTime.format(Instant.parse(trace.recordedAtUtc))
                "${index + 1}/11 $time · ${trace.signalCount} AP · ${name.removePrefix("position-").take(8)}"
            }
            replaySelector.adapter = ArrayAdapter(this@PositionDebugActivity, android.R.layout.simple_spinner_item, labels).apply {
                setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
            }
            replaySelector.isEnabled = true
            replaySelected.isEnabled = true
            output.text = "Loaded 11 recorded Wi-Fi scans. Choose one and press Replay selected. No live Wi-Fi scan is used for replay."
        }
    }

    private fun requestPosition() {
        locate.isEnabled = false
        replaySelector.isEnabled = false
        replaySelected.isEnabled = false
        output.text = "Scanning Wi-Fi…"
        val missing = PositionProvider.REQUIRED_PERMISSIONS.any {
            checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing) requestPermissions(PositionProvider.REQUIRED_PERMISSIONS, PERMISSION_REQUEST) else locate()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == PERMISSION_REQUEST) locate()
    }

    private fun locate() {
        scope.launch {
            val text = when (val result = provider.getCurrentPosition()) {
                is PositionResult.Success -> {
                    val json = result.position.toJson()
                    // Same decoder the route team uses for its start position.
                    val routeStart = runCatching { RouteJson.decodeStart(json) }
                    "SUCCESS\n\n$json\n\nRouteJson.decodeStart: " +
                        routeStart.fold({ "OK" }, { "FAILED (${it.message})" })
                }
                is PositionResult.Failure -> "FAILURE: ${result.reason}\n\n${hint(result.reason)}"
            }
            Log.i(TAG, text)
            output.text = text
            locate.isEnabled = true
            replaySelector.isEnabled = savedTraces.isNotEmpty()
            replaySelected.isEnabled = savedTraces.isNotEmpty()
        }
    }

    private fun replaySelectedTrace() {
        val (name, trace) = savedTraces.getOrNull(replaySelector.selectedItemPosition) ?: return
        locate.isEnabled = false
        replaySelector.isEnabled = false
        replaySelected.isEnabled = false
        output.text = "Replaying saved Wi-Fi signals from $name…"
        scope.launch {
            val text = try {
                val heading = "SIMULATED WI-FI SCAN — no live Wi-Fi scan\n\n" +
                    "$name (${trace.signalCount} signals)\n" +
                    "Recorded: x=${trace.recordedX}, z=${trace.recordedZ} at ${trace.recordedAtUtc}\n"
                when (val result = trace.getCurrentPosition()) {
                    is PositionResult.Success -> {
                        val point = result.position.position
                        val matches = abs(point.x - trace.recordedX) < 0.001 &&
                            abs(point.z - trace.recordedZ) < 0.001
                        val json = result.position.toJson()
                        val routeStart = runCatching { RouteJson.decodeStart(json) }
                        heading + "Replayed: x=${point.x}, z=${point.z} — ${if (matches) "MATCH" else "DIFFERENT"}\n" +
                            "RouteJson.decodeStart: ${if (routeStart.isSuccess) "OK" else "FAILED (${routeStart.exceptionOrNull()?.message})"}\n" +
                            json
                    }
                    is PositionResult.Failure -> heading + "Replay failed: ${result.reason}"
                }
            } catch (error: Exception) {
                "Replay error for $name: ${error.message}"
            }
            Log.i(TAG, text)
            output.text = text
            locate.isEnabled = true
            replaySelector.isEnabled = true
            replaySelected.isEnabled = true
        }
    }

    private fun hint(reason: PositionError) = when (reason) {
        PositionError.PERMISSION -> "Allow precise location."
        PositionError.WIFI_DISABLED -> "Turn on Wi-Fi."
        PositionError.LOCATION_DISABLED -> "Turn on device location."
        PositionError.SCAN_REJECTED -> "Android throttled the scan. Wait and retry."
        PositionError.SCAN_TIMEOUT, PositionError.SCAN_UNAVAILABLE -> "No fresh scan results. Retry."
        PositionError.DATASET -> "Fingerprint dataset missing from the APK."
        PositionError.INSUFFICIENT_SIGNALS -> "Too few APs matched the eng5 1F fingerprints (expected off-site)."
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private companion object {
        const val TAG = "PositionDebug"
        const val PERMISSION_REQUEST = 1
    }
}
