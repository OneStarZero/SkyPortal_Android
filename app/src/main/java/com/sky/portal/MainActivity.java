package com.sky.portal;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

public class MainActivity extends Activity {
    private LinearLayout listContainer;
    private TextView tabAvail, tabDis, statusText;
    private EditText searchBox;
    private boolean showAvailable = true;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private List<Point> availPoints = new ArrayList<>();
    private List<Point> disPoints = new ArrayList<>();
    private String searchKeyword = "";
    private Map<String, String> dict = new HashMap<>();

    private final ObjectParser parser = new ObjectParser();

    private static final int REQ_OVERLAY = 2001;

    private int dp(float v) { return (int) (v * getResources().getDisplayMetrics().density + 0.5f); }

    private GradientDrawable shapeDrawable(int fillColor, float cornerDp, float strokeWidthDp, int strokeColor) {
        GradientDrawable gd = new GradientDrawable();
        gd.setShape(GradientDrawable.RECTANGLE);
        if (cornerDp > 0) gd.setCornerRadius(dp(cornerDp));
        gd.setColor(fillColor);
        if (strokeWidthDp > 0) gd.setStroke(dp(strokeWidthDp), strokeColor);
        return gd;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        initDict();
        setContentView(createMainView());
        updateTabs();
    }

    private View createMainView() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.parseColor("#0B0F19"));
        root.setPadding(dp(16), dp(16), dp(16), dp(16));

        ScrollView scroll = new ScrollView(this);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);

        TextView btnPick = createButton("📱 选择要解析的应用", "#00E5FF");
        btnPick.setOnClickListener(v -> pickAllApps());
        content.addView(btnPick, new LinearLayout.LayoutParams(-1, dp(50)));

        TextView btnOverlay = createButton("🪟 开启悬浮窗", "transparent");
        btnOverlay.setBackground(shapeDrawable(Color.parseColor("#3300E5FF"), 20, 1, Color.parseColor("#00E5FF")));
        btnOverlay.setOnClickListener(v -> openOverlay());
        LinearLayout.LayoutParams lpO = new LinearLayout.LayoutParams(-1, dp(50));
        lpO.topMargin = dp(12);
        content.addView(btnOverlay, lpO);

        searchBox = new EditText(this);
        searchBox.setHint("搜索节点名或目的地...");
        searchBox.setHintTextColor(Color.parseColor("#9CA3AF"));
        searchBox.setTextColor(Color.WHITE);
        searchBox.setTextSize(14);
        searchBox.setBackground(shapeDrawable(Color.parseColor("#161E30"), 15, 1, Color.parseColor("#2E66FFCC")));
        searchBox.setPadding(dp(16), dp(10), dp(16), dp(10));
        searchBox.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                searchKeyword = s.toString().toLowerCase().trim();
                renderList();
            }
            @Override public void afterTextChanged(Editable s) {}
        });
        LinearLayout.LayoutParams lpSearch = new LinearLayout.LayoutParams(-1, -2);
        lpSearch.topMargin = dp(16);
        content.addView(searchBox, lpSearch);

        statusText = new TextView(this);
        statusText.setText("请选择应用开始解析");
        statusText.setTextColor(Color.parseColor("#9CA3AF"));
        statusText.setGravity(Gravity.CENTER);
        statusText.setPadding(0, dp(16), 0, dp(16));
        content.addView(statusText);

        listContainer = new LinearLayout(this);
        listContainer.setOrientation(LinearLayout.VERTICAL);
        content.addView(listContainer);

        scroll.addView(content);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, -1));

        LinearLayout bottom = new LinearLayout(this);
        bottom.setOrientation(LinearLayout.HORIZONTAL);
        bottom.setPadding(0, dp(10), 0, dp(10));

        tabAvail = new TextView(this);
        tabAvail.setText("可用 (0)");
        tabAvail.setTextSize(16);
        tabAvail.setGravity(Gravity.CENTER);
        tabAvail.setPadding(0, dp(10), 0, dp(10));
        tabAvail.setOnClickListener(v -> { showAvailable = true; updateTabs(); });
        bottom.addView(tabAvail, new LinearLayout.LayoutParams(0, -2, 1f));

        tabDis = new TextView(this);
        tabDis.setText("禁用 (0)");
        tabDis.setTextSize(16);
        tabDis.setGravity(Gravity.CENTER);
        tabDis.setPadding(0, dp(10), 0, dp(10));
        tabDis.setOnClickListener(v -> { showAvailable = false; updateTabs(); });
        bottom.addView(tabDis, new LinearLayout.LayoutParams(0, -2, 1f));

        root.addView(bottom);
        return root;
    }

    private TextView createButton(String text, String bgColor) {
        TextView btn = new TextView(this);
        btn.setText(text);
        btn.setTextColor(Color.WHITE);
        btn.setTextSize(15);
        btn.setGravity(Gravity.CENTER);
        btn.setBackground(shapeDrawable(Color.parseColor(bgColor.equals("transparent") ? "#00000000" : bgColor), 20, 0, 0));
        return btn;
    }

    private void updateTabs() {
        if (showAvailable) {
            tabAvail.setBackground(shapeDrawable(Color.parseColor("#1534D399"), 14, 1, Color.parseColor("#34D399")));
            tabAvail.setTextColor(Color.parseColor("#34D399"));
            tabDis.setBackground(null);
            tabDis.setTextColor(Color.parseColor("#9CA3AF"));
        } else {
            tabDis.setBackground(shapeDrawable(Color.parseColor("#15F43F5E"), 14, 1, Color.parseColor("#F43F5E")));
            tabDis.setTextColor(Color.parseColor("#F43F5E"));
            tabAvail.setBackground(null);
            tabAvail.setTextColor(Color.parseColor("#9CA3AF"));
        }
        renderList();
    }

    private void renderList() {
        listContainer.removeAllViews();
        List<Point> list = showAvailable ? availPoints : disPoints;
        List<Point> filteredList = new ArrayList<>();

        for (Point p : list) {
            if (searchKeyword.isEmpty() || p.name.toLowerCase().contains(searchKeyword) || p.dest.toLowerCase().contains(searchKeyword)) {
                filteredList.add(p);
            }
        }

        if (filteredList.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText("暂无数据");
            empty.setTextColor(Color.GRAY);
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(0, dp(40), 0, dp(40));
            listContainer.addView(empty);
            return;
        }

        for (Point p : filteredList) {
            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setPadding(dp(16), dp(16), dp(16), dp(16));
            card.setBackground(shapeDrawable(Color.parseColor("#161E30"), 20, 1, Color.parseColor(p.available ? "#34D399" : "#F43F5E")));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.setMargins(0, 0, 0, dp(12));
            card.setLayoutParams(lp);

            TextView tvName = new TextView(this);
            tvName.setText((p.available ? "[可用] " : "[禁用] ") + p.name);
            tvName.setTextColor(Color.parseColor(p.available ? "#34D399" : "#F43F5E"));
            tvName.setTextSize(16);
            tvName.setTypeface(null, Typeface.BOLD);
            card.addView(tvName);

            TextView tvDest = new TextView(this);
            String destZh = dict.containsKey(p.dest) ? dict.get(p.dest) : "";
            tvDest.setText("目的地：" + p.dest + (destZh.isEmpty() ? "" : " (" + destZh + ")"));
            tvDest.setTextColor(Color.WHITE);
            tvDest.setPadding(0, dp(8), 0, dp(8));
            card.addView(tvDest);

            TextView tvCoord = new TextView(this);
            tvCoord.setText("X " + p.x + " | Z " + p.z + " | Y " + p.y);
            tvCoord.setTextColor(Color.parseColor("#9CA3AF"));
            tvCoord.setBackground(shapeDrawable(Color.parseColor("#1A0B0F19"), 10, 0, 0));
            tvCoord.setPadding(dp(10), dp(10), dp(10), dp(10));
            card.addView(tvCoord);

            card.setOnLongClickListener(v -> {
                String txt = p.name + " | 目的地：" + p.dest + (destZh.isEmpty() ? "" : " (" + destZh + ")") + " | 坐标：X " + p.x + ", Z " + p.z + ", Y " + p.y;
                ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                cm.setPrimaryClip(ClipData.newPlainText("coord", txt));
                android.os.Vibrator vi = (android.os.Vibrator) getSystemService(VIBRATOR_SERVICE);
                if (vi != null) vi.vibrate(50);
                Toast.makeText(MainActivity.this, "✨ 已复制", Toast.LENGTH_SHORT).show();
                return true;
            });

            listContainer.addView(card);
        }
    }

    private void processJson(JSONObject data) {
        List<Point> avail = new ArrayList<>();
        List<Point> dis = new ArrayList<>();
        JSONObject bstNodes = data.optJSONObject("BSTNodes");
        if (bstNodes != null) {
            java.util.Iterator<String> keys = bstNodes.keys();
            while (keys.hasNext()) {
                String key = keys.next();
                JSONObject nodeData = bstNodes.optJSONObject(key);
                if (nodeData != null && nodeData.has("LevelLink")) {
                    JSONObject p = nodeData.optJSONObject("LevelLink");
                    if (p != null) {
                        float x = 0, y = 0, z = 0;
                        JSONArray mat = p.optJSONArray("transform");
                        if (mat != null && mat.length() >= 4) {
                            JSONArray row = mat.optJSONArray(3);
                            if (row != null && row.length() >= 3) {
                                x = (float) row.optDouble(0, 0);
                                y = (float) row.optDouble(1, 0);
                                z = (float) row.optDouble(2, 0);
                            }
                        }
                        boolean isAvail = p.optBoolean("enabled", true);
                        String name = p.optString("linkName", key);
                        String dest = p.optString("levelName", "未知");

                        if (name.equals("classes") || (x == 0 && y == 0 && z == 0)) continue;

                        Point pt = new Point(name, dest, isAvail, x, y, z);
                        if (isAvail) avail.add(pt); else dis.add(pt);
                    }
                }
            }
        }
        availPoints = avail;
        disPoints = dis;
        runOnUiThread(() -> {
            tabAvail.setText("可用 (" + availPoints.size() + ")");
            tabDis.setText("禁用 (" + disPoints.size() + ")");
            renderList();
        });
    }

    private void pickAllApps() {
        new Thread(() -> {
            try {
                PackageManager pm = getPackageManager();
                Intent mainIntent = new Intent(Intent.ACTION_MAIN, null);
                mainIntent.addCategory(Intent.CATEGORY_LAUNCHER);
                List<android.content.pm.ResolveInfo> apps = pm.queryIntentActivities(mainIntent, 0);

                runOnUiThread(() -> {
                    ScrollView scroll = new ScrollView(this);
                    LinearLayout layout = new LinearLayout(this);
                    layout.setOrientation(LinearLayout.VERTICAL);
                    layout.setBackgroundColor(Color.parseColor("#0B0F19"));
                    layout.setPadding(dp(24), dp(48), dp(24), dp(48));

                    TextView title = new TextView(this);
                    title.setText("选择应用");
                    title.setTextColor(Color.WHITE);
                    title.setTextSize(20);
                    title.setTypeface(null, Typeface.BOLD);
                    title.setPadding(0, 0, 0, dp(24));
                    layout.addView(title);

                    for (android.content.pm.ResolveInfo ri : apps) {
                        String appName = ri.loadLabel(pm).toString();
                        String pkgName = ri.activityInfo.packageName;

                        LinearLayout row = new LinearLayout(this);
                        row.setOrientation(LinearLayout.HORIZONTAL);
                        row.setGravity(Gravity.CENTER_VERTICAL);
                        row.setPadding(0, dp(16), 0, dp(16));

                        ImageView icon = new ImageView(this);
                        Drawable d = ri.loadIcon(pm);
                        Bitmap bitmap = ((BitmapDrawable) d).getBitmap();
                        icon.setImageBitmap(bitmap);
                        row.addView(icon, new LinearLayout.LayoutParams(dp(48), dp(48)));

                        TextView tv = new TextView(this);
                        tv.setText(appName);
                        tv.setTextColor(Color.WHITE);
                        tv.setTextSize(16);
                        tv.setPadding(dp(24), 0, 0, 0);
                        row.addView(tv);

                        row.setOnClickListener(v -> {
                            setContentView(createMainView());
                            scanPackageLevels(pkgName);
                        });
                        layout.addView(row);
                    }
                    scroll.addView(layout);
                    setContentView(scroll);
                });
            } catch (Exception e) { e.printStackTrace(); }
        }).start();
    }

    private void scanPackageLevels(String pkg) {
        statusText.setText("正在扫描 " + pkg + "...");
        new Thread(() -> {
            try {
                PackageManager pm = getPackageManager();
                ApplicationInfo ai = pm.getApplicationInfo(pkg, 0);
                ZipFile zipFile = new ZipFile(ai.sourceDir);
                Enumeration<? extends ZipEntry> entries = zipFile.entries();
                List<String> maps = new ArrayList<>();
                while (entries.hasMoreElements()) {
                    ZipEntry entry = entries.nextElement();
                    String name = entry.getName();
                    if (name.startsWith("assets/Data/Levels/") && name.endsWith("/Objects.level.bin")) {
                        String[] parts = name.split("/");
                        maps.add(parts[parts.length - 2]);
                    }
                }
                zipFile.close();

                runOnUiThread(() -> {
                    if (maps.isEmpty()) {
                        statusText.setText("该应用未找到地图");
                    } else {
                        ScrollView scroll = new ScrollView(this);
                        LinearLayout layout = new LinearLayout(this);
                        layout.setOrientation(LinearLayout.VERTICAL);
                        layout.setBackgroundColor(Color.parseColor("#0B0F19"));
                        layout.setPadding(dp(24), dp(48), dp(24), dp(48));

                        TextView title = new TextView(this);
                        title.setText("选择地图");
                        title.setTextColor(Color.WHITE);
                        title.setTextSize(20);
                        title.setTypeface(null, Typeface.BOLD);
                        title.setPadding(0, 0, 0, dp(24));
                        layout.addView(title);

                        for (String map : maps) {
                            TextView tv = new TextView(this);
                            String zh = dict.containsKey(map) ? dict.get(map) : "";
                            tv.setText(map + (zh.isEmpty() ? "" : " (" + zh + ")"));
                            tv.setTextColor(Color.WHITE);
                            tv.setTextSize(16);
                            tv.setPadding(0, dp(24), 0, dp(24));
                            tv.setOnClickListener(v -> {
                                setContentView(createMainView());
                                parseMapData(ai.sourceDir, "assets/Data/Levels/" + map + "/Objects.level.bin", map);
                            });
                            layout.addView(tv);
                        }
                        scroll.addView(layout);
                        setContentView(scroll);
                    }
                });
            } catch (Exception e) {
                runOnUiThread(() -> statusText.setText("读取失败"));
            }
        }).start();
    }

    private void parseMapData(String apkPath, String entryPath, String levelName) {
        statusText.setText("正在解析 " + levelName + " ...");
        new Thread(() -> {
            try {
                ZipFile zipFile = new ZipFile(apkPath);
                ZipEntry entry = zipFile.getEntry(entryPath);
                InputStream is = zipFile.getInputStream(entry);
                ByteArrayOutputStream baos = new ByteArrayOutputStream();
                byte[] buffer = new byte[8192];
                int len;
                while ((len = is.read(buffer)) != -1) baos.write(buffer, 0, len);
                is.close();
                zipFile.close();
                byte[] binData = baos.toByteArray();

                JSONObject json = parser.loadObjects(binData);
                processJson(json);
                runOnUiThread(() -> statusText.setText("解析完成"));
            } catch (Exception e) {
                runOnUiThread(() -> statusText.setText("解析出错: " + e.getMessage()));
            }
        }).start();
    }

    private void openOverlay() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
            Intent intent = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName()));
            startActivityForResult(intent, REQ_OVERLAY);
        } else {
            startService(new Intent(this, FloatingWindowService.class));
            Toast.makeText(this, "悬浮窗已开启", Toast.LENGTH_SHORT).show();
        }
    }

    private void initDict() {
        dict.put("CandleSpace", "遇境");
        dict.put("Prairie_Island", "云野·圣岛");
        dict.put("RainForest", "雨林");
        dict.put("SunsetVillage", "霞谷·村落");
        dict.put("Dusk", "暮土");
        dict.put("Night", "禁阁");
        dict.put("MainStreet", "云巢");
        dict.put("Storm", "伊甸");
    }

    private static class Point {
        String name, dest; boolean available; float x, y, z;
        Point(String n, String d, boolean a, float x, float y, float z) { this.name=n; this.dest=d; this.available=a; this.x=x; this.y=y; this.z=z; }
    }
}