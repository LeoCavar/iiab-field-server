package com.iiab.offline.ui

import android.content.Context
import android.net.Uri
import android.webkit.WebView
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.iiab.offline.AppConfig
import com.iiab.offline.ModuleInfo
import com.iiab.offline.NavItem
import com.iiab.offline.ServerProbe
import com.iiab.offline.ServerSnapshot
import com.iiab.offline.normalizeServerUrl
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

@Composable
fun IiabApp(config: AppConfig) {
    val context = LocalContext.current
    val prefs = remember {
        context.getSharedPreferences("iiab", Context.MODE_PRIVATE)
    }
    val scope = rememberCoroutineScope()
    val nav = remember(config) { config.nav }

    var serverUrl by remember {
        mutableStateOf(
            normalizeServerUrl(
                prefs.getString("server_url", config.defaultServer),
                config.defaultServer
            )
        )
    }
    var snapshot by remember { mutableStateOf<ServerSnapshot?>(null) }
    var checking by remember { mutableStateOf(true) }
    var activeTab by remember { mutableStateOf(nav.firstOrNull()?.id ?: "home") }
    var webView by remember { mutableStateOf<WebView?>(null) }
    var blockedPath by remember { mutableStateOf<String?>(null) }
    var loadProgress by remember { mutableFloatStateOf(0f) }
    var showSettings by remember { mutableStateOf(false) }
    var bannerDismissed by remember { mutableStateOf(false) }

    val online = snapshot != null
    val homeItem = remember(nav) { nav.firstOrNull { !it.remote } ?: nav.first() }
    val initialUrl = remember(homeItem) { ASSET_BASE + homeItem.path }

    suspend fun probeAndUpdate(urlToProbe: String, allowAuto: Boolean): ServerSnapshot? {
        val wasOnline = snapshot != null
        checking = true
        var target = normalizeServerUrl(urlToProbe, config.defaultServer)
        var result = ServerProbe.probe(target)
        if (result == null && allowAuto) {
            for (candidate in ServerProbe.autoCandidates(context, target)) {
                if (candidate == target) continue
                val r = ServerProbe.probe(candidate, 700)
                if (r != null) {
                    result = r
                    break
                }
            }
        }
        if (result != null) {
            target = result.url
            if (serverUrl != target) {
                serverUrl = target
                prefs.edit().putString("server_url", target).apply()
            }
        }
        snapshot = result
        checking = false
        if (result != null && blockedPath != null) {
            val path = blockedPath!!
            blockedPath = null
            webView?.loadUrl(result.url.trimEnd('/') + path)
        } else if (result != null && !wasOnline) {
            // Refresh the bundled portal so live telemetry/catalog replace the offline snapshot.
            val w = webView
            if (w != null && w.url?.startsWith(ASSET_BASE) == true) w.reload()
        }
        return result
    }

    fun selectTab(item: NavItem) {
        activeTab = item.id
        if (item.remote) {
            if (snapshot != null) {
                blockedPath = null
                webView?.loadUrl(serverUrl.trimEnd('/') + item.path)
            } else {
                blockedPath = item.path
            }
        } else {
            blockedPath = null
            webView?.loadUrl(ASSET_BASE + item.path)
        }
    }

    fun retryBlocked() {
        val path = blockedPath ?: return
        scope.launch {
            checking = true
            val r = ServerProbe.probe(serverUrl, 1200)
            snapshot = r
            checking = false
            if (r != null) {
                serverUrl = r.url
                prefs.edit().putString("server_url", r.url).apply()
                blockedPath = null
                bannerDismissed = false
                webView?.loadUrl(r.url.trimEnd('/') + path)
            }
        }
    }

    fun retryConnection() {
        scope.launch {
            checking = true
            val wasOnline = snapshot != null
            val r = ServerProbe.probe(serverUrl, 1200)
            snapshot = r
            checking = false
            if (r != null) {
                bannerDismissed = false
                if (blockedPath != null) {
                    val path = blockedPath!!
                    blockedPath = null
                    webView?.loadUrl(r.url.trimEnd('/') + path)
                } else if (!wasOnline) {
                    val w = webView
                    if (w != null && w.url?.startsWith(ASSET_BASE) == true) w.reload()
                }
            } else {
                Toast.makeText(context, "Still in local mode — server not reachable", Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun saveServer(raw: String) {
        val normalized = normalizeServerUrl(raw, config.defaultServer)
        serverUrl = normalized
        prefs.edit().putString("server_url", normalized).apply()
        showSettings = false
        bannerDismissed = false
        scope.launch { probeAndUpdate(normalized, allowAuto = false) }
    }

    LaunchedEffect(Unit) {
        probeAndUpdate(serverUrl, allowAuto = true)
    }

    LaunchedEffect(Unit) {
        while (isActive) {
            delay(12000)
            if (!checking) {
                val wasOnline = snapshot != null
                val r = ServerProbe.probe(serverUrl, 900)
                snapshot = r
                if (r != null && !wasOnline) {
                    val w = webView
                    if (blockedPath == null && w != null && w.url?.startsWith(ASSET_BASE) == true) w.reload()
                }
                if (r != null) {
                    if (serverUrl != r.url) {
                        serverUrl = r.url
                        prefs.edit().putString("server_url", r.url).apply()
                    }
                    if (blockedPath != null) {
                        val path = blockedPath!!
                        blockedPath = null
                        webView?.loadUrl(r.url.trimEnd('/') + path)
                    }
                }
            }
        }
    }

    BackHandler(enabled = true) {
        val w = webView
        if (w != null && w.canGoBack()) w.goBack() else {
            val activity = context as? android.app.Activity
            activity?.finish()
        }
    }

    Box(Modifier.fillMaxSize().background(Ground)) {
        FlashBackground(Modifier.matchParentSize())

        Column(Modifier.fillMaxSize()) {
            TopHeader(
                config = config,
                online = online,
                checking = checking,
                onClickSettings = { showSettings = true }
            )
            ShimmerRule(Modifier.fillMaxWidth().height(1.dp))
            NavBar(nav = nav, activeId = activeTab, onSelect = ::selectTab)
            if (!online && !checking && !bannerDismissed) {
                OfflineBanner(
                    onRetry = ::retryConnection,
                    onDismiss = { bannerDismissed = true }
                )
            }

            Box(Modifier.fillMaxWidth().weight(1f)) {
                WebViewHost(
                    initialUrl = initialUrl,
                    serverUrl = serverUrl,
                    online = online,
                    statusJson = snapshot?.statusJson,
                    catalogJson = snapshot?.catalogJson,
                    modifier = Modifier.fillMaxSize(),
                    onWebViewReady = { webView = it },
                    onPageStarted = { url ->
                        loadProgress = 0f
                        blockedPath = null
                        val uri = try { Uri.parse(url) } catch (_: Exception) { null }
                        val p = uri?.path ?: "/"
                        val isSearch = uri?.getQueryParameter("focus") == "search"
                        val match = nav.firstOrNull { item ->
                            when {
                                item.id == "home" -> (p == "/" || p == "/index.html") && !isSearch
                                item.id == "search" -> (p == "/" || p == "/index.html") && isSearch
                                item.remote -> isRemoteServicePath(p) &&
                                    (p == item.path.trimEnd('/') || p.startsWith(item.path))
                                else -> p == item.path || "/${item.path.trimStart('/')}" == p
                            }
                        }
                        if (match != null) activeTab = match.id
                    },
                    onPageFinished = { loadProgress = 1f },
                    onProgress = { p -> loadProgress = p / 100f },
                    onDynamicOffline = { path ->
                        blockedPath = path
                        val match = nav.firstOrNull { item ->
                            item.remote && (path == item.path.trimEnd('/') || path.startsWith(item.path))
                        }
                        if (match != null) activeTab = match.id
                    },
                    onBridgeRetry = { retryConnection() },
                    onBridgeSettings = { showSettings = true }
                )

                val animatedProgress by animateFloatAsState(
                    targetValue = loadProgress.coerceIn(0f, 1f),
                    animationSpec = tween(180),
                    label = "progress"
                )
                if (animatedProgress in 0.01f..0.995f) {
                    Box(
                        Modifier.fillMaxWidth(animatedProgress)
                            .height(2.dp)
                            .background(
                                Brush.horizontalGradient(listOf(AmberDim, Amber, Ink)),
                                RectangleShape
                            )
                            .align(Alignment.TopStart)
                    )
                }

                val pending = blockedPath
                if (pending != null) {
                    ServiceOfflineOverlay(
                        path = pending,
                        checking = checking,
                        onRetry = ::retryBlocked,
                        onSettings = { showSettings = true },
                        onHome = { selectTab(homeItem) }
                    )
                }
            }
        }

        if (showSettings) {
            SettingsDialog(
                config = config,
                currentUrl = serverUrl,
                snapshot = snapshot,
                checking = checking,
                onDismiss = { showSettings = false },
                onSave = ::saveServer
            )
        }
    }
}

@Composable
private fun FlashBackground(modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "background")
    val glow by transition.animateFloat(
        initialValue = 0.07f,
        targetValue = 0.16f,
        animationSpec = infiniteRepeatable(
            animation = tween(4200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "glow"
    )
    Canvas(modifier = modifier) {
        drawRect(brush = Brush.verticalGradient(listOf(Ground, Color(0xFF0D0D11), Ground)))
        val center = Offset(size.width * 0.86f, size.height * 0.04f)
        val radius = size.width * 0.85f
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(Amber.copy(alpha = glow), Color.Transparent),
                center = center,
                radius = radius
            ),
            radius = radius,
            center = center
        )
        val step = 30.dp.toPx()
        val grid = Color.White.copy(alpha = 0.032f)
        var x = 0f
        while (x < size.width) {
            drawLine(grid, Offset(x, 0f), Offset(x, size.height), strokeWidth = 1f)
            x += step
        }
        var y = 0f
        while (y < size.height) {
            drawLine(grid, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
            y += step
        }
    }
}

@Composable
private fun ShimmerRule(modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "shimmer")
    val shift by transition.animateFloat(
        initialValue = -0.4f,
        targetValue = 1.4f,
        animationSpec = infiniteRepeatable(
            animation = tween(3200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "shimmerShift"
    )
    Canvas(modifier = modifier) {
        drawRect(Color.White.copy(alpha = 0.10f))
        val band = size.width * 0.34f
        val cx = size.width * shift
        val start = (cx - band / 2f).coerceAtLeast(0f)
        val end = (cx + band / 2f).coerceAtMost(size.width)
        if (end > start) {
            drawRect(
                brush = Brush.horizontalGradient(
                    listOf(Color.Transparent, Amber.copy(alpha = 0.85f), Color.Transparent),
                    startX = start,
                    endX = end
                ),
                topLeft = Offset(start, 0f),
                size = Size(end - start, size.height)
            )
        }
    }
}

@Composable
private fun LogoMark(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        drawRect(Ground)
        drawRect(
            color = AmberDeep,
            topLeft = Offset(w * 0.06f, h * 0.06f),
            size = Size(w * 0.88f, h * 0.88f),
            style = Stroke(width = 1.dp.toPx())
        )
        val stroke = Stroke(width = 2.dp.toPx(), join = StrokeJoin.Miter, cap = StrokeCap.Square)
        val top = Path().apply {
            moveTo(w * 0.20f, h * 0.42f)
            lineTo(w * 0.50f, h * 0.24f)
            lineTo(w * 0.80f, h * 0.42f)
            lineTo(w * 0.50f, h * 0.60f)
            close()
        }
        drawPath(top, Amber, style = stroke)
        val mid = Path().apply {
            moveTo(w * 0.20f, h * 0.57f)
            lineTo(w * 0.50f, h * 0.75f)
            lineTo(w * 0.80f, h * 0.57f)
        }
        drawPath(mid, Amber, style = stroke)
        val low = Path().apply {
            moveTo(w * 0.20f, h * 0.72f)
            lineTo(w * 0.50f, h * 0.90f)
            lineTo(w * 0.80f, h * 0.72f)
        }
        drawPath(low, Amber.copy(alpha = 0.55f), style = stroke)
        drawRect(
            color = Red,
            topLeft = Offset(w * 0.455f, h * 0.12f),
            size = Size(w * 0.09f, h * 0.045f)
        )
    }
}

@Composable
private fun TopHeader(
    config: AppConfig,
    online: Boolean,
    checking: Boolean,
    onClickSettings: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth()
            .background(Ground.copy(alpha = 0.92f))
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        LogoMark(Modifier.size(34.dp))
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = config.appName,
                color = Ink,
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.4.sp,
                fontFamily = HostGrotesk,
                maxLines = 1
            )
            Text(
                text = config.nodeLabel,
                color = Muted,
                fontSize = 8.5.sp,
                letterSpacing = 1.1.sp,
                fontFamily = HostGrotesk,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.width(8.dp))
        StatusPill(online = online, checking = checking, onClick = onClickSettings)
    }
}

@Composable
private fun StatusPill(online: Boolean, checking: Boolean, onClick: () -> Unit) {
    val transition = rememberInfiniteTransition(label = "statusPulse")
    val pulse by transition.animateFloat(
        initialValue = 0.35f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(1100, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse"
    )
    val label = when {
        checking -> "SYNCING"
        online -> "LINK ONLINE"
        else -> "LOCAL MODE"
    }
    val dotColor = when {
        checking -> AmberDim
        online -> Amber
        else -> Red
    }
    val borderColor = when {
        online -> AmberDim
        else -> Line
    }
    Row(
        modifier = Modifier
            .background(if (online) Amber.copy(alpha = 0.10f) else Surface2, RectangleShape)
            .border(1.dp, borderColor, RectangleShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier.size(6.dp)
                .background(dotColor.copy(alpha = if (checking) 0.3f else pulse), RectangleShape)
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = label,
            color = if (online || checking) Amber else Ink.copy(alpha = 0.88f),
            fontSize = 9.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 1.2.sp,
            fontFamily = HostGrotesk,
            maxLines = 1
        )
    }
}

@Composable
private fun NavBar(nav: List<NavItem>, activeId: String, onSelect: (NavItem) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth()
            .background(Surface.copy(alpha = 0.94f))
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        nav.forEach { item ->
            val selected = item.id == activeId
            val textColor by androidx.compose.animation.animateColorAsState(
                targetValue = if (selected) Amber else Muted,
                animationSpec = tween(180),
                label = "tabColor"
            )
            val indicator by animateDpAsState(
                targetValue = if (selected) 26.dp else 0.dp,
                animationSpec = tween(220, easing = FastOutSlowInEasing),
                label = "tabIndicator"
            )
            Column(
                modifier = Modifier
                    .clickable { onSelect(item) }
                    .background(if (selected) Surface2 else Color.Transparent, RectangleShape)
                    .padding(horizontal = 8.dp, vertical = 9.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = item.label,
                    color = textColor,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 1.1.sp,
                    fontFamily = HostGrotesk,
                    maxLines = 1
                )
                Spacer(Modifier.height(6.dp))
                Box(
                    Modifier.width(indicator)
                        .height(2.dp)
                        .background(Amber, RectangleShape)
                )
            }
        }
    }
    Box(Modifier.fillMaxWidth().height(1.dp).background(Line))
}

@Composable
private fun OfflineBanner(onRetry: () -> Unit, onDismiss: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth()
            .background(Surface2)
            .border(width = 1.dp, color = AmberDeep)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(6.dp).background(Red, RectangleShape))
        Spacer(Modifier.width(4.dp))
        Column(Modifier.weight(1f)) {
            Text(
                "LOCAL MODE",
                color = Amber,
                fontSize = 9.5.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 1.2.sp,
                fontFamily = HostGrotesk
            )
            Text(
                "Bundled guides ready · Wiki, Files, Maps need the server",
                color = Muted,
                fontSize = 11.sp,
                fontFamily = HostGrotesk,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        Text(
            "RETRY",
            color = Amber,
            fontSize = 9.5.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 1.1.sp,
            fontFamily = HostGrotesk,
            modifier = Modifier.clickable(onClick = onRetry).padding(horizontal = 8.dp, vertical = 8.dp)
        )
        Text(
            "×",
            color = Muted,
            fontSize = 18.sp,
            fontFamily = HostGrotesk,
            modifier = Modifier.clickable(onClick = onDismiss).padding(horizontal = 6.dp, vertical = 2.dp)
        )
    }
}

@Composable
private fun ServiceOfflineOverlay(
    path: String,
    checking: Boolean,
    onRetry: () -> Unit,
    onSettings: () -> Unit,
    onHome: () -> Unit
) {
    val transition = rememberInfiniteTransition(label = "offlinePulse")
    val pulse by transition.animateFloat(
        initialValue = 0.35f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(1000, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "offlineDot"
    )
    Box(
        modifier = Modifier.fillMaxSize()
            .background(Ground)
            .padding(18.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier.fillMaxWidth()
                .background(Surface)
                .border(1.dp, AmberDeep)
                .padding(20.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(7.dp).background(Red.copy(alpha = pulse), RectangleShape))
                Spacer(Modifier.width(8.dp))
                Text(
                    "MODULE / OFFLINE",
                    color = Amber,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 1.3.sp,
                    fontFamily = HostGrotesk
                )
            }
            Spacer(Modifier.height(12.dp))
            Text(
                "Server standing by",
                color = Ink,
                fontSize = 25.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.4).sp,
                fontFamily = HostGrotesk
            )
            Spacer(Modifier.height(8.dp))
            Text(
                "This module lives on the IIAB field server. Start the stack on the host phone " +
                    "(iiab-termux start) and join IIAB-Field, or point the app at the host in settings. " +
                    "The bundled guides remain available offline.",
                color = Muted,
                fontSize = 13.sp,
                lineHeight = 19.sp,
                fontFamily = HostGrotesk
            )
            Spacer(Modifier.height(14.dp))
            Row(
                modifier = Modifier.fillMaxWidth()
                    .background(Surface2)
                    .border(1.dp, Line)
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "REQUEST",
                    color = Dim,
                    fontSize = 9.sp,
                    letterSpacing = 1.1.sp,
                    fontFamily = HostGrotesk
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    path,
                    color = BlueLit,
                    fontSize = 11.sp,
                    fontFamily = MonoFamily,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    "LINK DOWN",
                    color = Red,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 1.0.sp,
                    fontFamily = HostGrotesk
                )
            }
            Spacer(Modifier.height(16.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                EButton(
                    label = if (checking) "CHECKING" else "RETRY LINK",
                    primary = true,
                    modifier = Modifier.weight(1f),
                    onClick = { if (!checking) onRetry() }
                )
                EButton(
                    label = "SETTINGS",
                    accent = true,
                    modifier = Modifier.weight(1f),
                    onClick = onSettings
                )
            }
            Spacer(Modifier.height(8.dp))
            EButton(
                label = "RETURN TO LOCAL HOME",
                modifier = Modifier.fillMaxWidth(),
                onClick = onHome
            )
        }
    }
}

@Composable
private fun SettingsDialog(
    config: AppConfig,
    currentUrl: String,
    snapshot: ServerSnapshot?,
    checking: Boolean,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var text by remember(currentUrl) { mutableStateOf(currentUrl) }
    var scanning by remember { mutableStateOf(false) }

    val statusLabel = when {
        checking -> "PROBING SERVER…"
        snapshot != null -> "LINK ONLINE · ${snapshot.deviceIp.ifBlank { "OK" }}"
        else -> "LOCAL MODE · SERVER OFFLINE"
    }
    val statusColor = when {
        checking -> AmberDim
        snapshot != null -> Amber
        else -> Red
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier.fillMaxSize()
                .background(Color.Black.copy(alpha = 0.62f))
                .padding(18.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier.fillMaxWidth()
                    .background(Surface)
                    .border(1.dp, Line)
                    .verticalScroll(rememberScrollState())
                    .padding(18.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(7.dp).background(statusColor, RectangleShape))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "NODE CONFIG / SERVER ADDRESS",
                        color = Amber,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 1.3.sp,
                        fontFamily = HostGrotesk
                    )
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    "Server address",
                    color = Ink,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-0.4).sp,
                    fontFamily = HostGrotesk
                )
                Spacer(Modifier.height(12.dp))
                BasicTextField(
                    value = text,
                    onValueChange = { text = it },
                    singleLine = true,
                    textStyle = TextStyle(
                        color = Ink,
                        fontSize = 14.sp,
                        fontFamily = HostGrotesk
                    ),
                    cursorBrush = SolidColor(Amber),
                    modifier = Modifier.fillMaxWidth()
                        .background(Surface2, RectangleShape)
                        .border(1.dp, AmberDim, RectangleShape)
                        .padding(horizontal = 12.dp, vertical = 13.dp),
                    decorationBox = { inner ->
                        Box {
                            if (text.isEmpty()) {
                                Text(
                                    "http://172.21.42.117:8080/",
                                    color = Dim,
                                    fontSize = 14.sp,
                                    fontFamily = HostGrotesk
                                )
                            }
                            inner()
                        }
                    }
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    "Host phone: http://127.0.0.1:8080/ works on the phone running the server.\n" +
                        "Client phones: enter the host's hotspot address (shown in the host portal status) " +
                        "or tap AUTO to scan localhost and the network gateway. If no port is given, :8080 is assumed.",
                    color = Muted,
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                    fontFamily = HostGrotesk
                )
                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth()
                        .background(Surface2)
                        .border(1.dp, Line)
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "STATUS",
                        color = Dim,
                        fontSize = 9.sp,
                        letterSpacing = 1.1.sp,
                        fontFamily = HostGrotesk
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        statusLabel,
                        color = statusColor,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 1.0.sp,
                        fontFamily = HostGrotesk,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                }
                Spacer(Modifier.height(14.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    EButton(
                        label = "SAVE & CONNECT",
                        primary = true,
                        modifier = Modifier.weight(1f),
                        onClick = { onSave(text) }
                    )
                    EButton(
                        label = if (scanning) "SCANNING" else "AUTO",
                        accent = true,
                        modifier = Modifier.weight(1f),
                        onClick = {
                            if (!scanning) {
                                scanning = true
                                scope.launch {
                                    var found: String? = null
                                    for (candidate in ServerProbe.autoCandidates(context, text)) {
                                        val r = ServerProbe.probe(candidate, 650)
                                        if (r != null) {
                                            found = r.url
                                            break
                                        }
                                    }
                                    scanning = false
                                    if (found != null) {
                                        text = found
                                        Toast.makeText(context, "Found server at $found", Toast.LENGTH_SHORT).show()
                                    } else {
                                        Toast.makeText(context, "No IIAB server found", Toast.LENGTH_SHORT).show()
                                    }
                                }
                            }
                        }
                    )
                }
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    EButton(
                        label = "LOCALHOST",
                        modifier = Modifier.weight(1f),
                        onClick = { text = config.defaultServer }
                    )
                    EButton(
                        label = "CANCEL",
                        modifier = Modifier.weight(1f),
                        onClick = onDismiss
                    )
                }

                Spacer(Modifier.height(18.dp))
                Box(Modifier.fillMaxWidth().height(1.dp).background(Line))
                Spacer(Modifier.height(14.dp))
                Text(
                    "EXTENSIBILITY / MODULES",
                    color = Amber,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 1.3.sp,
                    fontFamily = HostGrotesk
                )
                Spacer(Modifier.height(8.dp))
                config.modules.forEach { module ->
                    ModuleRow(module)
                    Spacer(Modifier.height(8.dp))
                }
                Text(
                    "Tabs and modules are data-driven from assets/config.json. Add a nav entry or module " +
                        "description to extend the shell without touching the activity code.",
                    color = Dim,
                    fontSize = 11.sp,
                    lineHeight = 16.sp,
                    fontFamily = HostGrotesk
                )
            }
        }
    }
}

