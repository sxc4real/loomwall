# Keep WebView JS bridge safe
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}

# Keep Android entry points & wallpaper service
-keep class dev.loomwall.app.LoomWallApp { *; }
-keep class dev.loomwall.app.MainActivity { *; }
-keep class dev.loomwall.app.PreviewActivity { *; }
-keep class dev.loomwall.app.service.LoomWallpaperService { *; }
-keep class dev.loomwall.app.service.LoomWallpaperService$* { *; }

# Keep ZXing QR code writer classes used at runtime
-dontwarn com.google.zxing.**
