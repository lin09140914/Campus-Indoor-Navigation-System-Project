package com.example.campusindoornavigation

import android.app.Activity
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.os.Bundle
import android.util.Log
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.example.campusindoornavigation.routing.RouteJson
import com.example.fingerprintlocalization.PositionError
import com.example.fingerprintlocalization.PositionProvider
import com.example.fingerprintlocalization.PositionResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        output = TextView(this).apply {
            typeface = Typeface.MONOSPACE
            setPadding(32, 32, 32, 32)
            text = "Press Locate to call PositionProvider.getCurrentPosition()."
        }
        locate = Button(this).apply {
            text = "Locate"
            setOnClickListener { requestPosition() }
        }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            fitsSystemWindows = true
            addView(locate, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            addView(ScrollView(context).apply { addView(output) }, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        })
    }

    private fun requestPosition() {
        locate.isEnabled = false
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
