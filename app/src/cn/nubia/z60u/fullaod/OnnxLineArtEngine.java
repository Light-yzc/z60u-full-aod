package cn.nubia.z60u.fullaod;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.nio.FloatBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.Locale;

import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtSession;

/**
 * Decoupled 2-Stage On-Device Neural Line-Art & Real-Time Color Studio Engine:
 *   Stage 1 (ONNX Inference, ~2s): Runs ONLY when capturing a NEW wallpaper; caches
 *           lossless 8-bit grayscale neural maps (cached_nn_fine.png & cached_nn_coarse.png).
 *   Stage 2A (Sparse Index Calibration, ~180ms): Builds compact sparse lit-pixel arrays
 *           (~135k lit pixels instead of 2.77M) when density (3.8%/5.0%/6.4%) changes.
 *   Stage 2B (Instant Re-Coloring, ~3-5ms preview / ~300ms full 4-variant deploy!):
 *           Switching any of the 8 color styles or dragging custom color sliders NEVER
 *           re-runs ONNX and updates the OLED preview in real time!
 */
public class OnnxLineArtEngine {
    public static final int W = 1116;
    public static final int H = 2480;
    private static final int RUN_W = 704;
    private static final int RUN_H = 1568;

    public static final int STYLE_ONELASTKISS = 0;
    public static final int STYLE_ORIG_PASTEL = 1;
    public static final int STYLE_CYBER_NEON  = 2;
    public static final int STYLE_SUNSET_GOLD = 3;
    public static final int STYLE_AURORA_MINT = 4;
    public static final int STYLE_SAKURA_MIST = 5;
    public static final int STYLE_CHAMPAGNE   = 6;
    public static final int STYLE_CUSTOM      = 7;

    public static final int GRAD_DIAGONAL   = 0;
    public static final int GRAD_VERTICAL   = 1;
    public static final int GRAD_HORIZONTAL = 2;

    public interface ProgressCallback {
        void onProgress(String msg);
    }

    public static class ColorParams {
        public final int styleMode;
        public final boolean customDualGrad;
        public final int gradDir;
        public final float hueA;       // 0..360
        public final float hueB;       // 0..360
        public final float saturation; // 0.10 .. 0.95

        public ColorParams(int styleMode, boolean customDualGrad, int gradDir, float hueA, float hueB, float saturation) {
            this.styleMode = styleMode;
            this.customDualGrad = customDualGrad;
            this.gradDir = gradDir;
            this.hueA = hueA;
            this.hueB = hueB;
            this.saturation = saturation;
        }
    }

    /**
     * Compact pre-calibrated sparse stroke cache for all 4 neural stroke variants:
     *   0 = 精细 (Fine contour), 1 = 均衡 (Balanced blend), 2 = 手绘 (Coarse sketch), 3 = 轻描 (Airy minimalist).
     * Stores ONLY non-zero lit pixels (~4-6% of screen = ~130k ints), enabling ~3ms live preview switching!
     */
    public static class SparseStrokeCache {
        public final float targetRatio;
        public final int[][] litIndices = new int[4][];
        public final byte[][] litAlphas = new byte[4][]; // 1..255
        public final int[][] origPastelRgb = new int[4][]; // packed 0xRRGGBB per lit pixel

        public SparseStrokeCache(float targetRatio) {
            this.targetRatio = targetRatio;
        }
    }

    public static class BuildResult {
        public final Bitmap previewBitmap;
        public final float litRatioPct;
        public final float meanLumaPct;
        public final int clockTopColor;
        public final long elapsedMs;

        public BuildResult(Bitmap previewBitmap, float litRatioPct, float meanLumaPct, int clockTopColor, long elapsedMs) {
            this.previewBitmap = previewBitmap;
            this.litRatioPct = litRatioPct;
            this.meanLumaPct = meanLumaPct;
            this.clockTopColor = clockTopColor;
            this.elapsedMs = elapsedMs;
        }
    }

    public static File getFineCacheFile(Context ctx) {
        return new File(ctx.getFilesDir(), "cached_nn_fine.png");
    }

    public static File getCoarseCacheFile(Context ctx) {
        return new File(ctx.getFilesDir(), "cached_nn_coarse.png");
    }

    public static boolean hasCachedNeuralMaps(Context ctx) {
        File f1 = getFineCacheFile(ctx);
        File f2 = getCoarseCacheFile(ctx);
        return f1.exists() && f1.length() > 4096 && f2.exists() && f2.length() > 4096;
    }

    private static File ensureModelFile(Context ctx, String assetName) throws Exception {
        File out = new File(ctx.getFilesDir(), assetName);
        if (out.exists() && out.length() > 1024 * 1024) return out;
        try (InputStream is = ctx.getAssets().open(assetName);
             FileOutputStream fos = new FileOutputStream(out)) {
            byte[] buf = new byte[65536];
            int n;
            while ((n = is.read(buf)) > 0) fos.write(buf, 0, n);
            fos.flush();
        }
        return out;
    }

