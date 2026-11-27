# =========================================================
# 1. WebView 桥接保护（核心，防止混淆后 JS 找不到原生方法）
# =========================================================
-keepclassmembers class com.sky.portal.MainActivity$NativeBridge {
    public *;
}
-keepclassmembers class com.sky.portal.FloatingWindowService$FloatBridge {
    public *;
}
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}

# 继承 WebView 客户端的方法保留
-keepclassmembers class * extends android.webkit.WebViewClient {
    public *;
}
-keepclassmembers class * extends android.webkit.WebChromeClient {
    public *;
}

# =========================================================
# 2. 极致压缩：剔除所有 Log 输出（Release 包绝对干净）
# =========================================================
-assumenosideeffects class android.util.Log {
    public static *** d(...);
    public static *** v(...);
    public static *** i(...);
    public static *** w(...);
    public static *** e(...);
}

# =========================================================
# 3. 基础 Android 组件防混淆（防止系统找不到组件报错）
# =========================================================
# 保留 Activity, Service 等基本组件（R8 默认会保留，写出来更稳妥）
-keep public class * extends android.app.Activity
-keep public class * extends android.app.Service
-keep public class * extends android.content.BroadcastReceiver

# 保留自定义 View（悬浮窗如果用了纯 Java 写的 View）
-keep public class * extends android.view.View {
    public <init>(android.content.Context);
    public <init>(android.content.Context, android.util.AttributeSet);
    public <init>(android.content.Context, android.util.AttributeSet, int);
}

# =========================================================
# 4. 序列化与 JSON（如果原生有解析 JSON 的逻辑）
# =========================================================
-keep class org.json.** { *; }

# =========================================================
# 5. AppCompat / Material 提示（可选，R8 默认已经处理好了）
# =========================================================
-keep class androidx.appcompat.** { *; }
-keep class com.google.android.material.** { *; }