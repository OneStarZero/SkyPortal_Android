package com.sky.portal;

import android.app.AlertDialog;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.animation.OvershootInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

public class FloatingWindowService extends Service {

    private WindowManager wm;
    private View ballView;
    private LinearLayout panelView;
    private WindowManager.LayoutParams ballParams;
    private WindowManager.LayoutParams panelParams;

    private LinearLayout listContainer;
    private TextView tabAvail, tabDis, titleText;
    private boolean showAvailable = true;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    // 当前选中的包和地图
    private String currentApkPath = null;
    private String currentLevelName = null;

    private int dp(float v) { return (int) (v * getResources().getDisplayMetrics().density + 0.5f); }

    // 统一的圆角背景生成器
    private GradientDrawable shapeDrawable(int fillColor, float cornerDp, float strokeWidthDp, int strokeColor, boolean isOval) {
        GradientDrawable gd = new GradientDrawable();
        gd.setShape(isOval ? GradientDrawable.OVAL : GradientDrawable.RECTANGLE);
        if (!isOval && cornerDp > 0) gd.setCornerRadius(dp(cornerDp));
        gd.setColor(fillColor);
        if (strokeWidthDp > 0) gd.setStroke(dp(strokeWidthDp), strokeColor);
        return gd;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        startForeground(1001, buildNotification());
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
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
        return b.setContentTitle("SkyPortal 悬浮窗运行中").setSmallIcon(android.R.drawable.ic_menu_compass).setOngoing(true).build();
    }

    // ========== 极光悬浮球 (自定义绘制) ==========
    private void initFloatBall() {
        FrameLayout ballWrap = new FrameLayout(this);
        
        // 绘制能量球 UI
        View drawView = new View(this) {
            @Override
            protected void onDraw(Canvas canvas) {
                super.onDraw(canvas);
                int w = getWidth(), h = getHeight();
                int cx = w / 2, cy = h / 2;
                Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

                // 外圈极光青渐变
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(dp(1.5f));
                p.setColor(Color.parseColor("#6600E5FF"));
                canvas.drawCircle(cx, cy, Math.min(cx, cy) - dp(1), p);

                // 内圈光晕
                p.setStyle(Paint.Style.FILL);
                Shader shader = new RadialGradient(cx, cy, Math.min(cx, cy) - dp(2), 
                        new int[]{Color.parseColor("#8800E5FF"), Color.parseColor("#2200E5FF"), Color.TRANSPARENT}, 
                        new float[]{0f, 0.6f, 1f}, Shader.TileMode.CLAMP);
                p.setShader(shader);
                canvas.drawCircle(cx, cy, Math.min(cx, cy) - dp(2), p);

                // 中心星芒
                p.setShader(null);
                p.setColor(Color.WHITE);
                canvas.drawCircle(cx, cy, dp(2), p);
            }
        };
        ballWrap.addView(drawView, new FrameLayout.LayoutParams(-1, -1));
        ballWrap.setBackground(shapeDrawable(Color.parseColor("#B30B0F19"), 0, 0, 0, true)); // 底色圆

        ballView = ballWrap;
        int type = (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY : WindowManager.LayoutParams.TYPE_PHONE;
        ballParams = new WindowManager.LayoutParams(dp(42), dp(42), type, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS, PixelFormat.TRANSLUCENT);
        ballParams.gravity = Gravity.TOP | Gravity.START;
        ballParams.x = 100; ballParams.y = 300;

        wm.addView(ballView, ballParams);
        
        ballView.setOnTouchListener(new View.OnTouchListener() {
            private int initX, initY; private float touchX, touchY; private boolean moved;
            @Override public boolean onTouch(View v, MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN: initX = ballParams.x; initY = ballParams.y; touchX = e.getRawX(); touchY = e.getRawY(); moved = false; return false;
                    case MotionEvent.ACTION_MOVE:
                        int dx = (int) (e.getRawX() - touchX); int dy = (int) (e.getRawY() - touchY);
                        if (Math.abs(dx) > 8 || Math.abs(dy) > 8) moved = true;
                        ballParams.x = initX + dx; ballParams.y = initY + dy; wm.updateViewLayout(ballView, ballParams); return moved;
                    case MotionEvent.ACTION_UP: 
                        if(!moved) togglePanel();
                        return moved;
                } return false;
            }
        });
    }

