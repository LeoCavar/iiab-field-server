package com.iiab.offline

import android.content.Context
import android.net.Uri
import org.json.JSONObject

data class NavItem(
    val id: String,
    val label: String,
    val path: String,
    val remote: Boolean
)

data class ModuleInfo(
    val id: String,
    val name: String,
    val enabled: Boolean,
    val description: String
)

data class AppConfig(
    val appName: String,
    val nodeLabel: String,
    val defaultServer: String,
    val nav: List<NavItem>,
    val modules: List<ModuleInfo>
)

/**
 * Extensibility seam: the app shell is driven by assets/config.json.
 * Add a tab to `nav` or a module to `modules` and the UI picks it up at runtime.
 */
object ConfigLoader {
    private val fallbackNav = listOf(
        NavItem("home", "HOME", "index.html", false),
        NavItem("search", "SEARCH", "index.html?focus=search", false),
        NavItem("wiki", "WIKI", "/wiki/", true),
        NavItem("files", "FILES", "/files/", true),
        NavItem("maps", "MAPS", "/maps/", true),
        NavItem("msgs", "MSGS", "/messages/", true),
        NavItem("comms", "COMMS", "/comms.html", false)
    )

    fun load(context: Context): AppConfig {
        val raw = try {
            context.assets.open("config.json").bufferedReader(Charsets.UTF_8).use { it.readText() }
        } catch (_: Exception) {
            return fallbackConfig()
        }
        return try {
            parse(raw)
        } catch (_: Exception) {
            fallbackConfig()
        }
    }

    private fun fallbackConfig(): AppConfig = AppConfig(
        appName = "IIAB FIELD",
        nodeLabel = "NODE 01 / OFFLINE FIELD SERVER",
        defaultServer = "http://127.0.0.1:8080/",
        nav = fallbackNav,
        modules = listOf(
            ModuleInfo("portal", "Portal & Search", true, "Bundled offline guides and catalog search."),
            ModuleInfo("wiki", "Kiwix Library", true, "ZIM full-text search collections."),
            ModuleInfo("files", "Read-only Shelf", true, "Curated PDFs, RFCs and manuals."),
            ModuleInfo("maps", "Offline Maps", true, "PMTiles vector maps."),
            ModuleInfo("messages", "Local Board", true, "Short hotspot notes.")
        )
    )

    private fun parse(raw: String): AppConfig {
        val root = JSONObject(raw)
        val defaultServer = normalizeServerUrl(
            root.optString("defaultServer", "http://127.0.0.1:8080/"),
            "http://127.0.0.1:8080/"
        )
        val navList = mutableListOf<NavItem>()
        val navArray = root.optJSONArray("nav")
        if (navArray != null) {
            for (i in 0 until navArray.length()) {
                val o = navArray.optJSONObject(i) ?: continue
                val id = o.optString("id").trim()
                val label = o.optString("label").trim()
                val path = o.optString("path").trim()
                if (id.isEmpty() || label.isEmpty() || path.isEmpty()) continue
                navList.add(NavItem(id, label, path, o.optBoolean("remote", false)))
            }
        }
        val modules = mutableListOf<ModuleInfo>()
        val modArray = root.optJSONArray("modules")
        if (modArray != null) {
            for (i in 0 until modArray.length()) {
                val o = modArray.optJSONObject(i) ?: continue
                modules.add(
                    ModuleInfo(
                        id = o.optString("id"),
                        name = o.optString("name"),
                        enabled = o.optBoolean("enabled", true),
                        description = o.optString("description")
                    )
                )
            }
        }
        val fallback = fallbackConfig()
        return AppConfig(
            appName = root.optString("appName", fallback.appName),
            nodeLabel = root.optString("nodeLabel", fallback.nodeLabel),
            defaultServer = defaultServer,
            nav = if (navList.isEmpty()) fallback.nav else navList,
            modules = if (modules.isEmpty()) fallback.modules else modules
        )
    }
}

fun normalizeServerUrl(raw: String?, default: String): String {
    var value = raw?.trim().orEmpty()
    if (value.isEmpty()) return default
    if (!Regex("^[a-zA-Z][a-zA-Z0-9+.-]*://.*").matches(value)) value = "http://$value"
    val uri = try { Uri.parse(value) } catch (_: Exception) { return default }
    var scheme = uri.scheme?.lowercase()
    if (scheme != "http" && scheme != "https") scheme = "http"
    var authority = uri.encodedAuthority ?: return default
    if (authority.isEmpty()) return default
    if (authority.indexOf(':') < 0) authority = "$authority:8080"
    return "$scheme://$authority/"
}
