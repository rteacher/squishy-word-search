# WebView JavaScript bridge: keep every @JavascriptInterface method (called by name from index.html)
-keepattributes JavascriptInterface
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
-keep class com.classgames.squishywordsearch.MainActivity$Speech { *; }
