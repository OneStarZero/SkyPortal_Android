package com.sky.portal;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.app.usage.UsageStats;
import android.app.usage.UsageStatsManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.PixelFormat;
import android.os.Build;
import android.os.IBinder;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

public class FloatingWindowService extends Service {

    private WindowManager windowManager;
    private View floatBall;
    private View panel;
    private WindowManager.LayoutParams ballParams;
    private WindowManager.LayoutParams panelParams;
    private WebView webView;

    @Override
    public void onCreate() {
        super.onCreate();
        startForeground(1001, buildNotification());
        windowManager = (WindowManager) getSystemService(WINDOW_SERVICE);
        initFloatBall();
        initPanel();
    }

    private Notification buildNotification() {
        String channelId = "skyportal_float";
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel ch = new NotificationChannel(channelId, "悬浮窗", NotificationManager.IMPORTANCE_LOW);
            NotificationManager nm = getSystemService(NotificationManager.class);
            if (nm != null) nm.createNotificationChannel(ch);
        }
        Notification.Builder b = (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) ? new Notification.Builder(this, channelId) : new Notification.Builder(this);
        return b.setContentTitle("SkyPortal 悬浮窗运行中").setSmallIcon(R.mipmap.ic_launcher).setOngoing(true).build();
    }

    private void initFloatBall() {
        floatBall = LayoutInflater.from(this).inflate(R.layout.view_float_ball, null);
        int type = (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY : WindowManager.LayoutParams.TYPE_PHONE;
        ballParams = new WindowManager.LayoutParams(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT, type, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS, PixelFormat.TRANSLUCENT);
        ballParams.gravity = Gravity.TOP | Gravity.START;
        ballParams.x = 100; ballParams.y = 300;
        windowManager.addView(floatBall, ballParams);
        floatBall.setOnTouchListener(new DragTouchListener());
        floatBall.setOnClickListener(v -> togglePanel());
    }

    private void initPanel() {
        panel = LayoutInflater.from(this).inflate(R.layout.view_float_panel, null);
        panelParams = new WindowManager.LayoutParams(260 * (int)getResources().getDisplayMetrics().density, WindowManager.LayoutParams.WRAP_CONTENT, ballParams.type, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT);
        panelParams.gravity = Gravity.CENTER;
        panel.setVisibility(View.GONE);
        windowManager.addView(panel, panelParams);

        webView = panel.findViewById(R.id.float_webview);
        webView.getSettings().setJavaScriptEnabled(true);
        webView.addJavascriptInterface(new FloatBridge(), "AndroidNative");
        webView.loadUrl("file:///android_asset/float.html");
    }

    private void togglePanel() { panel.setVisibility(panel.getVisibility() == View.GONE ? View.VISIBLE : View.GONE); }

    private class DragTouchListener implements View.OnTouchListener {
        private int initX, initY; private float touchX, touchY; private boolean moved;
        @Override public boolean onTouch(View v, MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN: initX = ballParams.x; initY = ballParams.y; touchX = e.getRawX(); touchY = e.getRawY(); moved = false; return false;
                case MotionEvent.ACTION_MOVE:
                    int dx = (int) (e.getRawX() - touchX); int dy = (int) (e.getRawY() - touchY);
                    if (Math.abs(dx) > 8 || Math.abs(dy) > 8) moved = true;
                    ballParams.x = initX + dx; ballParams.y = initY + dy; windowManager.updateViewLayout(floatBall, ballParams); return moved;
                case MotionEvent.ACTION_UP: return moved;
            } return false;
        }
    }

    @Override public IBinder onBind(Intent intent) { return null; }
    @Override public void onDestroy() { super.onDestroy(); if (floatBall != null) windowManager.removeView(floatBall); if (panel != null) windowManager.removeView(panel); }

    public class FloatBridge {
        // 实时抓取当前前台进程
        @JavascriptInterface
        public String getCurrentForegroundApp() {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                UsageStatsManager usm = (UsageStatsManager) getSystemService(Context.USAGE_STATS_SERVICE);
                long time = System.currentTimeMillis();
                List<UsageStats> appList = usm.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, time - 1000 * 60 * 60, time);
                if (appList != null && appList.size() > 0) {
                    SortedMap<Long, UsageStats> mySortedMap = new TreeMap<>();
                    for (UsageStats usageStats : appList) {
                        mySortedMap.put(usageStats.getLastTimeUsed(), usageStats);
                    }
                    if (!mySortedMap.isEmpty()) {
                        return mySortedMap.get(mySortedMap.lastKey()).getPackageName();
                    }
                }
            }
            return null;
        }

        // 悬浮窗内的动态过滤应用列表（用于手动切图）
        @JavascriptInterface
        public void pickSkyApps() {
            new Thread(() -> {
                try {
                    JSONArray jsonArray = new JSONArray();
                    PackageManager pm = getPackageManager();
                    List<ApplicationInfo> apps = pm.getInstalledApplications(PackageManager.GET_META_DATA);
                    for (ApplicationInfo app : apps) {
                        String appName = pm.getApplicationLabel(app).toString();
                        String pkgName = app.packageName;
                        if (appName.contains("光遇") || appName.toLowerCase().contains("sky") || pkgName.toLowerCase().contains("sky")) {
                            JSONObject obj = new JSONObject();
                            obj.put("appName", appName);
                            obj.put("packageName", pkgName);
                            jsonArray.put(obj);
                        }
                    }
                    final String js = "javascript:showNativeApps(" + jsonArray.toString() + ")";
                    new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> webView.evaluateJavascript(js, null));
                } catch (Exception e) { e.printStackTrace(); }
            }).start();
        }

        @JavascriptInterface
        public void getApkLevels(String pkg) {
            new Thread(() -> {
                try {
                    JSONArray levelsArray = new JSONArray();
                    PackageManager pm = getPackageManager();
                    ApplicationInfo ai = pm.getApplicationInfo(pkg, 0);
                    ZipFile zipFile = new ZipFile(ai.sourceDir);
                    Enumeration<? extends ZipEntry> entries = zipFile.entries();
                    while (entries.hasMoreElements()) {
                        ZipEntry entry = entries.nextElement();
                        String name = entry.getName();
                        if (name.toLowerCase().contains("/levels/") && name.endsWith("/objects.level.bin")) {
                            String[] parts = name.split("/");
                            JSONObject levelObj = new JSONObject();
                            levelObj.put("levelName", parts[parts.length - 2]);
                            levelObj.put("entryName", name);
                            levelObj.put("apkPath", ai.sourceDir);
                            levelsArray.put(levelObj);
                        }
                    }
                    zipFile.close();
                    final String js = "javascript:showApkLevels(" + levelsArray.toString() + ")";
                    new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> webView.evaluateJavascript(js, null));
                } catch (Exception e) { e.printStackTrace(); }
            }).start();
        }

        @JavascriptInterface
        public void extractLevelData(String apkPath, String entryName, String levelName) {
            new Thread(() -> {
                try {
                    ZipFile zipFile = new ZipFile(apkPath);
                    ZipEntry entry = zipFile.getEntry(entryName);
                    if (entry == null) return;
                    InputStream is = zipFile.getInputStream(entry);
                    ByteArrayOutputStream baos = new ByteArrayOutputStream();
                    byte[] buffer = new byte[8192];
                    int read;
                    while ((read = is.read(buffer)) != -1) baos.write(buffer, 0, read);
                    is.close(); zipFile.close();
                    String base64Data = android.util.Base64.encodeToString(baos.toByteArray(), android.util.Base64.NO_WRAP);
                    new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> webView.evaluateJavascript("javascript:loadLevelData('" + base64Data + "', '" + levelName + "')", null));
                } catch (Exception e) { e.printStackTrace(); }
            }).start();
        }

        @JavascriptInterface
        public void copyText(String text) {
            android.content.ClipboardManager cm = (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            cm.setPrimaryClip(android.content.ClipData.newPlainText("coord", text));
            new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> android.widget.Toast.makeText(FloatingWindowService.this, "已复制", android.widget.Toast.LENGTH_SHORT).show());
        }
    }
}