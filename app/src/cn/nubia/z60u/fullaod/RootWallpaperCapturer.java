package cn.nubia.z60u.fullaod;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.os.IBinder;

import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Method;

public class RootWallpaperCapturer {
    private static final int TARGET_W = 1116;
    private static final int TARGET_H = 2480;

    public static String captureToFile(String outPath) throws Exception {
        String liveComponent = detectLiveWallpaperComponent();
        Bitmap captured = null;
        String sourceTag = "";

        Bitmap liveBmp = tryScreenshotWallpaperSurface();
        if (isValidNonBlack(liveBmp)) {
            captured = centerCropToTarget(liveBmp, TARGET_W, TARGET_H);
            sourceTag = (liveComponent != null && !liveComponent.isEmpty())
                    ? ("动态壁纸 · " + simplifyComponent(liveComponent))
                    : "动态壁纸层 (SurfaceFlinger)";
        }

        if (captured == null) {
            String[] fallbacks = new String[]{
                    "/data/system/users/0/wallpaper_lock_orig",
                    "/data/system/users/0/wallpaper_lock",
                    "/data/system/users/0/wallpaper_orig",
                    "/data/system/users/0/wallpaper"
            };
            for (String path : fallbacks) {
                File f = new File(path);
                if (f.exists() && f.length() > 1024) {
                    Bitmap bmp = BitmapFactory.decodeFile(path);
                    if (isValidNonBlack(bmp)) {
                        captured = centerCropToTarget(bmp, TARGET_W, TARGET_H);
                        sourceTag = "静态壁纸 · " + f.getName();
                        break;
                    }
                }
            }
        }

        if (captured == null) {
            throw new RuntimeException("未能捕获动态或静态壁纸");
        }

        File outFile = new File(outPath);
        File parent = outFile.getParentFile();
        if (parent != null && !parent.exists()) parent.mkdirs();
        try (FileOutputStream fos = new FileOutputStream(outFile)) {
            captured.compress(Bitmap.CompressFormat.PNG, 100, fos);
            fos.flush();
        }
        outFile.setReadable(true, false);
        return sourceTag;
    }

    private static String simplifyComponent(String raw) {
        if (raw.contains("wallpaperengine")) return "Wallpaper Engine";
        int slash = raw.indexOf('/');
        if (slash > 0) {
            int brace = raw.indexOf('{');
            return raw.substring(brace >= 0 ? brace + 1 : 0, slash);
        }
        return raw;
    }

    public static void main(String[] args) {
        if (args.length < 1) {
            System.err.println("Usage: RootWallpaperCapturer <out_png_path>");
            System.exit(2);
        }
        try {
            String tag = captureToFile(args[0]);
            System.out.println("OK:" + tag);
            System.exit(0);
        } catch (Throwable t) {
            System.err.println("ERR:" + t.getMessage());
            System.exit(1);
        }
    }

    private static String detectLiveWallpaperComponent() {
        try {
            Class<?> smCls = Class.forName("android.os.ServiceManager");
            Method getService = smCls.getMethod("getService", String.class);
            IBinder binder = (IBinder) getService.invoke(null, "wallpaper");
            if (binder == null) return null;
            Class<?> stubCls = Class.forName("android.app.IWallpaperManager$Stub");
            Object iwm = stubCls.getMethod("asInterface", IBinder.class).invoke(null, binder);
            Object info = null;
            for (Method m : iwm.getClass().getMethods()) {
                if ("getWallpaperInfo".equals(m.getName())) {
                    Class<?>[] pts = m.getParameterTypes();
                    if (pts.length == 1 && pts[0] == int.class) {
                        info = m.invoke(iwm, 0);
                        break;
                    } else if (pts.length == 0) {
                        info = m.invoke(iwm);
                        break;
                    }
                }
            }
            if (info != null) {
                Method getComp = info.getClass().getMethod("getComponent");
                Object comp = getComp.invoke(info);
                return comp != null ? comp.toString() : info.toString();
            }
        } catch (Throwable ignored) {}
        return null;
    }

    private static Bitmap tryScreenshotWallpaperSurface() {
        try {
            Class<?> smCls = Class.forName("android.os.ServiceManager");
            Method getService = smCls.getMethod("getService", String.class);
            IBinder binder = (IBinder) getService.invoke(null, "window");
            if (binder == null) return null;
            Class<?> stubCls = Class.forName("android.view.IWindowManager$Stub");
            Object wms = stubCls.getMethod("asInterface", IBinder.class).invoke(null, binder);
            Method shot = wms.getClass().getMethod("screenshotWallpaper");
            Bitmap raw = (Bitmap) shot.invoke(wms);
            if (raw == null) return null;
            return raw.copy(Bitmap.Config.ARGB_8888, false);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static boolean isValidNonBlack(Bitmap bmp) {
        if (bmp == null || bmp.getWidth() < 64 || bmp.getHeight() < 64) return false;
        Bitmap sw = bmp.getConfig() == Bitmap.Config.HARDWARE
                ? bmp.copy(Bitmap.Config.ARGB_8888, false)
                : bmp;
        if (sw == null) return false;
        int w = sw.getWidth();
        int h = sw.getHeight();
        int maxCh = 0;
        for (int gy = 1; gy <= 8; gy++) {
            int y = (h * gy) / 9;
            for (int gx = 1; gx <= 8; gx++) {
                int x = (w * gx) / 9;
                int c = sw.getPixel(x, y);
                int r = (c >> 16) & 0xff;
                int g = (c >> 8) & 0xff;
                int b = c & 0xff;
                if (r > maxCh) maxCh = r;
                if (g > maxCh) maxCh = g;
                if (b > maxCh) maxCh = b;
            }
        }
        return maxCh > 10;
    }

    private static Bitmap centerCropToTarget(Bitmap src, int tw, int th) {
        Bitmap sw = src.getConfig() == Bitmap.Config.HARDWARE
                ? src.copy(Bitmap.Config.ARGB_8888, false)
                : src;
        int w = sw.getWidth();
        int h = sw.getHeight();
        if (w == tw && h == th) return sw;

        float scale = Math.max((float) tw / (float) w, (float) th / (float) h);
        int nw = Math.round(w * scale);
        int nh = Math.round(h * scale);
        Bitmap scaled = Bitmap.createScaledBitmap(sw, nw, nh, true);
        int x0 = Math.max(0, (nw - tw) / 2);
        int y0 = Math.max(0, (nh - th) / 2);
        Bitmap out = Bitmap.createBitmap(tw, th, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(out);
        Paint p = new Paint(Paint.FILTER_BITMAP_FLAG);
        canvas.drawBitmap(scaled, new Rect(x0, y0, x0 + tw, y0 + th), new Rect(0, 0, tw, th), p);
        return out;
    }
}
