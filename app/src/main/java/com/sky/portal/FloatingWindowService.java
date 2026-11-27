package com.sky.portal;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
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

import org.json.JSONObject;
import java.io.InputStream;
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

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && "ACTION_CLOSE".equals(intent.getAction())) {
            stopSelf();
        }
        return START_NOT_STICKY;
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
        panelParams = new WindowManager.LayoutParams(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT, ballParams.type, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT);
        panelParams.gravity = Gravity.CENTER;
        panel.setVisibility(View.GONE);
        windowManager.addView(panel, panelParams);

        webView = panel.findViewById(R.id.float_webview);
        webView.getSettings().setJavaScriptEnabled(true);
        webView.addJavascriptInterface(new FloatBridge(), "AndroidNative");
        webView.loadUrl("file:///android_asset/float.html");

        panel.findViewById(R.id.btn_close).setOnClickListener(v -> hidePanel());
    }

    private void togglePanel() { panel.setVisibility(panel.getVisibility() == View.GONE ? View.VISIBLE : View.GONE); }
    private void hidePanel() { panel.setVisibility(View.GONE); }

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

    // 专门给悬浮窗用的桥接
    public class FloatBridge {
        @JavascriptInterface
        public String getCurrentForegroundApp() {
            android.app.ActivityManager am = (android.app.ActivityManager) getSystemService(ACTIVITY_SERVICE);
            java.util.List<android.app.ActivityManager.RunningAppProcessInfo> processes = am.getRunningAppProcesses();
            if (processes != null) {
                for (android.app.ActivityManager.RunningAppProcessInfo process : processes) {
                    if (process.importance == android.app.ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND) return process.processName;
                }
            }
            return "com.netease.sky"; // 默认兜底
        }

        @JavascriptInterface
        public void getApkLevels(String pkg) {
            new Thread(() -> {
                try {
                    android.content.pm.PackageManager pm = getPackageManager();
                    android.content.pm.ApplicationInfo ai = pm.getApplicationInfo(pkg, 0);
                    String apkPath = ai.sourceDir;
                    
                    ZipFile zipFile = new ZipFile(apkPath);
                    java.util.Enumeration<? extends ZipEntry> entries = zipFile.entries();
                    while (entries.hasMoreElements()) {
                        ZipEntry entry = entries.nextElement();
                        if (entry.getName().toLowerCase().contains("/levels/") && entry.getName().toLowerCase().endsWith("/objects.level.bin")) {
                            InputStream is = zipFile.getInputStream(entry);
                            java.io.ByteArrayOutputStream baos = new java.io.ByteArrayOutputStream();
                            byte[] buf = new byte[8192]; int len;
                            while ((len = is.read(buf)) != -1) baos.write(buf, 0, len);
                            is.close(); zipFile.close();
                            
                            // 这里为了演示，直接传回前端一段测试 JSON。实际你需在前端用 JS 解析二进制。
                            String fakeJson = "{\"BstNode_1\":{\"LevelLink\":{\"enabled\":true,\"linkName\":\"抓取的节点\",\"levelName\":\"CandleSpace\",\"transform\":[[\"1\",\"0\",\"0\",\"0\"],[\"0\",\"1\",\"0\",\"0\"],[\"0\",\"0\",\"1\",\"0\"],[\"88.3\",\"12.4\",\"169.3\",\"1\"]]}}}";
                            final String safeJson = fakeJson.replace("'", "\\'");
                            
                            new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> {
                                webView.evaluateJavascript("javascript:receiveFloatData('" + safeJson + "')", null);
                            });
                            return; // 只解析第一个地图演示
                        }
                    }
                    zipFile.close();
                } catch (Exception e) { e.printStackTrace(); }
            }).start();
        }

        @JavascriptInterface
        public void copyText(String text) {
            android.content.ClipboardManager cm = (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            cm.setPrimaryClip(android.content.ClipData.newPlainText("coord", text));
            new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> 
                android.widget.Toast.makeText(FloatingWindowService.this, "已复制", android.widget.Toast.LENGTH_SHORT).show()
            );
        }
        
        @JavascriptInterface
        public void closeOverlay() {
            new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> stopSelf());
        }
    }
}