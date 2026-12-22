#!/data/data/com.termux/files/usr/bin/bash
# Build IIAB Field APK v2.2 (com.iiab.offline) entirely on-device with
# aapt + javac + d8 + apksigner. No Gradle / Android Studio required.
set -eu
PREFIX="${PREFIX:-/data/data/com.termux/files/usr}"
APP="$PREFIX/share/iiab-app"
SRC="$HOME/iiab-termux"
mkdir -p "$APP"/{src/com/iiab/offline,res/mipmap,res/mipmap-anydpi-v26,res/values,assets,gen,classes,build}
cp "$SRC/www/portal/icon-192.png" "$APP/res/mipmap/ic_launcher.png"
cp "$SRC/www/portal/icon-foreground.png" "$APP/res/mipmap/ic_launcher_fg.png"

cat >"$APP/res/mipmap-anydpi-v26/ic_launcher.xml" <<'EOF'
<?xml version="1.0" encoding="utf-8"?>
<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">
    <background android:drawable="@color/ic_launcher_bg"/>
    <foreground android:drawable="@mipmap/ic_launcher_fg"/>
</adaptive-icon>
EOF

cat >"$APP/res/values/colors.xml" <<'EOF'
<?xml version="1.0" encoding="utf-8"?>
<resources><color name="ic_launcher_bg">#09090B</color></resources>
EOF

cat >"$APP/AndroidManifest.xml" <<'EOF'
<?xml version="1.0" encoding="utf-8"?>
<manifest xmlns:android="http://schemas.android.com/apk/res/android"
    package="com.iiab.offline"
    android:versionCode="4"
    android:versionName="2.2">
    <uses-sdk android:minSdkVersion="21" android:targetSdkVersion="33"/>
    <uses-permission android:name="android.permission.INTERNET"/>
    <uses-permission android:name="android.permission.ACCESS_NETWORK_STATE"/>
    <application
        android:label="@string/app_name"
        android:icon="@mipmap/ic_launcher"
        android:theme="@android:style/Theme.Material.NoActionBar"
        android:usesCleartextTraffic="true"
        android:allowBackup="false">
        <activity android:name=".MainActivity" android:exported="true">
            <intent-filter>
                <action android:name="android.intent.action.MAIN"/>
                <category android:name="android.intent.category.LAUNCHER"/>
            </intent-filter>
        </activity>
    </application>
</manifest>
EOF

cat >"$APP/res/values/strings.xml" <<'EOF'
<?xml version="1.0" encoding="utf-8"?>
<resources><string name="app_name">IIAB Offline</string></resources>
EOF

cat >"$APP/src/com/iiab/offline/MainActivity.java" <<'EOF'
package com.iiab.offline;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.ActivityNotFoundException;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.webkit.DownloadListener;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

public class MainActivity extends Activity {
    private static final String PREFS = "iiab";
    private static final String KEY_SERVER = "server_url";
    private static final String DEFAULT_SERVER = "http://127.0.0.1:8080/";
    private static final String OFFLINE_PAGE = "file:///android_asset/offline.html";
    private static final int COLOR_GROUND = 0xFF09090B;
    private static final int COLOR_SURFACE = 0xFF0F0F12;
    private static final int COLOR_INK = 0xFFFAFAFA;
    private static final int COLOR_MUTED = 0xFF9F9FA9;
    private static final int COLOR_ACCENT = 0xFFD5B465;
    private static final int COLOR_LINE = 0xFF27272A;
    private static final int COLOR_CARD2 = 0xFF18181B;

    private WebView web;
    private String baseUrl = DEFAULT_SERVER;
    private LinearLayout activeTabWrap;
    private TextView activeTabText;
    private View activeTabBar;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        loadBaseUrl();

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(COLOR_GROUND);

        // Top navigation bar: quick entries + fixed settings gear.
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setBackgroundColor(COLOR_GROUND);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(0, dp(2), 0, 0);