    /**
     * Stage 1: Run dual ONNX models on a newly captured 1116x2480 wallpaper and persist grayscale maps.
     */
    public static void runNeuralExtractionAndCache(Context ctx, Bitmap wp1116x2480, ProgressCallback cb) throws Exception {
        if (cb != null) cb.onProgress("准备模型...");
        File mFine = ensureModelFile(ctx, "lineart.onnx");
        File mCoarse = ensureModelFile(ctx, "lineart_coarse.onnx");

        Bitmap scaled = Bitmap.createScaledBitmap(wp1116x2480, RUN_W, RUN_H, true);
        int[] inPx = new int[RUN_W * RUN_H];
        scaled.getPixels(inPx, 0, RUN_W, 0, 0, RUN_W, RUN_H);
        int plane = RUN_W * RUN_H;
        float[] nchw = new float[3 * plane];
        for (int i = 0; i < plane; i++) {
            int c = inPx[i];
            nchw[i] = ((c >> 16) & 0xff) / 255f;
            nchw[plane + i] = ((c >> 8) & 0xff) / 255f;
            nchw[2 * plane + i] = (c & 0xff) / 255f;
        }

        OrtEnvironment env = OrtEnvironment.getEnvironment();
        if (cb != null) cb.onProgress("正在提取线条...");
        float[] yFine = runSingleModel(env, mFine, nchw);
        float[] yCoarse = runSingleModel(env, mCoarse, nchw);

        saveGrayMapPng(yFine, getFineCacheFile(ctx));
        saveGrayMapPng(yCoarse, getCoarseCacheFile(ctx));
    }

    private static void saveGrayMapPng(float[] map, File dst) throws Exception {
        int[] argb = new int[W * H];
        for (int i = 0; i < W * H; i++) {
            int g = Math.max(0, Math.min(255, Math.round(map[i] * 255f)));
            argb[i] = 0xff000000 | (g << 16) | (g << 8) | g;
        }
        Bitmap bmp = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
        bmp.setPixels(argb, 0, W, 0, 0, W, H);
        try (FileOutputStream fos = new FileOutputStream(dst)) {
            bmp.compress(Bitmap.CompressFormat.PNG, 100, fos);
            fos.flush();
        }
        bmp.recycle();
    }

    private static float[] loadGrayMapPng(File src) {
        Bitmap bmp = BitmapFactory.decodeFile(src.getAbsolutePath());
        if (bmp == null) return null;
        if (bmp.getWidth() != W || bmp.getHeight() != H) {
            Bitmap r = Bitmap.createScaledBitmap(bmp, W, H, true);
            bmp.recycle();
            bmp = r;
        }
        int[] px = new int[W * H];
        bmp.getPixels(px, 0, W, 0, 0, W, H);
        bmp.recycle();
        float[] out = new float[W * H];
        for (int i = 0; i < W * H; i++) {
            out[i] = ((px[i] >> 8) & 0xff) / 255f;
        }
        return out;
    }

