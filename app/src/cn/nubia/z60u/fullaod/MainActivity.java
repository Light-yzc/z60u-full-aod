package cn.nubia.z60u.fullaod;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Insets;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;

import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Google Material Design 3 (Pixel "Wallpaper & Style") Studio UI with:
 *   - Zero-ONNX Instant Re-Coloring (<5ms 60fps live preview + automatic ~0.3s background deploy!)
 *   - 8 Curated OLED Color Presets (2x4 Google Swatch Grid)
 *   - Interactive Custom Single / Dual-Stop Gradient Color Studio (Hue A, Hue B, Saturation, Angle)
 */
public class MainActivity extends Activity {
    private static final String PREFS = "z60u_aod_prefs";
    private static final String CACHE_DIR = "/data/theme/diyaod/z60u_full_aod";
    private static final String MOD_DIR = "/data/adb/modules/z60u_full_aod";

    // Official Google Material 3 Dark Baseline Tokens
    private static final int M3_SURFACE                = 0xFF111318;
    private static final int M3_SURFACE_CONTAINER_LOW  = 0xFF191C22;
    private static final int M3_SURFACE_CONTAINER      = 0xFF1E2027;
    private static final int M3_SURFACE_CONTAINER_HIGH = 0xFF282B33;
    private static final int M3_PRIMARY                = 0xFFAAC7FF;
    private static final int M3_ON_PRIMARY             = 0xFF0A305F;
    private static final int M3_SECONDARY_CONTAINER    = 0xFF3E4759;
    private static final int M3_ON_SECONDARY_CONTAINER = 0xFFDAE2F9;
    private static final int M3_ON_SURFACE             = 0xFFE2E2E9;
    private static final int M3_ON_SURFACE_VARIANT     = 0xFFC4C6D0;
    private static final int M3_OUTLINE                = 0xFF8E9099;
    private static final int M3_OUTLINE_VARIANT        = 0xFF44474F;

    private static final String[] STYLE_NAMES = {
            "彩铅棱镜", "原画粉彩", "赛博霓虹", "落日熔金",
            "极光薄荷", "樱花暮雪", "水墨无色", "自定义"
    };
    private static final String[] VARIANT_NAMES = {"精细", "均衡", "手绘", "轻描"};
    private static final String IDLE_HINT = "更换手机壁纸后点击提取";

    private static final int[][] STYLE_SWATCH_COLORS = {
            {0xFFFFBA92, 0xFFF49AC8, 0xFF88CEFF}, // One Last Kiss
            {0xFFF5B0C2, 0xFFE8C8A8, 0xFFB2C4E8}, // Wallpaper Pastel
            {0xFF3DF5FF, 0xFFB86BFF, 0xFFFF4FA3}, // Cyber Neon
            {0xFFFFE08A, 0xFFFF8E6E, 0xFFD17AC4}, // Sunset Gold
            {0xFF8AF7D4, 0xFF56CFFF, 0xFF94A6FF}, // Aurora Mint
            {0xFFFFEBF2, 0xFFFFA6C6, 0xFFD4B0FF}, // Sakura Mist
            {0xFFF8F9FC, 0xFFD6DAE2, 0xFFAAB0BC}, // Monochrome Silver-White Sketch
            {0xFFFF7EB3, 0xFF8CE8FF, 0xFFB5FF9E}  // Custom
    };

    private TextView tvStatusPill;
    private TextView tvMetricsChip;
    private TextView tvSubStatus;
    private LinearLayout svcSection;
    private TextView tvServiceDetail;
    private TextView btnPrimary;
    private ProgressBar progressBar;
    private ImageView ivSrcPreview;
    private AmbientHaloView rightHaloView;
    private ImageView ivAodCross;
    private ImageView ivAodPreview;
    private FullAodClockView miniClockView;

    private LinearLayout[] styleCards = new LinearLayout[8];
    private SwatchDotView[] styleDots = new SwatchDotView[8];
    private TextView[] styleLabels = new TextView[8];
    private LinearLayout customColorPanel;
    private TextView[] customModeSegs = new TextView[2];
    private TextView[] gradDirChips = new TextView[3];
    private TextView tvHueALabel;
    private LinearLayout hueBRow;
    private TextView tvCustomHex;
    private HueSliderView sliderHueA;
    private HueSliderView sliderHueB;
    private SatSliderView sliderSat;

    private TextView[] budgetSegs = new TextView[3];
    private TextView[] fontChips = new TextView[4];
    private M3Switch swEntryAnim;
    private M3Switch swExitBloom;
    private M3Switch swBurnIn;
    private M3Switch swAutoVariant;
    private LinearLayout manualVariantPanel;
    private TextView[] variantChips = new TextView[4];

    // Google Pixel-style 1:1 Native Full-Screen Preview Views & State
    private FrameLayout fullscreenOverlay;
    private ImageView ivFullWp;
    private View fullBlackVeil;
    private ImageView ivFullAodCross;
    private ImageView ivFullAod;
    private FullAodClockView fullClockView;
    private FrameLayout fsChromeRoot;
    private LinearLayout fsTopBar;
    private LinearLayout fsBottomDock;
    private FrameLayout[] fsSwatchFrames = new FrameLayout[8];
    private SwatchDotView[] fsStyleDots = new SwatchDotView[8];
    private LinearLayout fsCustomWrap;
    private HueSliderView fsSliderHueA;
    private HueSliderView fsSliderHueB;
    private LinearLayout fsVariantRow;
    private TextView[] fsVariantChips = new TextView[4];
    private TextView[] fsModeSegs = new TextView[2]; // 0 = 息屏, 1 = 原图
    private boolean isFullscreenPreviewOpen = false;
    private boolean fsShowingOriginalWp = false;
    private boolean fsChromeVisible = true;
    private int fsAnimToken = 0;
    private OnBackInvokedCallback fsBackCallback = null;

    private Bitmap previewBufA = null;
    private Bitmap previewBufB = null;
    private int previewBurnInStep = 0;
    private boolean lastCustomPanelOpen = false;
    private boolean lastManualVarPanelOpen = true;

    private int selectedStyle = OnnxLineArtEngine.STYLE_ONELASTKISS;
    private boolean customDualGrad = true;
    private int customGradDir = OnnxLineArtEngine.GRAD_DIAGONAL;
    private float customHueA = 335f; // Rose pink
    private float customHueB = 198f; // Sky cyan
    private float customSat  = 0.52f;

    private int selectedBudgetIdx = 1;
    private int selectedFontIdx = 0;
    private boolean entryAnimOn = true;
    private boolean exitBloomOn = true;
    private boolean burnInProtOn = true;
    private boolean autoVariantOn = false;
    private int selectedVariantIdx = 1;

    private volatile boolean isBusy = false;
    private volatile OnnxLineArtEngine.SparseStrokeCache activeCache = null;
    private Bitmap cachedSrcWp = null;
    private Bitmap livePreviewBmp = null;
    private int deploySeq = 0;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private Runnable pendingDeployRunnable = null;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        requestWindowFeature(Window.FEATURE_NO_TITLE);

