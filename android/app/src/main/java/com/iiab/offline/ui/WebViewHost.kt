package com.iiab.offline.ui

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Color as AndroidColor
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.webkit.WebViewAssetLoader
import androidx.webkit.WebViewClientCompat
import java.io.ByteArrayInputStream

const val ASSET_HOST = "appassets.androidplatform.net"
const val ASSET_BASE = "https://$ASSET_HOST/"

private const val OFFLINE_STATUS_JSON =
    """{"generated":"","version":"2026.12.21-field","device_ip":"","hotspot":{"ip":"","iface":"","active":false},"wifi":{"ip":"","iface":""},"interfaces":{},"http_port":8080,"services":{"nginx":"STOPPED","kiwix":"STOPPED","messages":"STOPPED"},"content":{"zim":0,"files":0,"maps":0},"storage":{"total_kb":0,"used_kb":0,"free_kb":0},"security":{"local_networks_only":true,"rate_limit":true,"files_read_only":true,"robots_noindex":true}}"""

fun isRemoteServicePath(path: String): Boolean {
    val p = path.lowercase()
    return p == "/wiki" || p.startsWith("/wiki/") ||
        p == "/files" || p.startsWith("/files/") ||
        p == "/maps" || p.startsWith("/maps/") ||
        p == "/messages" || p.startsWith("/messages/")
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun WebViewHost(
    initialUrl: String,
    serverUrl: String,
    online: Boolean,
    statusJson: String?,
    catalogJson: String?,
    onWebViewReady: (WebView) -> Unit,
    onPageStarted: (String) -> Unit,
    onPageFinished: () -> Unit,
    onProgress: (Int) -> Unit,
    onDynamicOffline: (String) -> Unit,
    onBridgeRetry: () -> Unit,
    onBridgeSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContextCompat()
    val assetLoader = remember(context) {
        WebViewAssetLoader.Builder()
            .addPathHandler("/", WebViewAssetLoader.AssetsPathHandler(context))
            .build()
    }

    val latestServer by rememberUpdatedState(serverUrl)
    val latestOnline by rememberUpdatedState(online)
    val latestStatus by rememberUpdatedState(statusJson)
    val latestCatalog by rememberUpdatedState(catalogJson)
    val latestPageStarted by rememberUpdatedState(onPageStarted)
    val latestPageFinished by rememberUpdatedState(onPageFinished)
    val latestProgress by rememberUpdatedState(onProgress)
    val latestDynamicOffline by rememberUpdatedState(onDynamicOffline)
    val latestBridgeRetry by rememberUpdatedState(onBridgeRetry)
    val latestBridgeSettings by rememberUpdatedState(onBridgeSettings)

    var webView by remember { mutableStateOf<WebView?>(null) }

    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            val view = WebView(ctx).apply {
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
                setBackgroundColor(AndroidColor.parseColor("#09090B"))
                overScrollMode = WebView.OVER_SCROLL_NEVER

                settings.apply {
                    javaScriptEnabled = true
                    domStorageEnabled = true
                    databaseEnabled = true
                    allowFileAccess = false
                    allowContentAccess = false
                    @Suppress("DEPRECATION")
                    allowFileAccessFromFileURLs = false
                    @Suppress("DEPRECATION")
                    allowUniversalAccessFromFileURLs = false
                    loadWithOverviewMode = true
                    useWideViewPort = true
                    cacheMode = WebSettings.LOAD_DEFAULT
                    mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                    javaScriptCanOpenWindowsAutomatically = false
                    setSupportMultipleWindows(false)
                    builtInZoomControls = false
                    displayZoomControls = false
                    userAgentString = "$userAgentString IIAB/3.0"
                }

                fun openExternal(url: String) {
                    try {
                        val intent = Intent(Intent.ACTION_VIEW).apply {
                            setDataAndType(Uri.parse(url), "application/pdf")
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        ctx.startActivity(intent)
                    } catch (_: Exception) {
                        try {
                            ctx.startActivity(
                                Intent(Intent.ACTION_VIEW, Uri.parse(url))
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            )
                        } catch (_: Exception) {
                            Toast.makeText(ctx, "No PDF viewer or browser installed", Toast.LENGTH_LONG).show()
                        }
                    }
                }

                fun remoteUrl(pathAndQuery: String): String =
                    latestServer.trimEnd('/') + pathAndQuery

                fun handleUri(target: WebView, uri: Uri): Boolean {
                    val host = uri.host ?: return true
                    val path = uri.path ?: "/"
                    if (host.equals(ASSET_HOST, ignoreCase = true)) {
                        val suffix = if (uri.encodedQuery != null) "$path?${uri.encodedQuery}" else path
                        if (isRemoteServicePath(path)) {
                            if (path.lowercase().endsWith(".pdf")) {
                                if (latestOnline) openExternal(remoteUrl(suffix))
                                else latestDynamicOffline(path)
                                return true
                            }
                            if (latestOnline) target.loadUrl(remoteUrl(suffix))
                            else latestDynamicOffline(suffix)
                            return true
                        }
                        return false
                    }
                    val serverUri = try { Uri.parse(latestServer) } catch (_: Exception) { null }
                    if (serverUri != null && host.equals(serverUri.host, ignoreCase = true)) {
                        if (path.lowercase().endsWith(".pdf")) {
                            openExternal(uri.toString())
                            return true
                        }
                        return false
                    }
                    Toast.makeText(ctx, "Offline server only: external links are blocked", Toast.LENGTH_SHORT).show()
                    return true
                }

                webViewClient = object : WebViewClientCompat() {
                    override fun shouldInterceptRequest(
                        view: WebView,
                        request: WebResourceRequest
                    ): WebResourceResponse? {
                        val url = request.url
                        if (url.host.equals(ASSET_HOST, ignoreCase = true)) {
                            when (url.path) {
                                "/status.json" -> {
                                    val body = if (latestOnline) latestStatus ?: OFFLINE_STATUS_JSON
                                               else OFFLINE_STATUS_JSON
                                    return jsonResponse(body)
                                }
                                "/catalog.json" -> {
                                    val live = latestCatalog
                                    if (latestOnline && !live.isNullOrBlank()) return jsonResponse(live)
                                }
                            }
                            return assetLoader.shouldInterceptRequest(url)
                        }
                        return null
                    }

                    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                        return handleUri(view, request.url)
                    }

                    @Deprecated("Deprecated in Java")
                    override fun shouldOverrideUrlLoading(view: WebView, url: String): Boolean {
                        return handleUri(view, Uri.parse(url))
                    }

                    override fun onPageStarted(view: WebView, url: String?, favicon: android.graphics.Bitmap?) {
                        latestPageStarted(url.orEmpty())
                    }

                    override fun onPageFinished(view: WebView, url: String?) {
                        latestPageFinished()
                    }
                }

                webChromeClient = object : WebChromeClient() {
                    override fun onProgressChanged(view: WebView?, newProgress: Int) {
                        latestProgress(newProgress)
                    }
                }

                addJavascriptInterface(object {
                    @JavascriptInterface
                    fun retry() {
                        Handler(Looper.getMainLooper()).post { latestBridgeRetry() }
                    }

                    @JavascriptInterface
                    fun settings() {
                        Handler(Looper.getMainLooper()).post { latestBridgeSettings() }
                    }
                }, "Android")

                loadUrl(initialUrl)
            }
            webView = view
            onWebViewReady(view)
            view
        },
        update = { /* callbacks are kept fresh through rememberUpdatedState */ }
    )

    // Capture the WebView during composition, not when the effect launches:
    // the AndroidView factory writes the state before DisposableEffect runs,
    // so reading the state inside the effect would destroy the live WebView.
    val disposedView = webView
    DisposableEffect(disposedView) {
        onDispose {
            try {
                disposedView?.stopLoading()
                disposedView?.destroy()
            } catch (_: Exception) {}
        }
    }
}

private fun jsonResponse(body: String): WebResourceResponse {
    val headers = mapOf(
        "Cache-Control" to "no-store",
        "Access-Control-Allow-Origin" to "*"
    )
    return WebResourceResponse(
        "application/json",
        "utf-8",
        200,
        "OK",
        headers,
        ByteArrayInputStream(body.toByteArray(Charsets.UTF_8))
    )
}

@Composable
private fun LocalContextCompat(): Context = androidx.compose.ui.platform.LocalContext.current