        HorizontalScrollView scroller = new HorizontalScrollView(this);
        scroller.setHorizontalScrollBarEnabled(false);
        scroller.setFocusable(false);
        scroller.setFocusableInTouchMode(false);
        if (Build.VERSION.SDK_INT >= 26) scroller.setDefaultFocusHighlightEnabled(false);
        scroller.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        LinearLayout tabs = new LinearLayout(this);
        tabs.setOrientation(LinearLayout.HORIZONTAL);
        tabs.setFocusable(false);
        addTab(tabs, "HOME", "");
        addTab(tabs, "SEARCH", "?focus=search");
        addTab(tabs, "WIKI", "wiki/");
        addTab(tabs, "FILES", "files/");
        addTab(tabs, "MAPS", "maps/");
        addTab(tabs, "MSGS", "messages/");
        addTab(tabs, "COMMS", "comms.html");
        scroller.addView(tabs);
        bar.addView(scroller);

        TextView gear = new TextView(this);
        gear.setText("\u2699");
        gear.setTextColor(COLOR_ACCENT);
        gear.setTextSize(TypedValue.COMPLEX_UNIT_SP, 19);
        gear.setGravity(Gravity.CENTER);
        gear.setContentDescription("Server settings");
        gear.setFocusable(false);
        gear.setPadding(dp(12), dp(8), dp(12), dp(8));
        gear.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showSettings(); }
        });
        bar.addView(gear);
        root.addView(bar);

        View topRule = new View(this);
        topRule.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(1)));
        topRule.setBackgroundColor(COLOR_LINE);
        root.addView(topRule);

        web = new WebView(this);
        web.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        web.setBackgroundColor(COLOR_GROUND);
        web.setOverScrollMode(View.OVER_SCROLL_NEVER);

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setAllowFileAccessFromFileURLs(false);
        s.setAllowUniversalAccessFromFileURLs(false);
        s.setLoadWithOverviewMode(true);
        s.setUseWideViewPort(true);
        s.setCacheMode(WebSettings.LOAD_NO_CACHE);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        s.setUserAgentString(s.getUserAgentString() + " IIAB/2.2");

        web.addJavascriptInterface(new Bridge(), "Android");
        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, String url) {
                return handleUrl(view, url);
            }
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                if (request == null || request.getUrl() == null) return true;
                return handleUrl(view, request.getUrl().toString());
            }
            @Override
            public void onReceivedError(WebView view, WebResourceRequest req, WebResourceError err) {
                if (req != null && req.isForMainFrame()) showOffline();
            }
            @Override
            public void onReceivedError(WebView view, int code, String desc, String failingUrl) {
                if (failingUrl != null && failingUrl.equals(view.getUrl())) showOffline();
            }
        });
        web.setDownloadListener(new DownloadListener() {
            @Override
            public void onDownloadStart(String url, String userAgent, String contentDisposition,
                                        String mimetype, long contentLength) {
                if (isAllowed(url)) openExternal(url, mimetype);
            }
        });

        root.addView(web);
        setContentView(root);
        web.loadUrl(baseUrl);
    }

    private int dp(int v) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()));
    }

    private void addTab(LinearLayout parent, String label, final String suffix) {
        final LinearLayout item = new LinearLayout(this);
        item.setOrientation(LinearLayout.VERTICAL);
        item.setGravity(Gravity.CENTER);
        item.setClickable(true);
        item.setFocusable(false);
        item.setPadding(dp(1), 0, dp(1), 0);

        final TextView t = new TextView(this);
        t.setText(label);
        t.setTextColor(COLOR_MUTED);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10);
        t.setLetterSpacing(0.09f);
        t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        t.setSingleLine(true);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(6), dp(10), dp(6), dp(8));
        item.addView(t);

        final View line = new View(this);
        line.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(2)));
        line.setBackgroundColor(Color.TRANSPARENT);
        item.addView(line);

        item.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                activateTab(item, t, line);
                loadPath(suffix);
            }
        });
        parent.addView(item);
        if (activeTabWrap == null) activateTab(item, t, line);
    }

    private void activateTab(LinearLayout item, TextView t, View line) {
        if (activeTabText != null) activeTabText.setTextColor(COLOR_MUTED);
        if (activeTabBar != null) activeTabBar.setBackgroundColor(Color.TRANSPARENT);
        if (activeTabWrap != null) activeTabWrap.setBackgroundColor(Color.TRANSPARENT);
        activeTabWrap = item;
        activeTabText = t;
        activeTabBar = line;
        t.setTextColor(COLOR_ACCENT);
        line.setBackgroundColor(COLOR_ACCENT);
        item.setBackgroundColor(COLOR_SURFACE);
    }

    private void loadBaseUrl() {
        SharedPreferences sp = getSharedPreferences(PREFS, MODE_PRIVATE);
        baseUrl = normalizeServer(sp.getString(KEY_SERVER, DEFAULT_SERVER));
    }

    private void saveBaseUrl(String raw) {
        baseUrl = normalizeServer(raw);
        getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                .putString(KEY_SERVER, baseUrl).apply();
    }

    private String normalizeServer(String raw) {
        String s = raw == null ? "" : raw.trim();
        if (s.length() == 0) return DEFAULT_SERVER;
        if (!s.matches("^[a-zA-Z][a-zA-Z0-9+.-]*://.*")) s = "http://" + s;
        Uri u = Uri.parse(s);
        String scheme = u.getScheme();
        if (scheme == null || !(scheme.equalsIgnoreCase("http") || scheme.equalsIgnoreCase("https"))) {
            scheme = "http";
        }
        String authority = u.getEncodedAuthority();
        if (authority == null || authority.length() == 0) return DEFAULT_SERVER;
        if (authority.indexOf(':') < 0) authority = authority + ":8080";
        return scheme.toLowerCase() + "://" + authority + "/";
    }

    private boolean isAllowed(String url) {
        if (url == null) return false;
        if (url.startsWith("file:///android_asset/")) return true;
        try {
            Uri u = Uri.parse(url);
            Uri b = Uri.parse(baseUrl);
            String uh = u.getHost();
            String bh = b.getHost();
            if (uh == null || bh == null || !uh.equalsIgnoreCase(bh)) return false;
            int up = u.getPort();
            int bp = b.getPort();
            if (up == -1) up = u.getScheme() != null && u.getScheme().equalsIgnoreCase("https") ? 443 : 80;
            if (bp == -1) bp = b.getScheme() != null && b.getScheme().equalsIgnoreCase("https") ? 443 : 80;
            return up == bp;
        } catch (Exception e) {
            return false;
        }
    }

    private boolean handleUrl(WebView view, String url) {
        if (isAllowed(url)) {
            String path = Uri.parse(url).getPath();
            if (path != null && path.toLowerCase().endsWith(".pdf")) {
                openExternal(url, "application/pdf");
                return true;
            }
            return false;
        }
        Toast.makeText(this, "Offline server only: external links are blocked", Toast.LENGTH_SHORT).show();
        return true;
    }

    private void openExternal(String url, String mime) {
        try {
            Intent i = new Intent(Intent.ACTION_VIEW);
            Uri u = Uri.parse(url);
            if (mime != null && mime.length() > 0 && !mime.equals("application/octet-stream")) {
                i.setDataAndType(u, mime);
            } else {
                i.setData(u);
            }
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (ActivityNotFoundException e) {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            } catch (Exception e2) {
                Toast.makeText(this, "No PDF viewer or browser installed", Toast.LENGTH_LONG).show();
            }
        } catch (Exception e) {
            Toast.makeText(this, "Could not open file", Toast.LENGTH_SHORT).show();
        }
    }

    private void loadPath(String suffix) {
        if (web == null) return;
        web.loadUrl(baseUrl + suffix);
    }

    private void showOffline() {
        if (web != null) {
            web.loadUrl(OFFLINE_PAGE);
        }
    }

    private TextView actionButton(String label, int fg, int bg, int stroke,
                                  View.OnClickListener click) {
        TextView b = new TextView(this);
        b.setText(label);
        b.setTextColor(fg);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        b.setLetterSpacing(0.08f);
        b.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        b.setGravity(Gravity.CENTER);
        b.setPadding(dp(14), dp(11), dp(14), dp(11));
        b.setClickable(true);
        b.setFocusable(true);
        GradientDrawable g = new GradientDrawable();
        g.setColor(bg);
        g.setCornerRadius(0);
        if (stroke != 0) g.setStroke(dp(1), stroke);
        b.setBackground(g);
        b.setOnClickListener(click);
        return b;
    }

    private void showSettings() {
        final Dialog dialog = new Dialog(this);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackgroundColor(COLOR_SURFACE);
        box.setPadding(dp(20), dp(18), dp(20), dp(16));

        TextView eyebrow = new TextView(this);
        eyebrow.setText("NODE CONFIG / SERVER ADDRESS");
        eyebrow.setTextColor(COLOR_ACCENT);
        eyebrow.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10);
        eyebrow.setLetterSpacing(0.12f);
        eyebrow.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        box.addView(eyebrow);

        TextView title = new TextView(this);
        title.setText("Server address");
        title.setTextColor(COLOR_INK);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
        title.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        title.setLetterSpacing(-0.02f);
        title.setPadding(0, dp(6), 0, dp(12));
        box.addView(title);

        final EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        input.setText(baseUrl);
        input.setSelection(input.getText().length());
        input.setTextColor(COLOR_INK);
        input.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        input.setHint("http://172.21.42.117:8080/");
        input.setHintTextColor(COLOR_MUTED);
        input.setPadding(dp(12), dp(12), dp(12), dp(12));
        GradientDrawable fieldBg = new GradientDrawable();
        fieldBg.setColor(COLOR_CARD2);
        fieldBg.setCornerRadius(0);
        fieldBg.setStroke(dp(1), COLOR_LINE);
        input.setBackground(fieldBg);
        box.addView(input);

        TextView hint = new TextView(this);
        hint.setText("Host phone: http://127.0.0.1:8080/ works on the phone running the server.\n"
                + "Client phones: enter the host's hotspot address (shown in the host portal status), "
                + "for example http://172.21.42.117:8080/ \u2014 use the address actually shown.\n"
                + "If no port is given, :8080 is assumed.");
        hint.setTextColor(COLOR_MUTED);
        hint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        hint.setLineSpacing(dp(2), 1f);
        hint.setPadding(0, dp(10), 0, dp(4));
        box.addView(hint);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(14), 0, 0);

        TextView cancel = actionButton("CANCEL", COLOR_MUTED, Color.TRANSPARENT, COLOR_LINE,
                new View.OnClickListener() {
                    @Override public void onClick(View v) { dialog.dismiss(); }
                });
        TextView localhost = actionButton("LOCALHOST", COLOR_ACCENT, Color.TRANSPARENT, COLOR_LINE,
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        saveBaseUrl(DEFAULT_SERVER);
                        dialog.dismiss();
                        loadPath("");
                    }
                });
        TextView save = actionButton("SAVE", COLOR_GROUND, COLOR_ACCENT, 0,
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        saveBaseUrl(input.getText().toString());
                        dialog.dismiss();
                        loadPath("");
                    }
                });
        row.addView(cancel);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = dp(8);
        row.addView(localhost, lp);
        LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp2.leftMargin = dp(8);
        row.addView(save, lp2);
        box.addView(row);

        dialog.setContentView(box);
        Window w = dialog.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(COLOR_GROUND));
            int width = (int) (getResources().getDisplayMetrics().widthPixels * 0.92);
            w.setLayout(width, ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        dialog.show();
    }

    private class Bridge {
        @JavascriptInterface
        public void retry() {
            runOnUiThread(new Runnable() {
                @Override public void run() { loadPath(""); }
            });
        }
        @JavascriptInterface
        public void settings() {
            runOnUiThread(new Runnable() {
                @Override public void run() { showSettings(); }
            });
        }
    }

    @Override
    public void onBackPressed() {
        if (web != null && web.canGoBack()) {
            web.goBack();
        } else {
            super.onBackPressed();
        }
    }
}
EOF