        Window win = getWindow();
        win.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER);
        win.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
        WindowManager.LayoutParams wlp = win.getAttributes();
        wlp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        win.setAttributes(wlp);
        win.setDecorFitsSystemWindows(false);
        win.setStatusBarColor(Color.TRANSPARENT);
        win.setNavigationBarColor(Color.TRANSPARENT);
        win.setBackgroundDrawable(makeShape(0xFE111318, 0, 0, 0));

        loadSavedState();
        setContentView(buildM3Screen());
        initPreviewsAndSparseCacheAsync();
        refreshSystemStatus();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (miniClockView != null) {
            miniClockView.invalidate();
        }
        if (fullClockView != null) {
            fullClockView.invalidate();
        }
        if (isFullscreenPreviewOpen) {
            applyFullscreenSystemBars(true);
        }
        refreshSystemStatus();
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        if (isFullscreenPreviewOpen) {
            closeFullscreenPreview();
            return;
        }
        super.onBackPressed();
    }

    private void loadSavedState() {
        SharedPreferences sp = getSharedPreferences(PREFS, MODE_PRIVATE);
        selectedStyle = sp.getInt("style", OnnxLineArtEngine.STYLE_ONELASTKISS);
        customDualGrad = sp.getBoolean("custom_dual", true);
        customGradDir = sp.getInt("custom_dir", OnnxLineArtEngine.GRAD_DIAGONAL);
        customHueA = sp.getFloat("hue_a", 335f);
        customHueB = sp.getFloat("hue_b", 198f);
        customSat = sp.getFloat("sat", 0.52f);
        selectedBudgetIdx = sp.getInt("budget_idx", 1);
        selectedFontIdx = sp.getInt("font_idx", 0);
        entryAnimOn = sp.getBoolean("entry_anim", true);
        exitBloomOn = sp.getBoolean("exit_bloom", true);
        burnInProtOn = sp.getBoolean("burnin_prot", true);
        autoVariantOn = sp.getBoolean("variant_auto", false);
        selectedVariantIdx = Math.max(0, Math.min(3, sp.getInt("variant_idx", 1)));
        lastCustomPanelOpen = (selectedStyle == OnnxLineArtEngine.STYLE_CUSTOM);
        lastManualVarPanelOpen = !autoVariantOn;
    }

    private void saveState() {
        getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                .putInt("style", selectedStyle)
                .putBoolean("custom_dual", customDualGrad)
                .putInt("custom_dir", customGradDir)
                .putFloat("hue_a", customHueA)
                .putFloat("hue_b", customHueB)
                .putFloat("sat", customSat)
                .putInt("budget_idx", selectedBudgetIdx)
                .putInt("font_idx", selectedFontIdx)
                .putBoolean("entry_anim", entryAnimOn)
                .putBoolean("exit_bloom", exitBloomOn)
                .putBoolean("burnin_prot", burnInProtOn)
                .putBoolean("variant_auto", autoVariantOn)
                .putInt("variant_idx", selectedVariantIdx)
                .apply();
    }

    private OnnxLineArtEngine.ColorParams currentColorParams() {
        return new OnnxLineArtEngine.ColorParams(
                selectedStyle, customDualGrad, customGradDir, customHueA, customHueB, customSat
        );
    }

    private float currentTargetRatio() {
        return selectedBudgetIdx == 0 ? 0.038f : (selectedBudgetIdx == 1 ? 0.050f : 0.064f);
    }

    private int dp(float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()));
    }

    private GradientDrawable makeShape(int fill, float radiusDp, int strokePx, int strokeColor) {
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(fill);
        gd.setCornerRadius(dp(radiusDp));
        if (strokePx > 0) gd.setStroke(strokePx, strokeColor);
        return gd;
    }

    private GradientDrawable makeCornersShape(int fill, float tl, float tr, float br, float bl, int strokePx, int strokeColor) {
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(fill);
        gd.setCornerRadii(new float[]{dp(tl), dp(tl), dp(tr), dp(tr), dp(br), dp(br), dp(bl), dp(bl)});
        if (strokePx > 0) gd.setStroke(strokePx, strokeColor);
        return gd;
    }

    private RippleDrawable withRipple(GradientDrawable content, int rippleColor) {
        return new RippleDrawable(ColorStateList.valueOf(rippleColor), content, content);
    }

    private View buildM3Screen() {
        FrameLayout rootFrame = new FrameLayout(this);

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        rootFrame.addView(scroll, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(dp(16), dp(42), dp(16), dp(36));
        scroll.addView(page, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // 1. M3 Top App Bar
        LinearLayout topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setPadding(dp(4), dp(8), dp(4), dp(14));
        page.addView(topBar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout titleWrap = new LinearLayout(this);
        titleWrap.setOrientation(LinearLayout.VERTICAL);
        topBar.addView(titleWrap, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView tvTitle = new TextView(this);
        tvTitle.setText("全屏息屏");
        tvTitle.setTextColor(M3_ON_SURFACE);
        tvTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 23);
        tvTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        titleWrap.addView(tvTitle);

        tvStatusPill = new TextView(this);
        tvStatusPill.setText("● 检测中");
        tvStatusPill.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        tvStatusPill.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        tvStatusPill.setPadding(dp(12), dp(6), dp(12), dp(6));
        tvStatusPill.setBackground(makeShape(M3_SURFACE_CONTAINER_HIGH, 100, 0, 0));
        tvStatusPill.setTextColor(M3_ON_SURFACE_VARIANT);
        tvStatusPill.setOnClickListener(v -> repairDaemonAndHook());
        topBar.addView(tvStatusPill);

        // 2. Pixel "Wallpaper & Style" Hero Dual Phone Preview Stage
        LinearLayout heroStage = new LinearLayout(this);
        heroStage.setOrientation(LinearLayout.VERTICAL);
        heroStage.setGravity(Gravity.CENTER_HORIZONTAL);
        heroStage.setPadding(dp(18), dp(18), dp(18), dp(14));
        heroStage.setBackground(makeShape(M3_SURFACE_CONTAINER_LOW, 28, 0, 0));
        page.addView(heroStage, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout phonesRow = new LinearLayout(this);
        phonesRow.setOrientation(LinearLayout.HORIZONTAL);
        phonesRow.setGravity(Gravity.CENTER);
        heroStage.addView(phonesRow, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // Left Phone: Current Wallpaper
        LinearLayout leftPhoneCol = new LinearLayout(this);
        leftPhoneCol.setOrientation(LinearLayout.VERTICAL);
        leftPhoneCol.setGravity(Gravity.CENTER_HORIZONTAL);
        LinearLayout.LayoutParams lColLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lColLp.rightMargin = dp(6);
        phonesRow.addView(leftPhoneCol, lColLp);

        FrameLayout leftStageWrap = new FrameLayout(this);
        FrameLayout leftBezel = makePhoneMockupFrame(0xFF14171F);
        ivSrcPreview = new ImageView(this);
        ivSrcPreview.setScaleType(ImageView.ScaleType.CENTER_CROP);
        ivSrcPreview.setBackground(makeShape(0xFF161922, 10, 0, 0));
        ivSrcPreview.setClipToOutline(true);
        leftBezel.addView(ivSrcPreview, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        leftBezel.addView(makeCornerExpandBadge(), makeCornerBadgeLp());
        attachPressFeedback(leftBezel, 0.96f);
        leftBezel.setOnClickListener(v -> openFullscreenPreview(true));
        leftStageWrap.addView(leftBezel, new FrameLayout.LayoutParams(dp(122), dp(262), Gravity.CENTER));
        leftPhoneCol.addView(leftStageWrap, new LinearLayout.LayoutParams(dp(142), dp(274)));
        leftPhoneCol.addView(makeCaption("当前壁纸", M3_ON_SURFACE_VARIANT), marginTopWrap(3));

        // Right Phone: Live Instant-Recolor Z60 Ultra UDC OLED Preview + Dynamic Ambient Halo
        LinearLayout rightPhoneCol = new LinearLayout(this);
        rightPhoneCol.setOrientation(LinearLayout.VERTICAL);
        rightPhoneCol.setGravity(Gravity.CENTER_HORIZONTAL);
        LinearLayout.LayoutParams rColLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rColLp.leftMargin = dp(6);
        phonesRow.addView(rightPhoneCol, rColLp);

        FrameLayout rightStageWrap = new FrameLayout(this);
        rightHaloView = new AmbientHaloView(this, STYLE_SWATCH_COLORS[selectedStyle][1]);
        FrameLayout.LayoutParams haloLp = new FrameLayout.LayoutParams(dp(142), dp(274), Gravity.CENTER);
        rightStageWrap.addView(rightHaloView, haloLp);

        FrameLayout rightBezel = makePhoneMockupFrame(0xFF000000);
        FrameLayout rightScreenClip = new FrameLayout(this);
        rightScreenClip.setBackground(makeShape(0xFF000000, 10, 0, 0));
        rightScreenClip.setClipToOutline(true);
        rightBezel.addView(rightScreenClip, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        ivAodCross = new ImageView(this);
        ivAodCross.setScaleType(ImageView.ScaleType.CENTER_CROP);
        ivAodCross.setVisibility(View.GONE);
        rightScreenClip.addView(ivAodCross, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        ivAodPreview = new ImageView(this);
        ivAodPreview.setScaleType(ImageView.ScaleType.CENTER_CROP);
        rightScreenClip.addView(ivAodPreview, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        miniClockView = new FullAodClockView(this);
        rightScreenClip.addView(miniClockView, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        rightBezel.addView(makeCornerExpandBadge(), makeCornerBadgeLp());
        attachPressFeedback(rightBezel, 0.96f);
        rightBezel.setOnClickListener(v -> openFullscreenPreview(false));

        FrameLayout.LayoutParams rbWrapLp = new FrameLayout.LayoutParams(dp(122), dp(262), Gravity.CENTER);
        rightStageWrap.addView(rightBezel, rbWrapLp);
        rightPhoneCol.addView(rightStageWrap, new LinearLayout.LayoutParams(dp(142), dp(274)));
        rightPhoneCol.addView(makeCaption("息屏预览", M3_PRIMARY), marginTopWrap(3));

        LinearLayout heroFooter = new LinearLayout(this);
        heroFooter.setOrientation(LinearLayout.HORIZONTAL);
        heroFooter.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams hfLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hfLp.topMargin = dp(12);
        heroStage.addView(heroFooter, hfLp);

        tvMetricsChip = new TextView(this);
        tvMetricsChip.setText("发光 -- · 纯黑 --");
        tvMetricsChip.setTextColor(M3_ON_SURFACE_VARIANT);
        tvMetricsChip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        tvMetricsChip.setPadding(dp(12), dp(5), dp(12), dp(5));
        tvMetricsChip.setBackground(makeShape(M3_SURFACE_CONTAINER_HIGH, 100, 0, 0));
        heroFooter.addView(tvMetricsChip);

        LinearLayout btnFullChip = new LinearLayout(this);
        btnFullChip.setOrientation(LinearLayout.HORIZONTAL);
        btnFullChip.setGravity(Gravity.CENTER_VERTICAL);
        btnFullChip.setPadding(dp(11), dp(5), dp(13), dp(5));
        btnFullChip.setBackground(withRipple(makeShape(M3_SECONDARY_CONTAINER, 100, 0, 0), 0x33FFFFFF));
        btnFullChip.addView(new VectorIconView(this, VectorIconView.ICON_EXPAND, M3_ON_SECONDARY_CONTAINER), new LinearLayout.LayoutParams(dp(14), dp(14)));
        TextView tvFullChip = new TextView(this);
        tvFullChip.setText("全屏预览");
        tvFullChip.setTextColor(M3_ON_SECONDARY_CONTAINER);
        tvFullChip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        tvFullChip.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        LinearLayout.LayoutParams fLblLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        fLblLp.leftMargin = dp(5);
        btnFullChip.addView(tvFullChip, fLblLp);
        attachPressFeedback(btnFullChip, 0.95f);
        btnFullChip.setOnClickListener(v -> openFullscreenPreview(false));
        LinearLayout.LayoutParams fChipLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        fChipLp.leftMargin = dp(8);
        heroFooter.addView(btnFullChip, fChipLp);

        // 3. M3 Primary Action
        btnPrimary = new TextView(this);
        btnPrimary.setText("提取当前壁纸");
        btnPrimary.setTextColor(M3_ON_PRIMARY);
        btnPrimary.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        btnPrimary.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        btnPrimary.setGravity(Gravity.CENTER);
        btnPrimary.setBackground(withRipple(makeShape(M3_PRIMARY, 26, 0, 0), 0x330A305F));
        btnPrimary.setElevation(dp(2));
        attachPressFeedback(btnPrimary, 0.97f);
        btnPrimary.setOnClickListener(v -> startCaptureAndRunModel());
        LinearLayout.LayoutParams priLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(50));
        priLp.topMargin = dp(14);
        page.addView(btnPrimary, priLp);

        progressBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progressBar.setIndeterminate(true);
        progressBar.setIndeterminateTintList(ColorStateList.valueOf(M3_PRIMARY));
        progressBar.setVisibility(View.GONE);
        page.addView(progressBar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(4)));

        tvSubStatus = new TextView(this);
        tvSubStatus.setText(IDLE_HINT);
        tvSubStatus.setTextColor(M3_ON_SURFACE_VARIANT);
        tvSubStatus.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        tvSubStatus.setGravity(Gravity.CENTER_HORIZONTAL);
        page.addView(tvSubStatus, marginTopMatch(6));

        // 4. Google Pixel 2x4 Color Swatch Grid + Expandable Custom Color Studio
        page.addView(makeOverlineHeader("色彩风格"), marginTopMatch(18));
        LinearLayout colorCard = makeM3GroupCard(page);

        for (int rowIdx = 0; rowIdx < 2; rowIdx++) {
            LinearLayout sRow = new LinearLayout(this);
            sRow.setOrientation(LinearLayout.HORIZONTAL);
            colorCard.addView(sRow, rowIdx == 0 ? new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT) : marginTopMatch(8));
            for (int col = 0; col < 4; col++) {
                final int sIdx = rowIdx * 4 + col;
                LinearLayout item = new LinearLayout(this);
                item.setOrientation(LinearLayout.VERTICAL);
                item.setGravity(Gravity.CENTER);
                item.setPadding(dp(4), dp(10), dp(4), dp(9));
                SwatchDotView dot = new SwatchDotView(this, STYLE_SWATCH_COLORS[sIdx]);
                item.addView(dot, new LinearLayout.LayoutParams(dp(30), dp(30)));
                TextView lbl = new TextView(this);
                lbl.setText(STYLE_NAMES[sIdx]);
                lbl.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
                lbl.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
                lbl.setGravity(Gravity.CENTER);
                item.addView(lbl, marginTopWrap(6));

                attachPressFeedback(item, 0.94f);
                item.setOnClickListener(v -> {
                    boolean changed = (selectedStyle != sIdx);
                    selectedStyle = sIdx;
                    saveState();
                    refreshSelectionUi();
                    applyInstantRecolorAndScheduleDeploy(true, changed);
                });
                styleCards[sIdx] = item;
                styleDots[sIdx] = dot;
                styleLabels[sIdx] = lbl;

                LinearLayout.LayoutParams cellLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                if (col > 0) cellLp.leftMargin = dp(7);
                sRow.addView(item, cellLp);
            }
        }

        // Expandable Custom Color Studio Panel (shown when STYLE_CUSTOM == 7 is selected)
        customColorPanel = new LinearLayout(this);
        customColorPanel.setOrientation(LinearLayout.VERTICAL);
        customColorPanel.setPadding(dp(14), dp(14), dp(14), dp(14));
        customColorPanel.setBackground(makeShape(M3_SURFACE_CONTAINER_LOW, 18, dp(1), M3_OUTLINE_VARIANT));
        colorCard.addView(customColorPanel, marginTopMatch(12));

        LinearLayout customHead = new LinearLayout(this);
        customHead.setOrientation(LinearLayout.HORIZONTAL);
        customHead.setGravity(Gravity.CENTER_VERTICAL);
        customColorPanel.addView(customHead, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView cTitle = makeFieldLabel("自定义配色");
        customHead.addView(cTitle, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        tvCustomHex = new TextView(this);
        tvCustomHex.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        tvCustomHex.setTextColor(M3_PRIMARY);
        tvCustomHex.setTypeface(Typeface.MONOSPACE);
        customHead.addView(tvCustomHex);

        // Single vs Dual Gradient Mode Segmented Row
        LinearLayout cModeRow = new LinearLayout(this);
        cModeRow.setOrientation(LinearLayout.HORIZONTAL);
        customColorPanel.addView(cModeRow, marginTopMatch(10));
        String[] cmNames = {"双色渐变", "单色"};
        for (int i = 0; i < 2; i++) {
            final boolean isDual = (i == 0);
            customModeSegs[i] = makeSegmentItem(cmNames[i], v -> {
                if (customDualGrad == isDual) return;
                customDualGrad = isDual;
                saveState();
                refreshSelectionUi();
                applyInstantRecolorAndScheduleDeploy(true, true);
            });
            cModeRow.addView(customModeSegs[i], new LinearLayout.LayoutParams(0, dp(36), 1f));
        }

        // Gradient Direction Chips
        LinearLayout dirRow = new LinearLayout(this);
        dirRow.setOrientation(LinearLayout.HORIZONTAL);
        customColorPanel.addView(dirRow, marginTopMatch(8));
        String[] dNames = {"斜向", "纵向", "横向"};
        for (int i = 0; i < 3; i++) {
            final int dIdx = i;
            gradDirChips[i] = makeFilterChip(dNames[i], v -> {
                if (customGradDir == dIdx) return;
                customGradDir = dIdx;
                saveState();
                refreshSelectionUi();
                applyInstantRecolorAndScheduleDeploy(true, true);
            });
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(0, dp(34), 1f);
            if (i > 0) dlp.leftMargin = dp(6);
            dirRow.addView(gradDirChips[i], dlp);
        }

        // Hue A Slider
        tvHueALabel = makeSmallCaption("起始色相");
        customColorPanel.addView(tvHueALabel, marginTopMatch(12));
        sliderHueA = new HueSliderView(this, customHueA, (hue, finished) -> {
            customHueA = hue;
            if (fsSliderHueA != null) fsSliderHueA.setHue(hue);
            updateCustomSwatchPreview();
            applyInstantRecolorAndScheduleDeploy(finished);
            if (finished) saveState();
        });
        customColorPanel.addView(sliderHueA, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(34)));

        // Hue B Slider (hidden in single-color mode)
        hueBRow = new LinearLayout(this);
        hueBRow.setOrientation(LinearLayout.VERTICAL);
        customColorPanel.addView(hueBRow, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        hueBRow.addView(makeSmallCaption("结束色相"), marginTopMatch(10));
        sliderHueB = new HueSliderView(this, customHueB, (hue, finished) -> {
            customHueB = hue;
            if (fsSliderHueB != null) fsSliderHueB.setHue(hue);
            updateCustomSwatchPreview();
            applyInstantRecolorAndScheduleDeploy(finished);
            if (finished) saveState();
        });
        hueBRow.addView(sliderHueB, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(34)));

        // Saturation Slider
        customColorPanel.addView(makeSmallCaption("饱和度"), marginTopMatch(10));
        sliderSat = new SatSliderView(this, customSat, (sat, finished) -> {
            customSat = sat;
            updateCustomSwatchPreview();
            applyInstantRecolorAndScheduleDeploy(finished);
            if (finished) saveState();
        });
        customColorPanel.addView(sliderSat, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(34)));

        // 5. Sparsity & Clock Typography Section
        page.addView(makeOverlineHeader("显示与时钟"), marginTopMatch(20));
        LinearLayout layoutCard = makeM3GroupCard(page);

        layoutCard.addView(makeFieldLabel("线条密度"));
        LinearLayout segRow2 = new LinearLayout(this);
        segRow2.setOrientation(LinearLayout.HORIZONTAL);
        layoutCard.addView(segRow2, marginTopMatch(8));
        String[] bLabels = {"极简", "均衡", "精细"};
        for (int i = 0; i < 3; i++) {
            final int idx = i;
            budgetSegs[i] = makeSegmentItem(bLabels[i], v -> {
                if (selectedBudgetIdx == idx) return;
                selectedBudgetIdx = idx;
                saveState();
                refreshSelectionUi();
                rebuildSparseCacheForNewDensityAsync();
            });
            segRow2.addView(budgetSegs[i], new LinearLayout.LayoutParams(0, dp(40), 1f));
        }

        layoutCard.addView(makeFieldLabel("时钟样式"), marginTopMatch(16));
        LinearLayout chipRow = new LinearLayout(this);
        chipRow.setOrientation(LinearLayout.HORIZONTAL);
        layoutCard.addView(chipRow, marginTopMatch(8));
        String[] fLabels = {"圆体", "默认", "空心", "原生"};
        for (int i = 0; i < 4; i++) {
            final int idx = i;
            fontChips[i] = makeFilterChip(fLabels[i], v -> {
                if (selectedFontIdx == idx) return;
                selectedFontIdx = idx;
                saveState();
                refreshSelectionUi();
                animateClockFontTransition();
                syncConfigToDeviceAsync(false);
            });
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, dp(36), 1f);
            if (i > 0) clp.leftMargin = dp(6);
            chipRow.addView(fontChips[i], clp);
        }

        // 6. M3 Switches Section
        page.addView(makeOverlineHeader("动画与保护"), marginTopMatch(20));
        LinearLayout switchCard = makeM3GroupCard(page);
        switchCard.setPadding(0, dp(4), 0, dp(4));

        swEntryAnim = new M3Switch(this, entryAnimOn);
        switchCard.addView(makeSwitchRow("息屏渐显", null, swEntryAnim, checked -> {
            entryAnimOn = checked;
            saveState();
            if (checked) animateMiniEntryDemo();
            syncConfigToDeviceAsync(false);
        }));
        switchCard.addView(makeDivider());

        swExitBloom = new M3Switch(this, exitBloomOn);
        switchCard.addView(makeSwitchRow("亮屏过渡", null, swExitBloom, checked -> {
            exitBloomOn = checked;
            saveState();
            syncConfigToDeviceAsync(false);
        }));
        switchCard.addView(makeDivider());

        swBurnIn = new M3Switch(this, burnInProtOn);
        switchCard.addView(makeSwitchRow("防烧屏保护", "平滑像素微移与温控休眠", swBurnIn, checked -> {
            burnInProtOn = checked;
            saveState();
            playBurnInProtectionPreviewAnim(checked);
            syncConfigToDeviceAsync(false);
        }));
        switchCard.addView(makeDivider());

        swAutoVariant = new M3Switch(this, autoVariantOn);
        switchCard.addView(makeSwitchRow("变体自动轮换", "每 5 分钟平滑切换笔触", swAutoVariant, checked -> {
            autoVariantOn = checked;
            saveState();
            refreshSelectionUi();
            syncConfigToDeviceAsync(false);
        }));

        manualVariantPanel = new LinearLayout(this);
        manualVariantPanel.setOrientation(LinearLayout.HORIZONTAL);
        manualVariantPanel.setPadding(dp(16), dp(2), dp(16), dp(12));
        for (int i = 0; i < 4; i++) {
            final int vIdx = i;
            variantChips[i] = makeFilterChip(VARIANT_NAMES[i], v -> {
                if (selectedVariantIdx == vIdx) return;
                selectedVariantIdx = vIdx;
                saveState();
                refreshSelectionUi();
                applyInstantRecolorAndScheduleDeploy(false, true);
                syncConfigToDeviceAsync(false);
            });
            attachPressFeedback(variantChips[i], 0.94f);
            LinearLayout.LayoutParams vlp = new LinearLayout.LayoutParams(0, dp(34), 1f);
            if (i > 0) vlp.leftMargin = dp(6);
            manualVariantPanel.addView(variantChips[i], vlp);
        }
        switchCard.addView(manualVariantPanel, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // 7. System Daemon Warning Card (shown ONLY if service is disconnected / unhooked)
        svcSection = new LinearLayout(this);
        svcSection.setOrientation(LinearLayout.VERTICAL);
        svcSection.setVisibility(View.GONE);
        page.addView(svcSection, marginTopMatch(20));

        LinearLayout svcCard = makeM3GroupCard(svcSection);
        tvServiceDetail = new TextView(this);
        tvServiceDetail.setText("后台服务未同步");
        tvServiceDetail.setTextColor(M3_ON_SURFACE_VARIANT);
        tvServiceDetail.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        svcCard.addView(tvServiceDetail);

        TextView btnSyncSvc = new TextView(this);
        btnSyncSvc.setText("重新同步");
        btnSyncSvc.setTextColor(M3_ON_SECONDARY_CONTAINER);
        btnSyncSvc.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        btnSyncSvc.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        btnSyncSvc.setGravity(Gravity.CENTER);
        btnSyncSvc.setBackground(withRipple(makeShape(M3_SECONDARY_CONTAINER, 20, 0, 0), 0x33FFFFFF));
        btnSyncSvc.setOnClickListener(v -> repairDaemonAndHook());
        LinearLayout.LayoutParams sBtnLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(38));
        sBtnLp.topMargin = dp(10);
        svcCard.addView(btnSyncSvc, sBtnLp);

        // 8. Google Pixel-style 1:1 Native Edge-to-Edge Full-Screen Preview Layer
        fullscreenOverlay = buildFullscreenPreviewOverlay();
        rootFrame.addView(fullscreenOverlay, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        rootFrame.setOnApplyWindowInsetsListener((v, insets) -> {
            Insets sys = insets.getInsetsIgnoringVisibility(WindowInsets.Type.systemBars());
            int topIn = Math.max(sys.top, dp(28));
            int botIn = Math.max(sys.bottom, dp(16));
            page.setPadding(dp(16), topIn + dp(8), dp(16), botIn + dp(24));
            if (fsTopBar != null) {
                FrameLayout.LayoutParams tlp = (FrameLayout.LayoutParams) fsTopBar.getLayoutParams();
                tlp.topMargin = topIn + dp(8);
                fsTopBar.setLayoutParams(tlp);
            }
            if (fsBottomDock != null) {
                FrameLayout.LayoutParams blp = (FrameLayout.LayoutParams) fsBottomDock.getLayoutParams();
                blp.bottomMargin = botIn + dp(12);
                fsBottomDock.setLayoutParams(blp);
            }
            return insets;
        });

        updateCustomSwatchPreview();
        refreshSelectionUi();
        return rootFrame;
    }

    private View makeCornerExpandBadge() {
        FrameLayout badge = new FrameLayout(this);
        badge.setBackground(makeShape(0xAD181B22, 100, dp(1), 0x33FFFFFF));
        VectorIconView ic = new VectorIconView(this, VectorIconView.ICON_EXPAND, 0xFFE2E2E9);
        FrameLayout.LayoutParams ilp = new FrameLayout.LayoutParams(dp(12), dp(12), Gravity.CENTER);
        badge.addView(ic, ilp);
        return badge;
    }

    private FrameLayout.LayoutParams makeCornerBadgeLp() {
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(dp(24), dp(24), Gravity.BOTTOM | Gravity.END);
        lp.rightMargin = dp(7);
        lp.bottomMargin = dp(7);
        return lp;
    }

    private FrameLayout buildFullscreenPreviewOverlay() {
        FrameLayout overlay = new FrameLayout(this);
        overlay.setBackgroundColor(0xFF000000);
        overlay.setVisibility(View.GONE);
        overlay.setClickable(true);

        // 1:1 Physical Canvas Stage (tap anywhere to toggle clean unobstructed pure AOD view!)
        FrameLayout stage = new FrameLayout(this);
        overlay.addView(stage, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        ivFullWp = new ImageView(this);
        ivFullWp.setScaleType(ImageView.ScaleType.CENTER_CROP);
        stage.addView(ivFullWp, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        fullBlackVeil = new View(this);
        fullBlackVeil.setBackgroundColor(0xFF000000);
        stage.addView(fullBlackVeil, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        ivFullAodCross = new ImageView(this);
        ivFullAodCross.setScaleType(ImageView.ScaleType.CENTER_CROP);
        ivFullAodCross.setVisibility(View.GONE);
        stage.addView(ivFullAodCross, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        ivFullAod = new ImageView(this);
        ivFullAod.setScaleType(ImageView.ScaleType.CENTER_CROP);
        stage.addView(ivFullAod, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        fullClockView = new FullAodClockView(this);
        stage.addView(fullClockView, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        stage.setOnClickListener(v -> setFullscreenChromeVisible(!fsChromeVisible));

        // Floating Google Pixel HUD Chrome
        fsChromeRoot = new FrameLayout(this);
        overlay.addView(fsChromeRoot, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // Top Floating Action Row (Google Pixel clean Back & Hide-UI only, zero clock overlap!)
        fsTopBar = new LinearLayout(this);
        fsTopBar.setOrientation(LinearLayout.HORIZONTAL);
        fsTopBar.setGravity(Gravity.CENTER_VERTICAL);
        FrameLayout.LayoutParams topLp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP);
        topLp.topMargin = dp(40);
        topLp.leftMargin = dp(16);
        topLp.rightMargin = dp(16);
        fsChromeRoot.addView(fsTopBar, topLp);

        FrameLayout btnBack = makeFloatingIconButton(VectorIconView.ICON_BACK, v -> closeFullscreenPreview());
        fsTopBar.addView(btnBack, new LinearLayout.LayoutParams(dp(42), dp(42)));

        View topSpacer = new View(this);
        fsTopBar.addView(topSpacer, new LinearLayout.LayoutParams(0, 1, 1f));

        FrameLayout btnPure = makeFloatingIconButton(VectorIconView.ICON_EYE_OFF, v -> setFullscreenChromeVisible(false));
        fsTopBar.addView(btnPure, new LinearLayout.LayoutParams(dp(42), dp(42)));

        // Bottom Floating Google Pixel Pill Dock
        fsBottomDock = new LinearLayout(this);
        fsBottomDock.setOrientation(LinearLayout.VERTICAL);
        fsBottomDock.setGravity(Gravity.CENTER_HORIZONTAL);
        fsBottomDock.setPadding(dp(14), dp(12), dp(14), dp(12));
        fsBottomDock.setBackground(makeShape(0xE81E2027, 28, dp(1), 0x2EFFFFFF));
        fsBottomDock.setElevation(dp(8));
        fsBottomDock.setClickable(true);
        FrameLayout.LayoutParams dockLp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM);
        dockLp.leftMargin = dp(16);
        dockLp.rightMargin = dp(16);
        dockLp.bottomMargin = dp(28);
        fsChromeRoot.addView(fsBottomDock, dockLp);

        // Row 1: 8 Color Swatch Dots
        LinearLayout swatchStrip = new LinearLayout(this);
        swatchStrip.setOrientation(LinearLayout.HORIZONTAL);
        swatchStrip.setGravity(Gravity.CENTER);
        fsBottomDock.addView(swatchStrip, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        for (int i = 0; i < 8; i++) {
            final int sIdx = i;
            LinearLayout cell = new LinearLayout(this);
            cell.setGravity(Gravity.CENTER);
            FrameLayout ring = new FrameLayout(this);
            ring.setPadding(dp(3), dp(3), dp(3), dp(3));
            SwatchDotView dot = new SwatchDotView(this, STYLE_SWATCH_COLORS[sIdx]);
            ring.addView(dot, new FrameLayout.LayoutParams(dp(26), dp(26), Gravity.CENTER));
            attachPressFeedback(ring, 0.90f);
            ring.setOnClickListener(v -> {
                boolean changed = (selectedStyle != sIdx);
                selectedStyle = sIdx;
                saveState();
                refreshSelectionUi();
                if (fsShowingOriginalWp) {
                    transitionFullscreenMode(false, true);
                    applyInstantRecolorAndScheduleDeploy(true, false);
                } else {
                    applyInstantRecolorAndScheduleDeploy(true, changed);
                }
            });
            fsSwatchFrames[sIdx] = ring;
            fsStyleDots[sIdx] = dot;
            cell.addView(ring, new LinearLayout.LayoutParams(dp(34), dp(34)));
            swatchStrip.addView(cell, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }

        // Compact Custom Hue Strip (visible ONLY when "自定义" swatch is active)
        fsCustomWrap = new LinearLayout(this);
        fsCustomWrap.setOrientation(LinearLayout.VERTICAL);
        fsCustomWrap.setVisibility(View.GONE);
        fsBottomDock.addView(fsCustomWrap, marginTopMatch(8));

        fsSliderHueA = new HueSliderView(this, customHueA, (hue, finished) -> {
            customHueA = hue;
            if (sliderHueA != null) sliderHueA.setHue(hue);
            updateCustomSwatchPreview();
            applyInstantRecolorAndScheduleDeploy(finished);
            if (fsShowingOriginalWp) transitionFullscreenMode(false, false);
            if (finished) saveState();
        });
        fsCustomWrap.addView(fsSliderHueA, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(30)));

        fsSliderHueB = new HueSliderView(this, customHueB, (hue, finished) -> {
            customHueB = hue;
            if (sliderHueB != null) sliderHueB.setHue(hue);
            updateCustomSwatchPreview();
            applyInstantRecolorAndScheduleDeploy(finished);
            if (fsShowingOriginalWp) transitionFullscreenMode(false, false);
            if (finished) saveState();
        });
        fsCustomWrap.addView(fsSliderHueB, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(30)));

        // Manual Variant Selector Row in Fullscreen Dock (shown ONLY when autoVariantOn == false)
        fsVariantRow = new LinearLayout(this);
        fsVariantRow.setOrientation(LinearLayout.HORIZONTAL);
        fsBottomDock.addView(fsVariantRow, marginTopMatch(8));
        for (int i = 0; i < 4; i++) {
            final int vIdx = i;
            fsVariantChips[i] = makeFilterChip(VARIANT_NAMES[i], v -> {
                if (selectedVariantIdx == vIdx && !fsShowingOriginalWp) return;
                selectedVariantIdx = vIdx;
                saveState();
                refreshSelectionUi();
                if (fsShowingOriginalWp) {
                    transitionFullscreenMode(false, true);
                    applyInstantRecolorAndScheduleDeploy(false, false);
                } else {
                    applyInstantRecolorAndScheduleDeploy(false, true);
                }
                syncConfigToDeviceAsync(false);
            });
            attachPressFeedback(fsVariantChips[i], 0.94f);
            LinearLayout.LayoutParams fvlp = new LinearLayout.LayoutParams(0, dp(32), 1f);
            if (i > 0) fvlp.leftMargin = dp(6);
            fsVariantRow.addView(fsVariantChips[i], fvlp);
        }

        // Row 2: Google Pixel Segmented Mode Capsule [ 息屏 | 原图 ]
        LinearLayout pillWrap = new LinearLayout(this);
        pillWrap.setOrientation(LinearLayout.HORIZONTAL);
        pillWrap.setPadding(dp(3), dp(3), dp(3), dp(3));
        pillWrap.setBackground(makeShape(0xFF12141A, 100, dp(1), 0x26FFFFFF));
        LinearLayout.LayoutParams pwLp = new LinearLayout.LayoutParams(dp(192), dp(38));
        pwLp.topMargin = dp(10);
        fsBottomDock.addView(pillWrap, pwLp);

        String[] mLabels = {"息屏", "原图"};
        for (int i = 0; i < 2; i++) {
            final boolean toOrig = (i == 1);
            TextView seg = new TextView(this);
            seg.setText(mLabels[i]);
            seg.setGravity(Gravity.CENTER);
            seg.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
            seg.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            seg.setOnClickListener(v -> {
                if (fsShowingOriginalWp != toOrig) {
                    transitionFullscreenMode(toOrig, true);
                }
            });
            fsModeSegs[i] = seg;
            pillWrap.addView(seg, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        }

        refreshFullscreenModePillUi();
        return overlay;
    }

    private FrameLayout makeFloatingIconButton(int iconType, View.OnClickListener l) {
        FrameLayout btn = new FrameLayout(this);
        btn.setBackground(withRipple(makeShape(0xCC1E2027, 100, dp(1), 0x2EFFFFFF), 0x33FFFFFF));
        btn.setElevation(dp(4));
        VectorIconView ic = new VectorIconView(this, iconType, M3_ON_SURFACE);
        btn.addView(ic, new FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER));
        attachPressFeedback(btn, 0.92f);
        btn.setOnClickListener(l);
        return btn;
    }

    private void attachPressFeedback(View v, float pressedScale) {
        v.setOnTouchListener((view, ev) -> {
            int act = ev.getActionMasked();
            if (act == MotionEvent.ACTION_DOWN) {
                view.animate().cancel();
                view.animate().scaleX(pressedScale).scaleY(pressedScale).setDuration(105)
                        .setInterpolator(new PathInterpolator(0.2f, 0f, 0f, 1f)).start();
            } else if (act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL) {
                view.animate().cancel();
                view.animate().scaleX(1f).scaleY(1f).setDuration(175)
                        .setInterpolator(new PathInterpolator(0.2f, 1.3f, 0.4f, 1f)).start();
            }
            return false;
        });
    }

    private void animateClockFontTransition() {
        PathInterpolator spring = new PathInterpolator(0.16f, 1f, 0.3f, 1f);
        for (FullAodClockView cv : new FullAodClockView[]{miniClockView, fullClockView}) {
            if (cv == null) continue;
            cv.animate().cancel();
            cv.setAlpha(0.35f);
            cv.setScaleX(0.95f);
            cv.setScaleY(0.95f);
            cv.invalidate();
            cv.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(210).setInterpolator(spring).start();
        }
    }

    private void animateMiniEntryDemo() {
        if (ivAodPreview == null || miniClockView == null) return;
        PathInterpolator fastOut = new PathInterpolator(0.08f, 0.96f, 0.22f, 1f);
        ivAodPreview.animate().cancel();
        ivAodPreview.setAlpha(0.38f);
        ivAodPreview.setScaleX(1.02f);
        ivAodPreview.setScaleY(1.02f);
        ivAodPreview.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(240).setInterpolator(fastOut).start();

        miniClockView.animate().cancel();
        miniClockView.setAlpha(0.42f);
        miniClockView.setTranslationY(-dp(3));
        miniClockView.animate().alpha(1f).translationY(0f).setDuration(220).setInterpolator(fastOut).start();
    }

    /**
     * Smooth 360ms Pixel-Shift Glide (keeps fixed clean line-art, only shifts sub-pixel coordinate smoothly).
     */
    private void playBurnInProtectionPreviewAnim(boolean enabled) {
        PathInterpolator silk = new PathInterpolator(0.33f, 0f, 0.20f, 1f);
        float dxMini = 0f, dyMini = 0f;
        if (enabled) {
            previewBurnInStep++;
            double ax = (2.0 * Math.PI * (previewBurnInStep % 17)) / 17.0;
            double ay = (2.0 * Math.PI * (previewBurnInStep % 23)) / 23.0;
            dxMini = (float) (10.0 * Math.sin(ax)) * 0.32f;
            dyMini = (float) (12.0 * Math.cos(ay)) * 0.32f;
        } else {
            previewBurnInStep = 0;
        }
        if (ivAodPreview != null) {
            ivAodPreview.animate().translationX(dxMini).translationY(dyMini).setDuration(360).setInterpolator(silk).start();
        }
        if (miniClockView != null) {
            miniClockView.animate().translationX(dxMini).translationY(dyMini).setDuration(360).setInterpolator(silk).start();
        }
    }

    private void crossfadePreviewBitmaps(Bitmap oldBmp, Bitmap newBmp, int durMs) {
        PathInterpolator silk = new PathInterpolator(0.25f, 0.1f, 0.25f, 1f);
        if (ivAodPreview != null) {
            if (oldBmp != null && oldBmp != newBmp && ivAodCross != null) {
                ivAodCross.animate().cancel();
                ivAodCross.setImageBitmap(oldBmp);
                ivAodCross.setAlpha(1f);
                ivAodCross.setVisibility(View.VISIBLE);
                ivAodCross.animate().alpha(0f).setDuration(durMs).setInterpolator(silk)
                        .withEndAction(() -> ivAodCross.setVisibility(View.GONE)).start();

                ivAodPreview.animate().cancel();
                ivAodPreview.setImageBitmap(newBmp);
                ivAodPreview.setAlpha(0f);
                ivAodPreview.animate().alpha(1f).setDuration(durMs).setInterpolator(silk).start();
            } else {
                ivAodPreview.setImageBitmap(newBmp);
                ivAodPreview.setAlpha(1f);
            }
        }
        if (ivFullAod != null && !fsShowingOriginalWp) {
            if (oldBmp != null && oldBmp != newBmp && ivFullAodCross != null && isFullscreenPreviewOpen) {
                ivFullAodCross.animate().cancel();
                ivFullAodCross.setImageBitmap(oldBmp);
                ivFullAodCross.setAlpha(1f);
                ivFullAodCross.setVisibility(View.VISIBLE);
                ivFullAodCross.animate().alpha(0f).setDuration(durMs).setInterpolator(silk)
                        .withEndAction(() -> ivFullAodCross.setVisibility(View.GONE)).start();

                ivFullAod.animate().cancel();
                ivFullAod.setImageBitmap(newBmp);
                ivFullAod.setAlpha(0f);
                ivFullAod.animate().alpha(1f).setDuration(durMs).setInterpolator(silk).start();
            } else {
                ivFullAod.setImageBitmap(newBmp);
            }
        }
    }

    private void applyFullscreenSystemBars(boolean hide) {
        WindowInsetsController ic = getWindow().getInsetsController();
        if (ic == null) return;
        if (hide) {
            ic.hide(WindowInsets.Type.systemBars());
            ic.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
        } else {
            ic.show(WindowInsets.Type.systemBars());
        }
    }

    private void openFullscreenPreview(boolean startWithOriginalWp) {
        if (fullscreenOverlay == null) return;
        isFullscreenPreviewOpen = true;
        if (cachedSrcWp != null) ivFullWp.setImageBitmap(cachedSrcWp);
        if (livePreviewBmp != null) ivFullAod.setImageBitmap(livePreviewBmp);
        fullClockView.invalidate();

        setFullscreenChromeVisible(true);
        transitionFullscreenMode(startWithOriginalWp, false);
        applyFullscreenSystemBars(true);

        if (Build.VERSION.SDK_INT >= 33 && fsBackCallback == null) {
            fsBackCallback = this::closeFullscreenPreview;
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    OnBackInvokedDispatcher.PRIORITY_DEFAULT, fsBackCallback);
        }

        fullscreenOverlay.animate().cancel();
        fullscreenOverlay.setAlpha(0f);
        fullscreenOverlay.setScaleX(0.95f);
        fullscreenOverlay.setScaleY(0.95f);
        fullscreenOverlay.setVisibility(View.VISIBLE);
        fullscreenOverlay.animate()
                .alpha(1f)
                .scaleX(1f)
                .scaleY(1f)
                .setDuration(230)
                .setInterpolator(new PathInterpolator(0.05f, 0.7f, 0.1f, 1.0f))
                .start();
    }

    private void closeFullscreenPreview() {
        if (!isFullscreenPreviewOpen || fullscreenOverlay == null) return;
        isFullscreenPreviewOpen = false;
        applyFullscreenSystemBars(false);

        if (Build.VERSION.SDK_INT >= 33 && fsBackCallback != null) {
            try {
                getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(fsBackCallback);
            } catch (Throwable ignored) {}
            fsBackCallback = null;
        }

        fullscreenOverlay.animate().cancel();
        fullscreenOverlay.animate()
                .alpha(0f)
                .scaleX(0.96f)
                .scaleY(0.96f)
                .setDuration(180)
                .setInterpolator(new PathInterpolator(0.3f, 0f, 0.8f, 0.15f))
                .withEndAction(() -> fullscreenOverlay.setVisibility(View.GONE))
                .start();
    }

    private void setFullscreenChromeVisible(boolean visible) {
        fsChromeVisible = visible;
        if (fsChromeRoot == null) return;
        fsChromeRoot.animate().cancel();
        if (visible) {
            fsChromeRoot.setVisibility(View.VISIBLE);
            fsChromeRoot.animate()
                    .alpha(1f)
                    .setDuration(180)
                    .start();
        } else {
            fsChromeRoot.animate()
                    .alpha(0f)
                    .setDuration(180)
                    .withEndAction(() -> {
                        if (!fsChromeVisible) fsChromeRoot.setVisibility(View.GONE);
                    })
                    .start();
        }
    }

    private void refreshFullscreenModePillUi() {
        for (int i = 0; i < 2; i++) {
            boolean sel = (i == (fsShowingOriginalWp ? 1 : 0));
            if (fsModeSegs[i] != null) {
                fsModeSegs[i].setTextColor(sel ? M3_ON_SECONDARY_CONTAINER : M3_ON_SURFACE_VARIANT);
                fsModeSegs[i].setBackground(sel ? makeShape(M3_SECONDARY_CONTAINER, 100, 0, 0) : null);
            }
        }
    }

    /**
     * Plays the exact 240ms Fast-Entry AOD reveal or 580ms Wake-Up Sunlight Bloom dissolve inside Full-Screen Preview!
     */
    private void transitionFullscreenMode(boolean showOriginal, boolean animate) {
        fsShowingOriginalWp = showOriginal;
        refreshFullscreenModePillUi();
        final int token = ++fsAnimToken;

        fullBlackVeil.animate().cancel();
        ivFullAod.animate().cancel();
        if (ivFullAodCross != null) {
            ivFullAodCross.animate().cancel();
            ivFullAodCross.setVisibility(View.GONE);
        }
        fullClockView.animate().cancel();

        if (!animate) {
            if (ivFullWp != null) ivFullWp.clearColorFilter();
            if (showOriginal) {
                fullBlackVeil.setAlpha(0f);
                ivFullAod.setAlpha(0f);
                ivFullAod.setScaleX(1f);
                ivFullAod.setScaleY(1f);
                ivFullAod.setTranslationX(0f);
                ivFullAod.setTranslationY(0f);
                fullClockView.setAlpha(0f);
                fullClockView.setTranslationX(0f);
                fullClockView.setTranslationY(0f);
            } else {
                fullBlackVeil.setAlpha(1f);
                ivFullAod.setAlpha(1f);
                ivFullAod.setScaleX(1f);
                ivFullAod.setScaleY(1f);
                ivFullAod.setTranslationX(0f);
                ivFullAod.setTranslationY(0f);
                fullClockView.setAlpha(1f);
                fullClockView.setScaleX(1f);
                fullClockView.setScaleY(1f);
                fullClockView.setTranslationX(0f);
                fullClockView.setTranslationY(0f);
            }
            return;
        }

        if (!showOriginal) {
            // Original Wallpaper -> 1:1 AOD (240ms Fast-Attack Curve!)
            if (!entryAnimOn) {
                transitionFullscreenMode(false, false);
                return;
            }
            if (ivFullWp != null) ivFullWp.clearColorFilter();
            PathInterpolator fastOut = new PathInterpolator(0.08f, 0.96f, 0.22f, 1.0f);
            fullBlackVeil.setAlpha(0.75f);
            fullBlackVeil.animate().alpha(1f).setDuration(140).setInterpolator(fastOut).start();

            ivFullAod.setAlpha(0.42f);
            ivFullAod.setScaleX(1.010f);
            ivFullAod.setScaleY(1.010f);
            ivFullAod.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(240).setInterpolator(fastOut).start();

            fullClockView.setAlpha(0.48f);
            fullClockView.setScaleX(0.985f);
            fullClockView.setScaleY(0.985f);
            fullClockView.setTranslationY(-dp(4));
            fullClockView.animate().alpha(1f).scaleX(1f).scaleY(1f).translationY(0f).setDuration(220).setInterpolator(fastOut).start();
        } else {
            // 1:1 AOD -> Monochrome B&W -> Full-Color Original Wallpaper (2-Stage Saturation Bloom!)
            if (!exitBloomOn) {
                transitionFullscreenMode(true, false);
                return;
            }
            PathInterpolator easeOut = new PathInterpolator(0.18f, 0.90f, 0.30f, 1.0f);
            PathInterpolator easeBloom = new PathInterpolator(0.28f, 0.0f, 0.18f, 1.0f);

            if (ivFullWp != null) {
                final ColorMatrix cm = new ColorMatrix();
                cm.setSaturation(0f);
                ivFullWp.setColorFilter(new ColorMatrixColorFilter(cm));
                ValueAnimator satAnim = ValueAnimator.ofFloat(0f, 1f);
                satAnim.setStartDelay(160);
                satAnim.setDuration(380);
                satAnim.setInterpolator(easeBloom);
                satAnim.addUpdateListener(va -> {
                    if (token != fsAnimToken || ivFullWp == null) return;
                    float s = (Float) va.getAnimatedValue();
                    cm.setSaturation(s);
                    ivFullWp.setColorFilter(new ColorMatrixColorFilter(cm));
                });
                satAnim.start();
            }

            fullBlackVeil.animate().alpha(0.10f).setStartDelay(0).setDuration(165).setInterpolator(easeOut).start();
            ivFullAod.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(150).setInterpolator(easeOut).start();
            mainHandler.postDelayed(() -> {
                if (token != fsAnimToken) return;
                fullBlackVeil.animate().alpha(0f).setDuration(270).setInterpolator(easeOut).start();
                ivFullAod.animate().alpha(0f).setDuration(340).setInterpolator(easeBloom).start();
            }, 160);
            fullClockView.animate().alpha(0f).translationY(-dp(8)).setDuration(230).setInterpolator(easeOut).start();
        }
    }

    private void updateCustomSwatchPreview() {
        int cA = Color.HSVToColor(new float[]{customHueA, customSat, 1f});
        int cB = customDualGrad ? Color.HSVToColor(new float[]{customHueB, customSat, 1f}) : cA;
        if (styleDots[7] != null) {
            styleDots[7].setColors(new int[]{cA, cB});
        }
        if (fsStyleDots[7] != null) {
            fsStyleDots[7].setColors(new int[]{cA, cB});
        }
        if (sliderSat != null) {
            sliderSat.setActiveHue(customHueA);
        }
        if (tvCustomHex != null) {
            String hA = String.format(Locale.US, "#%06X", (0xFFFFFF & cA));
            String hB = String.format(Locale.US, "#%06X", (0xFFFFFF & cB));
            tvCustomHex.setText(customDualGrad ? (hA + " → " + hB) : hA);
        }
        if (rightHaloView != null && selectedStyle == OnnxLineArtEngine.STYLE_CUSTOM) {
            rightHaloView.animateToColor(blendColor(cA, cB, 0.5f), false);
        }
    }

    /**
     * Real-time (<4ms) preview update + smooth crossfade on discrete switches + debounced background deploy.
     */
    private void applyInstantRecolorAndScheduleDeploy(boolean triggerDeploy) {
        applyInstantRecolorAndScheduleDeploy(triggerDeploy, false);
    }

    private void applyInstantRecolorAndScheduleDeploy(boolean triggerDeploy, boolean animateCrossfade) {
        OnnxLineArtEngine.SparseStrokeCache cache = activeCache;
        if (cache == null) {
            if (triggerDeploy) {
                Toast.makeText(this, "正在初始化缓存，请稍候", Toast.LENGTH_SHORT).show();
            }
            return;
        }

        OnnxLineArtEngine.ColorParams cp = currentColorParams();
        Bitmap prevBmp = livePreviewBmp;
        Bitmap targetBuf;
        if (animateCrossfade && prevBmp != null) {
            targetBuf = (prevBmp == previewBufA) ? previewBufB : previewBufA;
        } else {
            targetBuf = (prevBmp != null) ? prevBmp : previewBufA;
        }

        OnnxLineArtEngine.BuildResult prev = OnnxLineArtEngine.renderInstantPreview(cache, cp, selectedVariantIdx, targetBuf);
        if (targetBuf == null) {
            if (prevBmp == null || prevBmp == previewBufB) previewBufA = prev.previewBitmap;
            else previewBufB = prev.previewBitmap;
        }
        livePreviewBmp = prev.previewBitmap;

        if (animateCrossfade && prevBmp != null && prevBmp != livePreviewBmp) {
            crossfadePreviewBitmaps(prevBmp, livePreviewBmp, 240);
        } else {
            if (ivAodCross != null) { ivAodCross.animate().cancel(); ivAodCross.setVisibility(View.GONE); }
            if (ivFullAodCross != null) { ivFullAodCross.animate().cancel(); ivFullAodCross.setVisibility(View.GONE); }
            ivAodPreview.setAlpha(1f);
            ivAodPreview.setImageBitmap(livePreviewBmp);
            if (ivFullAod != null) ivFullAod.setImageBitmap(livePreviewBmp);
        }

        if (miniClockView != null) miniClockView.invalidate();
        if (fullClockView != null) fullClockView.invalidate();
        if (rightHaloView != null) {
            int haloTarget = (selectedStyle == OnnxLineArtEngine.STYLE_CUSTOM)
                    ? Color.HSVToColor(new float[]{customHueA, Math.max(0.35f, customSat), 1f})
                    : STYLE_SWATCH_COLORS[selectedStyle][1];
            rightHaloView.animateToColor(haloTarget, animateCrossfade);
        }
        tvMetricsChip.setText(String.format(Locale.US,
                "发光 %.1f%% · 纯黑 %.1f%%",
                prev.litRatioPct, 100f - prev.litRatioPct));

        if (!triggerDeploy) return;

        if (pendingDeployRunnable != null) {
            mainHandler.removeCallbacks(pendingDeployRunnable);
        }
        final int seq = ++deploySeq;
        pendingDeployRunnable = () -> deployFromSparseCacheAsync(cache, cp, seq);
        mainHandler.postDelayed(pendingDeployRunnable, 180);
    }

    private void deployFromSparseCacheAsync(OnnxLineArtEngine.SparseStrokeCache cache, OnnxLineArtEngine.ColorParams cp, int seq) {
        tvSubStatus.setText("正在应用...");
        new Thread(() -> {
            try {
                File stageDir = new File(getFilesDir(), "stage");
                OnnxLineArtEngine.exportAllVariantsFromCache(cache, cp, selectedVariantIdx, stageDir);
                File grayFile = new File(stageDir, "wallpaper_gray.jpg");
                if (cachedSrcWp != null && (!grayFile.exists() || !new File(CACHE_DIR, "wallpaper_gray.jpg").exists())) {
                    OnnxLineArtEngine.exportGrayscaleWallpaperJpg(cachedSrcWp, grayFile);
                }
                if (seq != deploySeq) return;

                writeAndMakeWorldReadableConfig(stageDir);
                boolean ok = deployStageDirToSystem(stageDir);
                if (seq != deploySeq) return;

                runOnUiThread(() -> tvSubStatus.setText(ok ? IDLE_HINT : "应用失败，请检查服务状态"));
            } catch (Throwable t) {
                runOnUiThread(() -> tvSubStatus.setText("应用失败: " + t.getMessage()));
            }
        }).start();
    }

    private void rebuildSparseCacheForNewDensityAsync() {
        if (!OnnxLineArtEngine.hasCachedNeuralMaps(this)) {
            startCaptureAndRunModel();
            return;
        }
        tvSubStatus.setText("正在更新密度...");
        final float ratio = currentTargetRatio();
        final OnnxLineArtEngine.ColorParams cp = currentColorParams();
        final int seq = ++deploySeq;
        new Thread(() -> {
            try {
                OnnxLineArtEngine.SparseStrokeCache newCache = OnnxLineArtEngine.buildSparseCacheFromDisk(
                        getApplicationContext(), cachedSrcWp, ratio);
                if (newCache == null) return;
                activeCache = newCache;

                File stageDir = new File(getFilesDir(), "stage");
                OnnxLineArtEngine.BuildResult res = OnnxLineArtEngine.exportAllVariantsFromCache(newCache, cp, selectedVariantIdx, stageDir);
                if (cachedSrcWp != null) {
                    OnnxLineArtEngine.exportGrayscaleWallpaperJpg(cachedSrcWp, new File(stageDir, "wallpaper_gray.jpg"));
                }
                writeAndMakeWorldReadableConfig(stageDir);
                boolean ok = deployStageDirToSystem(stageDir);
                if (seq != deploySeq) return;

                runOnUiThread(() -> {
                    if (res.previewBitmap != null) {
                        Bitmap oldB = livePreviewBmp;
                        previewBufA = res.previewBitmap;
                        livePreviewBmp = res.previewBitmap;
                        crossfadePreviewBitmaps(oldB, livePreviewBmp, 260);
                    }
                    if (miniClockView != null) miniClockView.invalidate();
                    if (fullClockView != null) fullClockView.invalidate();
                    tvMetricsChip.setText(String.format(Locale.US,
                            "发光 %.1f%% · 纯黑 %.1f%%",
                            res.litRatioPct, 100f - res.litRatioPct));
                    tvSubStatus.setText(ok ? IDLE_HINT : "更新失败");
                });
            } catch (Throwable ignored) {}
        }).start();
    }

    private void initPreviewsAndSparseCacheAsync() {
        new Thread(() -> {
            File localSrc = new File(getFilesDir(), "last_captured_wp.png");
            if (localSrc.exists()) {
                cachedSrcWp = BitmapFactory.decodeFile(localSrc.getAbsolutePath());
            }
            Bitmap existingAod = null;
            File vSel = new File(CACHE_DIR, "variant_" + selectedVariantIdx + ".png");
            File v0 = new File(CACHE_DIR, "variant_0.png");
            if (vSel.exists() && vSel.canRead()) {
                existingAod = BitmapFactory.decodeFile(vSel.getAbsolutePath());
            } else if (v0.exists() && v0.canRead()) {
                existingAod = BitmapFactory.decodeFile(v0.getAbsolutePath());
            }
            final Bitmap fs = cachedSrcWp;
            final Bitmap fa = existingAod;
            runOnUiThread(() -> {
                if (fs != null) {
                    ivSrcPreview.setImageBitmap(fs);
                    if (ivFullWp != null) ivFullWp.setImageBitmap(fs);
                }
                if (fa != null) {
                    ivAodPreview.setImageBitmap(fa);
                    if (ivFullAod != null) ivFullAod.setImageBitmap(fa);
                }
            });

            // Warm up SparseStrokeCache from cached neural maps so color & variant taps are instant (<4ms)!
            if (OnnxLineArtEngine.hasCachedNeuralMaps(getApplicationContext())) {
                activeCache = OnnxLineArtEngine.buildSparseCacheFromDisk(
                        getApplicationContext(), cachedSrcWp, currentTargetRatio());
                if (activeCache != null) {
                    boolean missingMultiVariants = !new File(CACHE_DIR, "variant_2.png").exists();
                    runOnUiThread(() -> applyInstantRecolorAndScheduleDeploy(missingMultiVariants));
                }
            }
        }).start();
    }

    private void startCaptureAndRunModel() {
        if (isBusy) return;
        isBusy = true;
        btnPrimary.setText("正在提取...");
        btnPrimary.setEnabled(false);
        btnPrimary.setBackground(makeShape(M3_SURFACE_CONTAINER_HIGH, 26, 0, 0));
        btnPrimary.setTextColor(M3_ON_SURFACE_VARIANT);
        progressBar.setVisibility(View.VISIBLE);

        final float targetRatio = currentTargetRatio();
        final OnnxLineArtEngine.ColorParams cp = currentColorParams();

        new Thread(() -> {
            try {
                runOnUiThread(() -> tvSubStatus.setText("正在截取壁纸..."));
                File localSrc = new File(getFilesDir(), "last_captured_wp.png");

                RootShell.ExecResult capBr = RootShell.callBridge("CAPTURE");
                if (capBr.code != 0 || !capBr.stdout.startsWith("OK:")) {
                    String apkPath = getApplicationInfo().sourceDir;
                    RootShell.ExecResult capSu = RootShell.runSu(
                            "CLASSPATH='" + apkPath + "' app_process /system/bin cn.nubia.z60u.fullaod.RootWallpaperCapturer '" + localSrc.getAbsolutePath() + "' && " +
                            "chmod 0666 '" + localSrc.getAbsolutePath() + "'"
                    );
                    if (capSu.code != 0 || !capSu.stdout.contains("OK:")) {
                        throw new RuntimeException("截取壁纸失败");
                    }
                }

                Bitmap wpBmp = BitmapFactory.decodeFile(localSrc.getAbsolutePath());
                if (wpBmp == null) throw new RuntimeException("解码壁纸失败");
                cachedSrcWp = wpBmp;

                runOnUiThread(() -> {
                    ivSrcPreview.setImageBitmap(wpBmp);
                    if (ivFullWp != null) ivFullWp.setImageBitmap(wpBmp);
                    tvSubStatus.setText("正在提取线条...");
                });

                OnnxLineArtEngine.runNeuralExtractionAndCache(
                        getApplicationContext(),
                        wpBmp,
                        msg -> runOnUiThread(() -> tvSubStatus.setText(msg))
                );

                runOnUiThread(() -> tvSubStatus.setText("正在生成息屏..."));
                OnnxLineArtEngine.SparseStrokeCache newCache = OnnxLineArtEngine.buildSparseCacheFromDisk(
                        getApplicationContext(), wpBmp, targetRatio);
                activeCache = newCache;

                File stageDir = new File(getFilesDir(), "stage");
                OnnxLineArtEngine.BuildResult res = OnnxLineArtEngine.exportAllVariantsFromCache(newCache, cp, selectedVariantIdx, stageDir);
                OnnxLineArtEngine.exportGrayscaleWallpaperJpg(wpBmp, new File(stageDir, "wallpaper_gray.jpg"));
                writeAndMakeWorldReadableConfig(stageDir);
                if (!deployStageDirToSystem(stageDir)) {
                    throw new RuntimeException("写入系统缓存失败");
                }

                refreshSystemStatus();
                runOnUiThread(() -> {
                    if (res.previewBitmap != null) {
                        Bitmap oldB = livePreviewBmp;
                        previewBufA = res.previewBitmap;
                        livePreviewBmp = res.previewBitmap;
                        crossfadePreviewBitmaps(oldB, livePreviewBmp, 260);
                    }
                    if (miniClockView != null) miniClockView.invalidate();
                    if (fullClockView != null) fullClockView.invalidate();
                    tvMetricsChip.setText(String.format(Locale.US,
                            "发光 %.1f%% · 纯黑 %.1f%%",
                            res.litRatioPct, 100f - res.litRatioPct));
                    tvSubStatus.setText(IDLE_HINT);
                    Toast.makeText(this, "壁纸已更新", Toast.LENGTH_SHORT).show();
                });
            } catch (Throwable t) {
                final String err = String.valueOf(t.getMessage() != null ? t.getMessage() : t);
                runOnUiThread(() -> {
                    tvSubStatus.setText("失败: " + err);
                    Toast.makeText(this, err, Toast.LENGTH_LONG).show();
                });
            } finally {
                isBusy = false;
                runOnUiThread(() -> {
                    progressBar.setVisibility(View.GONE);
                    btnPrimary.setEnabled(true);
                    btnPrimary.setText("提取当前壁纸");
                    btnPrimary.setTextColor(M3_ON_PRIMARY);
                    btnPrimary.setBackground(withRipple(makeShape(M3_PRIMARY, 26, 0, 0), 0x330A305F));
                });
            }
        }).start();
    }

    private void writeAndMakeWorldReadableConfig(File stageDir) throws Exception {
        File cfgFile = new File(stageDir, "config.json");
        try (FileOutputStream fos = new FileOutputStream(cfgFile)) {
            fos.write(buildConfigJsonString().getBytes(StandardCharsets.UTF_8));
        }
        stageDir.setReadable(true, false);
        stageDir.setExecutable(true, false);
        File[] sFiles = stageDir.listFiles();
        if (sFiles != null) {
            for (File f : sFiles) f.setReadable(true, false);
        }
    }

    private boolean deployStageDirToSystem(File stageDir) {
        RootShell.ExecResult depRes = RootShell.callBridge("DEPLOY");
        if (depRes.code != 0) {
            String sp = stageDir.getAbsolutePath();
            depRes = RootShell.runSu(
                    "cp -f '" + sp + "'/* " + CACHE_DIR + "/ && " +
                    "chown -R system:system " + CACHE_DIR + " && chmod 0755 " + CACHE_DIR + " && chmod 0644 " + CACHE_DIR + "/* && " +
                    "chcon -R u:object_r:nubia_theme_data_file:s0 " + CACHE_DIR + " 2>/dev/null && echo OK:DEPLOY_OK"
            );
        }
        return depRes.code == 0;
    }

    // --- Custom M3 Swatch Dot & Spectrum Sliders ---

    private class SwatchDotView extends View {
        private int[] cols;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

        SwatchDotView(Context ctx, int[] colors) {
            super(ctx);
            this.cols = colors;
        }

        void setColors(int[] colors) {
            this.cols = colors;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float w = getWidth(), h = getHeight();
            float r = Math.min(w, h) / 2f;
            p.setStyle(Paint.Style.FILL);
            p.setShader(new LinearGradient(0, 0, w, h, cols, null, Shader.TileMode.CLAMP));
            canvas.drawCircle(w / 2f, h / 2f, r - dp(1.5f), p);
            p.setShader(null);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(dp(1.2f));
            p.setColor(0x44FFFFFF);
            canvas.drawCircle(w / 2f, h / 2f, r - dp(1.5f), p);
        }
    }

    private interface SliderCallback {
        void onValue(float val, boolean finished);
    }

    private class HueSliderView extends View {
        private float hue;
        private final SliderCallback cb;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF track = new RectF();
        private LinearGradient rainbow;
        private int lastW = 0;

        HueSliderView(Context ctx, float initialHue, SliderCallback cb) {
            super(ctx);
            this.hue = initialHue;
            this.cb = cb;
        }

        void setHue(float h) {
            this.hue = h;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            int w = getWidth(), h = getHeight();
            float pad = dp(12);
            float barH = dp(12);
            float top = (h - barH) / 2f;
            if (w != lastW && w > 0) {
                lastW = w;
                int[] cols = new int[]{0xFFFF3B30, 0xFFFFCC00, 0xFF34C759, 0xFF32ADE6, 0xFF5856D6, 0xFFFF2D55, 0xFFFF3B30};
                rainbow = new LinearGradient(pad, 0, w - pad, 0, cols, null, Shader.TileMode.CLAMP);
            }
            track.set(pad, top, w - pad, top + barH);
            p.setStyle(Paint.Style.FILL);
            p.setShader(rainbow);
            canvas.drawRoundRect(track, barH / 2f, barH / 2f, p);
            p.setShader(null);

            float cx = pad + (hue / 360f) * Math.max(1f, w - 2 * pad);
            float cy = h / 2f;
            p.setColor(0xFFFFFFFF);
            canvas.drawCircle(cx, cy, dp(10.5f), p);
            p.setColor(Color.HSVToColor(new float[]{hue, 0.78f, 1f}));
            canvas.drawCircle(cx, cy, dp(7.5f), p);
        }

        @Override
        public boolean onTouchEvent(MotionEvent ev) {
            int act = ev.getActionMasked();
            if (act == MotionEvent.ACTION_DOWN || act == MotionEvent.ACTION_MOVE || act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL) {
                if (getParent() != null && act == MotionEvent.ACTION_DOWN) {
                    getParent().requestDisallowInterceptTouchEvent(true);
                }
                float pad = dp(12);
                float u = (ev.getX() - pad) / Math.max(1f, getWidth() - 2 * pad);
                hue = Math.max(0f, Math.min(360f, u * 360f));
                invalidate();
                boolean done = (act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL);
                if (cb != null) cb.onValue(hue, done);
                return true;
            }
            return super.onTouchEvent(ev);
        }
    }

    private class SatSliderView extends View {
        private float sat; // 0.08 .. 0.92
        private float activeHue = 335f;
        private final SliderCallback cb;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF track = new RectF();

        SatSliderView(Context ctx, float initialSat, SliderCallback cb) {
            super(ctx);
            this.sat = initialSat;
            this.cb = cb;
        }

        void setActiveHue(float h) {
            this.activeHue = h;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            int w = getWidth(), h = getHeight();
            float pad = dp(12);
            float barH = dp(12);
            float top = (h - barH) / 2f;
            int cLo = Color.HSVToColor(new float[]{activeHue, 0.0f, 1f});
            int cHi = Color.HSVToColor(new float[]{activeHue, 0.92f, 1f});
            track.set(pad, top, w - pad, top + barH);
            p.setStyle(Paint.Style.FILL);
            p.setShader(new LinearGradient(pad, 0, w - pad, 0, cLo, cHi, Shader.TileMode.CLAMP));
            canvas.drawRoundRect(track, barH / 2f, barH / 2f, p);
            p.setShader(null);

            float u = sat / 0.92f;
            float cx = pad + Math.max(0f, Math.min(1f, u)) * Math.max(1f, w - 2 * pad);
            float cy = h / 2f;
            p.setColor(0xFFFFFFFF);
            canvas.drawCircle(cx, cy, dp(10.5f), p);
            p.setColor(Color.HSVToColor(new float[]{activeHue, sat, 1f}));
            canvas.drawCircle(cx, cy, dp(7.5f), p);
        }

        @Override
        public boolean onTouchEvent(MotionEvent ev) {
            int act = ev.getActionMasked();
            if (act == MotionEvent.ACTION_DOWN || act == MotionEvent.ACTION_MOVE || act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL) {
                if (getParent() != null && act == MotionEvent.ACTION_DOWN) {
                    getParent().requestDisallowInterceptTouchEvent(true);
                }
                float pad = dp(12);
                float u = Math.max(0f, Math.min(1f, (ev.getX() - pad) / Math.max(1f, getWidth() - 2 * pad)));
                sat = u * 0.92f;
                invalidate();
                boolean done = (act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL);
                if (cb != null) cb.onValue(sat, done);
                return true;
            }
            return super.onTouchEvent(ev);
        }
    }

    // --- Standard M3 Layout & Switch Helpers ---

    private FrameLayout makePhoneMockupFrame(int innerBg) {
        // Nubia Z60 Ultra signature narrow symmetrical bezel & crisp 13dp rectangular R-corners
        FrameLayout bezel = new FrameLayout(this);
        bezel.setLayoutParams(new LinearLayout.LayoutParams(dp(122), dp(262)));
        bezel.setPadding(dp(3), dp(3), dp(3), dp(3));
        bezel.setBackground(makeShape(innerBg, 13, dp(1.5f), 0xFF484E5E));
        bezel.setElevation(dp(6));
        return bezel;
    }

    private LinearLayout makeM3GroupCard(LinearLayout parent) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(14), dp(14), dp(14), dp(14));
        card.setBackground(makeShape(M3_SURFACE_CONTAINER, 24, 0, 0));
        parent.addView(card, marginTopMatch(8));
        return card;
    }

    private TextView makeOverlineHeader(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(M3_PRIMARY);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        tv.setPadding(dp(8), 0, dp(8), 0);
        return tv;
    }

    private TextView makeFieldLabel(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(M3_ON_SURFACE);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        return tv;
    }

    private TextView makeSmallCaption(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(M3_ON_SURFACE_VARIANT);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        return tv;
    }

    private TextView makeCaption(String text, int color) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(color);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        return tv;
    }

    private TextView makeSegmentItem(String label, View.OnClickListener l) {
        TextView tv = new TextView(this);
        tv.setTag(label);
        tv.setGravity(Gravity.CENTER);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        tv.setOnClickListener(l);
        return tv;
    }

    private TextView makeFilterChip(String label, View.OnClickListener l) {
        TextView tv = new TextView(this);
        tv.setTag(label);
        tv.setGravity(Gravity.CENTER);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        tv.setOnClickListener(l);
        return tv;
    }

    private interface SwitchListener {
        void onChanged(boolean checked);
    }

    private View makeSwitchRow(String title, String summary, M3Switch sw, SwitchListener listener) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(18), dp(14), dp(16), dp(14));
        row.setBackground(withRipple(makeShape(0x00000000, 16, 0, 0), 0x1FFFFFFF));

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tLp.rightMargin = dp(12);
        row.addView(texts, tLp);

        TextView t1 = new TextView(this);
        t1.setText(title);
        t1.setTextColor(M3_ON_SURFACE);
        t1.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f);
        texts.addView(t1);

        if (summary != null && !summary.isEmpty()) {
            TextView t2 = new TextView(this);
            t2.setText(summary);
            t2.setTextColor(M3_ON_SURFACE_VARIANT);
            t2.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
            texts.addView(t2, marginTopMatch(2));
        }

        row.addView(sw, new LinearLayout.LayoutParams(dp(52), dp(32)));
        row.setOnClickListener(v -> {
            boolean next = !sw.isChecked();
            sw.setChecked(next, true);
            listener.onChanged(next);
        });
        return row;
    }

    private View makeDivider() {
        View v = new View(this);
        v.setBackgroundColor(0xFF2A2D36);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1));
        lp.leftMargin = dp(18);
        lp.rightMargin = dp(18);
        return v;
    }

    private LinearLayout.LayoutParams marginTopMatch(int topDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(topDp);
        return lp;
    }

    private LinearLayout.LayoutParams marginTopWrap(int topDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(topDp);
        return lp;
    }

    private void styleSegmentedRow(TextView[] items, int activeIdx) {
        int n = items.length;
        for (int i = 0; i < n; i++) {
            boolean sel = (i == activeIdx);
            String base = String.valueOf(items[i].getTag());
            items[i].setText(sel ? ("✓ " + base) : base);
            items[i].setTextColor(sel ? M3_ON_SECONDARY_CONTAINER : M3_ON_SURFACE);
            float rL = (i == 0) ? 18f : 0f;
            float rR = (i == n - 1) ? 18f : 0f;
            int fill = sel ? M3_SECONDARY_CONTAINER : 0x00000000;
            items[i].setBackground(withRipple(
                    makeCornersShape(fill, rL, rR, rR, rL, dp(1), M3_OUTLINE_VARIANT),
                    0x26FFFFFF
            ));
        }
    }

    private void refreshSelectionUi() {
        for (int i = 0; i < 8; i++) {
            boolean sel = (i == selectedStyle);
            styleLabels[i].setTextColor(sel ? M3_ON_SECONDARY_CONTAINER : M3_ON_SURFACE_VARIANT);
            GradientDrawable bg = sel
                    ? makeShape(M3_SECONDARY_CONTAINER, 16, dp(2), M3_PRIMARY)
                    : makeShape(M3_SURFACE_CONTAINER_HIGH, 16, 0, 0);
            styleCards[i].setBackground(withRipple(bg, 0x26FFFFFF));
            if (fsSwatchFrames[i] != null) {
                fsSwatchFrames[i].setBackground(sel
                        ? makeShape(0x33AAC7FF, 100, dp(2), M3_PRIMARY)
                        : makeShape(0x00000000, 100, 0, 0));
            }
        }

        boolean isCustom = (selectedStyle == OnnxLineArtEngine.STYLE_CUSTOM);
        if (isCustom != lastCustomPanelOpen) {
            lastCustomPanelOpen = isCustom;
            customColorPanel.animate().cancel();
            if (isCustom) {
                customColorPanel.setAlpha(0f);
                customColorPanel.setTranslationY(-dp(8));
                customColorPanel.setVisibility(View.VISIBLE);
                customColorPanel.animate().alpha(1f).translationY(0f).setDuration(220)
                        .setInterpolator(new PathInterpolator(0.05f, 0.7f, 0.1f, 1f)).start();
            } else {
                customColorPanel.animate().alpha(0f).translationY(-dp(6)).setDuration(150)
                        .withEndAction(() -> {
                            if (!lastCustomPanelOpen) customColorPanel.setVisibility(View.GONE);
                        }).start();
            }
        } else {
            customColorPanel.setVisibility(isCustom ? View.VISIBLE : View.GONE);
        }
        if (fsCustomWrap != null) {
            fsCustomWrap.setVisibility(isCustom ? View.VISIBLE : View.GONE);
        }
        if (fsSliderHueB != null) {
            fsSliderHueB.setVisibility(customDualGrad ? View.VISIBLE : View.GONE);
        }
        styleSegmentedRow(customModeSegs, customDualGrad ? 0 : 1);
        if (tvHueALabel != null) {
            tvHueALabel.setText(customDualGrad ? "起始色相" : "色相");
        }
        hueBRow.setVisibility(customDualGrad ? View.VISIBLE : View.GONE);

        for (int i = 0; i < gradDirChips.length; i++) {
            gradDirChips[i].setVisibility(customDualGrad ? View.VISIBLE : View.GONE);
            boolean sel = (i == customGradDir);
            String base = String.valueOf(gradDirChips[i].getTag());
            gradDirChips[i].setText(sel ? ("✓ " + base) : base);
            gradDirChips[i].setTextColor(sel ? M3_ON_SECONDARY_CONTAINER : M3_ON_SURFACE_VARIANT);
            gradDirChips[i].setBackground(withRipple(
                    sel ? makeShape(M3_SECONDARY_CONTAINER, 10, 0, 0) : makeShape(M3_SURFACE_CONTAINER_HIGH, 10, dp(1), M3_OUTLINE_VARIANT),
                    0x26FFFFFF
            ));
        }

        styleSegmentedRow(budgetSegs, selectedBudgetIdx);
        for (int i = 0; i < fontChips.length; i++) {
            boolean sel = (i == selectedFontIdx);
            String base = String.valueOf(fontChips[i].getTag());
            fontChips[i].setText(sel ? ("✓ " + base) : base);
            fontChips[i].setTextColor(sel ? M3_ON_SECONDARY_CONTAINER : M3_ON_SURFACE_VARIANT);
            GradientDrawable bg = sel
                    ? makeShape(M3_SECONDARY_CONTAINER, 10, 0, 0)
                    : makeShape(M3_SURFACE_CONTAINER_HIGH, 10, dp(1), M3_OUTLINE_VARIANT);
            fontChips[i].setBackground(withRipple(bg, 0x26FFFFFF));
        }

        boolean showManualVar = !autoVariantOn;
        if (manualVariantPanel != null) {
            if (showManualVar != lastManualVarPanelOpen) {
                lastManualVarPanelOpen = showManualVar;
                manualVariantPanel.animate().cancel();
                if (showManualVar) {
                    manualVariantPanel.setAlpha(0f);
                    manualVariantPanel.setTranslationY(-dp(6));
                    manualVariantPanel.setVisibility(View.VISIBLE);
                    manualVariantPanel.animate().alpha(1f).translationY(0f).setDuration(200)
                            .setInterpolator(new PathInterpolator(0.05f, 0.7f, 0.1f, 1f)).start();
                } else {
                    manualVariantPanel.animate().alpha(0f).translationY(-dp(4)).setDuration(140)
                            .withEndAction(() -> {
                                if (!lastManualVarPanelOpen) manualVariantPanel.setVisibility(View.GONE);
                            }).start();
                }
            } else {
                manualVariantPanel.setVisibility(showManualVar ? View.VISIBLE : View.GONE);
            }
        }
        if (fsVariantRow != null) {
            fsVariantRow.setVisibility(showManualVar ? View.VISIBLE : View.GONE);
        }
        for (int i = 0; i < 4; i++) {
            boolean sel = (i == selectedVariantIdx);
            if (variantChips[i] != null) {
                String base = String.valueOf(variantChips[i].getTag());
                variantChips[i].setText(sel ? ("✓ " + base) : base);
                variantChips[i].setTextColor(sel ? M3_ON_SECONDARY_CONTAINER : M3_ON_SURFACE_VARIANT);
                variantChips[i].setBackground(withRipple(
                        sel ? makeShape(M3_SECONDARY_CONTAINER, 10, 0, 0) : makeShape(M3_SURFACE_CONTAINER_HIGH, 10, dp(1), M3_OUTLINE_VARIANT),
                        0x26FFFFFF
                ));
            }
            if (fsVariantChips[i] != null) {
                String base = String.valueOf(fsVariantChips[i].getTag());
                fsVariantChips[i].setText(sel ? ("✓ " + base) : base);
                fsVariantChips[i].setTextColor(sel ? M3_ON_SECONDARY_CONTAINER : M3_ON_SURFACE_VARIANT);
                fsVariantChips[i].setBackground(withRipple(
                        sel ? makeShape(M3_SECONDARY_CONTAINER, 10, 0, 0) : makeShape(0xFF14161D, 10, dp(1), 0x33FFFFFF),
                        0x26FFFFFF
                ));
            }
        }

        if (miniClockView != null) {
            miniClockView.invalidate();
        }
        if (fullClockView != null) {
            fullClockView.invalidate();
        }
    }

    private class M3Switch extends View {
        private boolean checked;
        private float progress;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rect = new RectF();

        M3Switch(Context ctx, boolean initial) {
            super(ctx);
            this.checked = initial;
            this.progress = initial ? 1f : 0f;
        }

        boolean isChecked() {
            return checked;
        }

        void setChecked(boolean c, boolean animate) {
            this.checked = c;
            float target = c ? 1f : 0f;
            if (!animate) {
                this.progress = target;
                invalidate();
                return;
            }
            ValueAnimator va = ValueAnimator.ofFloat(this.progress, target);
            va.setDuration(180);
            va.addUpdateListener(a -> {
                this.progress = (float) a.getAnimatedValue();
                invalidate();
            });
            va.start();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float w = getWidth(), h = getHeight(), r = h / 2f;
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(blendColor(M3_SURFACE_CONTAINER_HIGH, M3_PRIMARY, progress));
            rect.set(0, 0, w, h);
            canvas.drawRoundRect(rect, r, r, paint);

            if (progress < 0.99f) {
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(dp(2));
                paint.setColor(blendColor(M3_OUTLINE, M3_PRIMARY, progress));
                float inset = dp(1);
                rect.set(inset, inset, w - inset, h - inset);
                canvas.drawRoundRect(rect, r - inset, r - inset, paint);
            }

            float thumbR = dp(8) + dp(4) * progress;
            float cx = (h / 2f) + ((w - h) * progress);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(blendColor(M3_OUTLINE, M3_ON_PRIMARY, progress));
            canvas.drawCircle(cx, h / 2f, thumbR, paint);
        }
    }

    private static int blendColor(int c1, int c2, float t) {
        int a = Math.round(((c1 >>> 24) & 0xff) * (1 - t) + ((c2 >>> 24) & 0xff) * t);
        int r = Math.round(((c1 >> 16) & 0xff) * (1 - t) + ((c2 >> 16) & 0xff) * t);
        int g = Math.round(((c1 >> 8) & 0xff) * (1 - t) + ((c2 >> 8) & 0xff) * t);
        int b = Math.round((c1 & 0xff) * (1 - t) + ((c2 & 0xff) * t));
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    /**
     * Soft dynamic ambient glow behind the Z60 Ultra AOD phone preview card, smoothly tinted by active color style.
     */
    private class AmbientHaloView extends View {
        private int glowColor;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private ValueAnimator anim = null;

        AmbientHaloView(Context ctx, int initialColor) {
            super(ctx);
            this.glowColor = initialColor;
        }

        void animateToColor(int nextColor, boolean smooth) {
            if (anim != null) anim.cancel();
            if (!smooth) {
                glowColor = nextColor;
                invalidate();
                return;
            }
            final int startC = glowColor;
            anim = ValueAnimator.ofFloat(0f, 1f);
            anim.setDuration(300);
            anim.addUpdateListener(a -> {
                glowColor = blendColor(startC, nextColor, (float) a.getAnimatedValue());
                invalidate();
            });
            anim.start();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            int w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) return;
            int r = (glowColor >> 16) & 0xff, g = (glowColor >> 8) & 0xff, b = glowColor & 0xff;
            int c0 = Color.argb(68, r, g, b);
            int c1 = Color.argb(24, r, g, b);
            p.setShader(new RadialGradient(
                    w * 0.5f, h * 0.48f, Math.max(w, h) * 0.52f,
                    new int[]{c0, c1, 0x00000000},
                    new float[]{0f, 0.58f, 1f},
                    Shader.TileMode.CLAMP
            ));
            canvas.drawRect(0, 0, w, h, p);
        }
    }

    /**
     * Crisp Material Symbols 2dp stroke vector icon view (no external XML drawables or emojis needed).
     */
    private class VectorIconView extends View {
        static final int ICON_BACK    = 0;
        static final int ICON_EXPAND  = 1;
        static final int ICON_EYE_OFF = 2;
        static final int ICON_ORBIT   = 3;

        private final int type;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();

        VectorIconView(Context ctx, int type, int color) {
            super(ctx);
            this.type = type;
            p.setColor(color);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeJoin(Paint.Join.ROUND);
        }

        @Override
        protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight();
            float s = Math.min(w, h);
            p.setStrokeWidth(Math.max(dp(1.6f), s * 0.10f));
            path.reset();

            if (type == ICON_BACK) {
                float cy = h * 0.5f;
                path.moveTo(w * 0.80f, cy);
                path.lineTo(w * 0.22f, cy);
                path.moveTo(w * 0.48f, h * 0.23f);
                path.lineTo(w * 0.20f, cy);
                path.lineTo(w * 0.48f, h * 0.77f);
                c.drawPath(path, p);
            } else if (type == ICON_EXPAND) {
                // Four outward fullscreen corner brackets (Material Symbols open_in_full / fullscreen)
                float m = s * 0.16f, arm = s * 0.24f;
                path.moveTo(m, m + arm); path.lineTo(m, m); path.lineTo(m + arm, m);
                path.moveTo(w - m - arm, m); path.lineTo(w - m, m); path.lineTo(w - m, m + arm);
                path.moveTo(m, h - m - arm); path.lineTo(m, h - m); path.lineTo(m + arm, h - m);
                path.moveTo(w - m - arm, h - m); path.lineTo(w - m, h - m); path.lineTo(w - m, h - m - arm);
                c.drawPath(path, p);
            } else if (type == ICON_EYE_OFF) {
                path.moveTo(w * 0.14f, h * 0.50f);
                path.quadTo(w * 0.50f, h * 0.18f, w * 0.86f, h * 0.50f);
                path.quadTo(w * 0.50f, h * 0.82f, w * 0.14f, h * 0.50f);
                c.drawPath(path, p);
                c.drawCircle(w * 0.50f, h * 0.50f, s * 0.12f, p);
                c.drawLine(w * 0.20f, h * 0.82f, w * 0.80f, h * 0.18f, p);
            } else if (type == ICON_ORBIT) {
                // Burn-in pixel-shift & variant cycle icon (dual sync arcs + center pixel dot)
                RectF arc = new RectF(w * 0.18f, h * 0.18f, w * 0.82f, h * 0.82f);
                c.drawArc(arc, -35f, 145f, false, p);
                c.drawArc(arc, 145f, 145f, false, p);
                path.moveTo(w * 0.72f, h * 0.20f); path.lineTo(w * 0.83f, h * 0.34f); path.lineTo(w * 0.67f, h * 0.36f);
                path.moveTo(w * 0.28f, h * 0.80f); path.lineTo(w * 0.17f, h * 0.66f); path.lineTo(w * 0.33f, h * 0.64f);
                c.drawPath(path, p);
                p.setStyle(Paint.Style.FILL);
                c.drawCircle(w * 0.50f, h * 0.50f, s * 0.08f, p);
                p.setStyle(Paint.Style.STROKE);
            }
        }
    }

    /**
     * Exact 1:1 Pixel-Accurate Full-Screen AOD Editorial Clock + Date + Hollow Battery View.
     * Matches agent_full_aod.js renderEditorialClockBitmap() coordinates, fonts, and harmonized 3-stop gradient!
     */
    private class FullAodClockView extends View {
        private final Paint haloPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint clockPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint subPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint strokeP = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint fillP = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF tmpRect = new RectF();
        private Typeface tfSub = null;
        private Typeface tfCached = null;
        private int tfCachedIdx = -1;

        FullAodClockView(Context ctx) {
            super(ctx);
            try {
                File f = new File("/system/fonts/HYZhengYuan-Light.ttf");
                tfSub = f.exists() ? Typeface.createFromFile(f) : Typeface.create("sans-serif", Typeface.NORMAL);
            } catch (Throwable ignored) {
                tfSub = Typeface.create("sans-serif", Typeface.NORMAL);
            }
        }

        private Typeface getActiveClockTypeface() {
            if (tfCached != null && tfCachedIdx == selectedFontIdx) return tfCached;
            String path = "/system/fonts/HYZhengYuan-Light.ttf";
            if (selectedFontIdx == 1 || selectedFontIdx == 3) {
                path = "/system/fonts/Roboto-Regular.ttf";
            } else if (selectedFontIdx == 2) {
                path = "/system/fonts/CNZH_Light.ttf";
            }
            try {
                File f = new File(path);
                tfCached = f.exists() ? Typeface.createFromFile(f) : Typeface.create("sans-serif-light", Typeface.NORMAL);
            } catch (Throwable ignored) {
                tfCached = Typeface.create("sans-serif-light", Typeface.NORMAL);
            }
            tfCachedIdx = selectedFontIdx;
            return tfCached;
        }

        @Override
        protected void onDraw(Canvas canvas) {
            int vw = getWidth();
            if (vw <= 0) return;
            float sc = vw / 1116f; // 1.000f on native 1116x2480 Z60 Ultra display

            int[][] pal = OnnxLineArtEngine.computeHarmonizedClockPalette(currentColorParams());
            int[] cTop = pal[0], cMid = pal[1], cBot = pal[2], cSub = pal[3], cAcc = pal[4];

            float topOffset = 98f * sc;
            float clockH = 340f * sc;

            haloPaint.setShader(new RadialGradient(
                    vw * 0.5f, topOffset + clockH * 0.46f, 360f * sc,
                    new int[]{0xAF000000, 0x64000000, 0x00000000},
                    new float[]{0f, 0.62f, 1f},
                    Shader.TileMode.CLAMP
            ));
            canvas.drawRect(0f, topOffset, vw, topOffset + clockH, haloPaint);

            float clockSize = (selectedFontIdx == 2 ? 192f : (selectedFontIdx == 1 ? 186f : 184f)) * sc;
            clockPaint.setTypeface(getActiveClockTypeface());
            clockPaint.setTextSize(clockSize);
            clockPaint.setLetterSpacing(0.02f);
            clockPaint.setTextAlign(Paint.Align.CENTER);

            float clockBaseY = topOffset + 188f * sc;
            clockPaint.setShader(new LinearGradient(
                    0f, clockBaseY - clockSize * 0.78f, 0f, clockBaseY + 10f * sc,
                    new int[]{
                            Color.argb(240, cTop[0], cTop[1], cTop[2]),
                            Color.argb(240, cMid[0], cMid[1], cMid[2]),
                            Color.argb(240, cBot[0], cBot[1], cBot[2])
                    },
                    new float[]{0f, 0.55f, 1f},
                    Shader.TileMode.CLAMP
            ));
            Date now = new Date();
            String timeStr = new SimpleDateFormat("HH:mm", Locale.US).format(now);
            canvas.drawText(timeStr, vw * 0.5f, clockBaseY, clockPaint);

            int pct = 100;
            boolean charging = false;
            try {
                BatteryManager bm = (BatteryManager) getContext().getSystemService(Context.BATTERY_SERVICE);
                if (bm != null) pct = Math.max(0, Math.min(100, bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)));
                Intent bi = getContext().registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
                if (bi != null) {
                    int st = bi.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
                    charging = (st == BatteryManager.BATTERY_STATUS_CHARGING || st == BatteryManager.BATTERY_STATUS_FULL);
                }
            } catch (Throwable ignored) {}

            String dateStr = new SimpleDateFormat("EEE, MMM d", Locale.US).format(now);
            String leftText = dateStr + "   ·   ";
            String rightText = pct + "%" + (charging ? " ⚡" : "");

            subPaint.setTypeface(tfSub);
            subPaint.setTextSize(32f * sc);
            subPaint.setLetterSpacing(0.04f);
            subPaint.setTextAlign(Paint.Align.LEFT);
            subPaint.setColor(Color.argb(225, cSub[0], cSub[1], cSub[2]));

            float leftW = subPaint.measureText(leftText);
            float rightW = subPaint.measureText(rightText);
            float iconW = 36f * sc;
            float iconH = 18f * sc;
            float gap = 11f * sc;
            float totalW = leftW + iconW + gap + rightW;
            float startX = (vw - totalW) * 0.5f;
            float subBaseY = topOffset + 252f * sc;
            float iconTop = subBaseY - 19f * sc;

            canvas.drawText(leftText, startX, subBaseY, subPaint);

            float bx = startX + leftW;
            strokeP.setStyle(Paint.Style.STROKE);
            strokeP.setStrokeWidth(2.2f * sc);
            strokeP.setColor(Color.argb(205, cSub[0], cSub[1], cSub[2]));
            tmpRect.set(bx, iconTop, bx + iconW - 4f * sc, iconTop + iconH);
            canvas.drawRoundRect(tmpRect, 4f * sc, 4f * sc, strokeP);

            fillP.setStyle(Paint.Style.FILL);
            fillP.setColor(Color.argb(215, cAcc[0], cAcc[1], cAcc[2]));
            canvas.drawRect(bx + iconW - 3f * sc, iconTop + 5f * sc, bx + iconW, iconTop + iconH - 5f * sc, fillP);

            float innerMaxW = iconW - 11f * sc;
            float fillW = Math.max(2f * sc, innerMaxW * pct / 100f);
            tmpRect.set(bx + 3.5f * sc, iconTop + 3.5f * sc, bx + 3.5f * sc + fillW, iconTop + iconH - 3.5f * sc);
            canvas.drawRoundRect(tmpRect, 2f * sc, 2f * sc, fillP);

            canvas.drawText(rightText, bx + iconW + gap, subBaseY, subPaint);
        }
    }

    private RootShell.ExecResult queryStatusAny() {
        RootShell.ExecResult br = RootShell.callBridge("STATUS");
        if (br.code == 0) return br;
        return RootShell.runSu(
                "echo OK:UID=$(id -u) " +
                "SPID=$(pidof com.android.systemui) " +
                "IPID=$(cat /dev/z60u_aod_injected_pid 2>/dev/null) " +
                "WALIVE=$([ -n \"$(cat /dev/z60u_aod_watchdog.pid 2>/dev/null)\" ] && kill -0 $(cat /dev/z60u_aod_watchdog.pid) 2>/dev/null && echo 1 || echo 0)"
        );
    }

    private void refreshSystemStatus() {
        new Thread(() -> {
            RootShell.ExecResult r = queryStatusAny();
            final boolean ok = (r.code == 0 && r.stdout.contains("UID=0"));
            final String spid = parseVal(r.stdout, "SPID");
            final String ipid = parseVal(r.stdout, "IPID");
            final String walive = parseVal(r.stdout, "WALIVE");
            final boolean hooked = ok && !spid.isEmpty() && spid.equals(ipid);
            final boolean wdOk = "1".equals(walive);

            runOnUiThread(() -> {
                if (hooked) {
                    tvStatusPill.setText("● 运行中");
                    tvStatusPill.setTextColor(0xFFA6F2BA);
                    tvStatusPill.setBackground(makeShape(0xFF1A3324, 100, 0, 0));
                    if (svcSection != null) svcSection.setVisibility(View.GONE);
                } else if (ok) {
                    tvStatusPill.setText("● 待同步");
                    tvStatusPill.setTextColor(0xFFFFDEA6);
                    tvStatusPill.setBackground(makeShape(0xFF382E18, 100, 0, 0));
                    if (svcSection != null) svcSection.setVisibility(View.VISIBLE);
                    tvServiceDetail.setText("后台服务待同步");
                } else {
                    tvStatusPill.setText("● 未连接");
                    tvStatusPill.setTextColor(0xFFFFB4AB);
                    tvStatusPill.setBackground(makeShape(0xFF3B1F1E, 100, 0, 0));
                    if (svcSection != null) svcSection.setVisibility(View.VISIBLE);
                    tvServiceDetail.setText("后台服务未连接");
                }
            });
        }).start();
    }

    private static String parseVal(String blob, String key) {
        for (String tok : blob.replace('\n', ' ').split(" ")) {
            if (tok.startsWith(key + "=")) return tok.substring(key.length() + 1).trim();
        }
        return "";
    }

    private String buildConfigJsonString() throws Exception {
        JSONObject o = new JSONObject();
        o.put("enabled", true);
        o.put("hide_stock_media", true);
        o.put("custom_editorial_clock", selectedFontIdx != 3);
        String fontPath = "/system/fonts/HYZhengYuan-Light.ttf";
        int clockSize = 184;
        if (selectedFontIdx == 1) {
            fontPath = "/system/fonts/Roboto-Regular.ttf";
            clockSize = 186;
        } else if (selectedFontIdx == 2) {
            fontPath = "/system/fonts/CNZH_Light.ttf";
            clockSize = 192;
        }
        o.put("clock_font", fontPath);
        o.put("clock_size_px", clockSize);
        o.put("clock_top_y", 98);
        o.put("clock_roam_max_x", burnInProtOn ? 44 : 0);
        o.put("clock_roam_min_y", burnInProtOn ? 86 : 98);
        o.put("clock_roam_max_y", burnInProtOn ? 266 : 98);
        o.put("aod_fp_wake_to_lockscreen", true);
        o.put("entry_anim_enabled", entryAnimOn);
        o.put("entry_anim_ms", 240);
        o.put("exit_anim_enabled", exitBloomOn);
        o.put("exit_anim_ms", 540);
        o.put("variant_auto_rotate", autoVariantOn);
        o.put("start_variant", selectedVariantIdx);
        o.put("variant_count", 4);
        o.put("variant_rotate_mins", autoVariantOn ? 5 : 999999);
        o.put("pixel_shift_max_x", burnInProtOn ? 10 : 0);
        o.put("pixel_shift_max_y", burnInProtOn ? 12 : 0);
        o.put("aod_bl_alpha_map", new JSONObject("{\"0\":1.0,\"1\":0.74,\"2\":0.50}"));
        o.put("clock_bl_alpha_map", new JSONObject("{\"0\":0.94,\"1\":0.86,\"2\":0.78}"));
        o.put("max_temp_tenth_c", 380);
        o.put("min_battery_pct", 20);
        o.put("idle_fallback_mins", 60);
        o.put("sleep_hours_enabled", burnInProtOn);
        o.put("sleep_start_hour", 1);
        o.put("sleep_end_hour", 7);
        o.put("aging_proxy_enabled", burnInProtOn);
        o.put("aging_max_dim_factor", 0.62);
        return o.toString(2);
    }

    private void syncConfigToDeviceAsync(boolean showToast) {
        new Thread(() -> {
            try {
                File cfgFile = new File(getFilesDir(), "config.json");
                try (FileOutputStream fos = new FileOutputStream(cfgFile)) {
                    fos.write(buildConfigJsonString().getBytes(StandardCharsets.UTF_8));
                }
                cfgFile.setReadable(true, false);
                RootShell.ExecResult r = RootShell.callBridge("SYNC_CONFIG");
                if (r.code != 0) {
                    r = RootShell.runSu(
                            "cp -f '" + cfgFile.getAbsolutePath() + "' " + CACHE_DIR + "/config.json && " +
                            "cp -f '" + cfgFile.getAbsolutePath() + "' " + MOD_DIR + "/config.json && " +
                            "chown system:system " + CACHE_DIR + "/config.json && chmod 0644 " + CACHE_DIR + "/config.json && " +
                            "chcon u:object_r:nubia_theme_data_file:s0 " + CACHE_DIR + "/config.json 2>/dev/null"
                    );
                }
                if (showToast && r.code == 0) {
                    runOnUiThread(() -> Toast.makeText(this, "已保存，下次锁屏立即生效", Toast.LENGTH_SHORT).show());
                }
            } catch (Throwable ignored) {}
        }).start();
    }

    private void repairDaemonAndHook() {
        tvSubStatus.setText("正在同步服务...");
        new Thread(() -> {
            RootShell.ExecResult r = RootShell.callBridge("REPAIR");
            if (r.code != 0) {
                r = RootShell.runSu("sh " + MOD_DIR + "/service.sh && echo OK:REPAIR_OK");
            }
            refreshSystemStatus();
            final boolean ok = r.code == 0;
            final String errMsg = r.stderr;
            runOnUiThread(() -> {
                tvSubStatus.setText(ok ? IDLE_HINT : ("同步异常: " + errMsg));
                if (ok) Toast.makeText(this, "服务已同步", Toast.LENGTH_SHORT).show();
            });
        }).start();
    }
}
