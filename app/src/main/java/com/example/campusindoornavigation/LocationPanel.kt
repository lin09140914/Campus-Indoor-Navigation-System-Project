package com.example.campusindoornavigation

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.fingerprintlocalization.Position
import com.example.fingerprintlocalization.PositionError
import com.example.fingerprintlocalization.PositionProvider
import com.example.fingerprintlocalization.PositionResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.json.JSONObject

private sealed interface LocateState {
    data object Idle : LocateState
    data object Locating : LocateState
    data class Found(val position: Position) : LocateState
    data class Failed(val reason: PositionError) : LocateState
}

// One short message per failure reason from the localization library.
private fun failureMessage(reason: PositionError): String = when (reason) {
    PositionError.PERMISSION -> "沒有定位權限，請允許「精確位置」。\nLocation permission is needed."
    PositionError.WIFI_DISABLED -> "請開啟 Wi-Fi 後再試。\nPlease turn on Wi-Fi."
    PositionError.LOCATION_DISABLED -> "請開啟手機的位置服務後再試。\nPlease turn on Location."
    PositionError.SCAN_REJECTED -> "系統暫時不允許掃描 Wi-Fi，請稍後再試。\nWi-Fi scan was refused. Try again later."
    PositionError.SCAN_TIMEOUT -> "掃描逾時，請再試一次。\nThe scan timed out. Please try again."
    PositionError.SCAN_UNAVAILABLE -> "此裝置目前無法掃描 Wi-Fi。\nWi-Fi scanning is unavailable."
    PositionError.DATASET -> "定位資料無法載入。\nPositioning data could not be loaded."
    PositionError.INSUFFICIENT_SIGNALS -> "附近的 Wi-Fi 訊號不足，可能不在工程五館 1 樓。\nNot enough known Wi-Fi signals. You may not be on eng5 1F."
}

// Calls the Localization team's PositionProvider.getCurrentPosition() and shows the result.
// The result is passed to the route planner only after the packaged Graph provenance is checked.
@Composable
fun LocationPanel(onLocateStart: () -> Unit = {}, onLocated: (Position?) -> Unit = {}) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val provider = remember(context) {
        runCatching {
            val graph = context.assets.open("navigation/graph.json").bufferedReader().use { JSONObject(it.readText()) }
            val manifest = context.assets.open("navigation/manifest.json").bufferedReader().use { JSONObject(it.readText()) }
            require(graph.getString("building_id") == manifest.getString("building_id") &&
                graph.getString("map_version") == manifest.getString("map_version") &&
                graph.getString("coordinate_system_id") == "eng5_LOCAL_PENDING")
            val sources = manifest.getJSONArray("sources")
            val first = (0 until sources.length()).map { sources.getJSONObject(it) }.single { it.getInt("floor") == 1 }
            require(first.getString("source_map_version") == PositionProvider.NAVIGATION_SOURCE_MAP_VERSION)
            PositionProvider.create(context, outputMapVersion = graph.getString("map_version"))
        }
    }
    var state by remember { mutableStateOf<LocateState>(LocateState.Idle) }

    fun locate() {
        val ready = provider.getOrNull()
        if (ready == null) {
            onLocated(null)
            state = LocateState.Failed(PositionError.DATASET)
            return
        }
        state = LocateState.Locating
        scope.launch {
            state = try {
                when (val result = ready.getCurrentPosition()) {
                    is PositionResult.Success -> {
                        onLocated(result.position)
                        LocateState.Found(result.position)
                    }
                    is PositionResult.Failure -> {
                        onLocated(null)
                        LocateState.Failed(result.reason)
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                onLocated(null)
                LocateState.Failed(PositionError.SCAN_UNAVAILABLE)
            }
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { granted ->
        if (granted[Manifest.permission.ACCESS_FINE_LOCATION] == true) {
            locate()
        } else {
            onLocated(null)
            state = LocateState.Failed(PositionError.PERMISSION)
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        OutlinedButton(
            onClick = {
                onLocateStart()
                val granted = ContextCompat.checkSelfPermission(
                    context, Manifest.permission.ACCESS_FINE_LOCATION
                ) == PackageManager.PERMISSION_GRANTED
                if (granted) locate() else permissionLauncher.launch(PositionProvider.REQUIRED_PERMISSIONS)
            },
            enabled = state != LocateState.Locating,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(if (state == LocateState.Locating) "定位中… Locating…" else "定位我的位置 Locate me")
        }

        when (val current = state) {
            LocateState.Idle, LocateState.Locating -> Unit
            is LocateState.Found -> {
                val p = current.position.position
                // x and z are 1F SVG units, not metres. Confidence is not shown: it is not a probability.
                Text(
                    "定位成功：${floorLabel(p.floor)}，x=${"%.1f".format(p.x)}，z=${"%.1f".format(p.z)}（SVG 單位，非公尺）\n" +
                            "Located. Values are in map units, not metres.",
                    style = MaterialTheme.typography.bodySmall
                )
                Text(
                    "路線將從定位位置開始（僅 1F）。\nRoutes now start from your located position (1F only).",
                    style = MaterialTheme.typography.bodySmall
                )
            }
            is LocateState.Failed -> Text(
                failureMessage(current.reason),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall
            )
        }
    }
}