cat >"$APP/assets/offline.html" <<'EOF'
<!doctype html><html lang="en"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>IIAB Offline</title>
<style>
:root{--ground:#09090b;--surface:#0f0f12;--card2:#18181b;--line:#27272a;--ink:#fafafa;--muted:#9f9fa9;--accent:#d5b465;--red:#e0361c}
*{box-sizing:border-box}
body{background:var(--ground);color:var(--ink);font:400 15px/1.5 system-ui,sans-serif;margin:0;padding:26px 20px;max-width:560px}
.eyebrow{color:var(--accent);font-size:10px;letter-spacing:.12em;text-transform:uppercase;font-weight:600;margin:0 0 10px}
h1{font-size:24px;font-weight:600;letter-spacing:-.02em;margin:0 0 12px}
p{color:var(--muted)}
b{color:var(--ink)}
code{background:var(--card2);padding:2px 6px;color:var(--accent);font-size:13px}
.plate{display:inline-block;border:1px solid var(--line);color:var(--red);font-size:10px;letter-spacing:.14em;padding:5px 9px;margin-bottom:18px;text-transform:uppercase}
.card{border:1px solid var(--line);background:var(--surface);padding:18px;margin:16px 0}
.card p{margin:8px 0}
.row{display:flex;gap:10px;flex-wrap:wrap;margin-top:16px}
button{background:var(--accent);color:#09090b;border:1px solid var(--accent);border-radius:0;padding:11px 16px;font-size:12px;font-weight:600;letter-spacing:.08em;text-transform:uppercase;cursor:pointer;font-family:inherit}
button.alt{background:transparent;color:var(--accent);border:1px solid var(--line)}
</style></head><body>
<p class="eyebrow">Offline field server · node 01</p>
<div class="plate">Link down · server unreachable</div>
<h1>Server not reachable</h1>
<div class="card">
<p>This phone cannot reach the IIAB field server. Common causes:</p>
<p><b>On the host phone:</b> the services are not started. Open Termux and run <code>iiab-termux start</code>.</p>
<p><b>On a client phone:</b> the server address still points at <code>127.0.0.1</code>, or you are not connected to the <code>IIAB-Field</code> hotspot. Join the hotspot, then tap <b>Server settings</b> and enter the host's hotspot address (for example <code>http://172.21.42.117:8080/</code> — use the address shown on the host portal).</p>
</div>
<div class="row">
<button type="button" onclick="if(window.Android){Android.retry();}else{location.reload();}">Retry</button>
<button type="button" class="alt" onclick="if(window.Android){Android.settings();}">Server settings</button>
</div>
</body></html>
EOF

echo "=== COMPILE RESOURCES ==="
cd "$APP"
rm -rf gen classes
mkdir -p gen classes build
rm -f build/unsigned.apk build/classes.dex
aapt package -f -m -J gen -M AndroidManifest.xml -S res -A assets -I android.jar -F build/unsigned.apk

echo "=== COMPILE JAVA ==="
javac --release 8 -cp android.jar -d classes \
  src/com/iiab/offline/*.java gen/com/iiab/offline/R.java 2>&1 | grep -v 'bootstrap class path' || true

echo "=== DEX ==="
d8 --lib android.jar --output build classes/com/iiab/offline/*.class

echo "=== ADD DEX ==="
cd build
aapt add -f unsigned.apk classes.dex

echo "=== SIGNING KEY ==="
if [ ! -s keystore.p12 ]; then
  openssl req -x509 -newkey rsa:2048 -keyout key.pem -out cert.pem -days 10000 -nodes \
    -subj "/CN=IIAB Offline" >/dev/null 2>&1
  openssl pkcs12 -export -in cert.pem -inkey key.pem -out keystore.p12 \
    -name iiab -passout pass:iiab2026 >/dev/null 2>&1
fi

echo "=== SIGN ==="
apksigner sign --ks keystore.p12 --ks-key-alias iiab \
  --ks-pass pass:iiab2026 --key-pass pass:iiab2026 \
  --v1-signing-enabled true --v2-signing-enabled true \
  --min-sdk-version 21 --out "$HOME/iiab-offline.apk" unsigned.apk

echo "=== VERIFY ==="
apksigner verify --min-sdk-version 21 --verbose "$HOME/iiab-offline.apk" 2>&1 | head -12
cp "$HOME/iiab-offline.apk" /sdcard/iiab-offline.apk
cp "$HOME/iiab-offline.apk" /sdcard/Download/iiab-offline.apk 2>/dev/null || true
ls -lh /sdcard/iiab-offline.apk
echo "DONE"
