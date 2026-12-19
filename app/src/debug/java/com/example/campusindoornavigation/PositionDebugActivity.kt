package com.example.campusindoornavigation

import android.app.Activity
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.os.Bundle
import android.util.Log
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.webkit.WebView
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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs

/** Debug-only replay of saved 1F Wi-Fi scans against the local test building Graph. */
class PositionDebugActivity : Activity() {
    private val scope = CoroutineScope(Dispatchers.Main.immediate)
    private val provider by lazy { PositionProvider.create(this) }
    private val modes = listOf("any", "stair", "elev")
    private lateinit var output: TextView
    private lateinit var routeJsonOutput: TextView
    private lateinit var mapView: WebView
    private lateinit var locate: Button
    private lateinit var replaySelector: Spinner
    private lateinit var destinationSelector: Spinner
    private lateinit var modeSelector: Spinner
    private lateinit var replaySelected: Button
    private var savedTraces: List<Pair<String, PositionTraceReplay>> = emptyList()
    private var routing: DebugReplayRouting? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        output = TextView(this).apply {
            typeface = Typeface.MONOSPACE
            setPadding(24, 24, 24, 12)
            text = "Loading 11 saved Wi-Fi scans and the local test Graph…"
            setTextIsSelectable(true)
        }
        routeJsonOutput = TextView(this).apply {
            typeface = Typeface.MONOSPACE
            setPadding(24, 12, 24, 24)
            text = "null"
            setTextIsSelectable(true)
        }
        mapView = WebView(this).apply {
            settings.javaScriptEnabled = false
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.blockNetworkLoads = true
            settings.builtInZoomControls = true
            settings.displayZoomControls = false
        }
        locate = Button(this).apply {
            text = "Locate live Wi-Fi"
            setOnClickListener { requestPosition() }
        }
        replaySelector = Spinner(this).apply { isEnabled = false }
        destinationSelector = Spinner(this).apply { isEnabled = false }
        modeSelector = Spinner(this).apply { isEnabled = false }
        replaySelected = Button(this).apply {
            text = "Replay selected and plan route"
            isEnabled = false
            setOnClickListener { replaySelectedTrace() }
        }
        val results = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(output)
            addView(TextView(this@PositionDebugActivity).apply {
                text = "Route JSON"
                setPadding(24, 12, 24, 0)
            })
            addView(routeJsonOutput)
            addView(TextView(this@PositionDebugActivity).apply {
                text = "1F SVG · cyan ring: recorded CSV estimate · orange dot: matched node"
                setPadding(24, 12, 24, 12)
            })
            addView(mapView, LinearLayout.LayoutParams(MATCH_PARENT, (480 * resources.displayMetrics.density).toInt()))
            addView(TextView(this@PositionDebugActivity).apply {
                text = "Local simulation only. Cross-floor access and weights are unverified. Full-route wall filtering is not enabled."
                setPadding(24, 12, 24, 24)
            })
        }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            fitsSystemWindows = true
            addView(locate, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            addView(TextView(this@PositionDebugActivity).apply { text = "Saved Wi-Fi scan" })
            addView(replaySelector, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            addView(TextView(this@PositionDebugActivity).apply { text = "Destination" })
            addView(destinationSelector, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            addView(TextView(this@PositionDebugActivity).apply { text = "Mode" })
            addView(modeSelector, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            addView(replaySelected, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            addView(ScrollView(context).apply { addView(results) }, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        })
        loadSavedTraces()
    }

    private fun labels(items: List<String>) = ArrayAdapter(this, android.R.layout.simple_spinner_item, items).apply {
        setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
    }

    private fun setControlsEnabled(enabled: Boolean) {
        locate.isEnabled = enabled
        replaySelector.isEnabled = enabled && savedTraces.isNotEmpty()
        destinationSelector.isEnabled = enabled && routing != null
        modeSelector.isEnabled = enabled && routing != null
        replaySelected.isEnabled = enabled && savedTraces.isNotEmpty() && routing != null
    }

    private fun loadSavedTraces() {
        scope.launch {
            val loaded = try {
                withContext(Dispatchers.Default) {
                    val testRouting = DebugReplayRouting(assets)
                    val names = assets.list("").orEmpty()
                        .filter { it.startsWith("position-") && it.endsWith(".csv") }
                    require(names.size == 11) { "Expected 11 CSV traces in the debug APK; found ${names.size}" }
                    val traces = names.map { name ->
                        val csv = assets.open(name).bufferedReader().use { it.readText() }
                        name to PositionTraceReplay.fromCsv(this@PositionDebugActivity, csv)
                    }.sortedBy { it.second.recordedAtUtc }
                    traces to testRouting
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                output.text = "Cannot load debug data: ${error.message}"
                Log.e(TAG, "Cannot load debug data", error)
                return@launch
            }
            savedTraces = loaded.first
            routing = loaded.second
            val localTime = DateTimeFormatter.ofPattern("MM/dd HH:mm:ss")
                .withZone(ZoneId.of("Asia/Taipei"))
            replaySelector.adapter = labels(savedTraces.mapIndexed { index, (name, trace) ->
                val time = localTime.format(Instant.parse(trace.recordedAtUtc))
                "${index + 1}/11 $time · ${trace.signalCount} AP · ${name.removePrefix("position-").take(8)}"
            })
            destinationSelector.adapter = labels(loaded.second.locations.map { location ->
                "${if (location.floor == 5) "RF" else "${location.floor}F"} · ${location.name} (${location.id})"
            })
            modeSelector.adapter = labels(modes)
            showSvg(loaded.second.plainSvg())
            output.text = "Loaded 11 recorded scans and the 540-node / 565-edge local test Graph. Choose a scan, destination and mode."
            setControlsEnabled(true)
        }
    }

    private fun showSvg(svg: String) {
        val inlineSvg = svg.replaceFirst(Regex("^\\s*<\\?xml[^>]*>"), "")
        val html = """
            <!doctype html><html><head><meta name="viewport" content="width=device-width, initial-scale=1">
            <style>body{margin:0;background:#fff}svg{display:block;width:100%;height:auto}</style></head>
            <body>$inlineSvg</body></html>
        """.trimIndent()
        mapView.loadDataWithBaseURL(null, html, "text/html", "UTF-8", null)
    }

    private fun requestPosition() {
        setControlsEnabled(false)
        output.text = "Scanning live Wi-Fi…"
        routeJsonOutput.text = "null"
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
                    val routeStart = runCatching { RouteJson.decodeStart(json) }
                    "SUCCESS\n\n$json\n\nRouteJson.decodeStart: " +
                        routeStart.fold({ "OK" }, { "FAILED (${it.message})" })
                }
                is PositionResult.Failure -> "FAILURE: ${result.reason}\n\n${hint(result.reason)}"
            }
            Log.i(TAG, text)
            output.text = text
            setControlsEnabled(true)
        }
    }

    private fun replaySelectedTrace() {
        val (name, trace) = savedTraces.getOrNull(replaySelector.selectedItemPosition) ?: return
        val testRouting = routing ?: return
        val destination = testRouting.locations.getOrNull(destinationSelector.selectedItemPosition) ?: return
        val mode = modes.getOrNull(modeSelector.selectedItemPosition) ?: return
        setControlsEnabled(false)
        output.text = "Replaying saved Wi-Fi signals from $name…"
        routeJsonOutput.text = "null"
        scope.launch {
            var routeJson = "null"
            var svg = testRouting.annotatedSvg(trace.recordedX, trace.recordedZ, null)
            val text = try {
                val heading = "SIMULATED WI-FI SCAN — no live Wi-Fi scan\n" +
                    "CSV: $name (${trace.signalCount} signals)\n" +
                    "Recorded CSV estimate: x=${trace.recordedX}, z=${trace.recordedZ} at ${trace.recordedAtUtc}\n" +
                    "Destination: ${destination.name} (${destination.id}), mode=$mode\n"
                when (val result = trace.getCurrentPosition()) {
                    is PositionResult.Success -> {
                        val point = result.position.position
                        val matches = abs(point.x - trace.recordedX) < 0.001 &&
                            abs(point.z - trace.recordedZ) < 0.001
                        val outcome = withContext(Dispatchers.Default) {
                            val start = RouteJson.decodeStart(result.position.toJson())
                            testRouting.route(start, destination.id, mode)
                        }
                        svg = testRouting.annotatedSvg(trace.recordedX, trace.recordedZ, outcome.matched)
                        routeJson = outcome.route?.let { org.json.JSONObject(RouteJson.encodeRoute(it)).toString(2) } ?: "null"
                        heading + "Replayed: x=${point.x}, z=${point.z} — ${if (matches) "MATCH" else "DIFFERENT"}\n" +
                            "Matched node: ${outcome.matched?.id ?: "none"} " +
                            "(${outcome.matched?.x ?: "-"}, ${outcome.matched?.z ?: "-"})\n" +
                            "Matching distance: ${outcome.matchingDistance ?: "-"} svg-unit\n" +
                            "Route length: ${outcome.route?.length ?: "-"} svg-unit\n" +
                            "Route floors: ${outcome.route?.floors ?: "-"}\n" +
                            "Route transitions: ${outcome.route?.transitions ?: "-"}\n" +
                            "Route validation: ${outcome.validated ?: "N/A"}\n" +
                            "Error: ${outcome.error ?: "none"}"
                    }
                    is PositionResult.Failure -> heading + "Replay failed: ${result.reason}"
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Log.e(TAG, "Replay error for $name", error)
                "Replay error for $name: ${error.message}"
            }
            Log.i(TAG, text)
            output.text = text
            routeJsonOutput.text = routeJson
            showSvg(svg)
            setControlsEnabled(true)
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
        mapView.destroy()
        super.onDestroy()
    }

    private companion object {
        const val TAG = "PositionDebug"
        const val PERMISSION_REQUEST = 1
    }
}
