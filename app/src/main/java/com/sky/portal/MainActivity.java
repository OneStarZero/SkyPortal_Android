package com.sky.portal;

import android.app.Activity;
import android.app.AlertDialog;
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
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

public class MainActivity extends Activity {

    private LinearLayout listContainer;
    private TextView tabAvail, tabDis, statusText;
    private boolean showAvailable = true;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private static final int REQ_OVERLAY = 2001;

    private List<Point> availPoints = new ArrayList<>();
    private List<Point> disPoints = new ArrayList<>();

    private int dp(float v) { return (int) (v * getResources().getDisplayMetrics().density + 0.5f); }

    private android.graphics.drawable.GradientDrawable shapeDrawable(int fillColor, float cornerDp, float strokeWidthDp, int strokeColor) {
        android.graphics.drawable.GradientDrawable gd = new android.graphics.drawable.GradientDrawable();
        gd.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        if (cornerDp > 0) gd.setCornerRadius(dp(cornerDp));
        gd.setColor(fillColor);
        if (strokeWidthDp > 0) gd.setStroke(dp(strokeWidthDp), strokeColor);
        return gd;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(createMainView());
        updateTabs();
    }

    // ================= 主界面构建 (极光暗夜) =================
    private View createMainView() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.parseColor("#0B0F19"));
        root.setPadding(dp(16), dp(16), dp(16), dp(16));

        ScrollView scroll = new ScrollView(this);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);

        // 按钮：选择应用
        TextView btnPick = new TextView(this);
        btnPick.setText("📱 选择要解析的应用");
        btnPick.setTextColor(Color.WHITE);
        btnPick.setTextSize(15);
        btnPick.setGravity(Gravity.CENTER);
        btnPick.setBackground(shapeDrawable(Color.parseColor("#00E5FF"), 20, 0, 0));
        btnPick.setOnClickListener(v -> pickAllApps());
        content.addView(btnPick, new LinearLayout.LayoutParams(-1, dp(50)));

        // 按钮：悬浮窗
        TextView btnOverlay = new TextView(this);
        btnOverlay.setText("🪟 开启悬浮窗");
        btnOverlay.setTextColor(Color.WHITE);
        btnOverlay.setTextSize(15);
        btnOverlay.setGravity(Gravity.CENTER);
        btnOverlay.setBackground(shapeDrawable(Color.parseColor("#3300E5FF"), 20, 1, Color.parseColor("#00E5FF")));
        btnOverlay.setOnClickListener(v -> openOverlay());
        LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(-1, dp(50));
        lp2.topMargin = dp(12);
        content.addView(btnOverlay, lp2);

        // 状态提示
        statusText = new TextView(this);
        statusText.setText("请选择应用开始解析。");
        statusText.setTextColor(Color.parseColor("#9CA3AF"));
        statusText.setGravity(Gravity.CENTER);
        statusText.setPadding(0, dp(16), 0, dp(16));
        content.addView(statusText);

        // 数据列表容器
        listContainer = new LinearLayout(this);
        listContainer.setOrientation(LinearLayout.VERTICAL);
        content.addView(listContainer);

        scroll.addView(content);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, -1));

        // 底部 Tab 切换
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

    // ================= 列表渲染 =================
    private void renderList() {
        listContainer.removeAllViews();
        List<Point> list = showAvailable ? availPoints : disPoints;
        if (list.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText("暂无数据");
            empty.setTextColor(Color.GRAY);
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(0, dp(40), 0, dp(40));
            listContainer.addView(empty);
            return;
        }

        for (Point p : list) {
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
            String destZh = getTranslation(p.dest);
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

            // 长按复制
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

    // ================= 逻辑交互 =================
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
                    title.setText("选择要解析的应用");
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
                        // 显示地图选择列表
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
                            String zh = getTranslation(map);
                            tv.setText(map + (zh.isEmpty() ? "" : " (" + zh + ")"));
                            tv.setTextColor(Color.WHITE);
                            tv.setTextSize(16);
                            tv.setPadding(0, dp(24), 0, dp(24));
                            tv.setOnClickListener(v -> {
                                setContentView(createMainView());
                                parseMapData(map); // 实际应传参解析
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

    private void parseMapData(String levelName) {
        statusText.setText("正在解析 " + levelName + " ...");
        
        // ⚠️ 这里替换为你的真实二进制解析（由于没有你的解析代码，现在会默认空列表）
        // 演示状态下不塞测试数据
        availPoints.clear();
        disPoints.clear();
        
        runOnUiThread(() -> {
            statusText.setText("解析完成");
            tabAvail.setText("可用 (" + availPoints.size() + ")");
            tabDis.setText("禁用 (" + disPoints.size() + ")");
            renderList();
        });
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

    // ================= 简单的本地词典（演示） =================
    private String getTranslation(String key) {
        if (key.contains("CandleSpace")) return "遇境";
        if (key.contains("Prairie")) return "云野";
        if (key.contains("Rain")) return "雨林";
        if (key.contains("Sunset")) return "霞谷";
        if (key.contains("Dusk")) return "暮土";
        if (key.contains("Night")) return "禁阁";
        return "";
    }

    private static class Point {
        String name, dest; boolean available; float x, y, z;
        Point(String n, String d, boolean a, float x, float y, float z) { this.name=n; this.dest=d; this.available=a; this.x=x; this.y=y; this.z=z; }
    }
}