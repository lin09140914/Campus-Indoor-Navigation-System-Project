package com.example.campusindoornavigation

import android.annotation.SuppressLint
import android.util.Log
import android.view.ViewGroup
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.viewinterop.AndroidView
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import com.example.campusindoornavigation.routing.*
import android.content.res.AssetManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import java.time.Instant

private const val HOST = "appassets.androidplatform.net"
private const val ORIGIN = "https://$HOST"
private const val PAGE = "$ORIGIN/assets/navigation/viewer.html?host=android"

private sealed interface MapState {
    data object Loading : MapState
    data object Ready : MapState
    data class Failed(val code: String) : MapState
}

private fun errorHint(code: String) = when (code) {
    "MAP_MISMATCH" -> "地圖與路線資料版本或座標不符。"
    "SVG_LOAD_FAILED", "INVALID_SVG", "INVALID_FLOOR" -> "樓層圖資缺少或格式錯誤。"
    "WEBGL_UNAVAILABLE", "WEBVIEW_TOO_OLD" -> "此 WebView 無法顯示 3D 地圖。"
    "FLOOR_NOT_LOADED" -> "此路線包含尚未載入的樓層。"
    "INVALID_NODE", "INVALID_EDGE", "INVALID_ROUTE", "INVALID_GRAPH" -> "路線與路網資料不一致。"
    else -> "地圖或路線暫時無法顯示。"
}

