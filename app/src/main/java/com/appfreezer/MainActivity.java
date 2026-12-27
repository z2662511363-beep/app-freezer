package com.appfreezer;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Outline;
import android.graphics.RectF;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.BufferedReader;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Random;

import org.json.JSONArray;
import org.json.JSONObject;

import java.net.HttpURLConnection;
import java.net.URL;

import rikka.shizuku.Shizuku;
import rikka.shizuku.ShizukuBinderWrapper;
import rikka.shizuku.SystemServiceHelper;

/**
 * 应用冻结器 AppFreezer v2.4
 * Root (pm disable/enable) 或 Shizuku (IPackageManager) 双通道冻结/解冻。
 * 适配国产 ROM「获取应用列表」权限 (com.android.permission.GET_INSTALLED_APPS)，
 * 否则澎湃OS/MIUI 等只返回本应用自身，列表为空。
 */
public class MainActivity extends Activity {

    private static final String PERM_GET_APPS = "com.android.permission.GET_INSTALLED_APPS";
    private static final int REQ_LIST_PERM = 1002;
    private static final int REQ_PICK_IMAGE = 1003;
    private static final int REQ_SHIZUKU = 1001;
    private static final int CAT_THIRD = 0, CAT_SYSTEM = 1, CAT_ALL = 2, CAT_FROZEN = 3;
    private static final String CURRENT_VERSION = "3.1";
    /** 本项目开源地址 */
    private static final String OPEN_SOURCE_URL =
            "https://github.com/z2662511363-beep/app-freezer";
    /** 开发者抖音主页链接 */
    private static final String DOUYIN_URL = "https://v.douyin.com/nryir9xCmro/";
    /**
     * 检查更新地址：GitHub Releases 最新版 API。
     * 项目发布到 GitHub 后，把 OWNER 换成真实仓库用户名即可（仓库名 app-freezer）。
     */
    private static final String UPDATE_URL =
            "https://api.github.com/repos/z2662511363-beep/app-freezer/releases/latest";

    private static class AppItem {
        String name, pkg, versionName;
        long versionCode;
        Drawable icon;
        boolean enabled, system, selected;
    }

    /**
     * 飘落动画背景层。参数对齐 7KimiSU 开源项目（GPL-3.0，仅参考公开参数与效果思路，
     * 本文件为原创 Java 实现，未复制其代码/素材）：
     * 雪花 130 片、直径 5~21dp（按景深）、透明度 0.35~0.95、6 种六角雪花贴图、
     * 自转 ±20°/s、双轴 3D 翻滚、重力加速度 900px/s² + 空气阻力 6→3（远→近）；
     * 图案（巨魔/图片/emoji/混合）36 个、直径 14~40dp、透明度 0.60~1.00、
     * 自转 ±25°/s、翻面 0.55+0.45cos、重力 1400px/s² + 阻力 4→1.6。
     * 物理：v=(v+g·dt)/(1+drag·dt) 加速到终速；出屏 15% 边距环绕；
     * 重力方向跟随倾斜（TYPE_GRAVITY 优先，低通 0.82/0.18）；vsync 帧驱动，dt 上限 0.05s。
     * mode: 0雪花 1自定义图片 2emoji 3巨魔雨(蓝底巨魔图标) 4混合(多图+多emoji随机混飘)
     *       5雪花+巨魔双层同飘（默认，与 7K 截图一致：130 片雪花层 + 36 个巨魔层）
     */
    private static class SnowView extends View {
        private static class Flake {
            float x, y, vx, vy, depth, sizeDp, alpha, rot, rotSpeed;
            float flipSpeed, flipPhase, tiltSpeed, tiltPhase, drag;
            int kind, index, sprite; // kind: 0雪花 1图片 2emoji 3巨魔图标
        }
        private final List<Flake> flakes = new ArrayList<Flake>();
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint bmpPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final Random rnd = new Random();
        private final float density;
        private Bitmap[] sprites;
        private boolean running = false;
        private long last = 0;
        private float time = 0f;
        int mode = 5;
        Bitmap bitmap = null;
        Bitmap trollBitmap = null; // 蓝底圆角方形巨魔图标（用户提供的图）
        String emoji = "\u2744\uFE0F";
        List<Bitmap> bitmaps = new ArrayList<Bitmap>();
        List<String> emojis = new ArrayList<String>();
        float sizeScale = 1f, densityScale = 1f, speedScale = 1f;
        boolean gravityOn = true;
        // 重力方向（屏幕坐标，默认竖直向下），传感器低通滤波后写入
        private volatile float gravX = 0f, gravY = 1f;
        private final RectF dst = new RectF();

