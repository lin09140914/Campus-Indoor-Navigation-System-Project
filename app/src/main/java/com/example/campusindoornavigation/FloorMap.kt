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
private const val PAGE = "$ORIGIN/assets/viewer.html?host=android"

private sealed interface MapState {
    data object Loading : MapState
    data object Ready : MapState
    data class Failed(val code: String) : MapState
}

// Shows the 3D team's viewer and calls their renderMap().
@Composable
fun FloorMap(modifier: Modifier = Modifier, request: NavigationRequest? = null, floor: Int = 1) {
    require(floor in 1..3)
    var attempt by remember { mutableIntStateOf(0) }
    var state by remember(floor, attempt) { mutableStateOf<MapState>(MapState.Loading) }
    val assets = LocalContext.current.assets
    val routing = remember(assets) { lazy { Floor1Routing(assets) } }
    var routeStatus by remember(request, floor, attempt) { mutableStateOf("") }
    val mapHint = if (floor == 1) "1F 草稿地圖 Draft map（單指旋轉，雙指縮放）"
        else "${floor}F 草稿地圖 Draft map（路線目前僅支援 1F）"

    Column(modifier) {
        when (val current = state) {
            MapState.Loading -> Text("地圖載入中 Loading map…")
            MapState.Ready -> Text(routeStatus.ifEmpty { mapHint })
            is MapState.Failed -> {
                Text(
                    "地圖無法顯示，請按重試。\nThe map could not be shown. Please retry. (${current.code})",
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
                if (floor != 1) return@LaunchedEffect
                try {
                    view.showRoute("null", "null")
                    if (request == null) return@LaunchedEffect
                    val (route, graph) = withContext(Dispatchers.IO) {
                        val data = routing.value
                        data.route(request) to data.graphJson
                    }
                    view.showRoute(route, graph)
                    routeStatus = if (route == "null") "沒有可達路線 No route" else "示範起點：1F 西側入口"
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    routeStatus = "路線無法顯示 Route unavailable (" + error.message + ")"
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

private class Floor1Routing(assets: AssetManager) {
    val graphJson = assets.open("graph.json").bufferedReader().use { it.readText() }
    private val graph = RouteJson.decodeGraph(graphJson)
    private val destinations = assets.open("destinations.json").bufferedReader().use { RouteJson.decodeDestinations(it.readText()) }
    private val planner = RoutePlanner(destinations, allowDraftSvgUnits = true)
    private val entrance = graph.nodes.single { it.id == "ENTRANCE-A-W" && it.floor == 1 }

    fun route(request: NavigationRequest): String {
        val start = RouteStart(graph.buildingId, graph.mapVersion, graph.coordinateSystemId,
            RoutePosition(entrance.x, entrance.z, entrance.floor), 1.0, Instant.now().toString())
        return RouteJson.encodeRoute(planner.findRoute(graph, start, request.destinationId, request.mode))
    }
}

private suspend fun WebView.showRoute(route: String, graph: String) {
    val script = "window.renderRoute(JSON.parse(" + JSONObject.quote(route) + "), JSON.parse(" +
        JSONObject.quote(graph) + "), window.floorScene, {active_floor:1})"
    val response = suspendCancellableCoroutine<String> { pending ->
        evaluateJavascript(script) { value -> if (pending.isActive) pending.resume(value ?: "null") }
    }
    val result = JSONObject(response)
    check(result.optString("status") == "success") { result.optJSONObject("error")?.optString("code") ?: "RENDER_FAILED" }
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
            val isPage = path == "/assets/viewer.html"
            val isMap = path.startsWith("/assets/data/svg/") && path.endsWith(".svg")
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
            val path = JSONObject.quote("data/svg/floor-$floor.svg")
            val script = """
                (function () {
                  function send(status, code) {
                    mapBridge.postMessage(JSON.stringify({ status: status, code: code }));
                  }
                  if (typeof window.renderMap !== 'function') {
                    send('error', 'VIEWER_UNAVAILABLE');
                    return;
                  }
                  window.renderMap($path).then(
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