    /**
     * Stage 2A: Build 4-variant SparseStrokeCache from cached neural maps (~160ms, NO ONNX run!).
     */
    public static SparseStrokeCache buildSparseCacheFromDisk(Context ctx, Bitmap srcWpOrNull, float targetRatio) {
        float[] yFine = loadGrayMapPng(getFineCacheFile(ctx));
        float[] yCoarse = loadGrayMapPng(getCoarseCacheFile(ctx));
        if (yFine == null || yCoarse == null) return null;

        float[] yBlend = new float[W * H];
        for (int i = 0; i < W * H; i++) {
            yBlend[i] = Math.min(1f, 0.62f * yFine[i] + 0.48f * yCoarse[i]);
        }

        float[] protMask = buildUdcBorderMask();
        float[][] alphas = new float[][]{
                cleanAndCalibrate(yFine, protMask, targetRatio, 26, 0.72f),          // 0: 精细
                cleanAndCalibrate(yBlend, protMask, targetRatio, 28, 0.72f),         // 1: 均衡
                cleanAndCalibrate(yCoarse, protMask, targetRatio * 1.04f, 30, 0.74f),// 2: 手绘
                cleanAndCalibrate(yFine, protMask, targetRatio * 0.84f, 32, 0.68f)   // 3: 轻描
        };

        int[] wpPx = null;
        if (srcWpOrNull != null) {
            Bitmap wp = (srcWpOrNull.getWidth() == W && srcWpOrNull.getHeight() == H)
                    ? srcWpOrNull : Bitmap.createScaledBitmap(srcWpOrNull, W, H, true);
            wpPx = new int[W * H];
            wp.getPixels(wpPx, 0, W, 0, 0, W, H);
        }

        SparseStrokeCache cache = new SparseStrokeCache(targetRatio);
        float[] hsv = new float[3];
        int[][] offs = new int[][]{{0, 0}, {-4, 0}, {4, 0}, {0, -4}, {0, 4}, {-5, -5}, {5, -5}, {-5, 5}, {5, 5}};

        for (int v = 0; v < 4; v++) {
            float[] a = alphas[v];
            int cnt = 0;
            for (int i = 0; i < W * H; i++) {
                float av = a[i] * protMask[i];
                if (av > 0.045f && protMask[i] > 0.02f) cnt++;
            }
            int[] idxs = new int[cnt];
            byte[] vals = new byte[cnt];
            int[] pCols = new int[cnt];
            int ptr = 0;
            for (int i = 0; i < W * H; i++) {
                float av = a[i] * protMask[i];
                if (av <= 0.045f || protMask[i] <= 0.02f) continue;
                idxs[ptr] = i;
                vals[ptr] = (byte) Math.max(1, Math.min(255, Math.round(av * 255f)));
                if (wpPx != null) {
                    int x = i % W;
                    int y = i / W;
                    int bestC = wpPx[i];
                    float bestSc = -1f;
                    for (int[] o : offs) {
                        int nx = Math.max(0, Math.min(W - 1, x + o[0]));
                        int ny = Math.max(0, Math.min(H - 1, y + o[1]));
                        int c = wpPx[ny * W + nx];
                        int r = (c >> 16) & 0xff, g = (c >> 8) & 0xff, b = c & 0xff;
                        int mx = Math.max(r, Math.max(g, b)), mn = Math.min(r, Math.min(g, b));
                        float vf = mx / 255f;
                        float sf = mx > 0 ? (mx - mn) / (float) mx : 0f;
                        float sc = vf * (0.60f + 0.65f * sf);
                        if (sc > bestSc) {
                            bestSc = sc;
                            bestC = c;
                        }
                    }
                    Color.colorToHSV(bestC, hsv);
                    hsv[1] = Math.max(0.16f, Math.min(0.60f, hsv[1] * 1.15f + 0.08f));
                    hsv[2] = Math.max(0.84f, Math.min(1.0f, 0.80f + 0.20f * hsv[2]));
                    pCols[ptr] = Color.HSVToColor(hsv) & 0x00ffffff;
                } else {
                    pCols[ptr] = 0x00F2DCE4;
                }
                ptr++;
            }
            cache.litIndices[v] = idxs;
            cache.litAlphas[v] = vals;
            cache.origPastelRgb[v] = pCols;
        }
        return cache;
    }

    private static final ThreadLocal<int[]> PREVIEW_SCRATCH = ThreadLocal.withInitial(() -> new int[W * H]);

    /**
     * Stage 2B (LIVE ZERO-GC 60FPS PREVIEW): Recolor any variant (0..3) into a reusable ARGB_8888 Bitmap (~3-4ms!).
     */
    public static BuildResult renderInstantPreview(SparseStrokeCache cache, ColorParams cp, int variantIdx, Bitmap reuseBmp) {
        long t0 = System.currentTimeMillis();
        int v = ((variantIdx % 4) + 4) % 4;
        Bitmap outBmp = (reuseBmp != null && reuseBmp.isMutable() && reuseBmp.getWidth() == W && reuseBmp.getHeight() == H)
                ? reuseBmp : Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);

        int[] argb = PREVIEW_SCRATCH.get();
        java.util.Arrays.fill(argb, 0xff000000);

        float[] phaseShifts = {0.00f, -0.04f, 0.04f, -0.07f};
        float[] peaks = {198f, 198f, 194f, 202f};
        int[] idxs = cache.litIndices[v];
        byte[] alphas = cache.litAlphas[v];
        int[] origCols = cache.origPastelRgb[v];
        float[] tmpRgb = new float[3];
        float[] hsvTmp = new float[3];
        final float peak = peaks[v];
        final float ph = phaseShifts[v];