@Composable
private fun ModuleRow(module: ModuleInfo) {
    Row(
        modifier = Modifier.fillMaxWidth()
            .background(Surface2.copy(alpha = 0.6f), RectangleShape)
            .border(1.dp, Line, RectangleShape)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.Top
    ) {
        Box(
            Modifier.padding(top = 4.dp)
                .size(5.dp)
                .background(if (module.enabled) Amber else Dim, RectangleShape)
        )
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(
                module.name.uppercase(),
                color = if (module.enabled) Ink else Muted,
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 1.0.sp,
                fontFamily = HostGrotesk
            )
            Text(
                module.description,
                color = Muted,
                fontSize = 11.sp,
                lineHeight = 15.sp,
                fontFamily = HostGrotesk
            )
        }
        Text(
            module.id.uppercase(),
            color = Dim,
            fontSize = 8.5.sp,
            letterSpacing = 1.0.sp,
            fontFamily = MonoFamily
        )
    }
}

@Composable
fun EButton(
    label: String,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    accent: Boolean = false,
    onClick: () -> Unit
) {
    val bg = if (primary) Amber else Color.Transparent
    val fg = when {
        primary -> Ground
        accent -> Amber
        else -> Muted
    }
    val stroke = if (primary) Amber else if (accent) AmberDim else Line
    Box(
        modifier = modifier
            .height(44.dp)
            .background(bg, RectangleShape)
            .border(1.dp, stroke, RectangleShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = fg,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 1.1.sp,
            fontFamily = HostGrotesk,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