    // ========== 悬浮窗面板 ==========
    private void initPanel() {
        panelView = new LinearLayout(this);
        panelView.setOrientation(LinearLayout.VERTICAL);
        panelView.setBackground(shapeDrawable(Color.parseColor("#F20B0F19"), 24f, 1f, Color.parseColor("#3300E5FF"), false));
        panelView.setPadding(dp(18), dp(16), dp(18), dp(16));
        panelView.setVisibility(View.GONE);

        // 1. 头部
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        
        titleText = new TextView(this);
        titleText.setText("SkyPortal");
        titleText.setTextColor(Color.parseColor("#00E5FF"));
        titleText.setTextSize(16f);
        titleText.setTypeface(null, Typeface.BOLD);
        header.addView(titleText, new LinearLayout.LayoutParams(0, -2, 1f));

        TextView btnSelect = new TextView(this);
        btnSelect.setText("选包");
        btnSelect.setTextColor(Color.parseColor("#00E5FF"));
        btnSelect.setTextSize(14f);
        btnSelect.setPadding(dp(10), dp(6), dp(10), dp(6));
        btnSelect.setBackground(shapeDrawable(Color.parseColor("#2200E5FF"), 8f, 1f, Color.parseColor("#00E5FF"), false));
        btnSelect.setOnClickListener(v -> showInlineAppList());
        header.addView(btnSelect);
        
        panelView.addView(header);

        // 2. Tab 切换
        LinearLayout tabRow = new LinearLayout(this);
        tabRow.setOrientation(LinearLayout.HORIZONTAL);
        tabRow.setPadding(0, dp(16), 0, dp(12));
        
        tabAvail = new TextView(this);
        tabAvail.setText("可用");
        tabAvail.setGravity(Gravity.CENTER);
        tabAvail.setPadding(0, dp(10), 0, dp(10));
        tabAvail.setOnClickListener(v -> { showAvailable = true; updateTabs(); });
        tabRow.addView(tabAvail, new LinearLayout.LayoutParams(0, -2, 1f));
        
        tabDis = new TextView(this);
        tabDis.setText("禁用");
        tabDis.setGravity(Gravity.CENTER);
        tabDis.setPadding(0, dp(10), 0, dp(10));
        tabDis.setOnClickListener(v -> { showAvailable = false; updateTabs(); });
        tabRow.addView(tabDis, new LinearLayout.LayoutParams(0, -2, 1f));
        panelView.addView(tabRow);

        // 3. 列表容器
        ScrollView scroll = new ScrollView(this);
        listContainer = new LinearLayout(this);
        listContainer.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(listContainer);
        panelView.addView(scroll, new LinearLayout.LayoutParams(-1, dp(320)));

        int type = (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY : WindowManager.LayoutParams.TYPE_PHONE;
        panelParams = new WindowManager.LayoutParams(dp(260), WindowManager.LayoutParams.WRAP_CONTENT, type, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT);
        panelParams.gravity = Gravity.CENTER;
        
        wm.addView(panelView, panelParams);

        // 拖动逻辑
        header.setOnTouchListener(new View.OnTouchListener() {
            private int initX, initY; private float touchX, touchY;
            @Override public boolean onTouch(View v, MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN: initX = panelParams.x; initY = panelParams.y; touchX = e.getRawX(); touchY = e.getRawY(); return true;
                    case MotionEvent.ACTION_MOVE:
                        panelParams.x = initX + (int) (e.getRawX() - touchX); panelParams.y = initY + (int) (e.getRawY() - touchY); wm.updateViewLayout(panelView, panelParams); return true;
                }
                return false;
            }
        });

        updateTabs();
        showPlaceholder("请点击右上角『选包』开始解析");
    }

