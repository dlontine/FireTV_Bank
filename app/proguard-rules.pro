# Keep standard WebView and Activity rules
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