        int litCnt = 0;
        double lumaSum = 0.0;
        for (int k = 0; k < idxs.length; k++) {
            int idx = idxs[k];
            float av = (alphas[k] & 0xff) / 255f;
            int x = idx % W;
            int y = idx / W;
            evalStyleColor(x, y, ph, cp, origCols[k], tmpRgb, hsvTmp);
            int r = Math.min(255, Math.round(av * tmpRgb[0] * peak));
            int g = Math.min(255, Math.round(av * tmpRgb[1] * peak));
            int b = Math.min(255, Math.round(av * tmpRgb[2] * peak));
            if (Math.max(r, Math.max(g, b)) >= 12) {
                argb[idx] = 0xff000000 | (r << 16) | (g << 8) | b;
                litCnt++;
                lumaSum += (0.2126 * r + 0.7152 * g + 0.0722 * b) / 255.0;
            }
        }
        outBmp.setPixels(argb, 0, W, 0, 0, W, H);
        float litPct = (litCnt * 100f) / (float) (W * H);
        float lumaPct = (float) ((lumaSum * 100.0) / (double) (W * H));
        int clkColor = computeClockPreviewColor(cp);
        return new BuildResult(outBmp, litPct, lumaPct, clkColor, System.currentTimeMillis() - t0);
    }

    /**
     * Stage 2C (FAST DEPLOY, ~260ms, NO ONNX!): Export all 4 variants so switching manual variant or auto-rotate is instant!
     */
    public static BuildResult exportAllVariantsFromCache(SparseStrokeCache cache, ColorParams cp, int previewVarIdx, File stageDir) throws Exception {
        long t0 = System.currentTimeMillis();
        if (!stageDir.exists()) stageDir.mkdirs();
        int pv = ((previewVarIdx % 4) + 4) % 4;

        final int gw = 16, gh = 36;
        final float cellPixels = (W * H) / (float) (gw * gh);
        StringBuilder tileJson = new StringBuilder();
        tileJson.append("{\"grid_w\":16,\"grid_h\":36,\"variants\":{");

        float[] phaseShifts = {0.00f, -0.04f, 0.04f, -0.07f};
        float[] peaks = {198f, 198f, 194f, 202f};
        float[] tmpRgb = new float[3];
        float[] hsvTmp = new float[3];

        Bitmap previewBmp = null;
        float mainLitPct = 0f;
        float mainLumaPct = 0f;

        for (int v = 0; v < 4; v++) {
            int[] outArgb = new int[W * H]; // 0x00000000 transparent black
            int[] prevArgb = (v == pv) ? new int[W * H] : null;
            if (prevArgb != null) java.util.Arrays.fill(prevArgb, 0xff000000);

            int[] idxs = cache.litIndices[v];
            byte[] alphas = cache.litAlphas[v];
            int[] origCols = cache.origPastelRgb[v];
            float peak = peaks[v];
            float ph = phaseShifts[v];

            float[][][] tileSum = new float[gh][gw][3];
            int litCnt = 0;
            double lumaSum = 0.0;

            for (int k = 0; k < idxs.length; k++) {
                int idx = idxs[k];
                float av = (alphas[k] & 0xff) / 255f;
                int x = idx % W;
                int y = idx / W;
                evalStyleColor(x, y, ph, cp, origCols[k], tmpRgb, hsvTmp);
                int r = Math.min(255, Math.round(av * tmpRgb[0] * peak));
                int g = Math.min(255, Math.round(av * tmpRgb[1] * peak));
                int b = Math.min(255, Math.round(av * tmpRgb[2] * peak));
                if (Math.max(r, Math.max(g, b)) >= 12) {
                    int px = 0xff000000 | (r << 16) | (g << 8) | b;
                    outArgb[idx] = px;
                    if (prevArgb != null) prevArgb[idx] = px;
                    litCnt++;
                    lumaSum += (0.2126 * r + 0.7152 * g + 0.0722 * b) / 255.0;
                    int gx = Math.min(gw - 1, (x * gw) / W);
                    int gy = Math.min(gh - 1, (y * gh) / H);
                    tileSum[gy][gx][0] += r;
                    tileSum[gy][gx][1] += g;
                    tileSum[gy][gx][2] += b;
                }
            }

            Bitmap vBmp = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
            vBmp.setPixels(outArgb, 0, W, 0, 0, W, H);
            try (FileOutputStream fos = new FileOutputStream(new File(stageDir, "variant_" + v + ".png"))) {
                vBmp.compress(Bitmap.CompressFormat.PNG, 100, fos);
                fos.flush();
            }
            vBmp.recycle();

            if (v == pv && prevArgb != null) {
                previewBmp = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
                previewBmp.setPixels(prevArgb, 0, W, 0, 0, W, H);
                mainLitPct = (litCnt * 100f) / (float) (W * H);
                mainLumaPct = (float) ((lumaSum * 100.0) / (double) (W * H));
            }

            if (v > 0) tileJson.append(',');
            tileJson.append("\"variant_").append(v).append("\":[");
            for (int gy = 0; gy < gh; gy++) {
                if (gy > 0) tileJson.append(',');
                tileJson.append('[');
                for (int gx = 0; gx < gw; gx++) {
                    if (gx > 0) tileJson.append(',');
                    tileJson.append(String.format(Locale.US, "[%.2f,%.2f,%.2f]",
                            tileSum[gy][gx][0] / cellPixels,
                            tileSum[gy][gx][1] / cellPixels,
                            tileSum[gy][gx][2] / cellPixels));
                }
                tileJson.append(']');
            }
            tileJson.append(']');
        }
        tileJson.append("}}");

        try (FileOutputStream fos = new FileOutputStream(new File(stageDir, "variant_tile_rgb.json"))) {
            fos.write(tileJson.toString().getBytes(StandardCharsets.UTF_8));
        }
        try (FileOutputStream fos = new FileOutputStream(new File(stageDir, "palette.json"))) {
            fos.write(buildHarmonizedPaletteJson(cp).getBytes(StandardCharsets.UTF_8));
        }

        return new BuildResult(previewBmp, mainLitPct, mainLumaPct, computeClockPreviewColor(cp), System.currentTimeMillis() - t0);
    }

    /**
     * Exports a 1:1 1116x2480 Rec.709 monochrome grayscale JPEG (wallpaper_gray.jpg) so waking from AOD
     * blends (Y,Y,Y) -> live Full-Color Lockscreen (R,G,B) with true 0% -> 100% saturation bloom at 120fps!
     */
    public static void exportGrayscaleWallpaperJpg(Bitmap srcWp, File dstJpg) {
        if (srcWp == null || srcWp.isRecycled() || dstJpg == null) return;
        try {
            Bitmap wp = (srcWp.getWidth() == W && srcWp.getHeight() == H)
                    ? srcWp : Bitmap.createScaledBitmap(srcWp, W, H, true);
            int[] px = new int[W * H];
            wp.getPixels(px, 0, W, 0, 0, W, H);
            if (wp != srcWp) wp.recycle();
            for (int i = 0; i < px.length; i++) {
                int c = px[i];
                int r = (c >> 16) & 0xff;
                int g = (c >> 8) & 0xff;
                int b = c & 0xff;
                // Slight natural contrast curve on Rec.709 luminance so monochrome shadows match OLED line-art
                int y = (218 * r + 732 * g + 74 * b) >> 10;
                y = Math.max(0, Math.min(255, (int) (Math.pow(y / 255.0, 1.06) * 250.0)));
                px[i] = 0xff000000 | (y << 16) | (y << 8) | y;
            }
            Bitmap grayBmp = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
            grayBmp.setPixels(px, 0, W, 0, 0, W, H);
            try (FileOutputStream fos = new FileOutputStream(dstJpg)) {
                grayBmp.compress(Bitmap.CompressFormat.JPEG, 90, fos);
                fos.flush();
            }
            grayBmp.recycle();
        } catch (Throwable ignored) {}
    }

    private static void evalStyleColor(int x, int y, float phase, ColorParams cp, int origRgb24, float[] outRgb, float[] hsvTmp) {
        if (cp.styleMode == STYLE_ORIG_PASTEL) {
            outRgb[0] = ((origRgb24 >> 16) & 0xff) / 255f;
            outRgb[1] = ((origRgb24 >> 8) & 0xff) / 255f;
            outRgb[2] = (origRgb24 & 0xff) / 255f;
            return;
        }

        float fx = x / (float) (W - 1);
        float fy = y / (float) (H - 1);

        if (cp.styleMode == STYLE_CUSTOM) {
            if (!cp.customDualGrad) {
                hsvTmp[0] = ((cp.hueA % 360f) + 360f) % 360f;
                hsvTmp[1] = cp.saturation;
                hsvTmp[2] = 1.0f;
                int c = Color.HSVToColor(hsvTmp);
                outRgb[0] = ((c >> 16) & 0xff) / 255f;
                outRgb[1] = ((c >> 8) & 0xff) / 255f;
                outRgb[2] = (c & 0xff) / 255f;
                return;
            }
            float t;
            if (cp.gradDir == GRAD_VERTICAL) {
                t = fy + phase * 0.6f;
            } else if (cp.gradDir == GRAD_HORIZONTAL) {
                t = fx + phase * 0.6f;
            } else {
                t = 0.56f * fy + 0.44f * fx + 0.05f * (float) Math.sin(fy * Math.PI * 2.0 - fx * 1.6) + phase * 0.6f;
            }
            t = Math.max(0f, Math.min(1f, t));
            hsvTmp[0] = ((cp.hueA % 360f) + 360f) % 360f;
            hsvTmp[1] = cp.saturation;
            hsvTmp[2] = 1.0f;
            int cA = Color.HSVToColor(hsvTmp);

            hsvTmp[0] = ((cp.hueB % 360f) + 360f) % 360f;
            int cB = Color.HSVToColor(hsvTmp);

            outRgb[0] = (((cA >> 16) & 0xff) * (1f - t) + ((cB >> 16) & 0xff) * t) / 255f;
            outRgb[1] = (((cA >> 8) & 0xff) * (1f - t) + ((cB >> 8) & 0xff) * t) / 255f;
            outRgb[2] = (((cA & 0xff) * (1f - t) + (cB & 0xff) * t)) / 255f;
            return;
        }

        float t = 0.56f * fy + 0.44f * fx + 0.055f * (float) Math.sin(fy * Math.PI * 2.2 - fx * 1.8) + phase;
        t = Math.max(0f, Math.min(1f, t));

        float[][] stops;
        switch (cp.styleMode) {
            case STYLE_CYBER_NEON:
                stops = new float[][]{
                        {0.24f, 0.96f, 1.00f}, // Electric cyan
                        {0.46f, 0.68f, 1.00f}, // Neon blue
                        {0.73f, 0.42f, 1.00f}, // Cyber violet
                        {1.00f, 0.32f, 0.66f}, // Hot magenta-rose
                        {1.00f, 0.55f, 0.45f}  // Coral flare
                };
                break;
            case STYLE_SUNSET_GOLD:
                stops = new float[][]{
                        {1.00f, 0.88f, 0.54f}, // Sunlit gold
                        {1.00f, 0.71f, 0.46f}, // Amber apricot
                        {1.00f, 0.54f, 0.48f}, // Sunset coral
                        {0.88f, 0.48f, 0.72f}, // Dusk rose-plum
                        {0.68f, 0.54f, 0.88f}  // Twilight violet
                };
                break;
            case STYLE_AURORA_MINT:
                stops = new float[][]{
                        {0.58f, 0.98f, 0.82f}, // Aurora mint
                        {0.46f, 0.91f, 0.94f}, // Glacier aqua
                        {0.45f, 0.80f, 1.00f}, // Sky cyan
                        {0.58f, 0.66f, 1.00f}, // Starry periwinkle
                        {0.76f, 0.64f, 0.98f}  // Polar lilac
                };
                break;
            case STYLE_SAKURA_MIST:
                stops = new float[][]{
                        {1.00f, 0.93f, 0.95f}, // First-snow blush
                        {1.00f, 0.76f, 0.86f}, // Petal pink
                        {1.00f, 0.64f, 0.78f}, // Sakura rose
                        {0.90f, 0.68f, 0.96f}, // Soft wisteria
                        {0.80f, 0.76f, 0.98f}  // Mist lavender
                };
                break;
            case STYLE_CHAMPAGNE:
                // Pure Achromatic Monochrome Silver-White Sketch (0% color saturation -> ideal for Monochrome -> Color Lockscreen bloom!)
                stops = new float[][]{
                        {0.99f, 0.99f, 1.00f},
                        {0.94f, 0.95f, 0.97f},
                        {0.89f, 0.90f, 0.93f},
                        {0.84f, 0.86f, 0.89f},
                        {0.80f, 0.82f, 0.86f}
                };
                break;
            case STYLE_ONELASTKISS:
            default:
                stops = new float[][]{
                        {1.00f, 0.74f, 0.56f}, // Peach-apricot
                        {1.00f, 0.62f, 0.74f}, // Sakura rose
                        {0.83f, 0.67f, 0.98f}, // Dreamy lilac
                        {0.56f, 0.80f, 1.00f}, // Pastel sky-blue
                        {0.64f, 0.91f, 0.94f}  // Icy aqua
                };
                break;
        }
        final float[] st = {0.00f, 0.25f, 0.50f, 0.75f, 1.00f};
        int seg = 0;
        while (seg < 3 && t > st[seg + 1]) seg++;
        float u = (t - st[seg]) / (st[seg + 1] - st[seg]);
        outRgb[0] = stops[seg][0] + (stops[seg + 1][0] - stops[seg][0]) * u;
        outRgb[1] = stops[seg][1] + (stops[seg + 1][1] - stops[seg][1]) * u;
        outRgb[2] = stops[seg][2] + (stops[seg + 1][2] - stops[seg][2]) * u;
    }

    public static int computeClockPreviewColor(ColorParams cp) {
        float[] top = new float[3];
        evalStyleColor(W / 2, 180, 0f, cp, 0x00F2DCE4, top, new float[3]);
        // Soften clock tint slightly toward readable warm pearl-white (55% white + 45% style tint)
        int r = Math.min(255, Math.round((0.55f + 0.45f * top[0]) * 244f));
        int g = Math.min(255, Math.round((0.55f + 0.45f * top[1]) * 244f));
        int b = Math.min(255, Math.round((0.55f + 0.45f * top[2]) * 244f));
        return 0xff000000 | (r << 16) | (g << 8) | b;
    }

    public static int[][] computeHarmonizedClockPalette(ColorParams cp) {
        float[] cTop = new float[3], cMid = new float[3], cBot = new float[3];
        float[] hsv = new float[3];
        evalStyleColor(W / 2, 120, 0f, cp, 0x00F4E8EC, cTop, hsv);
        evalStyleColor(W / 2, H / 2, 0f, cp, 0x00ECE0E6, cMid, hsv);
        evalStyleColor(W / 2, H - 200, 0f, cp, 0x00DCE4F0, cBot, hsv);

        int[] t = mixWhite(cTop, 0.52f, 245f);
        int[] m = mixWhite(cMid, 0.46f, 238f);
        int[] b = mixWhite(cBot, 0.42f, 228f);
        int[] sub = mixWhite(cMid, 0.65f, 186f);
        int[] acc = mixWhite(cMid, 0.18f, 238f);
        return new int[][]{t, m, b, sub, acc};
    }

    private static String buildHarmonizedPaletteJson(ColorParams cp) {
        int[][] p = computeHarmonizedClockPalette(cp);
        int[] t = p[0], m = p[1], b = p[2], sub = p[3], acc = p[4];

        return String.format(Locale.US,
                "{\"clock_gradient_top\":[%d,%d,%d],\"clock_gradient_mid\":[%d,%d,%d],\"clock_gradient_bot\":[%d,%d,%d],\"subtext_rgb\":[%d,%d,%d],\"accent_rgb\":[%d,%d,%d]}",
                t[0], t[1], t[2], m[0], m[1], m[2], b[0], b[1], b[2], sub[0], sub[1], sub[2], acc[0], acc[1], acc[2]);
    }

    private static int[] mixWhite(float[] rgb, float whiteWeight, float scale) {
        return new int[]{
                Math.min(255, Math.round((whiteWeight + (1f - whiteWeight) * rgb[0]) * scale)),
                Math.min(255, Math.round((whiteWeight + (1f - whiteWeight) * rgb[1]) * scale)),
                Math.min(255, Math.round((whiteWeight + (1f - whiteWeight) * rgb[2]) * scale))
        };
    }

    private static float[] runSingleModel(OrtEnvironment env, File modelFile, float[] inputNchw) throws Exception {
        try (OrtSession.SessionOptions opts = new OrtSession.SessionOptions()) {
            opts.setIntraOpNumThreads(4);
            opts.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT);
            try (OrtSession sess = env.createSession(modelFile.getAbsolutePath(), opts);
                 OnnxTensor tensor = OnnxTensor.createTensor(env, FloatBuffer.wrap(inputNchw), new long[]{1, 3, RUN_H, RUN_W})) {
                String inName = sess.getInputNames().iterator().next();
                try (OrtSession.Result res = sess.run(Collections.singletonMap(inName, tensor))) {
                    OnnxTensor outTensor = (OnnxTensor) res.get(0);
                    FloatBuffer fb = outTensor.getFloatBuffer();
                    int total = RUN_W * RUN_H;
                    float[] raw = new float[total];
                    fb.get(raw, 0, total);

                    float minV = Float.MAX_VALUE, maxV = -Float.MAX_VALUE;
                    double sum = 0.0;
                    for (int i = 0; i < total; i++) {
                        float v = raw[i];
                        if (v < minV) minV = v;
                        if (v > maxV) maxV = v;
                        sum += v;
                    }
                    float span = Math.max(1e-5f, maxV - minV);
                    boolean invert = ((sum / total) - minV) / span > 0.5;
                    for (int i = 0; i < total; i++) {
                        float v = (raw[i] - minV) / span;
                        raw[i] = invert ? (1.0f - v) : v;
                    }
                    return upscaleBilinear(raw, RUN_W, RUN_H, W, H);
                }
            }
        }
    }

    private static float[] upscaleBilinear(float[] src, int sw, int sh, int dw, int dh) {
        float[] dst = new float[dw * dh];
        float xRatio = (float) (sw - 1) / (float) Math.max(1, dw - 1);
        float yRatio = (float) (sh - 1) / (float) Math.max(1, dh - 1);
        for (int y = 0; y < dh; y++) {
            float fy = y * yRatio;
            int y0 = (int) fy;
            int y1 = Math.min(sh - 1, y0 + 1);
            float wy = fy - y0;
            int row0 = y0 * sw, row1 = y1 * sw, dRow = y * dw;
            for (int x = 0; x < dw; x++) {
                float fx = x * xRatio;
                int x0 = (int) fx;
                int x1 = Math.min(sw - 1, x0 + 1);
                float wx = fx - x0;
                float top = src[row0 + x0] + (src[row0 + x1] - src[row0 + x0]) * wx;
                float bot = src[row1 + x0] + (src[row1 + x1] - src[row1 + x0]) * wx;
                dst[dRow + x] = top + (bot - top) * wy;
            }
        }
        return dst;
    }

    private static float[] buildUdcBorderMask() {
        float[] m = new float[W * H];
        final float x0 = 510f, y0 = 0f, x1 = 606f, y1 = 94f;
        for (int y = 0; y < H; y++) {
            int row = y * W;
            float dy = Math.max(0f, Math.max(y0 - y, y - y1));
            for (int x = 0; x < W; x++) {
                float dx = Math.max(0f, Math.max(x0 - x, x - x1));
                float udc = Math.min(1f, (float) Math.hypot(dx, dy) / 10f);
                int bDist = Math.min(Math.min(x, W - 1 - x), Math.min(y, H - 1 - y));
                float brd = Math.max(0f, Math.min(1f, (bDist - 6f) / 10f));
                m[row + x] = udc * brd;
            }
        }
        return m;
    }

    private static float[] cleanAndCalibrate(float[] rawY, float[] protMask, float targetRatio, int minComp, float gamma) {
        final int N = W * H;
        float[] y = new float[N];
        int[] hist = new int[512];
        int posCount = 0;
        for (int i = 0; i < N; i++) {
            float v = rawY[i] * protMask[i];
            y[i] = v;
            if (v > 0.04f) {
                hist[Math.min(511, (int) (v * 511f))]++;
                posCount++;
            }
        }
        if (posCount < 500) return new float[N];

        int wantPixels = Math.round(N * targetRatio * 1.05f);
        int acc = 0, thrBin = 64;
        for (int b = 511; b >= 0; b--) {
            acc += hist[b];
            if (acc >= wantPixels) {
                thrBin = b;
                break;
            }
        }
        float thr = Math.max(0.05f, thrBin / 511f);
        float strongThr = thr * 1.28f;

        byte[] state = new byte[N];
        for (int i = 0; i < N; i++) {
            if (y[i] >= strongThr) state[i] = 2;
            else if (y[i] >= thr) state[i] = 1;
        }

        int[] queue = new int[N];
        boolean[] keep = new boolean[N];
        for (int i = 0; i < N; i++) {
            if (state[i] != 2) continue;
            int head = 0, tail = 0;
            queue[tail++] = i;
            state[i] = 3;
            while (head < tail) {
                int cur = queue[head++];
                int cx = cur % W, cy = cur / W;
                for (int dy = -1; dy <= 1; dy++) {
                    int ny = cy + dy;
                    if (ny < 0 || ny >= H) continue;
                    int nRow = ny * W;
                    for (int dx = -1; dx <= 1; dx++) {
                        if (dx == 0 && dy == 0) continue;
                        int nx = cx + dx;
                        if (nx < 0 || nx >= W) continue;
                        int ni = nRow + nx;
                        if (state[ni] == 1 || state[ni] == 2) {
                            state[ni] = 3;
                            queue[tail++] = ni;
                        }
                    }
                }
            }
            if (tail >= minComp) {
                for (int k = 0; k < tail; k++) keep[queue[k]] = true;
            }
        }

        int[] kHist = new int[256];
        int kCnt = 0;
        for (int i = 0; i < N; i++) {
            if (keep[i]) {
                kHist[Math.min(255, (int) (y[i] * 255f))]++;
                kCnt++;
            }
        }
        int p92Target = Math.max(1, (int) (kCnt * 0.08f));
        int kAcc = 0, hiBin = 200;
        for (int b = 255; b >= 1; b--) {
            kAcc += kHist[b];
            if (kAcc >= p92Target) {
                hiBin = b;
                break;
            }
        }
        float tHi = Math.max(thr + 0.05f, hiBin / 255f);
        float baseLo = thr * 0.72f;
        float denom = Math.max(1e-4f, tHi - baseLo);

        float[] out = new float[N];
        for (int cy = 1; cy < H - 1; cy++) {
            int rPrev = (cy - 1) * W, rCur = cy * W, rNext = (cy + 1) * W;
            for (int cx = 1; cx < W - 1; cx++) {
                int hits = 0;
                if (keep[rPrev + cx - 1]) hits++;
                if (keep[rPrev + cx]) hits += 2;
                if (keep[rPrev + cx + 1]) hits++;
                if (keep[rCur + cx - 1]) hits += 2;
                if (keep[rCur + cx]) hits += 4;
                if (keep[rCur + cx + 1]) hits += 2;
                if (keep[rNext + cx - 1]) hits++;
                if (keep[rNext + cx]) hits += 2;
                if (keep[rNext + cx + 1]) hits++;
                if (hits < 3) continue;
                float kSoft = Math.min(1f, (hits / 16f) * 1.35f);
                int idx = rCur + cx;
                float ns = Math.max(0f, Math.min(1f, (y[idx] - baseLo) / denom));
                out[idx] = (float) Math.pow(ns, gamma) * kSoft;
            }
        }
        return out;
    }
}