    private void togglePanel() {
        if (panelView.getVisibility() == View.GONE) {
            panelView.setVisibility(View.VISIBLE);
            panelView.setScaleX(0.8f); panelView.setScaleY(0.8f); panelView.setAlpha(0f);
            panelView.animate().scaleX(1f).scaleY(1f).alpha(1f).setInterpolator(new OvershootInterpolator(1.2f)).setDuration(200).start();
        } else {
            panelView.setVisibility(View.GONE);
        }
    }

    private void updateTabs() {
        if (showAvailable) {
            tabAvail.setBackground(shapeDrawable(Color.parseColor("#3334D399"), 10f, 1f, Color.parseColor("#34D399"), false));
            tabAvail.setTextColor(Color.parseColor("#34D399"));
            tabDis.setBackground(null);
            tabDis.setTextColor(Color.parseColor("#9CA3AF"));
        } else {
            tabDis.setBackground(shapeDrawable(Color.parseColor("#33F43F5E"), 10f, 1f, Color.parseColor("#F43F5E"), false));
            tabDis.setTextColor(Color.parseColor("#F43F5E"));
            tabAvail.setBackground(null);
            tabAvail.setTextColor(Color.parseColor("#9CA3AF"));
        }
        if (currentLevelName != null) {
            loadData();
        }
    }

    private void showPlaceholder(String msg) {
        listContainer.removeAllViews();
        TextView tv = new TextView(this);
        tv.setText(msg);
        tv.setTextColor(Color.parseColor("#9CA3AF"));
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(0, dp(40), 0, dp(40));
        listContainer.addView(tv);
    }

    // ========== 悬浮窗内部：选包与选图 ==========
    private void showInlineAppList() {
        listContainer.removeAllViews();
        titleText.setText("选择应用");
        
        new Thread(() -> {
            try {
                PackageManager pm = getPackageManager();
                Intent mainIntent = new Intent(Intent.ACTION_MAIN, null);
                mainIntent.addCategory(Intent.CATEGORY_LAUNCHER);
                List<android.content.pm.ResolveInfo> apps = pm.queryIntentActivities(mainIntent, 0);

                mainHandler.post(() -> {
                    for (android.content.pm.ResolveInfo ri : apps) {
                        String appName = ri.loadLabel(pm).toString();
                        String pkgName = ri.activityInfo.packageName;

                        LinearLayout row = new LinearLayout(this);
                        row.setOrientation(LinearLayout.HORIZONTAL);
                        row.setGravity(Gravity.CENTER_VERTICAL);
                        row.setPadding(dp(8), dp(12), dp(8), dp(12));
                        row.setBackground(shapeDrawable(Color.parseColor("#161E30"), 8f, 0, 0, false));

                        ImageView icon = new ImageView(this);
                        Drawable d = ri.loadIcon(pm);
                        Bitmap bitmap = ((BitmapDrawable) d).getBitmap();
                        icon.setImageBitmap(bitmap);
                        row.addView(icon, new LinearLayout.LayoutParams(dp(28), dp(28)));

                        TextView tv = new TextView(this);
                        tv.setText(appName);
                        tv.setTextColor(Color.WHITE);
                        tv.setTextSize(13f);
                        tv.setPadding(dp(12), 0, 0, 0);
                        row.addView(tv);

                        row.setOnClickListener(v -> showInlineMapList(pkgName));
                        
                        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
                        lp.setMargins(0, 0, 0, dp(6));
                        row.setLayoutParams(lp);
                        listContainer.addView(row);
                    }
                });
            } catch (Exception e) { e.printStackTrace(); }
        }).start();
    }

