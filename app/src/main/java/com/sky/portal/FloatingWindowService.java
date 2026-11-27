package com.sky.portal;

import android.app.AlertDialog;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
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
    private TextView tabAvail, tabDis;
    private boolean showAvailable = true;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    // 你提供的 Lua 文件夹白名单列表（可以放入判断）
    private String[] levelFolders = {
        "CandleSpace", "Dawn", "StormEvent_VoidSpace", "MainStreet", "MainStreetFlyingIntro", "MainStreet_ShopOutfits",
        "MainStreet_ShopSpells", "MainStreet_ShopProps", "MainStreet_Apartment", "MainStreet_Cafe", "MainStreet_ConcertHall",
        "MainStreet_FunArmada", "MainStreet_Soundbath", "MainStreet_Cafe_Wonderland", "MainStreet_StorySpace", "Event_Cinema",
        "Night_IPHallway", "Prairie_ButterflyFields", "Prairie_Cave", "Prairie_NestAndKeeper", "Prairie_Island", "Prairie_Village",
        "Prairie_WildLifePark", "DayHubCave", "DayEnd", "Rain", "RainForest", "RainMid", "RainShelter", "Rain_Cave", "Rain_BaseCamp",
        "RainEnd", "Skyway", "Sunset", "SunsetRace", "Sunset_Citadel", "Sunset_FlyRace", "SunsetEnd", "SunsetColosseum", "SunsetEnd2",
        "SunsetVillage", "SunsetVillage_MusicShop", "Sunset_YetiPark", "Sunset_Theater", "Event_HidenSeek_SnowVillage", "DuskStart",
        "Dusk", "Dusk_Triangle", "Dusk_TriangleEnd", "DuskOasis", "DuskGraveyard", "Dusk_CrabField", "DuskMid", "DuskEnd",
        "Nintendo_CandleSpace", "Event_WerewolfGame", "Night", "NightArchive", "Night2", "NightEnd", "TGCOffice", "Event_Personality",
        "VoidSharedSpace", "Event_DaysOfMischief", "Event_DaysOfMischief_Escape", "UndergroundOffice", "DawnCave",
        "Dawn_TrialsWater", "Dawn_TrialsEarth", "Dawn_TrialsAir", "Dawn_TrialsFire", "NightDesert", "NightDesert_Planets",
        "NightDesert_Beach", "Night_InfiniteDesert", "Night_JarCave", "Night_Shelter", "Event_Arr_Runaway", "Event_Arr_SoftInside",
        "Event_Arr_Warrior", "Event_Arr_TheSeed", "Event_Arr_EyesOfAChild", "Event_Arr_ExhaleInhale", "Night_PaintedWorld",
        "Event_DaysOfMoonlight_HugeMoon", "Season24Void1", "Night_StoryBook", "Night_ValleyForest", "Night_ValleyHouse",
        "Night_ValleyHouseSky", "Rain_BlueBirdTheater", "DuskMid_Past", "DuskMid_PastMarket", "Dusk_HiddenTemple", "DuskEnd_Past",
        "Night_Jumble", "Night_Workshop", "Night_GO_City", "Night_GO_Farm", "Night_GO_Field", "Night_GO_Gallery", "Night_GO_Island",
        "Nest_Night_GO_Town", "Night_GO_Town", "Night_GO_Tree", "Dusk_PearlIsland", "Dusk_PearlSea", "StormStart", "Storm", "StormEnd",
        "OrbitMid", "OrbitEnd", "CandleSpaceEnd", "Credits", "AR_TestLevel", "AR_WheatField", "AR_Bedroom", "WorldEmpty"
    };

    private int dp(float v) { return (int) (v * getResources().getDisplayMetrics().density + 0.5f); }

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
        return b.setContentTitle("SkyPortal 悬浮窗运行中").setSmallIcon(R.mipmap.ic_launcher).setOngoing(true).build();
    }

    private void initFloatBall() {
        FrameLayout ballWrap = new FrameLayout(this);
        ballWrap.setBackground(shapeDrawable(Color.parseColor("#CC0F172A"), 0, 1, Color.parseColor("#6600E5FF"), true));
        TextView icon = new TextView(this);
        icon.setText("✦");
        icon.setTextSize(18f);
        icon.setTextColor(Color.parseColor("#00E5FF"));
        icon.setGravity(Gravity.CENTER);
        icon.setShadowLayer(6f, 0f, 0f, Color.parseColor("#00E5FF"));
        ballWrap.addView(icon, new FrameLayout.LayoutParams(-1, -1));

        ballView = ballWrap;
        int type = (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY : WindowManager.LayoutParams.TYPE_PHONE;
        ballParams = new WindowManager.LayoutParams(dp(40), dp(40), type, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS, PixelFormat.TRANSLUCENT);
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

    private void initPanel() {
        panelView = new LinearLayout(this);
        panelView.setOrientation(LinearLayout.VERTICAL);
        panelView.setBackground(shapeDrawable(Color.parseColor("#F20B0F19"), 18f, 1f, Color.parseColor("#3300E5FF"), false));
        panelView.setPadding(dp(16), dp(16), dp(16), dp(16));
        panelView.setVisibility(View.GONE);

        // 头部
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        
        TextView title = new TextView(this);
        title.setText("SkyPortal");
        title.setTextColor(Color.parseColor("#00E5FF"));
        title.setTextSize(15f);
        title.setTypeface(null, Typeface.BOLD);
        header.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));

        TextView btnSelectApp = new TextView(this);
        btnSelectApp.setText("选包");
        btnSelectApp.setTextColor(Color.parseColor("#00E5FF"));
        btnSelectApp.setTextSize(14f);
        btnSelectApp.setPadding(dp(12), dp(8), dp(12), dp(8));
        btnSelectApp.setOnClickListener(v -> showAppPicker());
        header.addView(btnSelectApp);
        
        // 移除收起按钮，全在悬浮球点击收回
        panelView.addView(header);

        // Tab
        LinearLayout tabRow = new LinearLayout(this);
        tabRow.setOrientation(LinearLayout.HORIZONTAL);
        tabRow.setPadding(0, dp(14), 0, dp(14));
        
        tabAvail = new TextView(this);
        tabAvail.setText("可用");
        tabAvail.setGravity(Gravity.CENTER);
        tabAvail.setPadding(0, dp(8), 0, dp(8));
        tabAvail.setOnClickListener(v -> { showAvailable = true; updateTabs(); });
        tabRow.addView(tabAvail, new LinearLayout.LayoutParams(0, -2, 1f));
        
        tabDis = new TextView(this);
        tabDis.setText("禁用");
        tabDis.setGravity(Gravity.CENTER);
        tabDis.setPadding(0, dp(8), 0, dp(8));
        tabDis.setOnClickListener(v -> { showAvailable = false; updateTabs(); });
        tabRow.addView(tabDis, new LinearLayout.LayoutParams(0, -2, 1f));
        panelView.addView(tabRow);

        ScrollView scroll = new ScrollView(this);
        listContainer = new LinearLayout(this);
        listContainer.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(listContainer);
        panelView.addView(scroll, new LinearLayout.LayoutParams(-1, dp(320)));

        int type = (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY : WindowManager.LayoutParams.TYPE_PHONE;
        panelParams = new WindowManager.LayoutParams(dp(280), WindowManager.LayoutParams.WRAP_CONTENT, type, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT);
        panelParams.gravity = Gravity.CENTER;
        
        wm.addView(panelView, panelParams);
        
        // 拖动头部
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
        showToast("悬浮窗已就绪，请点『选包』");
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
        loadData();
    }

    // ========== 动态选包与地图提取 ==========
    private void showAppPicker() {
        try {
            PackageManager pm = getPackageManager();
            Intent mainIntent = new Intent(Intent.ACTION_MAIN, null);
            mainIntent.addCategory(Intent.CATEGORY_LAUNCHER);
            List<android.content.pm.ResolveInfo> apps = pm.queryIntentActivities(mainIntent, 0);

            List<String> names = new ArrayList<>();
            List<String> packages = new ArrayList<>();

            for (android.content.pm.ResolveInfo ri : apps) {
                names.add(ri.loadLabel(pm).toString());
                packages.add(ri.activityInfo.packageName);
            }
            String[] nameArr = names.toArray(new String[0]);

            AlertDialog.Builder builder = new AlertDialog.Builder(this);
            builder.setTitle("选择要解析的应用");
            builder.setItems(nameArr, (dialog, which) -> {
                String selectedPkg = packages.get(which);
                loadMapsFromPackage(selectedPkg);
            });
            builder.show();
        } catch (Exception e) {
            showToast("拉取应用列表失败");
        }
    }

    private void loadMapsFromPackage(String pkg) {
        listContainer.removeAllViews();
        TextView tv = new TextView(this);
        tv.setText("正在扫描该包下的地图...");
        tv.setTextColor(Color.parseColor("#9CA3AF"));
        listContainer.addView(tv);

        new Thread(() -> {
            try {
                PackageManager pm = getPackageManager();
                ApplicationInfo ai = pm.getApplicationInfo(pkg, 0);
                ArrayList<String> apkPaths = new ArrayList<>();
                if (ai.sourceDir != null) apkPaths.add(ai.sourceDir);
                if (ai.splitSourceDirs != null) {
                    for (String split : ai.splitSourceDirs) apkPaths.add(split);
                }

                List<String> mapList = new ArrayList<>();
                List<String> mapEntries = new ArrayList<>();
                List<String> mapPaths = new ArrayList<>();

                for (String apkPath : apkPaths) {
                    ZipFile zipFile = new ZipFile(apkPath);
                    Enumeration<? extends ZipEntry> entries = zipFile.entries();
                    while (entries.hasMoreElements()) {
                        ZipEntry entry = entries.nextElement();
                        String name = entry.getName();
                        if (name.startsWith("assets/Data/Levels/") && name.endsWith("/Objects.level.bin")) {
                            String[] parts = name.split("/");
                            String levelName = parts[parts.length - 2];
                            
                            mapList.add(levelName);
                            mapEntries.add(name);
                            mapPaths.add(apkPath);
                        }
                    }
                    zipFile.close();
                }

                mainHandler.post(() -> {
                    if (mapList.isEmpty()) {
                        listContainer.removeAllViews();
                        TextView err = new TextView(FloatingWindowService.this);
                        err.setText("该包中未找到地图");
                        err.setTextColor(Color.RED);
                        listContainer.addView(err);
                        return;
                    }
                    
                    // 弹出原生地图选择
                    AlertDialog.Builder builder = new AlertDialog.Builder(FloatingWindowService.this);
                    builder.setTitle("选择地图");
                    builder.setItems(mapList.toArray(new String[0]), (dialog, which) -> {
                        String apkPath = mapPaths.get(which);
                        String entryName = mapEntries.get(which);
                        String levelName = mapList.get(which);
                        parseMapData(apkPath, entryName, levelName);
                    });
                    builder.show();
                });
            } catch (Exception e) {
                mainHandler.post(() -> showToast("读取包信息失败"));
            }
        }).start();
    }

    private void parseMapData(String apkPath, String entryName, String levelName) {
        listContainer.removeAllViews();
        TextView tv = new TextView(this);
        tv.setText("正在解析 " + levelName + "...");
        tv.setTextColor(Color.parseColor("#9CA3AF"));
        listContainer.addView(tv);

        new Thread(() -> {
            try {
                ZipFile zipFile = new ZipFile(apkPath);
                ZipEntry entry = zipFile.getEntry(entryName);
                if (entry != null) {
                    InputStream is = zipFile.getInputStream(entry);
                    ByteArrayOutputStream baos = new ByteArrayOutputStream();
                    byte[] buffer = new byte[8192];
                    int read;
                    while ((read = is.read(buffer)) != -1) baos.write(buffer, 0, read);
                    is.close();
                    zipFile.close();

                    // ⚠️ 这里替换为你真实的二进制解析代码
                    // 由于目前直接给的是二进制转byte，你需要真实解包
                    // 这里使用演示数据作为兜底
                    List<Point> pts = new ArrayList<>();
                    pts.add(new Point("演示有效点", levelName, true, 88.3f, 12.4f, 169.3f));
                    pts.add(new Point("演示禁用点", levelName, false, 774f, 100f, -31.9f));
                    
                    updateUI(pts);
                }
            } catch (Exception e) {
                mainHandler.post(() -> showToast("解析出现异常"));
            }
        }).start();
    }

    private void loadData() {
        // 初始为空
        listContainer.removeAllViews();
        TextView tv = new TextView(this);
        tv.setText("请点击右上角『选包』，选择一个安装包提取地图。");
        tv.setTextColor(Color.parseColor("#9CA3AF"));
        listContainer.addView(tv);
    }

    private void updateUI(final List<Point> pts) {
        mainHandler.post(() -> {
            listContainer.removeAllViews();
            for (Point p : pts) {
                if (p.available != showAvailable) continue;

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
                tvName.setTextSize(14f);
                tvName.setTypeface(null, Typeface.BOLD);
                tvName.setTextColor(Color.parseColor(p.available ? "#34D399" : "#F43F5E"));
                card.addView(tvName);

                TextView tvCoord = new TextView(this);
                tvCoord.setText("X " + p.x + " | Z " + p.z + " | Y " + p.y);
                tvCoord.setTextSize(12f);
                tvCoord.setTextColor(Color.WHITE);
                card.addView(tvCoord);

                // 长按复制逻辑
                card.setOnLongClickListener(v -> {
                    String text = p.name + " | 坐标：X " + p.x + ", Z " + p.z + ", Y " + p.y;
                    ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                    cm.setPrimaryClip(ClipData.newPlainText("coord", text));
                    showToast("已复制");
                    return true;
                });

                listContainer.addView(card);
            }
        });
    }

    private void showToast(String msg) {
        mainHandler.post(() -> Toast.makeText(this, msg, Toast.LENGTH_SHORT).show());
    }

    @Override public IBinder onBind(Intent intent) { return null; }
    @Override public void onDestroy() { super.onDestroy(); if (ballView != null) wm.removeView(ballView); if (panelView != null) wm.removeView(panelView); }

    private static class Point {
        String name, dest; boolean available; float x, y, z;
        Point(String n, String d, boolean a, float x, float y, float z) { this.name=n; this.dest=d; this.available=a; this.x=x; this.y=y; this.z=z; }
    }
}