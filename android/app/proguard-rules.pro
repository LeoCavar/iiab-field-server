# Keep the Javascript bridge methods called from the bundled portal/offline pages.
-keepclassmembers class com.iiab.offline.MainActivity$Bridge {
    @android.webkit.JavascriptInterface <methods>;
}
-keepattributes JavascriptInterface