    private void showInlineMapList(String pkg) {
        listContainer.removeAllViews();
        titleText.setText("选择地图");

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

                mainHandler.post(() -> {
                    for (String map : maps) {
                        TextView tv = new TextView(this);
                        tv.setText(map);
                        tv.setTextColor(Color.WHITE);
                        tv.setTextSize(13f);
                        tv.setPadding(dp(12), dp(12), dp(12), dp(12));
                        tv.setBackground(shapeDrawable(Color.parseColor("#161E30"), 8f, 0, 0, false));
                        
                        tv.setOnClickListener(v -> {
                            currentApkPath = ai.sourceDir;
                            currentLevelName = map;
                            titleText.setText("SkyPortal");
                            parseMapData();
                        });
                        
                        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
                        lp.setMargins(0, 0, 0, dp(6));
                        tv.setLayoutParams(lp);
                        listContainer.addView(tv);
                    }
                });
            } catch (Exception e) { e.printStackTrace(); }
        }).start();
    }

    private void parseMapData() {
        showPlaceholder("正在解析 " + currentLevelName + "...");
        new Thread(() -> {
            try {
                // ⚠️ 这里替换为你真实的二进制解析
                // 演示暂时空数据
                List<Point> pts = new ArrayList<>();
                mainHandler.post(() -> updateUI(pts));
            } catch (Exception e) {
                mainHandler.post(() -> showPlaceholder("解析失败"));
            }
        }).start();
    }

    private void loadData() {
        parseMapData();
    }

    private void updateUI(final List<Point> pts) {
        mainHandler.post(() -> {
            listContainer.removeAllViews();
            boolean hasData = false;
            for (Point p : pts) {
                if (p.available != showAvailable) continue;
                hasData = true;

                LinearLayout card = new LinearLayout(this);
                card.setOrientation(LinearLayout.VERTICAL);
                card.setPadding(dp(12), dp(10), dp(12), dp(10));
                
                GradientDrawable bg = shapeDrawable(Color.parseColor("#161E30"), 12f, 1f, Color.parseColor("#1AFFFFFF"), false);
                if (p.available) bg.setStroke(dp(1), Color.parseColor("#34D399"));
                else bg.setStroke(dp(1), Color.parseColor("#F43F5E"));
                card.setBackground(bg);
                
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
                lp.setMargins(0, 0, 0, dp(8));
                card.setLayoutParams(lp);

                TextView tvName = new TextView(this);
                tvName.setText(p.name);
                tvName.setTextSize(13f);
                tvName.setTypeface(null, Typeface.BOLD);
                tvName.setTextColor(Color.parseColor(p.available ? "#34D399" : "#F43F5E"));
                card.addView(tvName);

                TextView tvCoord = new TextView(this);
                tvCoord.setText("X " + p.x + " | Z " + p.z + " | Y " + p.y);
                tvCoord.setTextSize(12f);
                tvCoord.setTextColor(Color.WHITE);
                tvCoord.setPadding(0, dp(4), 0, 0);
                card.addView(tvCoord);

                card.setOnLongClickListener(v -> {
                    String text = p.name + " | 坐标：X " + p.x + ", Z " + p.z + ", Y " + p.y;
                    ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                    cm.setPrimaryClip(ClipData.newPlainText("coord", text));
                    Toast.makeText(this, "已复制", Toast.LENGTH_SHORT).show();
                    return true;
                });

                listContainer.addView(card);
            }
            if (!hasData) {
                showPlaceholder("该分类下暂无数据");
            }
        });
    }

    @Override public IBinder onBind(Intent intent) { return null; }
    @Override public void onDestroy() { super.onDestroy(); if (ballView != null) wm.removeView(ballView); if (panelView != null) wm.removeView(panelView); }

    private static class Point {
        String name, dest; boolean available; float x, y, z;
        Point(String n, String d, boolean a, float x, float y, float z) { this.name=n; this.dest=d; this.available=a; this.x=x; this.y=y; this.z=z; }
    }
}