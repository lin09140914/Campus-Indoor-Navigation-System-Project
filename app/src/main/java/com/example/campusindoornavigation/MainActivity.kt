package com.example.campusindoornavigation

import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.example.fingerprintlocalization.Position
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

// Field names follow the shared Destination specification.
data class Destination(val id: String, val name: String, val floor: Int)

// The two values the UI chooses for findRoute(graph, start, destination_id, mode).
// destinationId is the Location id (for example L_A125), not the Graph node ID.
enum class NavigationStartMode { LOCATED, DEMO }

data class NavigationRequest(
    val destinationId: String,
    val mode: String,
    val startMode: NavigationStartMode,
    val startFloor: Int = 1,
    val located: Position? = null
) {
    init { require((startMode == NavigationStartMode.LOCATED) == (located != null)) }
    fun toJson(): String = buildJsonObject {
        put("destination_id", destinationId)
        put("mode", mode)
    }.toString()
}

class MainActivity : ComponentActivity() {
    // Latest selection for the routing step. null until a destination is chosen.
    var navigationRequest: NavigationRequest? = null
        private set

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                Surface(Modifier.fillMaxSize()) {
                    NavigationScreen(
                        onRequestChange = { request ->
                            navigationRequest = request
                            Log.d("NavigationRequest", request?.toJson() ?: "null")
                        }
                    )
                }
            }
        }
    }
}

internal fun floorLabel(floor: Int) = if (floor == 5) "RF（5F）" else "${floor}F"

internal fun parseDestinations(text: String): List<Destination> =
    Json.parseToJsonElement(text).jsonObject.getValue("locations").jsonArray.mapNotNull {
        val item = it.jsonObject
        if (item["public_navigation"]?.jsonPrimitive?.boolean == false) return@mapNotNull null
        Destination(
            id = item.getValue("id").jsonPrimitive.content,
            name = item.getValue("name").jsonPrimitive.content,
            floor = item.getValue("floor").jsonPrimitive.int
        )
    }

@Composable
fun NavigationScreen(onRequestChange: (NavigationRequest?) -> Unit = {}) {
    val context = LocalContext.current
    var selectedFloor by rememberSaveable { mutableIntStateOf(1) }
    val destinations = remember(context) {
        runCatching {
            val text = context.assets.open("navigation/destinations.json")
                .bufferedReader().use { it.readText() }
            parseDestinations(text)
        }.getOrDefault(emptyList())
    }

    var selectedId by rememberSaveable { mutableStateOf<String?>(null) }
    var mode by rememberSaveable { mutableStateOf("any") }
    var menuOpen by remember { mutableStateOf(false) }
    var startFloor by rememberSaveable { mutableIntStateOf(1) }
    var destinationFloor by remember { mutableIntStateOf(1) }
    val selected = destinations.find { it.id == selectedId }
    var located by remember { mutableStateOf<Position?>(null) }
    var startMode by rememberSaveable { mutableStateOf(NavigationStartMode.LOCATED) }
    val request = selected?.let {
        when (startMode) {
            NavigationStartMode.LOCATED -> located?.let { position ->
                NavigationRequest(it.id, mode, NavigationStartMode.LOCATED, 1, position)
            }
            NavigationStartMode.DEMO -> NavigationRequest(it.id, mode, NavigationStartMode.DEMO, startFloor)
        }
    }

    LaunchedEffect(request) { onRequestChange(request) }

    Column(
        modifier = Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("校園室內導航", style = MaterialTheme.typography.headlineSmall)

        Text("顯示樓層 Floor")
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (floor in 1..5) {
                FilterChip(
                    selected = selectedFloor == floor,
                    onClick = {
                        if (selectedFloor != floor) {
                            menuOpen = false
                            selectedFloor = floor
                        }
                    },
                    label = { Text(floorLabel(floor)) }
                )
            }
        }

        if (destinations.isEmpty()) {
            Text(
                "無法載入目的地資料，請確認圖資檔案。\nDestination data is unavailable.",
                color = MaterialTheme.colorScheme.error
            )
        }

        Box {
            OutlinedButton(
                onClick = { destinationFloor = selectedFloor; menuOpen = true },
                enabled = destinations.isNotEmpty(),
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
            ) {
                Text(selected?.let { "${floorLabel(it.floor)}  ${it.name}" } ?: "選擇目的地 Destination")
            }
            DropdownMenu(
                expanded = menuOpen,
                onDismissRequest = { menuOpen = false },
                modifier = Modifier.heightIn(max = 360.dp)
            ) {
                if (selected != null) {
                    DropdownMenuItem(text = { Text("清除路線 Clear route") }, onClick = {
                        selectedId = null
                        menuOpen = false
                    })
                }
                Row(Modifier.horizontalScroll(rememberScrollState())) {
                    for (floor in 1..5) {
                        FilterChip(selected = destinationFloor == floor,
                            onClick = { destinationFloor = floor },
                            label = { Text("到 " + floorLabel(floor)) })
                    }
                }
                destinations.filter { it.floor == destinationFloor }.forEach { place ->
                    DropdownMenuItem(
                        text = { Text("${floorLabel(place.floor)}  ${place.name}") },
                        onClick = {
                            startFloor = selectedFloor
                            selectedId = place.id
                            menuOpen = false
                        }
                    )
                }
            }
        }

        // The codes any / stair / elev are fixed by the shared specification.
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("any" to "不限", "stair" to "樓梯", "elev" to "電梯").forEach { (code, label) ->
                FilterChip(
                    selected = mode == code,
                    onClick = { mode = code },
                    label = { Text(label) }
                )
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = startMode == NavigationStartMode.LOCATED,
                onClick = { startMode = NavigationStartMode.LOCATED },
                label = { Text("自動定位") }
            )
            FilterChip(
                selected = startMode == NavigationStartMode.DEMO,
                onClick = {
                    located = null
                    startMode = NavigationStartMode.DEMO
                    startFloor = selectedFloor
                },
                label = { Text("示範導航") }
            )
        }
        if (startMode == NavigationStartMode.DEMO) {
            Text("示範起點：${floorLabel(startFloor)} ${if (startFloor == 5) "公開樓梯口" else "公開走廊"}；切換顯示樓層不會改變本次起點。")
        }

        LocationPanel(
            onLocateStart = {
                startMode = NavigationStartMode.LOCATED
                located = null
            },
            onLocated = { located = it }
        )

        Text(
            request?.toJson() ?: "請先選擇目的地 Please choose a destination"
        )

        FloorMap(Modifier.fillMaxWidth().weight(1f), request, selectedFloor)
    }
}