// Shows the 3D team's viewer and calls their renderMap().
@Composable
fun FloorMap(modifier: Modifier = Modifier, request: NavigationRequest? = null, floor: Int = 1) {
    require(floor in 1..5)
    var attempt by remember { mutableIntStateOf(0) }
    var state by remember(floor, attempt) { mutableStateOf<MapState>(MapState.Loading) }
    val assets = LocalContext.current.assets
    val routing = remember(assets) { lazy { BuildingRouting(assets) } }
    // Keep the route and its original start when only the displayed floor changes.
    val plannedRoute = remember(routing, request) { lazy { request?.let { routing.value.plan(it) } ?: PlannedRoute("null", null) } }
    var routeStatus by remember(request, floor, attempt) { mutableStateOf("") }
    val startFloor = request?.startFloor ?: floor
    val isLocated = request?.startMode == NavigationStartMode.LOCATED
    val startKind = if (isLocated) "起點" else "示範起點"
    val startLabel = when {
        isLocated -> "定位位置（匹配到最近路網節點）"
        startFloor == 5 -> "RF 公開樓梯口"
        else -> "${floorLabel(startFloor)} 公開走廊"
    }
    val mapHint = if (request == null) "請先定位並選擇目的地，或明確選擇示範導航。"
        else "$startKind：$startLabel。可在目的地選單選擇樓層。"

    Column(modifier) {
        when (val current = state) {
            MapState.Loading -> Text("地圖載入中 Loading map…")
            MapState.Ready -> Text(routeStatus.ifEmpty { mapHint })
            is MapState.Failed -> {
                Text(
                    "${errorHint(current.code)}請按重試。（${current.code}）",
                    color = MaterialTheme.colorScheme.error
                )
                OutlinedButton(onClick = {
                    state = MapState.Loading
                    attempt++
                }) { Text("重試 Retry") }
            }
        }

        // Each floor loads its own SVG; retry also creates a fresh WebView.
        key(floor, attempt) {
            var webView by remember { mutableStateOf<WebView?>(null) }
            LaunchedEffect(webView, state, request, floor) {
                val view = webView ?: return@LaunchedEffect
                if (state != MapState.Ready) return@LaunchedEffect
                try {
                    view.showRoute("null", "null", floor)
                    if (request == null) return@LaunchedEffect
                    val (planned, graph) = withContext(Dispatchers.IO) {
                        plannedRoute.value to routing.value.graphJson
                    }
                    val route = planned.routeJson
                    val display = view.showRoute(route, graph, floor, planned.pointsJson)
                    routeStatus = when {
                        planned.failure != null -> planned.failure
                        route == "null" && startFloor == 5 && request.destinationId in routing.value.roofDestinations ->
                            "RF 西側起點到此目的地無可達路線，屋頂東西區分開。"
                        route == "null" -> "沒有可達路線 No route（起點：$startLabel）"
                        !display.getBoolean("on_route") -> "此樓層沒有路線段（起點：$startLabel）"
                        else -> {
                            val transfers = display.getJSONArray("transfers")
                            val steps = (0 until transfers.length()).map {
                                val step = transfers.getJSONObject(it)
                                val kind = if (step.getString("kind") == "stair") "紫色三角樓梯" else "綠色圓環電梯"
                                val from = step.getInt("from_floor")
                                val to = step.getInt("to_floor")
                                if (from == floor) "$kind 前往 ${floorLabel(to)}" else "$kind 由 ${floorLabel(from)} 抵達"
                            }
                            (listOf("$startKind：$startLabel") + steps).joinToString(" · ")
                        }
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    val reason = error.message ?: "RENDER_FAILED"
                    routeStatus = "${errorHint(reason)}（$reason）"
                }
            }
            AndroidView(
                modifier = Modifier.fillMaxWidth().weight(1f).clipToBounds(),
                factory = { context -> createMapWebView(WebView(context), floor) { state = it }.also { webView = it } },
                onRelease = { it.destroy() }
            )
        }
    }
}

private class BuildingRouting(assets: AssetManager) {
    private val directory = "navigation"
    val graphJson = assets.open("$directory/graph.json").bufferedReader().use { it.readText() }
    private val graph = RouteJson.decodeGraph(graphJson)
    private val destinations = assets.open("$directory/destinations.json").bufferedReader().use { RouteJson.decodeDestinations(it.readText()) }
    private val planner = RoutePlanner(destinations, allowDraftSvgUnits = true)
    // Off-node starts need the same-version SVGs of all floors.
    private val locatedPlanner by lazy {
        val svgs = (1..5).map { floor ->
            RouteFloorSvg(floor, assets.open("$directory/svg/floor-$floor.svg").bufferedReader().use { it.readText() })
        }
        RoutePlanner(destinations, allowDraftSvgUnits = true, geometry = RouteGeometry.fromSvg(graph, svgs))
    }
    val roofDestinations = destinations.locations.filter { it.floor == 5 && it.publicNavigation }.map { it.id }.toSet()

    // The request explicitly selects a located or demo start; no failure falls back to demo.
    fun plan(request: NavigationRequest): PlannedRoute {
        if (request.startMode == NavigationStartMode.DEMO) return PlannedRoute(route(request), null)
        val position = requireNotNull(request.located)
        return try {
            val start = LocatedStart.toRouteStart(position, graph)
            when (val result = locatedPlanner.findRouteDetailed(graph, start, request.destinationId, request.mode)) {
                is RouteSearchResult.Success -> {
                    val points = JSONArray()
                    result.approach?.points?.forEach { p ->
                        points.put(JSONObject().put("x", p.x).put("z", p.z).put("floor", p.floor))
                    }
                    PlannedRoute(RouteJson.encodeRoute(result.route), null, points.toString())
                }
                is RouteSearchResult.PositionFailure ->
                    PlannedRoute("null", LocatedStart.positionMessage(result.reason))
                RouteSearchResult.NoRoute ->
                    PlannedRoute("null", "沒有可達路線 No route（起點：定位位置）")
            }
        } catch (error: IllegalArgumentException) {
            Log.w("FloorMap", "Located start rejected: ${error.message}")
            PlannedRoute("null", "定位結果與地圖資料版本不相容，無法規劃路線。\nThe location result does not match the map data. (LOCATION_DATA_MISMATCH)")
        }
    }

    private fun route(request: NavigationRequest): String {
        val floor = request.startFloor
        val startId = if (floor == 5) "F5-STAIR-A-WEST" else "F${floor}-C-003"
        val entrance = graph.nodes.single { it.id == startId && it.floor == floor && it.publicNavigation }
        val start = RouteStart(graph.buildingId, graph.mapVersion, graph.coordinateSystemId,
            RoutePosition(entrance.x, entrance.z, entrance.floor), 1.0, Instant.now().toString())
        return RouteJson.encodeRoute(planner.findRoute(graph, start, request.destinationId, request.mode))
    }
}

// failure: a message shown instead of a route (located start only).
private data class PlannedRoute(val routeJson: String, val failure: String?, val pointsJson: String = "[]")

// Only extend the freshly parsed WebView copies. The viewer checks every edge
// and the total length, so a path-only prefix would fail validation.
private const val DISPLAY_ROUTE = """
(function(route, graph, points, floor) {
    if (route && points.length > 1) {
        const start = route.path[0];
        const end = points[points.length - 1];
        if (points.some(p => p.floor !== start.floor || !Number.isFinite(p.x) || !Number.isFinite(p.z))
            || end.x !== start.x || end.z !== start.z) {
            return {status:'error', error:{code:'INVALID_ROUTE'}};
        }
        const ids = new Set(graph.nodes.map(n => n.id));
        let next = start;
        const prefix = [];
        for (let i = points.length - 2; i >= 0; --i) {
            const p = points[i];
            const w = Math.hypot(p.x - next.x, p.z - next.z);
            if (w === 0) continue;
            let id = '__approach_' + prefix.length;
            while (ids.has(id)) id += '_';
            ids.add(id);
            const node = {id, type:'walk', floor:p.floor, x:p.x, z:p.z};
            graph.nodes.push(node);
            graph.edges.push({a:id, b:next.id, kind:'walk', w});
            route.length += w;
            prefix.push(node);
            next = node;
        }
        route.path = prefix.reverse().concat(route.path);
    }
    return window.renderRoute(route, graph, window.floorScene, {active_floor:floor});
})
"""

private suspend fun WebView.showRoute(
    route: String, graph: String, floor: Int, points: String = "[]"
): JSONObject {
    val script = DISPLAY_ROUTE + "(JSON.parse(" + JSONObject.quote(route) + "), JSON.parse(" +
        JSONObject.quote(graph) + "), JSON.parse(" + JSONObject.quote(points) + "), $floor)"
    val response = suspendCancellableCoroutine<String> { pending ->
        evaluateJavascript(script) { value -> if (pending.isActive) pending.resume(value ?: "null") }
    }
    val result = JSONObject(response)
    check(result.optString("status") == "success") { result.optJSONObject("error")?.optString("code") ?: "RENDER_FAILED" }
    return result
}

@SuppressLint("SetJavaScriptEnabled", "RequiresFeature")
private fun createMapWebView(webView: WebView, floor: Int, onState: (MapState) -> Unit): WebView {
    webView.layoutParams = ViewGroup.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT,
        ViewGroup.LayoutParams.MATCH_PARENT
    )
    webView.settings.javaScriptEnabled = true
    webView.settings.allowFileAccess = false
    webView.settings.allowContentAccess = false

    if (!WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) {
        webView.post { onState(MapState.Failed("WEBVIEW_TOO_OLD")) }
        return webView
    }

    // Receives the result of renderMap(). Only our local page may send messages.
    WebViewCompat.addWebMessageListener(webView, "mapBridge", setOf(ORIGIN)) { _, message, _, _, _ ->
        val result = runCatching { JSONObject(message.data.orEmpty()) }.getOrNull()
        if (result?.optString("status") == "success") {
            onState(MapState.Ready)
        } else {
            val code = result?.optString("code").orEmpty().ifEmpty { "UNKNOWN" }
            Log.w("FloorMap", "renderMap failed: $code")
            onState(MapState.Failed(code))
        }
    }

    webView.webViewClient = object : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true

        // Serves the packaged files from one local origin (based on the 3D team's MapActivity).
        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse {
            val uri = request.url
            val path = uri.path.orEmpty()
            val isPage = path == "/assets/navigation/viewer.html"
            val isMap = path.startsWith("/assets/navigation/svg/") && path.endsWith(".svg")
            if (uri.scheme == "https" && uri.authority == HOST &&
                ".." !in uri.pathSegments && (isPage || isMap)
            ) {
                try {
                    val type = if (isMap) "image/svg+xml" else "text/html"
                    return WebResourceResponse(type, "UTF-8", view.context.assets.open(path.removePrefix("/assets/")))
                } catch (missing: IOException) {
                    Log.w("FloorMap", "Missing asset: $path")
                }
            }
            return WebResourceResponse("text/plain", "UTF-8", 404, "Not Found", emptyMap(), null)
        }

        override fun onPageFinished(view: WebView, url: String) {
            if (url != PAGE) return
            val svgPath = "svg/floor-$floor.svg"
            val path = JSONObject.quote(svgPath)
            val floorSpec = try {
                val record = webView.context.assets.open("navigation/floors.pending.json")
                    .bufferedReader().use { JSONObject(it.readText()) }
                val floors = record.getJSONArray("floors")
                val item = (0 until floors.length()).map { floors.getJSONObject(it) }.single { it.getInt("floor") == floor }
                require(item.getString("svg") == svgPath)
                JSONObject().apply {
                    put("floor", floor)
                    put("svg", svgPath)
                    for (key in listOf("building_id", "map_version", "coordinate_system_id")) put(key, record.getString(key))
                    put("coordinate_status", "unmeasured")
                    put("draft_transform", item.getJSONObject("draft_transform"))
                }
            } catch (error: Exception) {
                onState(MapState.Failed("INVALID_FLOOR"))
                return
            }
            val script = """
                (function () {
                  function send(status, code) {
                    mapBridge.postMessage(JSON.stringify({ status: status, code: code }));
                  }
                  if (typeof window.renderMap !== 'function') {
                    send('error', 'VIEWER_UNAVAILABLE');
                    return;
                  }
                  window.renderMap($path, JSON.parse(${JSONObject.quote(floorSpec.toString())})).then(
                    function (r) { window.floorScene = r.scene; send(r.status, r.error ? r.error.code : ''); },
                    function () { send('error', 'RENDER_FAILED'); }
                  );
                })();
            """.trimIndent()
            view.evaluateJavascript(script, null)
        }
    }

    webView.loadUrl(PAGE)
    return webView
}