        SnowView(Context c) {
            super(c); setClickable(false); setFocusable(false);
            density = c.getResources().getDisplayMetrics().density;
        }
        void refreshFlakes() { if (getWidth() > 0 && getHeight() > 0) init(getWidth(), getHeight()); }
        void setRunning(boolean r) {
            running = r; last = 0;
            if (r) postInvalidateOnAnimation(); else invalidate();
        }
        /** 重力/加速度传感器读数 -> 屏幕坐标重力方向（与 7K 相同的换算与滤波） */
        void onTilt(float ax, float ay, int rotation) {
            float gx, gy;
            if (rotation == android.view.Surface.ROTATION_90) { gx = ay; gy = ax; }
            else if (rotation == android.view.Surface.ROTATION_180) { gx = ax; gy = -ay; }
            else if (rotation == android.view.Surface.ROTATION_270) { gx = -ay; gy = -ax; }
            else { gx = -ax; gy = ay; }
            float len = (float) Math.sqrt(gx * gx + gy * gy);
            if (len > 0.35f) {
                float nx = gx / len, ny = gy / len;
                if (gravX * nx + gravY * ny < 0f) { gravX = nx; gravY = ny; }
                else {
                    float sx = gravX * 0.82f + nx * 0.18f;
                    float sy = gravY * 0.82f + ny * 0.18f;
                    float l2 = Math.max(0.0001f, (float) Math.sqrt(sx * sx + sy * sy));
                    gravX = sx / l2; gravY = sy / l2;
                }
            }
        }
        private Flake newFlake(int w, int h) { return newFlake(w, h, -1); }
        private Flake newFlake(int w, int h, int forcedKind) {
            Flake f = new Flake();
            f.depth = rnd.nextFloat(); // 0远 1近
            f.x = rnd.nextFloat() * w;
            f.y = rnd.nextFloat() * h;
            f.vx = (rnd.nextFloat() - 0.5f) * 40f;
            f.vy = rnd.nextFloat() * 40f;
            if (forcedKind >= 0) f.kind = forcedKind;
            else if (mode == 1) { f.kind = 1; f.index = bitmaps.isEmpty() ? 0 : rnd.nextInt(bitmaps.size()); }
            else if (mode == 3) f.kind = 3;
            else if (mode == 2) { f.kind = 2;
                    f.index = emojis.isEmpty() ? 0 : rnd.nextInt(emojis.size()); }
            else if (mode == 4) {
                int total = bitmaps.size() + emojis.size();
                if (total == 0) { f.kind = 2; f.index = 0; }
                else { int pick = rnd.nextInt(total);
                    if (pick < bitmaps.size()) { f.kind = 1; f.index = pick; }
                    else { f.kind = 2; f.index = pick - bitmaps.size(); } }
            } else f.kind = 0;
            if (f.kind == 0) { // 雪花：与 7K Snowfall 相同参数
                f.sprite = rnd.nextInt(6);
                f.sizeDp = 5f + f.depth * 16f;
                f.alpha = 0.35f + f.depth * 0.60f;
                f.rot = rnd.nextFloat() * 360f;
                f.rotSpeed = (rnd.nextFloat() - 0.5f) * 40f;
                f.flipSpeed = 0.9f + rnd.nextFloat() * 2.2f - f.depth * 0.7f;
                f.tiltSpeed = 0.5f + rnd.nextFloat() * 1.6f;
                f.drag = 6f - f.depth * 3f;
            } else { // 图案：与 7K TrollRain 相同参数
                f.sizeDp = 14f + f.depth * 26f;
                f.alpha = 0.60f + f.depth * 0.40f;
                f.rot = (rnd.nextFloat() - 0.5f) * 70f;
                f.rotSpeed = (rnd.nextFloat() - 0.5f) * 50f;
                f.flipSpeed = 0.5f + rnd.nextFloat() * 1.6f;
                f.tiltSpeed = 0f;
                f.drag = 4f - f.depth * 2.4f;
            }
            f.flipPhase = rnd.nextFloat() * 6.2832f;
            f.tiltPhase = rnd.nextFloat() * 6.2832f;
            return f;
        }
        private void init(int w, int h) {
            flakes.clear();
            if (mode == 5) { // 双层同飘：雪花层 130 + 巨魔层 36（密度滑杆同时缩放两层）
                int nSnow = Math.max(6, Math.round(130 * densityScale));
                int nTroll = Math.max(3, Math.round(36 * densityScale));
                for (int i = 0; i < nSnow; i++) flakes.add(newFlake(w, h, 0));
                for (int i = 0; i < nTroll; i++) flakes.add(newFlake(w, h, 3));
                return;
            }
            int base = mode == 0 ? 130 : 36;
            int n = Math.max(6, Math.min(400, Math.round(base * densityScale)));
            for (int i = 0; i < n; i++) flakes.add(newFlake(w, h));
        }
        @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
            super.onSizeChanged(w, h, ow, oh);
            if (w > 0 && h > 0 && flakes.isEmpty()) init(w, h);
        }
        /** 预渲染 6 种六角雪花贴图（96px，白色描边，分叉角度/层数分变体） */
        private Bitmap[] snowSprites() {
            if (sprites != null) return sprites;
            sprites = new Bitmap[6];
            int px = 96;
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setColor(Color.WHITE);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeJoin(Paint.Join.ROUND);
            p.setStrokeWidth(px * 0.048f);
            for (int v = 0; v < 6; v++) {
                Bitmap bmp = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888);
                Canvas c = new Canvas(bmp);
                float cx = px / 2f, cy = px / 2f, r = px * 0.44f;
                double branchAngle = Math.toRadians(v % 3 == 0 ? 50 : v % 3 == 1 ? 58 : 66);
                float[] fractions = v < 3 ? new float[]{0.50f, 0.80f}
                        : new float[]{0.40f, 0.66f, 0.88f};
                float branchScale = v < 3 ? (v == 1 ? 1.25f : 1.0f) : 0.9f;
                for (int a = 0; a < 6; a++) {
                    double ang = Math.toRadians(a * 60);
                    float dx = (float) Math.cos(ang), dy = (float) Math.sin(ang);
                    c.drawLine(cx, cy, cx + dx * r, cy + dy * r, p);
                    for (float frac : fractions) {
                        float bx = cx + dx * r * frac, by = cy + dy * r * frac;
                        float blen = r * (0.30f - frac * 0.12f) * branchScale;
                        for (int side = -1; side <= 1; side += 2) {
                            double bang = ang + side * branchAngle;
                            c.drawLine(bx, by, bx + (float) Math.cos(bang) * blen,
                                    by + (float) Math.sin(bang) * blen, p);
                        }
                    }
                }
                sprites[v] = bmp;
            }
            return sprites;
        }
        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            if (!running || getVisibility() != VISIBLE) return;
            int w = getWidth(), h = getHeight();
            if (w == 0 || h == 0) return;
            if (flakes.isEmpty()) init(w, h);
            long now = System.nanoTime();
            float dt = last == 0 ? 0f : Math.min(0.05f, (now - last) / 1e9f);
            last = now;
            time += dt;
            // 重力物理：与 7K GravityField 相同（加速度×速度倍率，阻力一阶阻尼，15% 边距环绕）
            float margin = 0.15f * Math.max(w, h);
            for (int pass = 0; pass < 2; pass++) for (Flake f : flakes) {
                if ((pass == 0) != (f.kind == 0)) continue; // 先画雪花层，再画巨魔/图案层
                float g = (f.kind == 0 ? 900f : 1400f) * speedScale;
                float ax = (gravityOn ? gravX : 0f) * g;
                float ay = (gravityOn ? gravY : 1f) * g;
                float damp = 1f / (1f + f.drag * dt);
                f.vx = (f.vx + ax * dt) * damp;
                f.vy = (f.vy + ay * dt) * damp;
                f.x += f.vx * dt;
                f.y += f.vy * dt;
                if (f.x < -margin) f.x += w + 2f * margin;
                else if (f.x > w + margin) f.x -= w + 2f * margin;
                if (f.y < -margin) f.y += h + 2f * margin;
                else if (f.y > h + margin) f.y -= h + 2f * margin;
                if (f.x < -margin || f.x > w + margin || f.y < -margin || f.y > h + margin) continue;
                float sizePx = f.sizeDp * sizeScale * density;
                float deg = f.rot + f.rotSpeed * time;
                if (f.kind == 0) {
                    float flipX = 0.28f + 0.72f * (float) Math.cos(f.flipPhase + f.flipSpeed * time);
                    float flipY = 0.72f + 0.28f * (float) Math.cos(f.tiltPhase + f.tiltSpeed * time);
                    float shade = Math.max(0f, Math.min(1f, f.alpha * (0.74f + 0.26f * flipX)));
                    bmpPaint.setAlpha((int) (shade * 255f));
                    canvas.save();
                    canvas.rotate(deg, f.x, f.y);
                    canvas.scale(flipX, flipY, f.x, f.y);
                    dst.set(f.x - sizePx / 2f, f.y - sizePx / 2f,
                            f.x + sizePx / 2f, f.y + sizePx / 2f);
                    canvas.drawBitmap(snowSprites()[f.sprite], null, dst, bmpPaint);
                    canvas.restore();
                    continue;
                }
                float flip = 0.55f + 0.45f * (float) Math.cos(time * f.flipSpeed + f.flipPhase);
                Bitmap bmp = null;
                if (f.kind == 3) bmp = trollBitmap;
                else if (f.kind == 1) {
                    if (!bitmaps.isEmpty()) bmp = bitmaps.get(Math.min(f.index, bitmaps.size() - 1));
                    else bmp = bitmap;
                }
                canvas.save();
                canvas.rotate(deg, f.x, f.y);
                canvas.scale(flip, 1f, f.x, f.y);
                if (bmp != null && !bmp.isRecycled()) {
                    bmpPaint.setAlpha((int) (f.alpha * 255f));
                    float bw = bmp.getWidth(), bh = bmp.getHeight();
                    float sc = Math.min(sizePx / bw, sizePx / bh);
                    dst.set(f.x - bw * sc / 2f, f.y - bh * sc / 2f,
                            f.x + bw * sc / 2f, f.y + bh * sc / 2f);
                    canvas.drawBitmap(bmp, null, dst, bmpPaint);
                } else {
                    String text = !emojis.isEmpty()
                            ? emojis.get(Math.min(Math.max(0, f.index), emojis.size() - 1)) : emoji;
                    if (text != null && text.length() > 0) {
                        paint.setColor(Color.WHITE);
                        paint.setAlpha((int) (f.alpha * 255f));
                        paint.setTextSize(sizePx);
                        paint.setTextAlign(Paint.Align.CENTER);
                        Paint.FontMetrics fm = paint.getFontMetrics();
                        canvas.drawText(text, f.x, f.y - (fm.ascent + fm.descent) / 2f, paint);
                    }
                }
                canvas.restore();
            }
            postInvalidateOnAnimation();
        }
        @Override protected void onVisibilityChanged(View v, int vis) {
            super.onVisibilityChanged(v, vis);
            if (vis == VISIBLE && running) { last = 0; postInvalidateOnAnimation(); }
        }
    }

    private final List<AppItem> allApps = new ArrayList<AppItem>();
    private final List<AppItem> shownApps = new ArrayList<AppItem>();
    private AppAdapter adapter;
    private EditText searchBox;
    private TextView statusText, emptyText;
    private Button[] catBtns = new Button[4];
    private Button shizukuBtn, multiBtn, batchFreezeBtn, batchUnfreezeBtn, selectAllBtn, permBtn;
    private LinearLayout batchBar;
    private LinearLayout homePage;
    private FrameLayout settingsContainer;
    private FrameLayout aboutContainer;
    private View navHighlight;
    private final TextView[] navIcons = new TextView[3];
    private final TextView[] navLabels = new TextView[3];
    private ValueAnimator navAnimator;
    private float navPos = 0f; // 高亮胶囊位置：0主页 1设置（动画中为小数，弹性可略过冲）
    private float navStretch = 0f; // 滑动弹性拉伸量 0~1（中途最大、到位归零）
    private int currentTab = 0; // 0主页 1设置 2关于
    private FrameLayout navBarRef;
    private float navDownX, navDownPos, navLastX;
    private long navLastTime;
    private float navVelocity; // px/s，松手判断甩动方向
    private boolean navDragging = false;
    private SnowView snow;
    private SensorManager sensorManager;
    private Sensor accelSensor;
    private boolean resumed = false;
    private final SensorEventListener tiltListener = new SensorEventListener() {
        @Override public void onSensorChanged(SensorEvent e) {
            if (snow != null && e.values.length >= 2) snow.onTilt(e.values[0], e.values[1], getWindowManager().getDefaultDisplay().getRotation());
        }
        @Override public void onAccuracyChanged(Sensor s, int a) {}
    };
    private int category = CAT_THIRD;
    private boolean multiMode = false, loading = false, loadFailed = false;
    private String loadError = "";
    private Boolean hasRoot = null;
    private boolean shizukuRunning = false, shizukuGranted = false;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private SharedPreferences prefs;

    private int dp(int v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v,
                getResources().getDisplayMetrics());
    }

    private Drawable glassCard(int radiusDp, int alpha) {
        GradientDrawable body = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{Color.argb(alpha + 50, 92, 92, 102), Color.argb(alpha, 52, 52, 60)});
        body.setCornerRadius(dp(radiusDp));
        body.setStroke(dp(1), Color.argb(110, 210, 210, 218));
        GradientDrawable hi = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{Color.argb(70, 255, 255, 255), Color.argb(0, 255, 255, 255)});
        hi.setCornerRadius(dp(radiusDp));
        LayerDrawable layer = new LayerDrawable(new Drawable[]{body, hi});
        layer.setLayerInset(1, dp(1), dp(1), dp(1), dp(28));
        return layer;
    }

    private Drawable glassButton(boolean active) {
        GradientDrawable d = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                active ? new int[]{Color.argb(235, 225, 225, 232), Color.argb(215, 190, 190, 200)}
                       : new int[]{Color.argb(150, 70, 70, 80), Color.argb(120, 42, 42, 50)});
        d.setCornerRadius(dp(20));
        d.setStroke(dp(1), Color.argb(120, 210, 210, 218));
        return d;
    }

    private Drawable pageBackground() {
        return new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{Color.rgb(8, 8, 10), Color.rgb(30, 30, 36), Color.rgb(52, 52, 60)});
    }

    private Button makeBtn(String text, boolean active) {
        Button b = new Button(this);
        b.setText(text); b.setTextSize(14); b.setAllCaps(false);
        b.setTextColor(active ? Color.rgb(18, 18, 22) : Color.WHITE);
        b.setBackground(glassButton(active));
        return b;
    }
    private void styleBtn(Button b, boolean active) {
        b.setBackground(glassButton(active));
        b.setTextColor(active ? Color.rgb(18, 18, 22) : Color.WHITE);
    }
    private LinearLayout.LayoutParams rowParams(int h, int bottom) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, h);
        p.bottomMargin = dp(bottom); return p;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = getSharedPreferences("settings", MODE_PRIVATE);
        // v1.7 起默认飘落改为「雪花+巨魔」双层同飘：升级后首次打开切到双层，之后尊重用户选择
        if (!prefs.getBoolean("snow_v17_default", false))
            prefs.edit().putInt("snow_mode", 5).putBoolean("snow_v17_default", true).apply();

        FrameLayout frame = new FrameLayout(this);
        frame.setClipChildren(false);
        frame.setClipToPadding(false);
        frame.setBackground(pageBackground());
        snow = new SnowView(this);
        frame.addView(snow, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout root = new LinearLayout(this);
        root.setClipChildren(false);
        root.setClipToPadding(false);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(20), dp(16), dp(14));
        frame.addView(root, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // 主页（应用列表）与设置页，底部导航切换
        homePage = new LinearLayout(this);
        homePage.setOrientation(LinearLayout.VERTICAL);
        root.addView(homePage, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        settingsContainer = new FrameLayout(this);
        settingsContainer.setVisibility(View.GONE);
        root.addView(settingsContainer, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        aboutContainer = new FrameLayout(this);
        aboutContainer.setVisibility(View.GONE);
        root.addView(aboutContainer, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout titleRow = new LinearLayout(this);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = new TextView(this);
        title.setText("❄ 应用冻结器"); title.setTextSize(26);
        title.setTextColor(Color.WHITE);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        titleRow.addView(title, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Button refreshBtn = makeBtn("刷新", false);
        refreshBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { loadApps(); }
        });
        titleRow.addView(refreshBtn, new LinearLayout.LayoutParams(dp(68), dp(40)));
        homePage.addView(titleRow);

        statusText = new TextView(this);
        statusText.setText("正在加载应用列表…"); statusText.setTextSize(13);
        statusText.setTextColor(Color.argb(255, 255, 255, 255));
        statusText.setPadding(0, dp(4), 0, dp(10));
        homePage.addView(statusText);

        permBtn = makeBtn("授权「获取应用列表」权限", true);
        permBtn.setVisibility(View.GONE);
        permBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { requestListPermission(true); }
        });
        homePage.addView(permBtn, rowParams(dp(42), 10));

        searchBox = new EditText(this);
        searchBox.setHint("搜索应用名或包名");
        searchBox.setHintTextColor(Color.argb(180, 255, 255, 255));
        searchBox.setTextColor(Color.WHITE); searchBox.setTextSize(15);
        searchBox.setSingleLine(true);
        searchBox.setBackground(glassCard(18, 60));
        searchBox.setPadding(dp(16), dp(12), dp(16), dp(12));
        homePage.addView(searchBox, rowParams(ViewGroup.LayoutParams.WRAP_CONTENT, 10));
        searchBox.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { applyFilter(); }
            @Override public void afterTextChanged(Editable s) {}
        });

        String[] cats = {"第三方", "系统", "全部", "已冻结"};
        LinearLayout catRow = new LinearLayout(this);
        catRow.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < 4; i++) {
            final int idx = i;
            catBtns[i] = makeBtn(cats[i], i == category);
            catBtns[i].setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { setCategory(idx); }
            });
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, dp(40), 1f);
            if (i < 3) p.rightMargin = dp(8);
            catRow.addView(catBtns[i], p);
        }
        homePage.addView(catRow, rowParams(ViewGroup.LayoutParams.WRAP_CONTENT, 10));

        LinearLayout actionRow = new LinearLayout(this);
        actionRow.setOrientation(LinearLayout.HORIZONTAL);
        shizukuBtn = makeBtn("Shizuku 授权", false);
        shizukuBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { onShizukuButton(); }
        });
        LinearLayout.LayoutParams ap = new LinearLayout.LayoutParams(0, dp(40), 1f);
        ap.rightMargin = dp(8);
        actionRow.addView(shizukuBtn, ap);
        multiBtn = makeBtn("多选", false);
        multiBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { setMultiMode(!multiMode); }
        });
        actionRow.addView(multiBtn, new LinearLayout.LayoutParams(dp(84), dp(40)));
        homePage.addView(actionRow, rowParams(ViewGroup.LayoutParams.WRAP_CONTENT, 10));

        batchBar = new LinearLayout(this);
        batchBar.setOrientation(LinearLayout.HORIZONTAL);
        batchBar.setVisibility(View.GONE);
        selectAllBtn = makeBtn("全选当前", false);
        selectAllBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                boolean all = true;
                for (AppItem i : shownApps) if (!i.selected) { all = false; break; }
                for (AppItem i : shownApps) i.selected = !all;
                adapter.notifyDataSetChanged(); updateBatchBar();
            }
        });
        batchFreezeBtn = makeBtn("批量冻结", false);
        batchFreezeBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { batchToggle(true); }
        });
        batchUnfreezeBtn = makeBtn("批量解冻", false);
        batchUnfreezeBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { batchToggle(false); }
        });
        Button[] bb = {selectAllBtn, batchFreezeBtn, batchUnfreezeBtn};
        for (int i = 0; i < bb.length; i++) {
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, dp(40), 1f);
            if (i < 2) p.rightMargin = dp(8);
            batchBar.addView(bb[i], p);
        }
        homePage.addView(batchBar, rowParams(ViewGroup.LayoutParams.WRAP_CONTENT, 10));

        FrameLayout listFrame = new FrameLayout(this);
        ListView list = new ListView(this);
        list.setDivider(null); list.setDividerHeight(dp(10)); list.setClipToPadding(false);
        adapter = new AppAdapter();
        list.setAdapter(adapter);
        listFrame.addView(list, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        emptyText = new TextView(this);
        emptyText.setTextColor(Color.argb(220, 255, 255, 255));
        emptyText.setTextSize(15); emptyText.setGravity(Gravity.CENTER);
        emptyText.setPadding(dp(24), dp(24), dp(24), dp(24));
        listFrame.addView(emptyText, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER));
        homePage.addView(listFrame, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // 底部导航栏：酷安式悬浮圆角胶囊栏（黑灰液态玻璃），选中胶囊高亮可手指拖动滑动
        final FrameLayout navBar = new FrameLayout(this);
        navBar.setClipChildren(false);
        navBar.setClipToPadding(false);
        navBarRef = navBar;
        navBar.setBackground(navGlass());
        if (Build.VERSION.SDK_INT >= 21) {
            navBar.setElevation(dp(14));
            // 圆角轮廓投影：阴影贴合胶囊形状，玻璃悬浮感更强
            navBar.setOutlineProvider(new ViewOutlineProvider() {
                @Override public void getOutline(View v, Outline o) {
                    o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), dp(28));
                }
            });
        }
        // 高亮胶囊（在页签下层滑动）
        navHighlight = new View(this);
        navHighlight.setBackground(navBubble());
        navBar.addView(navHighlight, new FrameLayout.LayoutParams(dp(10), dp(46)));
        // 页签层：图标在上、文字在下
        LinearLayout navTabs = new LinearLayout(this);
        navTabs.setOrientation(LinearLayout.HORIZONTAL);
        String[][] navItems = {{"🏠", "主页"}, {"⚙", "设置"}, {"ℹ", "关于"}};
        for (int i = 0; i < 3; i++) {
            final int idx = i;
            LinearLayout tabView = new LinearLayout(this);
            tabView.setOrientation(LinearLayout.VERTICAL);
            tabView.setGravity(Gravity.CENTER);
            tabView.setClickable(true);
            tabView.setFocusable(true);
            navIcons[i] = new TextView(this);
            navIcons[i].setText(navItems[i][0]); navIcons[i].setTextSize(16);
            navIcons[i].setGravity(Gravity.CENTER);
            navLabels[i] = new TextView(this);
            navLabels[i].setText(navItems[i][1]); navLabels[i].setTextSize(10);
            navLabels[i].setGravity(Gravity.CENTER);
            // 玻璃更通透后给图标文字加柔和阴影，保证可读
            navIcons[i].setShadowLayer(dp(2), 0, dp(1), Color.argb(160, 0, 0, 0));
            navLabels[i].setShadowLayer(dp(2), 0, dp(1), Color.argb(160, 0, 0, 0));
            tabView.addView(navIcons[i]);
            tabView.addView(navLabels[i]);
            // 酷安式滑动导航：按住高亮胶囊左右拖动跟手，松手吸附最近页签；轻点直接切换
            tabView.setOnTouchListener(new View.OnTouchListener() {
                @Override public boolean onTouch(View v, MotionEvent e) {
                    return onNavTouch(v.getLeft() + e.getX(), e);
                }
            });
            navTabs.addView(tabView, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        }
        navBar.addView(navTabs, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        navBar.setOnTouchListener(new View.OnTouchListener() {
            @Override public boolean onTouch(View v, MotionEvent e) {
                return onNavTouch(e.getX(), e);
            }
        });
        navBar.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override public void onLayoutChange(View v, int l, int t, int r, int b,
                    int ol, int ot, int orr, int ob) { layoutNavHighlight(navBar); }
        });
        updateNavColors();
        // LSPosed 式居中悬浮小胶囊：约屏宽 58%、高 56dp
        int navW = Math.round(getResources().getDisplayMetrics().widthPixels * 0.58f);
        LinearLayout.LayoutParams navParams = new LinearLayout.LayoutParams(navW, dp(56));
        navParams.gravity = Gravity.CENTER_HORIZONTAL;
        navParams.topMargin = dp(10);
        navParams.bottomMargin = dp(6);
        root.addView(navBar, navParams);

        setContentView(frame);
        applySnowSetting();
        // 先申请国产 ROM 应用列表权限，再加载（授权回调里会重新加载）
        if (!requestListPermission(false)) loadApps();
        initShizuku();
        checkRoot();
    }

    @Override protected void onResume() {
        super.onResume();
        resumed = true;
        applySnowSetting();
    }
    @Override protected void onPause() {
        super.onPause();
        resumed = false;
        updateSensorRegistration();
        if (snow != null) snow.setRunning(false);
    }
    /** 重力感应：仅在前台+飘落开启+开关打开时注册，低采样率省电 */
    private void updateSensorRegistration() {
        try {
            if (sensorManager == null)
                sensorManager = (SensorManager) getSystemService(Context.SENSOR_SERVICE);
            if (sensorManager == null) return;
            if (accelSensor == null)
                accelSensor = sensorManager.getDefaultSensor(Sensor.TYPE_GRAVITY);
            if (accelSensor == null)
                accelSensor = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
            boolean want = resumed && prefs.getBoolean("snow", true)
                    && prefs.getBoolean("snow_gravity", true) && accelSensor != null;
            sensorManager.unregisterListener(tiltListener);
            if (want) sensorManager.registerListener(tiltListener, accelSensor,
                    SensorManager.SENSOR_DELAY_GAME);
        } catch (Throwable t) { /* 无传感器时正常飘落 */ }
    }
    /** 把输入拆成单个 emoji 列表（按字素簇，兼容肤色/ZWJ/变体选择符），最多 16 个 */
    static List<String> parseEmojis(String input) {
        List<String> out = new ArrayList<String>();
        if (input == null) return out;
        try {
            java.text.BreakIterator it = java.text.BreakIterator.getCharacterInstance();
            it.setText(input);
            int start = it.first();
            for (int end = it.next(); end != java.text.BreakIterator.DONE;
                    start = end, end = it.next()) {
                String g = input.substring(start, end).trim();
                if (g.length() > 0) out.add(g);
                if (out.size() >= 16) break;
            }
        } catch (Throwable t) { if (input.trim().length() > 0) out.add(input.trim()); }
        return out;
    }
    private File snowImageDir() {
        File d = new File(getFilesDir(), "snow_images");
        if (!d.exists()) d.mkdirs();
        return d;
    }
    private List<File> snowImageFiles() {
        List<File> out = new ArrayList<File>();
        File[] fs = snowImageDir().listFiles();
        if (fs != null) for (File f : fs) if (f.getName().endsWith(".png")) out.add(f);
        Collections.sort(out, new Comparator<File>() {
            @Override public int compare(File a, File b) { return a.getName().compareTo(b.getName()); }
        });
        // 兼容旧版单图
        File legacy = new File(getFilesDir(), "snow_image.png");
        if (out.isEmpty() && legacy.exists()) out.add(legacy);
        return out;
    }
    private String snowBitmapCacheKey = "";
    private void loadSnowBitmaps() {
        List<File> files = snowImageFiles();
        StringBuilder key = new StringBuilder();
        for (File f : files) key.append(f.getName()).append(':').append(f.lastModified()).append(';');
        if (key.toString().equals(snowBitmapCacheKey) && !snow.bitmaps.isEmpty()) return;
        snowBitmapCacheKey = key.toString();
        List<Bitmap> list = new ArrayList<Bitmap>();
        for (File f : files) {
            try {
                Bitmap b = BitmapFactory.decodeFile(f.getAbsolutePath());
                if (b != null) list.add(b);
            } catch (Throwable t) { /* 跳过坏图 */ }
        }
        snow.bitmaps = list;
        snow.bitmap = list.isEmpty() ? null : list.get(0);
    }
    private void applySnowSetting() {
        boolean on = prefs.getBoolean("snow", true);
        if (snow != null) {
            snow.mode = prefs.getInt("snow_mode", 5);
            if (snow.mode < 0 || snow.mode > 5) snow.mode = 5;
            if (snow.trollBitmap == null) {
                try { snow.trollBitmap = BitmapFactory.decodeResource(
                        getResources(), R.drawable.troll_icon); }
                catch (Throwable t) { /* 图标解码失败时巨魔层不画，不崩 */ }
            }
            snow.emoji = prefs.getString("snow_emoji", "\u2744\uFE0F");
            snow.emojis = parseEmojis(prefs.getString("snow_emojis", snow.emoji));
            if (snow.emojis.isEmpty()) snow.emojis.add(snow.emoji);
            loadSnowBitmaps();
            snow.sizeScale = prefs.getInt("snow_size", 100) / 100f;
            snow.densityScale = prefs.getInt("snow_density", 100) / 100f;
            snow.speedScale = prefs.getInt("snow_speed", 100) / 100f;
            snow.gravityOn = prefs.getBoolean("snow_gravity", true);
            snow.setVisibility(on ? View.VISIBLE : View.GONE);
            snow.setRunning(on);
            snow.refreshFlakes();
            updateSensorRegistration();
        }
    }
    private void pickSnowImage() {
        try {
            Intent i = new Intent(Intent.ACTION_GET_CONTENT);
            i.setType("image/*");
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
            startActivityForResult(Intent.createChooser(i, "选择飘落图片（可多选）"), REQ_PICK_IMAGE);
        } catch (Throwable t) {
            Toast.makeText(this, "无法打开图片选择器", Toast.LENGTH_LONG).show();
        }
    }
    @Override
    protected void onActivityResult(int code, int result, Intent data) {
        super.onActivityResult(code, result, data);
        if (code != REQ_PICK_IMAGE || result != RESULT_OK || data == null) return;
        final List<Uri> uris = new ArrayList<Uri>();
        if (data.getClipData() != null) {
            for (int i = 0; i < data.getClipData().getItemCount(); i++) {
                Uri u = data.getClipData().getItemAt(i).getUri();
                if (u != null) uris.add(u);
            }
        } else if (data.getData() != null) uris.add(data.getData());
        if (uris.isEmpty()) return;
        new Thread(new Runnable() {
            @Override public void run() {
                int ok = 0;
                for (Uri uri : uris) {
                    try {
                        InputStream in = getContentResolver().openInputStream(uri);
                        Bitmap src = BitmapFactory.decodeStream(in);
                        if (in != null) in.close();
                        if (src == null) continue;
                        int max = 192;
                        float scale = Math.min(1f, (float) max
                                / Math.max(src.getWidth(), src.getHeight()));
                        Bitmap small = scale < 1f ? Bitmap.createScaledBitmap(src,
                                Math.max(1, (int) (src.getWidth() * scale)),
                                Math.max(1, (int) (src.getHeight() * scale)), true) : src;
                        File out = new File(snowImageDir(),
                                "img_" + System.currentTimeMillis() + "_" + ok + ".png");
                        FileOutputStream fos = new FileOutputStream(out);
                        small.compress(Bitmap.CompressFormat.PNG, 100, fos);
                        fos.close();
                        ok++;
                    } catch (Throwable t) { /* 跳过失败的一张 */ }
                }
                if (ok > 0) prefs.edit().putInt("snow_mode", 4)
                        .putBoolean("snow", true).apply();
                final String m = ok > 0 ? "已添加 " + ok + " 张飘落图片，混合飘落已开启 ✓"
                        : "保存图片失败";
                ui.post(new Runnable() {
                    @Override public void run() {
                        snowBitmapCacheKey = "";
                        Toast.makeText(MainActivity.this, m, Toast.LENGTH_LONG).show();
                        applySnowSetting();
                    }
                });
            }
        }).start();
    }

    // ---------- 国产 ROM「获取应用列表」权限 ----------
    private boolean listPermDefined() {
        try {
            return getPackageManager().getPermissionInfo(PERM_GET_APPS, 0) != null;
        } catch (Throwable t) { return false; }
    }
    private boolean listPermGranted() {
        if (Build.VERSION.SDK_INT < 23 || !listPermDefined()) return true;
        return checkSelfPermission(PERM_GET_APPS) == PackageManager.PERMISSION_GRANTED;
    }
    /** 返回 true 表示已发起申请（等回调再加载） */
    private boolean requestListPermission(boolean fromButton) {
        if (listPermGranted()) { permBtn.setVisibility(View.GONE); return false; }
        if (Build.VERSION.SDK_INT >= 23) {
            requestPermissions(new String[]{PERM_GET_APPS}, REQ_LIST_PERM);
            return true;
        }
        return false;
    }
    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] results) {
        super.onRequestPermissionsResult(code, perms, results);
        if (code == REQ_LIST_PERM) {
            boolean ok = results.length > 0
                    && results[0] == PackageManager.PERMISSION_GRANTED;
            if (!ok) {
                Toast.makeText(this, "未授权获取应用列表，列表可能为空。"
                        + "可在系统设置→应用→应用冻结器→权限里开启", Toast.LENGTH_LONG).show();
            }
            loadApps();
        }
    }
    private void openAppSettings() {
        try {
            Intent i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:" + getPackageName()));
            startActivity(i);
        } catch (Throwable t) {
            Toast.makeText(this, "请到系统设置→应用→应用冻结器→权限开启「获取应用列表」",
                    Toast.LENGTH_LONG).show();
        }
    }

    private void setCategory(int idx) {
        category = idx;
        for (int i = 0; i < 4; i++) styleBtn(catBtns[i], i == idx);
        applyFilter();
    }
    private void setMultiMode(boolean on) {
        multiMode = on;
        styleBtn(multiBtn, on);
        multiBtn.setText(on ? "完成" : "多选");
        batchBar.setVisibility(on ? View.VISIBLE : View.GONE);
        if (!on) for (AppItem i : allApps) i.selected = false;
        adapter.notifyDataSetChanged(); updateBatchBar();
    }
    private int selectedCount() {
        int n = 0; for (AppItem i : allApps) if (i.selected) n++; return n;
    }
    private void updateBatchBar() {
        int n = selectedCount();
        batchFreezeBtn.setText("批量冻结(" + n + ")");
        batchUnfreezeBtn.setText("批量解冻(" + n + ")");
    }

    // ---------- 应用列表加载 ----------
    private void loadApps() {
        if (loading) return;
        loading = true; loadFailed = false;
        emptyText.setText("正在加载应用列表…");
        emptyText.setVisibility(View.VISIBLE);
        new Thread(new Runnable() {
            @Override public void run() {
                final List<AppItem> result = new ArrayList<AppItem>();
                String error = null;
                try {
                    PackageManager pm = getPackageManager();
                    // MATCH_DISABLED_COMPONENTS(512)：包含已冻结/禁用应用
                    List<PackageInfo> packs = pm.getInstalledPackages(512);
                    if (packs == null || packs.size() <= 1) {
                        // 兜底再试 Application 列表
                        List<ApplicationInfo> infos = pm.getInstalledApplications(512);
                        if (infos != null && (packs == null || infos.size() > packs.size())) {
                            packs = new ArrayList<PackageInfo>();
                            for (ApplicationInfo ai : infos) {
                                PackageInfo pi = new PackageInfo();
                                pi.packageName = ai.packageName;
                                pi.applicationInfo = ai;
                                packs.add(pi);
                            }
                        }
                    }
                    String self = getPackageName();
                    if (packs != null) for (PackageInfo pi : packs) {
                        try {
                            if (pi == null || pi.packageName == null) continue;
                            if (self.equals(pi.packageName)) continue;
                            ApplicationInfo ai = pi.applicationInfo;
                            if (ai == null) ai = pm.getApplicationInfo(pi.packageName, 512);
                            AppItem item = new AppItem();
                            item.pkg = pi.packageName;
                            item.system = (ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0
                                    || (ai.flags & ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0;
                            item.enabled = ai.enabled;
                            item.versionName = pi.versionName != null ? pi.versionName : "";
                            item.versionCode = Build.VERSION.SDK_INT >= 28
                                    ? pi.getLongVersionCode() : pi.versionCode;
                            try {
                                CharSequence label = pm.getApplicationLabel(ai);
                                item.name = label != null && label.length() > 0
                                        ? label.toString() : pi.packageName;
                            } catch (Throwable t) { item.name = pi.packageName; }
                            try { item.icon = pm.getApplicationIcon(ai); }
                            catch (Throwable t) {
                                try { item.icon = pm.getDefaultActivityIcon(); }
                                catch (Throwable t2) { item.icon = null; }
                            }
                            result.add(item);
                        } catch (Throwable t) { /* 单个应用异常不拖垮整表 */ }
                    }
                    Collections.sort(result, new Comparator<AppItem>() {
                        @Override public int compare(AppItem a, AppItem b) {
                            return a.name.compareToIgnoreCase(b.name);
                        }
                    });
                } catch (Throwable t) {
                    error = t.getClass().getSimpleName() + ": " + t.getMessage();
                }
                final String err = error;
                ui.post(new Runnable() {
                    @Override public void run() {
                        loading = false;
                        loadFailed = err != null;
                        loadError = err != null ? err : "";
                        allApps.clear(); allApps.addAll(result);
                        permBtn.setVisibility(listPermGranted() ? View.GONE : View.VISIBLE);
                        applyFilter(); updateStatus();
                    }
                });
            }
        }).start();
    }

    private void applyFilter() {
        String q = searchBox == null ? ""
                : searchBox.getText().toString().trim().toLowerCase(Locale.ROOT);
        shownApps.clear();
        for (AppItem item : allApps) {
            if (category == CAT_THIRD && item.system) continue;
            if (category == CAT_SYSTEM && !item.system) continue;
            if (category == CAT_FROZEN && item.enabled) continue;
            if (q.length() > 0
                    && !item.name.toLowerCase(Locale.ROOT).contains(q)
                    && !item.pkg.toLowerCase(Locale.ROOT).contains(q)) continue;
            shownApps.add(item);
        }
        if (adapter != null) adapter.notifyDataSetChanged();
        updateEmpty();
        updateBatchBar();
    }

    private void updateEmpty() {
        if (emptyText == null) return;
        if (loading) { emptyText.setText("正在加载应用列表…"); emptyText.setVisibility(View.VISIBLE); return; }
        if (!shownApps.isEmpty()) { emptyText.setVisibility(View.GONE); return; }
        emptyText.setVisibility(View.VISIBLE);
        if (loadFailed) {
            emptyText.setText("加载失败：" + loadError + "\n点右上角「刷新」重试");
        } else if (allApps.isEmpty()) {
            emptyText.setText(listPermGranted()
                    ? "没有读到应用列表。\n请点「刷新」重试；小米/澎湃OS 还需在系统设置→应用→应用冻结器→权限里允许「获取应用列表」"
                    : "未授权「获取应用列表」权限，系统不返回应用列表。\n点上方按钮授权，或到系统设置→应用→应用冻结器→权限里开启");
        } else if (category == CAT_FROZEN) {
            emptyText.setText("还没有已冻结的应用");
        } else {
            emptyText.setText("当前筛选下没有应用");
        }
    }

    private void updateStatus() {
        int third = 0, system = 0, frozen = 0;
        for (AppItem i : allApps) {
            if (i.system) system++; else third++;
            if (!i.enabled) frozen++;
        }
        String ch;
        if (shizukuGranted) ch = "当前通道：Shizuku ✓";
        else if (hasRoot != null && hasRoot) ch = "当前通道：Root ✓";
        else if (shizukuRunning) ch = "Shizuku 已运行，点下方按钮授权";
        else if (hasRoot == null) ch = "root / Shizuku 检测中…";
        else ch = "⚠ 无 root 且 Shizuku 未运行";
        if (shizukuBtn != null) shizukuBtn.setText(shizukuGranted ? "Shizuku 已授权 ✓"
                : shizukuRunning ? "点我授权 Shizuku" : "Shizuku 未运行（点我看说明）");
        statusText.setText(ch + " · 共 " + allApps.size() + " 个（第三方 " + third
                + " · 系统 " + system + "）· 已冻结 " + frozen + " 个");
    }

    // ---------- root ----------
    private void checkRoot() {
        new Thread(new Runnable() {
            @Override public void run() {
                final boolean ok = runSu("id").contains("uid=0");
                ui.post(new Runnable() {
                    @Override public void run() {
                        hasRoot = ok; updateStatus();
                        if (!ok && !shizukuGranted && !shizukuRunning) showNoPermissionDialog();
                    }
                });
            }
        }).start();
    }
    private String runSu(String command) {
        Process process = null;
        try {
            process = Runtime.getRuntime().exec("su");
            DataOutputStream os = new DataOutputStream(process.getOutputStream());
            os.writeBytes(command + "\n"); os.writeBytes("exit\n"); os.flush();
            StringBuilder sb = new StringBuilder();
            BufferedReader reader = new BufferedReader(
                    new InputStreamReader(process.getInputStream()));
            String line;
            while ((line = reader.readLine()) != null) sb.append(line).append('\n');
            process.waitFor();
            return sb.toString();
        } catch (Exception e) { return ""; }
        finally { if (process != null) process.destroy(); }
    }

    // ---------- Shizuku ----------
    private void initShizuku() {
        if (Build.VERSION.SDK_INT < 23) return;
        try {
            Shizuku.addBinderReceivedListenerSticky(new Shizuku.OnBinderReceivedListener() {
                @Override public void onBinderReceived() {
                    shizukuRunning = true; refreshShizukuPermission(); updateStatus();
                }
            });
            Shizuku.addBinderDeadListener(new Shizuku.OnBinderDeadListener() {
                @Override public void onBinderDead() {
                    shizukuRunning = false; shizukuGranted = false; updateStatus();
                }
            });
            Shizuku.addRequestPermissionResultListener(
                    new Shizuku.OnRequestPermissionResultListener() {
                @Override public void onRequestPermissionResult(int code, int result) {
                    if (code != REQ_SHIZUKU) return;
                    shizukuGranted = result == PackageManager.PERMISSION_GRANTED;
                    Toast.makeText(MainActivity.this,
                            shizukuGranted ? "Shizuku 授权成功 ✓" : "Shizuku 授权被拒绝",
                            Toast.LENGTH_SHORT).show();
                    updateStatus();
                }
            });
            shizukuRunning = Shizuku.pingBinder();
            refreshShizukuPermission();
        } catch (Throwable t) { shizukuRunning = false; shizukuGranted = false; }
        updateStatus();
    }
    private void refreshShizukuPermission() {
        try {
            shizukuGranted = shizukuRunning
                    && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED;
        } catch (Throwable t) { shizukuGranted = false; }
    }
    private void requestShizukuPermissionSafe() {
        try { Shizuku.requestPermission(REQ_SHIZUKU); }
        catch (Throwable t) {
            shizukuRunning = false; shizukuGranted = false;
            Toast.makeText(this, "Shizuku 不可用，请确认它已启动", Toast.LENGTH_LONG).show();
            updateStatus();
        }
    }
    private void onShizukuButton() {
        if (Build.VERSION.SDK_INT < 23) {
            Toast.makeText(this, "Shizuku 需要 Android 6.0 以上", Toast.LENGTH_LONG).show(); return;
        }
        try { shizukuRunning = Shizuku.pingBinder(); } catch (Throwable t) { shizukuRunning = false; }
        refreshShizukuPermission(); updateStatus();
        if (shizukuGranted) Toast.makeText(this, "Shizuku 已授权，可以直接冻结", Toast.LENGTH_SHORT).show();
        else if (shizukuRunning) requestShizukuPermissionSafe();
        else showNoPermissionDialog();
    }
    private boolean setEnabledViaShizuku(String pkg, boolean freeze) {
        int[] states = freeze ? new int[]{2, 3} : new int[]{1, 0};
        for (int state : states) {
            try {
                IBinder binder = new ShizukuBinderWrapper(
                        SystemServiceHelper.getSystemService("package"));
                Class<?> stub = Class.forName("android.content.pm.IPackageManager$Stub");
                Object ipm = stub.getMethod("asInterface", IBinder.class).invoke(null, binder);
                int userId = android.os.Process.myUid() / 100000;
                ipm.getClass().getMethod("setApplicationEnabledSetting",
                                String.class, int.class, int.class, int.class, String.class)
                        .invoke(ipm, pkg, state, 0, userId, getPackageName());
                if (readEnabled(pkg) == !freeze) return true;
            } catch (Throwable t) { /* 换状态重试 */ }
        }
        return false;
    }
    /** 回读真实启用状态 */
    private boolean readEnabled(String pkg) {
        try {
            int s = getPackageManager().getApplicationEnabledSetting(pkg);
            if (s == PackageManager.COMPONENT_ENABLED_STATE_DISABLED
                    || s == PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER
                    || s == PackageManager.COMPONENT_ENABLED_STATE_DISABLED_UNTIL_USED) return false;
            ApplicationInfo ai = getPackageManager().getApplicationInfo(pkg, 512);
            return ai.enabled;
        } catch (Throwable t) { return true; }
    }

    private boolean canOperate() {
        refreshShizukuPermission();
        if (shizukuGranted || (hasRoot != null && hasRoot)) return true;
        if (shizukuRunning) {
            Toast.makeText(this, "请先点「Shizuku 授权」", Toast.LENGTH_SHORT).show();
            requestShizukuPermissionSafe();
        } else showNoPermissionDialog();
        return false;
    }
    /** 后台线程调用：执行并回读确认 */
    private boolean doSetEnabled(String pkg, boolean freeze) {
        boolean ok = false;
        if (shizukuGranted) ok = setEnabledViaShizuku(pkg, freeze);
        if (!ok && hasRoot != null && hasRoot) {
            runSu((freeze ? "pm disable " : "pm enable ") + pkg);
            ok = readEnabled(pkg) == !freeze;
        }
        return ok;
    }

    private void toggleFreeze(final AppItem item) {
        if (!canOperate()) return;
        final boolean freeze = item.enabled;
        String msg = freeze
                ? "确定冻结「" + item.name + "」吗？\n冻结后图标消失、不能运行和自启，数据保留，随时可解冻。"
                : "确定解冻「" + item.name + "」吗？";
        if (freeze && item.system) msg += "\n\n⚠ 这是系统应用，冻结可能导致系统功能异常，请谨慎！";
        new AlertDialog.Builder(this)
                .setTitle(freeze ? "冻结应用" : "解冻应用").setMessage(msg)
                .setPositiveButton(freeze ? "冻结" : "解冻", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        new Thread(new Runnable() {
                            @Override public void run() {
                                final boolean ok = doSetEnabled(item.pkg, freeze);
                                final boolean nowEnabled = readEnabled(item.pkg);
                                ui.post(new Runnable() {
                                    @Override public void run() {
                                        item.enabled = nowEnabled;
                                        Toast.makeText(MainActivity.this, ok
                                                ? (freeze ? "已冻结 " : "已解冻 ") + item.name + " ✓"
                                                : "操作失败：" + item.name + "，请确认 Shizuku/root 已授权",
                                                ok ? Toast.LENGTH_SHORT : Toast.LENGTH_LONG).show();
                                        applyFilter(); updateStatus();
                                    }
                                });
                            }
                        }).start();
                    }
                })
                .setNegativeButton("取消", null).show();
    }

    private void batchToggle(final boolean freeze) {
        final List<AppItem> targets = new ArrayList<AppItem>();
        boolean hasSystem = false;
        for (AppItem i : allApps) if (i.selected && i.enabled == freeze) {
            targets.add(i); if (i.system) hasSystem = true;
        }
        if (targets.isEmpty()) {
            Toast.makeText(this, freeze ? "没有选中可冻结的应用" : "没有选中可解冻的应用",
                    Toast.LENGTH_SHORT).show(); return;
        }
        if (!canOperate()) return;
        String msg = "确定" + (freeze ? "冻结" : "解冻") + "选中的 " + targets.size() + " 个应用吗？";
        if (freeze && hasSystem) msg += "\n\n⚠ 包含系统应用，冻结可能导致系统功能异常！";
        new AlertDialog.Builder(this)
                .setTitle(freeze ? "批量冻结" : "批量解冻").setMessage(msg)
                .setPositiveButton("确定", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        Toast.makeText(MainActivity.this, "正在批量处理…", Toast.LENGTH_SHORT).show();
                        new Thread(new Runnable() {
                            @Override public void run() {
                                int okCount = 0;
                                for (AppItem i : targets) {
                                    if (doSetEnabled(i.pkg, freeze)) okCount++;
                                    i.enabled = readEnabled(i.pkg);
                                    i.selected = false;
                                }
                                final int okF = okCount;
                                ui.post(new Runnable() {
                                    @Override public void run() {
                                        Toast.makeText(MainActivity.this,
                                                "批量" + (freeze ? "冻结" : "解冻") + "完成：成功 "
                                                + okF + " / " + targets.size(),
                                                Toast.LENGTH_LONG).show();
                                        applyFilter(); updateStatus();
                                    }
                                });
                            }
                        }).start();
                    }
                })
                .setNegativeButton("取消", null).show();
    }

    private void showDetail(final AppItem item) {
        String msg = "包名：" + item.pkg
                + "\n版本：" + (item.versionName.length() > 0 ? item.versionName : "未知")
                + " (" + item.versionCode + ")"
                + "\n类型：" + (item.system ? "系统应用" : "第三方应用")
                + "\n状态：" + (item.enabled ? "正常" : "❄ 已冻结");
        new AlertDialog.Builder(this)
                .setTitle(item.name).setMessage(msg)
                .setPositiveButton(item.enabled ? "冻结" : "解冻",
                        new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) { toggleFreeze(item); }
                })
                .setNeutralButton("复制包名", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        ClipboardManager cm = (ClipboardManager)
                                getSystemService(Context.CLIPBOARD_SERVICE);
                        if (cm != null) {
                            cm.setPrimaryClip(ClipData.newPlainText("pkg", item.pkg));
                            Toast.makeText(MainActivity.this, "包名已复制", Toast.LENGTH_SHORT).show();
                        }
                    }
                })
                .setNegativeButton("关闭", null).show();
    }

    /** 导航栏液态玻璃：更通透的黑灰玻璃体 + 顶部强高光条 + 底部微反光
     *  + 双层亮边描边 + 顶部内阴影，模拟真实玻璃折射层次 */
    private Drawable navGlass() {
        // 玻璃体：上浅、中透、下微亮（底部折射回光），整体更通透
        GradientDrawable body = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{Color.argb(128, 38, 38, 46),
                          Color.argb(116, 30, 30, 38),
                          Color.argb(122, 36, 36, 44)});
        body.setCornerRadius(dp(28));
        // 顶部内阴影：高光条下方一道暗带，做出玻璃厚度
        GradientDrawable innerShadow = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{Color.argb(0, 0, 0, 0), Color.argb(46, 0, 0, 0),
                          Color.argb(0, 0, 0, 0), Color.argb(0, 0, 0, 0)});
        innerShadow.setCornerRadius(dp(27));
        // 顶部强高光条：上沿最亮、向下快速衰减，只占上部
        GradientDrawable hi = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{Color.argb(120, 255, 255, 255),
                          Color.argb(44, 255, 255, 255),
                          Color.argb(0, 255, 255, 255),
                          Color.argb(0, 255, 255, 255)});
        hi.setCornerRadius(dp(27));
        // 底部微反光：下沿一道柔光，模拟桌面反射
        GradientDrawable refl = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{Color.argb(0, 255, 255, 255),
                          Color.argb(0, 255, 255, 255),
                          Color.argb(36, 255, 255, 255),
                          Color.argb(52, 255, 255, 255)});
        refl.setCornerRadius(dp(27));
        // 斜向镜面光泽：左上到右下的折射光带
        GradientDrawable sheen = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{Color.argb(34, 255, 255, 255),
                          Color.argb(0, 255, 255, 255),
                          Color.argb(16, 255, 255, 255),
                          Color.argb(0, 255, 255, 255)});
        sheen.setCornerRadius(dp(27));
        // 边缘亮边：外圈强亮边 + 内圈弱亮边，玻璃切边感
        GradientDrawable edgeOuter = new GradientDrawable();
        edgeOuter.setColor(Color.TRANSPARENT);
        edgeOuter.setCornerRadius(dp(27));
        edgeOuter.setStroke(Math.max(1, dp(1)), Color.argb(96, 250, 250, 255));
        GradientDrawable edgeInner = new GradientDrawable();
        edgeInner.setColor(Color.TRANSPARENT);
        edgeInner.setCornerRadius(dp(26));
        edgeInner.setStroke(Math.max(1, dp(1)), Color.argb(36, 255, 255, 255));
        LayerDrawable layer = new LayerDrawable(
                new Drawable[]{body, innerShadow, hi, refl, sheen, edgeOuter, edgeInner});
        // 各层整幅贴合胶囊轮廓（内缩 1dp），描边完整不被视图边界裁掉一半
        layer.setLayerInset(1, dp(1), dp(1), dp(1), dp(1));
        layer.setLayerInset(2, dp(1), dp(1), dp(1), dp(1));
        layer.setLayerInset(3, dp(1), dp(1), dp(1), dp(1));
        layer.setLayerInset(4, dp(1), dp(1), dp(1), dp(1));
        layer.setLayerInset(5, dp(1), dp(1), dp(1), dp(1));
        layer.setLayerInset(6, dp(2), dp(2), dp(2), dp(2));
        return layer;
    }
    /** 高亮胶囊液态玻璃泡：半透明亮色玻璃体 + 顶部强高光 + 底部反光 + 双层亮边 */
    private Drawable navBubble() {
        GradientDrawable body = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{Color.argb(74, 240, 240, 250),
                          Color.argb(52, 215, 215, 230),
                          Color.argb(64, 232, 232, 244)});
        body.setCornerRadius(dp(23));
        GradientDrawable hi = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{Color.argb(150, 255, 255, 255),
                          Color.argb(56, 255, 255, 255),
                          Color.argb(0, 255, 255, 255),
                          Color.argb(0, 255, 255, 255)});
        hi.setCornerRadius(dp(22));
        GradientDrawable refl = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{Color.argb(0, 255, 255, 255),
                          Color.argb(0, 255, 255, 255),
                          Color.argb(0, 255, 255, 255),
                          Color.argb(64, 255, 255, 255)});
        refl.setCornerRadius(dp(22));
        GradientDrawable edgeOuter = new GradientDrawable();
        edgeOuter.setColor(Color.TRANSPARENT);
        edgeOuter.setCornerRadius(dp(22));
        edgeOuter.setStroke(Math.max(1, dp(1)), Color.argb(140, 255, 255, 255));
        GradientDrawable edgeInner = new GradientDrawable();
        edgeInner.setColor(Color.TRANSPARENT);
        edgeInner.setCornerRadius(dp(21));
        edgeInner.setStroke(Math.max(1, dp(1)), Color.argb(44, 255, 255, 255));
        LayerDrawable layer = new LayerDrawable(
                new Drawable[]{body, hi, refl, edgeOuter, edgeInner});
        layer.setLayerInset(1, dp(1), dp(1), dp(1), dp(1));
        layer.setLayerInset(2, dp(1), dp(1), dp(1), dp(1));
        layer.setLayerInset(3, dp(1), dp(1), dp(1), dp(1));
        layer.setLayerInset(4, dp(2), dp(2), dp(2), dp(2));
        return layer;
    }
    /** 高亮胶囊尺寸/位置：占导航栏内宽一半，随 navPos 滑动；滑动中弹性拉伸、纵向微挤压 */
    private void layoutNavHighlight(FrameLayout navBar) {
        int innerW = navBar.getWidth() - dp(10);
        if (innerW <= 0 || navHighlight == null) return;
        int tabW = innerW / 3;
        // 弹性拉伸：宽度最多 +22%，以移动中心为锚；纵向挤压最多 -8%
        int w = Math.round(dp(48) * (1f + 0.22f * navStretch));
        ViewGroup.LayoutParams p = navHighlight.getLayoutParams();
        if (p.width != w) { p.width = w; navHighlight.setLayoutParams(p); }
        float centerX = dp(5) + navPos * tabW + tabW / 2f;
        float x = centerX - w / 2f;
        float maxX = navBar.getWidth() - dp(5) - w;
        if (x < dp(5)) x = dp(5);
        if (x > maxX) x = maxX;
        navHighlight.setX(x);
        navHighlight.setY(dp(5));
        navHighlight.setScaleY(1f - 0.08f * navStretch);
    }
    /** 页签颜色随高亮位置渐变：靠近高亮的变亮，远离的变灰 */
    private void updateNavColors() {
        for (int i = 0; i < 3; i++) {
            if (navIcons[i] == null) continue;
            float f = 1f - Math.min(1f, Math.abs(navPos - i)); // 1=选中 0=未选
            int a = (int) (150 + 105 * f);
            int c = (int) (165 + 90 * f);
            navIcons[i].setTextColor(Color.argb(a, c, c, c));
            navLabels[i].setTextColor(Color.argb(a, c, c, c));
            float scale = 1f + 0.08f * f;
            navIcons[i].setScaleX(scale); navIcons[i].setScaleY(scale);
        }
    }
    /** 酷安式可拖动导航：x 为导航栏内坐标。拖动跟手+拉伸，松手吸附最近页签（甩动按方向），轻点切换 */
    private boolean onNavTouch(float x, MotionEvent e) {
        if (navBarRef == null) return false;
        float tabW = (navBarRef.getWidth() - dp(10)) / 3f;
        if (tabW <= 0) return false;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                if (navAnimator != null) navAnimator.cancel();
                navDownX = x; navLastX = x; navDownPos = navPos;
                navLastTime = e.getEventTime(); navVelocity = 0f;
                navDragging = false;
                return true;
            case MotionEvent.ACTION_MOVE: {
                float dx = x - navDownX;
                if (!navDragging && Math.abs(dx) > dp(6)) navDragging = true;
                if (navDragging) {
                    long dt = Math.max(1, e.getEventTime() - navLastTime);
                    float v = (x - navLastX) * 1000f / dt;
                    navVelocity = navVelocity * 0.6f + v * 0.4f;
                    navPos = Math.max(0f, Math.min(2f, navDownPos + dx / tabW));
                    navStretch = Math.min(1f, Math.abs(navVelocity) / 2200f);
                    layoutNavHighlight(navBarRef);
                    updateNavColors();
                }
                navLastX = x; navLastTime = e.getEventTime();
                return true;
            }
            case MotionEvent.ACTION_UP: {
                int target;
                if (!navDragging) {
                    target = Math.max(0, Math.min(2, (int) ((x - dp(5)) / tabW)));
                } else if (navVelocity > 900f) {
                    target = Math.min(2, (int) Math.floor(navPos) + 1);
                } else if (navVelocity < -900f) {
                    target = Math.max(0, (int) Math.ceil(navPos) - 1);
                } else {
                    target = Math.max(0, Math.min(2, Math.round(navPos)));
                }
                navDragging = false;
                switchTab(target);
                return true;
            }
            case MotionEvent.ACTION_CANCEL:
                navDragging = false;
                animateNavTo(currentTab);
                return true;
        }
        return false;
    }
    /** 高亮胶囊弹性滑动到目标页签（约320ms，中途拉伸、到位过冲回弹） */
    private void animateNavTo(final int tab) {
        if (navAnimator != null) navAnimator.cancel();
        if (navPos == tab) { navStretch = 0f; updateNavColors(); return; }
        final View parent = navHighlight != null ? (View) navHighlight.getParent() : null;
        navAnimator = ValueAnimator.ofFloat(navPos, tab);
        navAnimator.setDuration(320);
        navAnimator.setInterpolator(new OvershootInterpolator(1.1f));
        navAnimator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override public void onAnimationUpdate(ValueAnimator anim) {
                navPos = (Float) anim.getAnimatedValue();
                float f = anim.getAnimatedFraction();
                navStretch = (float) Math.sin(Math.PI * Math.min(1f, f));
                if (parent instanceof FrameLayout) layoutNavHighlight((FrameLayout) parent);
                updateNavColors();
            }
        });
        navAnimator.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(android.animation.Animator a) {
                navPos = tab; navStretch = 0f;
                if (parent instanceof FrameLayout) layoutNavHighlight((FrameLayout) parent);
                updateNavColors();
            }
        });
        navAnimator.start();
    }

    /** 底部导航切换：0主页 1设置 2关于（设置/关于页每次进入重建，状态最新） */
    private void switchTab(int tab) {
        currentTab = tab;
        homePage.setVisibility(tab == 0 ? View.VISIBLE : View.GONE);
        settingsContainer.setVisibility(tab == 1 ? View.VISIBLE : View.GONE);
        aboutContainer.setVisibility(tab == 2 ? View.VISIBLE : View.GONE);
        animateNavTo(tab);
        if (tab == 1) {
            settingsContainer.removeAllViews();
            settingsContainer.addView(buildSettingsPage(), new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        } else if (tab == 2) {
            aboutContainer.removeAllViews();
            aboutContainer.addView(buildAboutPage(), new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }
    }
    @Override public void onBackPressed() {
        if (currentTab != 0) switchTab(0); else super.onBackPressed();
    }

    private ScrollView buildSettingsPage() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(6), dp(2), dp(6), dp(8));
        TextView t = new TextView(this);
        t.setText("设置"); t.setTextSize(22); t.setTextColor(Color.WHITE);
        t.setTypeface(null, android.graphics.Typeface.BOLD);
        t.setPadding(0, 0, 0, dp(14)); box.addView(t);

        // 飘落动画开关
        LinearLayout snowCard = new LinearLayout(this);
        snowCard.setOrientation(LinearLayout.HORIZONTAL);
        snowCard.setGravity(Gravity.CENTER_VERTICAL);
        snowCard.setBackground(glassCard(18, 80));
        snowCard.setPadding(dp(16), dp(12), dp(16), dp(12));
        TextView snowLabel = new TextView(this);
        snowLabel.setText("飘落动画"); snowLabel.setTextSize(16);
        snowLabel.setTextColor(Color.WHITE);
        snowCard.addView(snowLabel, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        final Button snowToggle = makeBtn(prefs.getBoolean("snow", true) ? "开" : "关",
                prefs.getBoolean("snow", true));
        snowToggle.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                boolean on = !prefs.getBoolean("snow", true);
                prefs.edit().putBoolean("snow", on).apply();
                snowToggle.setText(on ? "开" : "关");
                styleBtn(snowToggle, on);
                applySnowSetting();
            }
        });
        snowCard.addView(snowToggle, new LinearLayout.LayoutParams(dp(72), dp(40)));
        LinearLayout.LayoutParams scp = rowParams(ViewGroup.LayoutParams.WRAP_CONTENT, 10);
        box.addView(snowCard, scp);

        // 重力感应开关（倾斜手机雪花跟随飘向）
        LinearLayout gravCard = new LinearLayout(this);
        gravCard.setOrientation(LinearLayout.HORIZONTAL);
        gravCard.setGravity(Gravity.CENTER_VERTICAL);
        gravCard.setBackground(glassCard(18, 80));
        gravCard.setPadding(dp(16), dp(12), dp(16), dp(12));
        TextView gravLabel = new TextView(this);
        gravLabel.setText("重力感应跟随"); gravLabel.setTextSize(16);
        gravLabel.setTextColor(Color.WHITE);
        gravCard.addView(gravLabel, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        final Button gravToggle = makeBtn(prefs.getBoolean("snow_gravity", true) ? "开" : "关",
                prefs.getBoolean("snow_gravity", true));
        gravToggle.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                boolean on = !prefs.getBoolean("snow_gravity", true);
                prefs.edit().putBoolean("snow_gravity", on).apply();
                gravToggle.setText(on ? "开" : "关");
                styleBtn(gravToggle, on);
                applySnowSetting();
            }
        });
        gravCard.addView(gravToggle, new LinearLayout.LayoutParams(dp(72), dp(40)));
        box.addView(gravCard, rowParams(ViewGroup.LayoutParams.WRAP_CONTENT, 10));

        // 飘落类型：雪花+巨魔(默认,5) / 雪花 / 巨魔雨 / 混合 / 自定义图片 / emoji（旧存档值不变）
        final String[] modeNames = {"雪花", "自定义图片", "emoji", "巨魔雨", "混合 图片+emoji", "雪花+巨魔"};
        final int[] modeOrder = {5, 0, 3, 4, 1, 2};
        LinearLayout modeCard = new LinearLayout(this);
        modeCard.setOrientation(LinearLayout.HORIZONTAL);
        modeCard.setGravity(Gravity.CENTER_VERTICAL);
        modeCard.setBackground(glassCard(18, 80));
        modeCard.setPadding(dp(16), dp(12), dp(16), dp(12));
        TextView modeLabel = new TextView(this);
        modeLabel.setText("飘落类型"); modeLabel.setTextSize(16);
        modeLabel.setTextColor(Color.WHITE);
        modeCard.addView(modeLabel, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        final Button modeBtn = makeBtn(
                modeNames[Math.max(0, Math.min(5, prefs.getInt("snow_mode", 5)))], false);
        modeBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                int cur = prefs.getInt("snow_mode", 5), pos = 0;
                for (int i = 0; i < modeOrder.length; i++) if (modeOrder[i] == cur) pos = i;
                int m = modeOrder[(pos + 1) % modeOrder.length];
                prefs.edit().putInt("snow_mode", m).apply();
                modeBtn.setText(modeNames[m]);
                applySnowSetting();
                if ((m == 1 || m == 4) && snowImageFiles().isEmpty())
                    Toast.makeText(MainActivity.this, "还没添加图片，点下方「添加飘落图片」",
                            Toast.LENGTH_LONG).show();
            }
        });
        modeCard.addView(modeBtn, new LinearLayout.LayoutParams(dp(150), dp(40)));
        box.addView(modeCard, rowParams(ViewGroup.LayoutParams.WRAP_CONTENT, 10));

        final TextView imgCount = new TextView(this);
        imgCount.setText("已添加飘落图片：" + snowImageFiles().size() + " 张（混合/自定义图片模式用）");
        imgCount.setTextSize(13); imgCount.setTextColor(Color.argb(210, 220, 220, 228));
        imgCount.setPadding(dp(4), 0, 0, dp(6));
        box.addView(imgCount);
        LinearLayout imgRow = new LinearLayout(this);
        imgRow.setOrientation(LinearLayout.HORIZONTAL);
        Button pickBtn = makeBtn("添加飘落图片（可多选）", false);
        pickBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { pickSnowImage(); }
        });
        LinearLayout.LayoutParams pkp = new LinearLayout.LayoutParams(0, dp(44), 1f);
        pkp.rightMargin = dp(8);
        imgRow.addView(pickBtn, pkp);
        Button clearBtn = makeBtn("清空图片", false);
        clearBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                for (File f : snowImageFiles()) { try { f.delete(); } catch (Throwable t) {} }
                snowBitmapCacheKey = "";
                imgCount.setText("已添加飘落图片：0 张（混合/自定义图片模式用）");
                applySnowSetting();
                Toast.makeText(MainActivity.this, "飘落图片已清空", Toast.LENGTH_SHORT).show();
            }
        });
        imgRow.addView(clearBtn, new LinearLayout.LayoutParams(dp(96), dp(44)));
        box.addView(imgRow, rowParams(ViewGroup.LayoutParams.WRAP_CONTENT, 10));

        LinearLayout emojiRow = new LinearLayout(this);
        emojiRow.setOrientation(LinearLayout.HORIZONTAL);
        emojiRow.setGravity(Gravity.CENTER_VERTICAL);
        final EditText emojiInput = new EditText(this);
        emojiInput.setText(prefs.getString("snow_emojis", prefs.getString("snow_emoji", "\u2744\uFE0F🌸⭐")));
        emojiInput.setHint("输入多个 emoji，如 ❄️🌸⭐👹");
        emojiInput.setHintTextColor(Color.argb(160, 255, 255, 255));
        emojiInput.setTextColor(Color.WHITE); emojiInput.setTextSize(18);
        emojiInput.setSingleLine(true);
        emojiInput.setBackground(glassCard(16, 60));
        emojiInput.setPadding(dp(14), dp(10), dp(14), dp(10));
        LinearLayout.LayoutParams eip = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        eip.rightMargin = dp(8);
        emojiRow.addView(emojiInput, eip);
        Button emojiSave = makeBtn("保存列表", false);
        emojiSave.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                String e = emojiInput.getText().toString().trim();
                if (e.length() == 0) e = "\u2744\uFE0F";
                prefs.edit().putString("snow_emojis", e).putString("snow_emoji", e)
                        .putInt("snow_mode", 4).putBoolean("snow", true).apply();
                modeBtn.setText(modeNames[4]);
                applySnowSetting();
                Toast.makeText(MainActivity.this, "已保存 emoji 列表，混合飘落：" + e,
                        Toast.LENGTH_SHORT).show();
            }
        });
        emojiRow.addView(emojiSave, new LinearLayout.LayoutParams(dp(92), dp(44)));
        box.addView(emojiRow, rowParams(ViewGroup.LayoutParams.WRAP_CONTENT, 10));

        // 密度/速度/大小滑杆（30%~200%），比 7K 多一层可调
        String[][] sliders = {{"飘落密度", "snow_density"}, {"飘落速度", "snow_speed"},
                {"粒子大小", "snow_size"}};
        for (String[] sl : sliders) {
            final String key = sl[1];
            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setBackground(glassCard(18, 80));
            card.setPadding(dp(16), dp(10), dp(16), dp(10));
            final TextView lab = new TextView(this);
            lab.setText(sl[0] + "：" + prefs.getInt(key, 100) + "%");
            lab.setTextSize(15); lab.setTextColor(Color.WHITE);
            card.addView(lab);
            SeekBar bar = new SeekBar(this);
            bar.setMax(170); // 30..200
            bar.setProgress(Math.max(0, Math.min(170, prefs.getInt(key, 100) - 30)));
            final String title = sl[0];
            bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override public void onProgressChanged(SeekBar b, int prog, boolean user) {
                    int val = prog + 30;
                    lab.setText(title + "：" + val + "%");
                    prefs.edit().putInt(key, val).apply();
                    applySnowSetting();
                }
                @Override public void onStartTrackingTouch(SeekBar b) {}
                @Override public void onStopTrackingTouch(SeekBar b) {}
            });
            card.addView(bar, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(36)));
            box.addView(card, rowParams(ViewGroup.LayoutParams.WRAP_CONTENT, 10));
        }

        ScrollView scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.addView(box);
        return scroll;
    }


    /** 关于页：作者/版本/开源协议/项目说明/开发者抖音/检查更新 */
    private ScrollView buildAboutPage() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        TextView title = new TextView(this);
        title.setText("ℹ 关于"); title.setTextSize(24);
        title.setTextColor(Color.WHITE);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        title.setPadding(0, 0, 0, dp(14));
        box.addView(title);
        String[][] rows = {
                {"作者", "泪郁"},
                {"版本号", CURRENT_VERSION},
                {"开源协议", "GPL-3.0"},
                {"项目说明", "开源安卓应用冻结工具，支持 Shizuku（免 root）与 root 两种通道，"
                        + "冻结后应用不能运行和自启，数据保留，随时可解冻。"},
        };
        for (String[] row : rows) {
            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setBackground(glassCard(18, 80));
            card.setPadding(dp(16), dp(12), dp(16), dp(12));
            TextView k = new TextView(this);
            k.setText(row[0]); k.setTextSize(13);
            k.setTextColor(Color.argb(200, 200, 200, 208)); card.addView(k);
            TextView v = new TextView(this);
            v.setText(row[1]); v.setTextSize(16); v.setTextColor(Color.WHITE);
            v.setPadding(0, dp(4), 0, 0); card.addView(v);
            if ("版本号".equals(row[0])) {
                card.setClickable(true); card.setFocusable(true);
                card.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) { showAboutDialog(); }
                });
            }
            box.addView(card, rowParams(ViewGroup.LayoutParams.WRAP_CONTENT, 10));
        }
        // 关于应用入口：点击弹出底部关于弹窗
        LinearLayout aboutCard = new LinearLayout(this);
        aboutCard.setOrientation(LinearLayout.VERTICAL);
        aboutCard.setBackground(glassCard(18, 80));
        aboutCard.setPadding(dp(16), dp(12), dp(16), dp(12));
        aboutCard.setClickable(true); aboutCard.setFocusable(true);
        TextView ak = new TextView(this);
        ak.setText("关于应用"); ak.setTextSize(13);
        ak.setTextColor(Color.argb(200, 200, 200, 208)); aboutCard.addView(ak);
        TextView av = new TextView(this);
        av.setText("ℹ 查看应用介绍与开源致谢"); av.setTextSize(16);
        av.setTextColor(Color.WHITE);
        av.setPadding(0, dp(4), 0, 0); aboutCard.addView(av);
        aboutCard.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showAboutDialog(); }
        });
        box.addView(aboutCard, rowParams(ViewGroup.LayoutParams.WRAP_CONTENT, 10));
        // 开发者抖音：点击跳转主页（优先抖音 App，失败用浏览器），长按复制链接
        LinearLayout douyinCard = new LinearLayout(this);
        douyinCard.setOrientation(LinearLayout.VERTICAL);
        douyinCard.setBackground(glassCard(18, 80));
        douyinCard.setPadding(dp(16), dp(12), dp(16), dp(12));
        douyinCard.setClickable(true);
        douyinCard.setFocusable(true);
        TextView dk = new TextView(this);
        dk.setText("开发者抖音"); dk.setTextSize(13);
        dk.setTextColor(Color.argb(200, 200, 200, 208)); douyinCard.addView(dk);
        TextView dv = new TextView(this);
        dv.setText("🎵 点击打开抖音主页（长按复制链接）"); dv.setTextSize(16);
        dv.setTextColor(Color.WHITE);
        dv.setPadding(0, dp(4), 0, 0); douyinCard.addView(dv);
        douyinCard.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { openDouyin(); }
        });
        douyinCard.setOnLongClickListener(new View.OnLongClickListener() {
            @Override public boolean onLongClick(View v) {
                ClipboardManager cm = (ClipboardManager)
                        getSystemService(Context.CLIPBOARD_SERVICE);
                if (cm != null) cm.setPrimaryClip(
                        ClipData.newPlainText("douyin", DOUYIN_URL));
                Toast.makeText(MainActivity.this, "抖音链接已复制",
                        Toast.LENGTH_SHORT).show();
                return true;
            }
        });
        box.addView(douyinCard, rowParams(ViewGroup.LayoutParams.WRAP_CONTENT, 10));
        // 检查版本更新
        final Button updateBtn = makeBtn("检查更新（当前 v" + CURRENT_VERSION + "）", true);
        updateBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { checkUpdate(updateBtn); }
        });
        box.addView(updateBtn, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(48)));
        ScrollView scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.addView(box);
        return scroll;
    }

    /** 关于弹窗：底部弹出大圆角深色玻璃卡片，介绍/开源致谢（链接可点）/取消·知道了 */
    private void showAboutDialog() {
        final Dialog dialog = new Dialog(this);
        dialog.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(glassCard(28, 150));
        card.setPadding(dp(22), dp(20), dp(22), dp(16));
        if (Build.VERSION.SDK_INT >= 21) card.setElevation(dp(16));

        TextView title = new TextView(this);
        title.setText("关于 应用冻结器"); title.setTextSize(20);
        title.setTextColor(Color.WHITE);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        card.addView(title);
        TextView sub = new TextView(this);
        sub.setText("应用冻结器 AppFreezer v" + CURRENT_VERSION + " · 作者 泪郁");
        sub.setTextSize(13);
        sub.setTextColor(Color.argb(210, 205, 205, 215));
        sub.setPadding(0, dp(6), 0, dp(12));
        card.addView(sub);
        View divider = new View(this);
        divider.setBackgroundColor(Color.argb(70, 255, 255, 255));
        card.addView(divider, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(1))));

        ScrollView scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(0, dp(12), 0, dp(4));
        TextView intro = new TextView(this);
        intro.setText("一款开源的安卓应用冻结小工具：把暂时不用的应用冻起来，"
                + "它就不能运行、自启和推送，数据原样保留，想用时随时解冻。"
                + "支持 Root 与 Shizuku 两种通道，没 root 的手机开 Shizuku 也能用；"
                + "界面是黑灰液态玻璃，带雪花与巨魔飘落动画。"
                + "本项目以 GPL-3.0 协议开源。");
        intro.setTextSize(14); intro.setLineSpacing(0, 1.35f);
        intro.setTextColor(Color.argb(235, 235, 235, 242));
        body.addView(intro);
        TextView sourceTitle = new TextView(this);
        sourceTitle.setText("开源地址");
        sourceTitle.setTextSize(15);
        sourceTitle.setTypeface(null, android.graphics.Typeface.BOLD);
        sourceTitle.setTextColor(Color.WHITE);
        sourceTitle.setPadding(0, dp(16), 0, dp(6));
        body.addView(sourceTitle);
        body.addView(makeAboutLink("• GitHub：" + OPEN_SOURCE_URL, OPEN_SOURCE_URL));
        TextView thanks = new TextView(this);
        thanks.setText("感谢开源贡献");
        thanks.setTextSize(15);
        thanks.setTypeface(null, android.graphics.Typeface.BOLD);
        thanks.setTextColor(Color.WHITE);
        thanks.setPadding(0, dp(16), 0, dp(6));
        body.addView(thanks);
        String[][] links = {
                {"7kimisu", "飘落动画（下雪/巨魔雨/重力感应）参考其开源实现参数",
                        "https://github.com/hartgerinktarcila-design/7kimisu"},
                {"Shizuku", "免 root 授权通道使用的官方 API 库",
                        "https://github.com/RikkaApps/Shizuku"},
        };
        for (final String[] link : links) {
            body.addView(makeAboutLink(
                    "• " + link[0] + "：" + link[1] + "\n  " + link[2], link[2]));
        }
        scroll.addView(body);
        card.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout btnRow = new LinearLayout(this);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        btnRow.setPadding(0, dp(14), 0, 0);
        Button cancel = makeBtn("取消", false);
        cancel.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { dialog.dismiss(); }
        });
        Button ok = makeBtn("知道了", true);
        ok.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { dialog.dismiss(); }
        });
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(0, dp(46), 1f);
        bp.rightMargin = dp(10);
        btnRow.addView(cancel, bp);
        btnRow.addView(ok, new LinearLayout.LayoutParams(0, dp(46), 1f));
        card.addView(btnRow);

        dialog.setContentView(card);
        android.view.Window win = dialog.getWindow();
        if (win != null) {
            win.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(
                    Color.TRANSPARENT));
            win.setGravity(Gravity.BOTTOM);
            android.view.WindowManager.LayoutParams lp = win.getAttributes();
            lp.width = ViewGroup.LayoutParams.MATCH_PARENT;
            lp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
            win.setAttributes(lp);
            // 卡片四周留边，悬浮底部
            FrameLayout.LayoutParams cp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            cp.setMargins(dp(14), 0, dp(14), dp(18));
            card.setLayoutParams(cp);
        }
        dialog.show();
    }
    /** 关于弹窗链接行：点击用浏览器打开，长按复制链接 */
    private TextView makeAboutLink(String text, final String url) {
        TextView item = new TextView(this);
        item.setText(text);
        item.setTextSize(13); item.setLineSpacing(0, 1.3f);
        item.setTextColor(Color.argb(225, 190, 215, 255));
        item.setPadding(0, dp(5), 0, dp(5));
        item.setClickable(true); item.setFocusable(true);
        item.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { openUrl(url); }
        });
        item.setOnLongClickListener(new View.OnLongClickListener() {
            @Override public boolean onLongClick(View v) {
                ClipboardManager cm = (ClipboardManager)
                        getSystemService(Context.CLIPBOARD_SERVICE);
                if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("url", url));
                Toast.makeText(MainActivity.this, "链接已复制",
                        Toast.LENGTH_SHORT).show();
                return true;
            }
        });
        return item;
    }

    /** 用浏览器打开链接（关于弹窗链接） */
    private void openUrl(String url) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (Throwable t) {
            ClipboardManager cm = (ClipboardManager)
                    getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("url", url));
            Toast.makeText(MainActivity.this, "打不开链接，已复制", Toast.LENGTH_SHORT).show();
        }
    }

    /** 打开开发者抖音主页：优先唤起抖音 App，失败用浏览器打开链接 */
    private void openDouyin() {
        Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(DOUYIN_URL));
        intent.setPackage("com.ss.android.ugc.aweme");
        try {
            startActivity(intent);
        } catch (Throwable t) {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(DOUYIN_URL)));
            } catch (Throwable t2) {
                Toast.makeText(this, "无法打开链接，长按卡片可复制",
                        Toast.LENGTH_LONG).show();
            }
        }
    }

    /** 备用检查路线：GET github.com/.../releases/latest 不跟随跳转，
     *  从 Location 头解析最新 tag。返回 {tag, release页URL}，失败返回 null */
    private String[] fetchLatestTagFallback() {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(
                    "https://github.com/z2662511363-beep/app-freezer/releases/latest")
                    .openConnection();
            c.setConnectTimeout(8000);
            c.setReadTimeout(8000);
            c.setInstanceFollowRedirects(false);
            c.setRequestProperty("User-Agent", "AppFreezer/" + CURRENT_VERSION);
            int code = c.getResponseCode();
            String loc = c.getHeaderField("Location");
            if ((code == 301 || code == 302 || code == 307 || code == 308)
                    && loc != null) {
                int i = loc.lastIndexOf("/tag/");
                if (i >= 0 && i + 5 < loc.length()) {
                    String tag = loc.substring(i + 5);
                    int q = tag.indexOf('?');
                    if (q >= 0) tag = tag.substring(0, q);
                    return new String[]{tag, loc};
                }
            }
        } catch (Throwable ignored) {
        } finally {
            if (c != null) c.disconnect();
        }
        return null;
    }

    /** 检查更新：后台请求 GitHub Releases API（带 User-Agent/Accept 头），
     *  API 限流 403 时走跳转备用路线；都失败如实提示，不假装最新 */
    private void checkUpdate(final Button btn) {
        btn.setEnabled(false);
        btn.setText("正在检查更新…");
        new Thread(new Runnable() {
            @Override public void run() {
                String error = null;
                String tag = null, notes = "", downloadUrl = null;
                HttpURLConnection conn = null;
                try {
                    conn = (HttpURLConnection) new URL(UPDATE_URL).openConnection();
                    conn.setConnectTimeout(8000);
                    conn.setReadTimeout(8000);
                    conn.setRequestProperty("Accept", "application/vnd.github+json");
                    conn.setRequestProperty("User-Agent", "AppFreezer/" + CURRENT_VERSION);
                    int code = conn.getResponseCode();
                    if (code != 200) {
                        // API 限流（403 等）时走备用路线：不走 API，
                        // 请求 releases/latest 的跳转地址，从 Location 解析版本号
                        String[] fb = fetchLatestTagFallback();
                        if (fb != null) {
                            tag = fb[0];
                            downloadUrl = fb[1];
                        } else {
                            error = "服务器返回 " + code
                                    + (code == 404 ? "（仓库不存在或还没发布版本）" : "");
                        }
                    } else {
                        BufferedReader reader = new BufferedReader(new InputStreamReader(
                                conn.getInputStream(), "UTF-8"));
                        StringBuilder sb = new StringBuilder();
                        String line;
                        while ((line = reader.readLine()) != null) sb.append(line);
                        reader.close();
                        JSONObject json = new JSONObject(sb.toString());
                        tag = json.optString("tag_name", "");
                        notes = json.optString("body", "");
                        downloadUrl = json.optString("html_url", "");
                        JSONArray assets = json.optJSONArray("assets");
                        if (assets != null && assets.length() > 0) {
                            String assetUrl = assets.optJSONObject(0) != null
                                    ? assets.optJSONObject(0).optString("browser_download_url", "")
                                    : "";
                            if (assetUrl.length() > 0) downloadUrl = assetUrl;
                        }
                        if (tag.length() == 0) error = "返回数据里没有版本号";
                    }
                } catch (Throwable t) {
                    error = "网络请求失败：" + t.getClass().getSimpleName()
                            + (t.getMessage() != null ? " " + t.getMessage() : "");
                } finally {
                    if (conn != null) conn.disconnect();
                }
                final String errF = error, tagF = tag, notesF = notes, urlF = downloadUrl;
                ui.post(new Runnable() {
                    @Override public void run() {
                        btn.setEnabled(true);
                        btn.setText("检查更新（当前 v" + CURRENT_VERSION + "）");
                        if (errF != null) {
                            new AlertDialog.Builder(MainActivity.this)
                                    .setTitle("检查更新失败")
                                    .setMessage(errF + "\n\n当前版本 v" + CURRENT_VERSION
                                            + "。请检查网络（GitHub 需要代理）后重试。")
                                    .setPositiveButton("知道了", null).show();
                            return;
                        }
                        String latest = tagF.startsWith("v") || tagF.startsWith("V")
                                ? tagF.substring(1) : tagF;
                        if (compareVersion(latest, CURRENT_VERSION) > 0) {
                            String msg = "发现新版本 v" + latest
                                    + "（当前 v" + CURRENT_VERSION + "）";
                            if (notesF != null && notesF.trim().length() > 0)
                                msg += "\n\n更新说明：\n" + (notesF.length() > 500
                                        ? notesF.substring(0, 500) + "…" : notesF);
                            AlertDialog.Builder b = new AlertDialog.Builder(MainActivity.this)
                                    .setTitle("有新版本").setMessage(msg)
                                    .setNegativeButton("以后再说", null);
                            if (urlF != null && urlF.length() > 0) {
                                b.setPositiveButton("前往下载",
                                        new DialogInterface.OnClickListener() {
                                    @Override public void onClick(DialogInterface d, int w) {
                                        try {
                                            startActivity(new Intent(Intent.ACTION_VIEW,
                                                    Uri.parse(urlF)));
                                        } catch (Throwable t) {
                                            Toast.makeText(MainActivity.this,
                                                    "无法打开下载链接", Toast.LENGTH_LONG).show();
                                        }
                                    }
                                });
                            } else b.setPositiveButton("知道了", null);
                            b.show();
                        } else {
                            Toast.makeText(MainActivity.this,
                                    "已是最新版本 v" + CURRENT_VERSION + " ✓",
                                    Toast.LENGTH_LONG).show();
                        }
                    }
                });
            }
        }).start();
    }
    /** 版本号比较：按数字段逐段比，a>b 返回正数 */
    static int compareVersion(String a, String b) {
        String[] pa = a.split("[^0-9]+"), pb = b.split("[^0-9]+");
        int n = Math.max(pa.length, pb.length);
        for (int i = 0; i < n; i++) {
            int va = i < pa.length && pa[i].length() > 0 ? Integer.parseInt(pa[i]) : 0;
            int vb = i < pb.length && pb[i].length() > 0 ? Integer.parseInt(pb[i]) : 0;
            if (va != vb) return va - vb;
        }
        return 0;
    }

    private void showNoPermissionDialog() {
        new AlertDialog.Builder(this)
                .setTitle("需要 root 或 Shizuku")
                .setMessage("两种方式任选其一：\n\n"
                        + "【Shizuku，免 root 推荐】\n"
                        + "1. 安装并打开 Shizuku\n"
                        + "2. 按 Shizuku 提示用无线调试启动它（每次重启手机需重新启动）\n"
                        + "3. 回到本应用，点「Shizuku 授权」并允许\n\n"
                        + "【Root】\nMagisk / KernelSU / APatch 给本应用授权 root 后重新打开。")
                .setPositiveButton("知道了", null).show();
    }

    private class AppAdapter extends BaseAdapter {
        @Override public int getCount() { return shownApps.size(); }
        @Override public Object getItem(int p) { return shownApps.get(p); }
        @Override public long getItemId(int p) { return p; }
        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            final AppItem item = shownApps.get(position);
            Context ctx = MainActivity.this;
            LinearLayout card = new LinearLayout(ctx);
            card.setOrientation(LinearLayout.HORIZONTAL);
            card.setGravity(Gravity.CENTER_VERTICAL);
            card.setBackground(glassCard(22, item.enabled ? 70 : 40));
            card.setPadding(dp(14), dp(12), dp(14), dp(12));
            card.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    if (multiMode) {
                        item.selected = !item.selected;
                        adapter.notifyDataSetChanged(); updateBatchBar();
                    } else showDetail(item);
                }
            });

            if (multiMode) {
                CheckBox cb = new CheckBox(ctx);
                cb.setChecked(item.selected);
                cb.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        item.selected = ((CheckBox) v).isChecked(); updateBatchBar();
                    }
                });
                card.addView(cb, new LinearLayout.LayoutParams(dp(40), dp(48)));
            }
            ImageView icon = new ImageView(ctx);
            if (item.icon != null) icon.setImageDrawable(item.icon);
            icon.setAlpha(item.enabled ? 1f : 0.45f);
            card.addView(icon, new LinearLayout.LayoutParams(dp(48), dp(48)));

            LinearLayout texts = new LinearLayout(ctx);
            texts.setOrientation(LinearLayout.VERTICAL);
            texts.setPadding(dp(12), 0, dp(8), 0);
            TextView name = new TextView(ctx);
            name.setText(item.name + (item.enabled ? "" : "  ❄已冻结")
                    + (item.system ? "  ·系统" : ""));
            name.setTextSize(16);
            name.setTextColor(item.enabled ? Color.WHITE : Color.argb(210, 200, 200, 208));
            name.setSingleLine(true); texts.addView(name);
            TextView pkg = new TextView(ctx);
            pkg.setText(item.pkg + (item.versionName.length() > 0
                    ? "  v" + item.versionName : ""));
            pkg.setTextSize(12);
            pkg.setTextColor(Color.argb(190, 255, 255, 255));
            pkg.setSingleLine(true); texts.addView(pkg);
            card.addView(texts, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            Button btn = new Button(ctx);
            btn.setText(item.enabled ? "冻结" : "解冻");
            btn.setTextSize(14); btn.setAllCaps(false);
            btn.setTextColor(item.enabled ? Color.WHITE : Color.rgb(18, 18, 22));
            GradientDrawable btnBg = new GradientDrawable(
                    GradientDrawable.Orientation.TOP_BOTTOM,
                    item.enabled
                        ? new int[]{Color.argb(215, 88, 88, 100), Color.argb(215, 52, 52, 62)}
                        : new int[]{Color.argb(235, 225, 225, 232), Color.argb(215, 190, 190, 200)});
            btnBg.setCornerRadius(dp(18));
            btnBg.setStroke(dp(1), Color.argb(130, 215, 215, 222));
            btn.setBackground(btnBg);
            btn.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { toggleFreeze(item); }
            });
            card.addView(btn, new LinearLayout.LayoutParams(dp(76), dp(42)));

            LinearLayout wrapper = new LinearLayout(ctx);
            wrapper.setOrientation(LinearLayout.VERTICAL);
            wrapper.setPadding(dp(2), dp(1), dp(2), dp(1));
            wrapper.addView(card, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            return wrapper;
        }
    }
}
