package com.sky.portal;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.Base64;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

public class MainActivity extends Activity {
    private WebView webView;
    private Handler mainHandler = new Handler(Looper.getMainLooper());
    private ValueCallback mFilePathCallback;
    private static final int FILE_CHOOSER_RESULT_CODE = 1001;
    private static final int REQUEST_CODE_CREATE_DOCUMENT = 1002;
    private static final int REQ_OVERLAY = 2001;
    
    // 用于导出保存
    private String pendingJsonContent = null;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        webView = new WebView(this);
        setContentView(webView);

        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setAllowFileAccess(true);
        settings.setAllowContentAccess(true);
        
        webView.setWebViewClient(new WebViewClient());
        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(WebView webView, ValueCallback<Uri[]> filePathCallback, FileChooserParams fileChooserParams) {
                if (mFilePathCallback != null) mFilePathCallback.onReceiveValue(null);
                mFilePathCallback = filePathCallback;
                Intent intent = fileChooserParams.createIntent();
                try { startActivityForResult(intent, FILE_CHOOSER_RESULT_CODE); } 
                catch (Exception e) { mFilePathCallback = null; return false; }
                return true;
            }
        });

        webView.addJavascriptInterface(new NativeBridge(), "AndroidNative");
        webView.loadUrl("file:///android_asset/index.html");
    }

    private void showSkyAppPicker(JSONArray appsJson) {
        runOnUiThread(() -> {
            try {
                List<String> names = new ArrayList<>();
                List<String> packages = new ArrayList<>();
                for (int i = 0; i < appsJson.length(); i++) {
                    JSONObject obj = appsJson.getJSONObject(i);
                    names.add(obj.optString("appName") + " (" + obj.optString("packageName") + ")");
                    packages.add(obj.optString("packageName"));
                }
                String[] nameArr = names.toArray(new String[0]);
                new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                        .setTitle("选择光遇应用")
                        .setItems(nameArr, (d, which) -> {
                            webView.evaluateJavascript("javascript:onSkyAppSelected('" + packages.get(which) + "')", null);
                        })
                        .show();
            } catch (Exception e) { e.printStackTrace(); }
        });
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        if (requestCode == FILE_CHOOSER_RESULT_CODE) {
            if (mFilePathCallback == null) return;
            Uri[] results = null;
            if (resultCode == Activity.RESULT_OK && data != null) {
                String dataString = data.getDataString();
                if (dataString != null) results = new Uri[]{Uri.parse(dataString)};
            }
            mFilePathCallback.onReceiveValue(results);
            mFilePathCallback = null;
        } 
        // 🌟 核心修复：处理导出的 JSON 写入
        else if (requestCode == REQUEST_CODE_CREATE_DOCUMENT) {
            if (resultCode == Activity.RESULT_OK && data != null && data.getData() != null) {
                Uri uri = data.getData();
                try {
                    OutputStream os = getContentResolver().openOutputStream(uri);
                    if (os != null && pendingJsonContent != null) {
                        os.write(pendingJsonContent.getBytes("UTF-8"));
                        os.close();
                        Toast.makeText(this, "JSON 导出成功！", Toast.LENGTH_SHORT).show();
                    }
                } catch (Exception e) {
                    Toast.makeText(this, "保存失败: " + e.getMessage(), Toast.LENGTH_SHORT).show();
                }
            }
            pendingJsonContent = null;
        } 
        else if (requestCode == REQ_OVERLAY) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && Settings.canDrawOverlays(this)) {
                startService(new Intent(this, FloatingWindowService.class));
            }
        } else { 
            super.onActivityResult(requestCode, resultCode, data); 
        }
    }

    public class NativeBridge {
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
                    if (jsonArray.length() > 0) {
                        showSkyAppPicker(jsonArray);
                    } else {
                        mainHandler.post(() -> Toast.makeText(MainActivity.this, "未找到包含光遇/Sky的应用", Toast.LENGTH_SHORT).show());
                    }
                } catch (Exception e) { e.printStackTrace(); }
            }).start();
        }

        @JavascriptInterface
        public void getApkLevelsAndPick(String packageName) {
            new Thread(() -> {
                try {
                    JSONArray levelsArray = new JSONArray();
                    PackageManager pm = getPackageManager();
                    ApplicationInfo appInfo = pm.getApplicationInfo(packageName, 0);
                    ArrayList<String> apkPaths = new ArrayList<>();
                    if (appInfo.sourceDir != null) apkPaths.add(appInfo.sourceDir);
                    if (appInfo.splitSourceDirs != null) {
                        for (String split : appInfo.splitSourceDirs) apkPaths.add(split);
                    }

                    for (String apkPath : apkPaths) {
                        ZipFile zipFile = new ZipFile(apkPath);
                        Enumeration<? extends ZipEntry> entries = zipFile.entries();
                        while (entries.hasMoreElements()) {
                            ZipEntry entry = entries.nextElement();
                            String name = entry.getName();
                            if (name.toLowerCase().contains("/levels/") && name.endsWith("/objects.level.bin")) {
                                String[] parts = name.split("/");
                                JSONObject levelObj = new JSONObject();
                                levelObj.put("levelName", parts[parts.length - 2]);
                                levelObj.put("entryName", name);
                                levelObj.put("apkPath", apkPath);
                                levelsArray.put(levelObj);
                            }
                        }
                        zipFile.close();
                    }

                    mainHandler.post(() -> {
                        try {
                            List<String> names = new ArrayList<>();
                            List<String> paths = new ArrayList<>();
                            List<String> entries = new ArrayList<>();
                            for (int i = 0; i < levelsArray.length(); i++) {
                                JSONObject obj = levelsArray.getJSONObject(i);
                                names.add(obj.getString("levelName"));
                                paths.add(obj.getString("apkPath"));
                                entries.add(obj.getString("entryName"));
                            }
                            if (names.isEmpty()) { Toast.makeText(MainActivity.this, "未找到地图", Toast.LENGTH_SHORT).show(); return; }
                            
                            new AlertDialog.Builder(MainActivity.this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                                    .setTitle("选择地图")
                                    .setItems(names.toArray(new String[0]), (d, which) -> {
                                        webView.evaluateJavascript("javascript:doExtractLevel('" + paths.get(which) + "', '" + entries.get(which) + "', '" + names.get(which) + "')", null);
                                    })
                                    .show();
                        } catch (Exception e) {}
                    });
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
                    String base64Data = Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP);
                    mainHandler.post(() -> webView.evaluateJavascript("javascript:loadLevelData('" + base64Data + "', '" + levelName + "')", null));
                } catch (Exception e) { e.printStackTrace(); }
            }).start();
        }

        // 🌟 修复：重新提供导出接口
        @JavascriptInterface
        public void exportJson(String fileName, String jsonContent) {
            pendingJsonContent = jsonContent;
            Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.setType("application/json");
            intent.putExtra(Intent.EXTRA_TITLE, fileName);
            startActivityForResult(intent, REQUEST_CODE_CREATE_DOCUMENT);
        }

        @JavascriptInterface
        public void copyText(String text) {
            android.content.ClipboardManager cm = (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            cm.setPrimaryClip(android.content.ClipData.newPlainText("coord", text));
            mainHandler.post(() -> Toast.makeText(MainActivity.this, "已复制", Toast.LENGTH_SHORT).show());
        }

        @JavascriptInterface
        public void vibrate(int ms) {
            android.os.Vibrator v = (android.os.Vibrator) getSystemService(VIBRATOR_SERVICE);
            if (v != null) v.vibrate(ms);
        }

        @JavascriptInterface
        public void openOverlay() {
            mainHandler.post(() -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(MainActivity.this)) {
                    Intent intent = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName()));
                    startActivityForResult(intent, REQ_OVERLAY);
                } else {
                    startService(new Intent(MainActivity.this, FloatingWindowService.class));
                    Toast.makeText(MainActivity.this, "悬浮窗已开启", Toast.LENGTH_SHORT).show();
                }
            });
        }
    }
}