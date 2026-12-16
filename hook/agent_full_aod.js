import Java from "frida-java-bridge";

const BASE_DIR = "/data/theme/diyaod/z60u_full_aod";
const TAG_WP = "z60u_full_aod_wp";
const TAG_WP_CROSS = "z60u_full_aod_wp_cross";
const TAG_DIM = "z60u_full_aod_aging_dim";
const TAG_CLOCK = "z60u_full_aod_clock";
const TAG_CLOCK_CROSS = "z60u_full_aod_clock_cross";

const SCREEN_W = 1116;
const SCREEN_H = 2480;
const CLOCK_H = 340;

const DEFAULT_CONFIG = {
    enabled: true,
    hide_stock_media: true,
    custom_editorial_clock: true,
    clock_font: "/system/fonts/HYZhengYuan-Light.ttf",
    clock_size_px: 184,
    clock_top_y: 98,
    entry_anim_enabled: true,
    entry_anim_ms: 240,
    exit_anim_enabled: true,
    exit_anim_ms: 580,
    variant_auto_rotate: false,
    start_variant: 1,
    variant_count: 4,
    variant_rotate_mins: 5,
    pixel_shift_max_x: 10,
    pixel_shift_max_y: 12,
    aod_bl_alpha_map: { "0": 1.0, "1": 0.72, "2": 0.48 },
    clock_bl_alpha_map: { "0": 0.94, "1": 0.86, "2": 0.78 },
    max_temp_tenth_c: 380,
    min_battery_pct: 20,
    idle_fallback_mins: 60,
    sleep_hours_enabled: true,
    sleep_start_hour: 1,
    sleep_end_hour: 7,
    aging_proxy_enabled: true,
    aging_max_dim_factor: 0.62
};

const DEFAULT_PALETTE = {
    clock_gradient_top: [242, 236, 232],
    clock_gradient_mid: [232, 222, 218],
    clock_gradient_bot: [216, 202, 198],
    subtext_rgb: [172, 164, 168],
    accent_rgb: [224, 186, 152]
};

let config = Object.assign({}, DEFAULT_CONFIG);
let palette = Object.assign({}, DEFAULT_PALETTE);
let tileData = null;
let agingState = null;
let agingFilePath = null;

let wpViewRef = null;
let wpCrossViewRef = null;
let dimViewRef = null;
let clockViewRef = null;
let clockCrossViewRef = null;
let notifViewRef = null;
let wpBitmap = null;
let cachedWpBitmap = null;
let cachedWpKey = "";
let activeBloomWpBmp = null;
let activeCrossWpBmp = null;
let dimBitmap = null;
let clockBitmap = null;
let crossCleanupSeq = 0;
let cachedClockTf = null;
let cachedClockFontName = "";
let cachedSubTf = null;

let currentBlLevel = 0;
let currentLux = -1;
let bypassBlHook = false;
let blRampSeq = 0;
const HW_GAMMA_WEIGHT = [0.26, 0.64, 1.00];
let tickCount = 0;
let sessionMins = 0;
let currentVariant = 0;
let lastShiftX = 0;
let lastShiftY = 0;
let sparseActive = false;
let entryAnimPlayed = false;

function argb(a, r, g, b) {
    return (((a & 0xff) << 24) | ((r & 0xff) << 16) | ((g & 0xff) << 8) | (b & 0xff)) | 0;
}

// CRITICAL: ImageView defines deprecated setAlpha(int) (0..255) which shadows View.setAlpha(float) (0..1) in Frida!
// Always cast to android.view.View before calling setAlpha(float)!
function setViewAlpha(v, alphaFloat) {
    if (!v) return;
    const View = Java.use("android.view.View");
    Java.cast(v, View).setAlpha(alphaFloat);
}

function getAgingPath(ctx) {
    if (agingFilePath) return agingFilePath;
    if (ctx) {
        try {
            const fdir = ctx.getFilesDir();
            if (fdir) {
                agingFilePath = fdir.getAbsolutePath() + "/z60u_aging_proxy.json";
                return agingFilePath;
            }
        } catch (_) {}
    }
    return null;
}

function readTextFile(path) {
    if (!path) return null;
    try {
        const JFile = Java.use("java.io.File");
        const f = JFile.$new(path);
        if (!f.exists() || !f.canRead()) return null;
        const Fis = Java.use("java.io.FileInputStream");
        const Isr = Java.use("java.io.InputStreamReader");
        const Br = Java.use("java.io.BufferedReader");
        const br = Br.$new(Isr.$new(Fis.$new(f), "UTF-8"));
        const sb = [];
        let line;
        while ((line = br.readLine()) !== null) sb.push(line);
        br.close();
        return sb.join("\n");
    } catch (_) {
        return null;
    }
}

function writeTextFile(path, text) {
    if (!path) return false;
    try {
        const JFile = Java.use("java.io.File");
        const Fos = Java.use("java.io.FileOutputStream");
        const JString = Java.use("java.lang.String");
        const tmpPath = path + ".tmp";
        const fos = Fos.$new(JFile.$new(tmpPath));
        fos.write(JString.$new(text).getBytes("UTF-8"));
        fos.flush();
        fos.close();
        JFile.$new(tmpPath).renameTo(JFile.$new(path));
        return true;
    } catch (e) {
        send({ event: "write_err", path: path, err: String(e) });
        return false;
    }
}

function reloadConfigAndPalette() {
    const rawCfg = readTextFile(BASE_DIR + "/config.json");
    if (rawCfg) {
        try {
            config = Object.assign({}, DEFAULT_CONFIG, JSON.parse(rawCfg));
        } catch (e) {
            send({ event: "config_err", err: String(e) });
        }
    }
    const rawPal = readTextFile(BASE_DIR + "/palette.json");
    if (rawPal) {
        try {
            palette = Object.assign({}, DEFAULT_PALETTE, JSON.parse(rawPal));
        } catch (_) {}
    }
}

function loadTileAndAgingData(ctx) {
    if (!tileData) {
        const raw = readTextFile(BASE_DIR + "/variant_tile_rgb.json");
        if (raw) {
            try { tileData = JSON.parse(raw); } catch (_) {}
        }
    }
    if (!agingState) {
        const gw = tileData ? tileData.grid_w : 16;
        const gh = tileData ? tileData.grid_h : 36;
        const n = gw * gh;
        const ap = getAgingPath(ctx);
        const raw = readTextFile(ap);
        if (raw) {
            try {
                const parsed = JSON.parse(raw);
                if (parsed && parsed.r && parsed.r.length === n) agingState = parsed;
            } catch (_) {}
        }
        if (!agingState) {
            agingState = {
                grid_w: gw,
                grid_h: gh,
                total_mins: 0,
                r: new Array(n).fill(0),
                g: new Array(n).fill(0),
                b: new Array(n).fill(0)
            };
        }
    }
}

function saveAgingState(ctx) {
    if (!agingState || !config.aging_proxy_enabled) return;
    const ap = getAgingPath(ctx);
    if (!ap) return;
    const compact = {
        grid_w: agingState.grid_w,
        grid_h: agingState.grid_h,
        total_mins: agingState.total_mins,
        r: agingState.r.map(v => Math.round(v * 100) / 100),
        g: agingState.g.map(v => Math.round(v * 100) / 100),
        b: agingState.b.map(v => Math.round(v * 100) / 100)
    };
    writeTextFile(ap, JSON.stringify(compact));
}

function getBatteryInfo(ctx) {
    try {
        const IntentFilter = Java.use("android.content.IntentFilter");
        const intent = ctx.registerReceiver(null, IntentFilter.$new("android.intent.action.BATTERY_CHANGED"));
        if (!intent) return { level: 100, temp: 250, charging: false };
        const level = intent.getIntExtra("level", 100);
        const scale = intent.getIntExtra("scale", 100);
        const pct = scale > 0 ? Math.round((level * 100) / scale) : level;
        const temp = intent.getIntExtra("temperature", 250);
        const status = intent.getIntExtra("status", 0);
        return { level: pct, temp: temp, charging: (status === 2 || status === 5) };
    } catch (_) {
        return { level: 100, temp: 250, charging: false };
    }
}

function isInSleepHours() {
    if (!config.sleep_hours_enabled) return false;
    const h = new Date().getHours();
    const s = config.sleep_start_hour;
    const e = config.sleep_end_hour;
    return s < e ? (h >= s && h < e) : (h >= s || h < e);
}

function evaluateAdaptivePolicy(ctx) {
    if (!config.enabled) return { allow: false, reason: "disabled_in_config" };
    const bat = getBatteryInfo(ctx);
    if (bat.temp >= config.max_temp_tenth_c) {
        return { allow: false, reason: "high_temp_" + (bat.temp / 10).toFixed(1) + "C", bat: bat };
    }
    if (!bat.charging && bat.level <= config.min_battery_pct) {
        return { allow: false, reason: "low_battery_" + bat.level + "%", bat: bat };
    }
    if (isInSleepHours()) {
        return { allow: false, reason: "sleep_hours", bat: bat };
    }
    if (sessionMins >= config.idle_fallback_mins) {
        return { allow: false, reason: "long_idle_" + sessionMins + "m", bat: bat };
    }
    return { allow: true, reason: "ok", bat: bat };
}

function getViewAlpha(v, fallback) {
    if (!v) return fallback;
    try {
        const View = Java.use("android.view.View");
        return Number(Java.cast(v, View).getAlpha());
    } catch (_) {
        return fallback;
    }
}

function getIntraBandLuxFactor(level, lux) {
    if (typeof lux !== "number" || lux < 0) return 1.0;
    if (level === 0) {
        // 0..25 lux dark band: ultra-gentle bedtime dimming in pitch black, smooth rise up to 25 lux
        const t = Math.min(1.0, Math.log10(1.0 + lux) / Math.log10(26.0));
        return 0.86 + 0.14 * t;
    }
    if (level === 1) {
        // 1..999 lux indoor band: continuous logarithmic perception curve
        const t = Math.min(1.0, Math.log10(1.0 + lux) / 3.0);
        return 0.84 + 0.22 * t;
    }
    if (level === 2) {
        // >=1000 lux sunlight band
        const t = Math.min(1.0, Math.max(0.0, (Math.log10(Math.max(1000.0, lux)) - 3.0) / 1.0));
        return 0.94 + 0.08 * t;
    }
    return 1.0;
}

function getEffectiveAlpha() {
    const map = config.aod_bl_alpha_map || DEFAULT_CONFIG.aod_bl_alpha_map;
    const v = map[String(currentBlLevel)];
    const base = typeof v === "number" ? v : 0.68;
    const fine = base * getIntraBandLuxFactor(currentBlLevel, currentLux);
    return Math.max(0.15, Math.min(1.0, fine));
}

function getClockAlpha() {
    const map = config.clock_bl_alpha_map || DEFAULT_CONFIG.clock_bl_alpha_map;
    const v = map[String(currentBlLevel)];
    const base = typeof v === "number" ? v : 0.86;
    const fine = base * (0.5 + 0.5 * getIntraBandLuxFactor(currentBlLevel, currentLux));
    return Math.max(0.35, Math.min(1.0, fine));
}

function computePixelShift(step) {
    const mx = config.pixel_shift_max_x || 10;
    const my = config.pixel_shift_max_y || 12;
    const tx = (step % 23) / 23.0;
    const ty = (step % 29) / 29.0;
    const triX = tx < 0.5 ? (tx * 4.0 - 1.0) : (3.0 - tx * 4.0);
    const triY = ty < 0.5 ? (ty * 4.0 - 1.0) : (3.0 - ty * 4.0);
    return { dx: Math.round(triX * mx), dy: Math.round(triY * my) };
}

function accumulateAgingMinute(variantIdx, effAlpha, tempTenthC) {
    if (!config.aging_proxy_enabled || !tileData || !agingState) return;
    const grid = tileData.variants ? tileData.variants["variant_" + variantIdx] : null;
    if (!grid) return;
    const dbvW = currentBlLevel === 0 ? 0.25 : (currentBlLevel === 1 ? 1.0 : 2.0);
    const tempW = Math.exp(0.05 * Math.max(0.0, tempTenthC / 10.0 - 25.0));
    const scale = effAlpha * dbvW * tempW / 255.0;
    const gw = agingState.grid_w;
    const gh = agingState.grid_h;
    for (let y = 0; y < gh; y++) {
        const row = grid[y];
        for (let x = 0; x < gw; x++) {
            const i = y * gw + x;
            const rgb = row[x];
            agingState.r[i] += rgb[0] * scale;
            agingState.g[i] += rgb[1] * scale;
            agingState.b[i] += rgb[2] * scale;
        }
    }
    agingState.total_mins += 1;
}

function buildAgingDimBitmap() {
    if (!config.aging_proxy_enabled || !agingState || agingState.total_mins < 5) return null;
    const gw = agingState.grid_w;
    const gh = agingState.grid_h;
    const n = gw * gh;
    const scores = new Array(n);
    const nonZero = [];
    for (let i = 0; i < n; i++) {
        const sc = 0.9 * agingState.r[i] + 1.0 * agingState.g[i] + 2.2 * agingState.b[i];
        scores[i] = sc;
        if (sc > 0.01) nonZero.push(sc);
    }
    if (nonZero.length < 10) return null;
    nonZero.sort((a, b) => a - b);
    const med = nonZero[Math.floor(nonZero.length * 0.5)] + 1e-3;
    const p95 = nonZero[Math.floor(nonZero.length * 0.95)] + 1e-3;
    if (p95 <= med * 1.35) return null;

    const Bitmap = Java.use("android.graphics.Bitmap");
    const BitmapConfig = Java.use("android.graphics.Bitmap$Config");
    const bmp = Bitmap.createBitmap(gw, gh, BitmapConfig.ARGB_8888.value);
    const minFactor = Math.max(0.50, Math.min(0.95, config.aging_max_dim_factor || 0.62));
    const maxDimAlpha = 1.0 - minFactor;

    for (let y = 0; y < gh; y++) {
        for (let x = 0; x < gw; x++) {
            const sc = scores[y * gw + x];
            let dim = 0.0;
            if (sc > med * 1.25) {
                const excess = (sc - med * 1.25) / (p95 - med * 1.25 + 1e-3);
                dim = Math.max(0.0, Math.min(1.0, excess)) * maxDimAlpha;
            }
            bmp.setPixel(x, y, argb(Math.round(dim * 255), 0, 0, 0));
        }
    }
    return bmp;
}

function getTypefaces(ctx) {
    const Typeface = Java.use("android.graphics.Typeface");
    const fname = config.clock_font || "/system/fonts/CNZH_Light.ttf";
    if (!cachedClockTf || cachedClockFontName !== fname) {
        try {
            if (fname.startsWith("/")) {
                cachedClockTf = Java.retain(Typeface.createFromFile(fname));
            } else {
                cachedClockTf = Java.retain(Typeface.createFromAsset(ctx.getAssets(), "font/" + fname));
            }
            cachedClockFontName = fname;
        } catch (e) {
            try {
                cachedClockTf = Java.retain(Typeface.create("sans-serif-light", 0));
            } catch (_) {
                cachedClockTf = Java.retain(Typeface.SANS_SERIF.value);
            }
        }
    }
    if (!cachedSubTf) {
        try {
            cachedSubTf = Java.retain(Typeface.createFromFile("/system/fonts/HYZhengYuan-Light.ttf"));
        } catch (_) {
            cachedSubTf = Java.retain(Typeface.create("sans-serif", 0));
        }
    }
    return { clockTf: cachedClockTf, subTf: cachedSubTf };
}

function renderEditorialClockBitmap(ctx, bat) {
    const Bitmap = Java.use("android.graphics.Bitmap");
    const BitmapConfig = Java.use("android.graphics.Bitmap$Config");
    const Canvas = Java.use("android.graphics.Canvas");
    const Paint = Java.use("android.graphics.Paint");
    const PaintAlign = Java.use("android.graphics.Paint$Align");
    const PaintStyle = Java.use("android.graphics.Paint$Style");
    const LinearGradient = Java.use("android.graphics.LinearGradient");
    const RadialGradient = Java.use("android.graphics.RadialGradient");
    const TileMode = Java.use("android.graphics.Shader$TileMode");
    const RectF = Java.use("android.graphics.RectF");

    const W = SCREEN_W;
    const H = CLOCK_H;
    const bmp = Bitmap.createBitmap(W, H, BitmapConfig.ARGB_8888.value);
    const canvas = Canvas.$new(bmp);
    canvas.drawColor(0);

    const { clockTf, subTf } = getTypefaces(ctx);

    const now = new Date();
    const hh = String(now.getHours()).padStart(2, "0");
    const mm = String(now.getMinutes()).padStart(2, "0");
    const timeStr = hh + ":" + mm;
    const days = ["Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat"];
    const months = ["Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"];
    const dateStr = days[now.getDay()] + ", " + months[now.getMonth()] + " " + now.getDate();

    const cTop = palette.clock_gradient_top || DEFAULT_PALETTE.clock_gradient_top;
    const cMid = palette.clock_gradient_mid || DEFAULT_PALETTE.clock_gradient_mid;
    const cBot = palette.clock_gradient_bot || DEFAULT_PALETTE.clock_gradient_bot;
    const cSub = palette.subtext_rgb || DEFAULT_PALETTE.subtext_rgb;
    const cAcc = palette.accent_rgb || DEFAULT_PALETTE.accent_rgb;

    // 0. Subtle pure-black legibility halo behind clean normal clock (0 lit pixels added)
    const haloPaint = Paint.$new(1);
    const haloColors = Java.array("int", [argb(175, 0, 0, 0), argb(100, 0, 0, 0), argb(0, 0, 0, 0)]);
    const haloStops = Java.array("float", [0.0, 0.62, 1.0]);
    const haloShader = RadialGradient.$new.overload(
        "float", "float", "float", "[I", "[F", "android.graphics.Shader$TileMode"
    ).call(RadialGradient, W / 2.0, H * 0.46, 360.0, haloColors, haloStops, TileMode.CLAMP.value);
    haloPaint.setShader(haloShader);
    canvas.drawRect(0.0, 0.0, W, H, haloPaint);

    // 1. Clean normal sans-serif time with subtle warm-pearl sheen
    const clockSize = config.clock_size_px || 196;
    const clockPaint = Paint.$new(1);
    clockPaint.setTypeface(clockTf);
    clockPaint.setTextSize(clockSize);
    clockPaint.setLetterSpacing(0.02);
    clockPaint.setTextAlign(PaintAlign.CENTER.value);

    const clockBaseY = 188.0;
    const gradColors = Java.array("int", [
        argb(255, cTop[0], cTop[1], cTop[2]),
        argb(255, cMid[0], cMid[1], cMid[2]),
        argb(255, cBot[0], cBot[1], cBot[2])
    ]);
    const gradPos = Java.array("float", [0.0, 0.55, 1.0]);
    const clockShader = LinearGradient.$new.overload(
        "float", "float", "float", "float", "[I", "[F", "android.graphics.Shader$TileMode"
    ).call(LinearGradient, 0.0, clockBaseY - clockSize * 0.78, 0.0, clockBaseY + 10.0, gradColors, gradPos, TileMode.CLAMP.value);
    clockPaint.setShader(clockShader);
    canvas.drawText(timeStr, W / 2.0, clockBaseY, clockPaint);

    // 2. Clean single-line date + minimalist hollow battery icon + percentage
    const pct = bat ? bat.level : 100;
    const chg = bat ? bat.charging : false;
    const leftText = dateStr + "   ·   ";
    const rightText = pct + "%" + (chg ? " ⚡" : "");

    const subPaint = Paint.$new(1);
    subPaint.setTypeface(subTf);
    subPaint.setTextSize(32.0);
    subPaint.setLetterSpacing(0.04);
    subPaint.setTextAlign(PaintAlign.LEFT.value);
    subPaint.setColor.overload("int").call(subPaint, argb(225, cSub[0], cSub[1], cSub[2]));

    const leftW = subPaint.measureText(leftText);
    const rightW = subPaint.measureText(rightText);
    const iconW = 36.0;
    const iconH = 18.0;
    const gap = 11.0;
    const totalW = leftW + iconW + gap + rightW;
    const startX = (W - totalW) / 2.0;
    const subBaseY = 252.0;
    const iconTop = subBaseY - 19.0;

    canvas.drawText(leftText, startX, subBaseY, subPaint);

    const bx = startX + leftW;
    const strokeP = Paint.$new(1);
    strokeP.setStyle(PaintStyle.STROKE.value);
    strokeP.setStrokeWidth(2.2);
    strokeP.setColor.overload("int").call(strokeP, argb(205, cSub[0], cSub[1], cSub[2]));
    canvas.drawRoundRect(RectF.$new(bx, iconTop, bx + iconW - 4.0, iconTop + iconH), 4.0, 4.0, strokeP);

    const fillP = Paint.$new(1);
    fillP.setStyle(PaintStyle.FILL.value);
    fillP.setColor.overload("int").call(fillP, argb(215, cAcc[0], cAcc[1], cAcc[2]));
    canvas.drawRect(bx + iconW - 3.0, iconTop + 5.0, bx + iconW, iconTop + iconH - 5.0, fillP);

    const innerMaxW = iconW - 11.0;
    const fillW = Math.max(2.0, innerMaxW * Math.max(0, Math.min(100, pct)) / 100.0);
    canvas.drawRoundRect(RectF.$new(bx + 3.5, iconTop + 3.5, bx + 3.5 + fillW, iconTop + iconH - 3.5), 2.0, 2.0, fillP);

    canvas.drawText(rightText, bx + iconW + gap, subBaseY, subPaint);

    return bmp;
}

function loadVariantBitmap(variantIdx, deferRecyclePrev) {
    const path = BASE_DIR + "/variant_" + variantIdx + ".png";
    const JFile = Java.use("java.io.File");
    const f = JFile.$new(path);
    const mtime = f.exists() ? Number(f.lastModified()) : 0;
    const key = variantIdx + ":" + mtime;
    if (cachedWpBitmap && !cachedWpBitmap.isRecycled() && cachedWpKey === key) {
        return cachedWpBitmap;
    }
    const BitmapFactory = Java.use("android.graphics.BitmapFactory");
    const Options = Java.use("android.graphics.BitmapFactory$Options");
    const opts = Options.$new();
    opts.inScaled.value = false;
    const decoded = BitmapFactory.decodeFile(path, opts);
    if (decoded) {
        const prev = cachedWpBitmap;
        cachedWpBitmap = Java.retain(decoded);
        cachedWpKey = key;
        if (!deferRecyclePrev && prev && prev !== activeBloomWpBmp && prev !== activeCrossWpBmp) {
            try { prev.recycle(); } catch (_) {}
        }
    }
    return decoded;
}

function prepareStockViewsForEditorialMode(controller, aodView, hideClockAndMedia) {
    if (!aodView) return;
    try {
        const ViewGroup = Java.use("android.view.ViewGroup");
        const View = Java.use("android.view.View");
        const ColorDrawable = Java.use("android.graphics.drawable.ColorDrawable");
        const JSystem = Java.use("java.lang.System");

        // Trace the exact ancestor chain of stock notification icon strip so it NEVER gets hidden!
        const keepAncestors = new Set();
        let notifRootId = 0;
        try {
            const nr = controller ? controller.getNotificationRoot() : null;
            if (nr) {
                notifRootId = JSystem.identityHashCode(nr);
                notifViewRef = Java.retain(nr);
                let cur = nr;
                let guard = 0;
                while (cur && guard++ < 12) {
                    keepAncestors.add(JSystem.identityHashCode(cur));
                    if (JSystem.identityHashCode(cur) === JSystem.identityHashCode(aodView)) break;
                    const p = cur.getParent();
                    cur = (p && View.class.isInstance(p)) ? Java.cast(p, View) : null;
                }
            }
        } catch (_) {}

        const walk = (v, depth) => {
            if (!v || depth > 10) return;
            const hid = JSystem.identityHashCode(v);

            let idName = "";
            try {
                const vid = v.getId();
                if (vid !== -1) idName = v.getResources().getResourceEntryName(vid);
            } catch (_) {}

            // Notification icon strip itself: keep visible & untouched!
            if (hid === notifRootId || idName === "notificaition_show_layout" || idName === "dualclock_notificaition_show_layout") {
                v.setVisibility(0);
                notifViewRef = Java.retain(v);
                return;
            }
            if (hideClockAndMedia && idName === "image_bg") {
                v.setVisibility(8);
                return;
            }
            // Clear opaque pure-black container backgrounds (except alpha_mask fade scrim)
            if (idName !== "alpha_mask") {
                const bg = v.getBackground();
                if (bg && ColorDrawable.class.isInstance(bg)) {
                    if (Java.cast(bg, ColorDrawable).getColor() === -16777216) {
                        v.setBackgroundColor(0);
                    }
                }
            }

            // If this view is an ancestor of the notification strip, keep it VISIBLE and inspect its children!
            if (keepAncestors.has(hid)) {
                v.setVisibility(0);
                if (ViewGroup.class.isInstance(v)) {
                    const vg = Java.cast(v, ViewGroup);
                    const n = vg.getChildCount();
                    for (let i = 0; i < n; i++) walk(vg.getChildAt(i), depth + 1);
                }
                return;
            }

            // Not on notification ancestor chain -> hide stock clock/date/battery/media views in editorial mode
            if (hideClockAndMedia && config.custom_editorial_clock && depth > 0) {
                v.setVisibility(8);
                return;
            }

            if (ViewGroup.class.isInstance(v)) {
                const vg = Java.cast(v, ViewGroup);
                const n = vg.getChildCount();
                for (let i = 0; i < n; i++) walk(vg.getChildAt(i), depth + 1);
            }
        };
        walk(aodView, 0);
    } catch (e) {
        send({ event: "stock_prep_err", err: String(e) });
    }
}

function positionNotificationStrip(aodView) {
    if (!aodView || !config.custom_editorial_clock) return;
    try {
        // Place stock notification icon strip cleanly right below our compact date+battery line
        const clockBaseY = config.clock_top_y || 136;
        aodView.setTranslationX(lastShiftX);
        aodView.setTranslationY(clockBaseY + 292 + lastShiftY);
    } catch (_) {}
}

let activeWakeOverlay = null;
let activeWakeWm = null;
let activeWakeVeil = null;
let activeWakeWpIv = null;
let activeWakeClkIv = null;
let activeWakeWpBmp = null;
let activeWakeClkBmp = null;
let activeWakeIsFpHold = false;
let activeWakeSeq = 0;

let aodFpSession = false;
let aodFpStartMs = 0;
let suppressedPanelView = null;

let SharedJsRunnable = null;
const pendingRunnables = new Map();

function postToMainDelayed(fn, delayMs) {
    const Handler = Java.use("android.os.Handler");
    const Looper = Java.use("android.os.Looper");
    const Runnable = Java.use("java.lang.Runnable");
    const JSystem = Java.use("java.lang.System");
    if (!SharedJsRunnable) {
        SharedJsRunnable = Java.retain(Java.registerClass({
            name: "com.zte.z60u.SharedJsRunnable_v3",
            implements: [Runnable],
            methods: {
                run: function () {
                    const key = JSystem.identityHashCode(this);
                    const cb = pendingRunnables.get(key);
                    pendingRunnables.delete(key);
                    if (cb) {
                        try { cb(); } catch (_) {}
                    }
                }
            }
        }));
    }
    const inst = SharedJsRunnable.$new();
    const key = JSystem.identityHashCode(inst);
    pendingRunnables.set(key, fn);
    Handler.$new(Looper.getMainLooper()).postDelayed(inst, delayMs);
}

function getFpFeature() {
    try {
        const Feature = Java.use("com.zte.base.Feature");
        const FpClass = Java.use("com.zte.feature.fingerprintlcd.FingerprintUnderLcdFeature");
        const raw = Feature.get("FINGERPRINT_UNDER_LCD");
        return raw ? Java.cast(raw, FpClass) : null;
    } catch (_) {
        return null;
    }
}

function isAodFingerprintPreWake() {
    if (aodFpSession && (Date.now() - aodFpStartMs) < 1800) {
        return true;
    }
    try {
        const fp = getFpFeature();
        if (fp && (fp.getAodMeetStart() || fp.isBlackMaskVisible())) {
            return true;
        }
    } catch (_) {}
    return false;
}

function setLockscreenSuppressed(centralSurfaces, suppress) {
    try {
        if (suppress) {
            if (centralSurfaces) {
                try { centralSurfaces.setThirdViewVisibility(8); } catch (_) {}
                const npvc = centralSurfaces.getNotificationPanelViewController();
                if (npvc) {
                    let pv = null;
                    try { pv = npvc.getView(); } catch (_) {}
                    if (!pv) {
                        try {
                            const nsslc = npvc.getNotificationStackScrollLayoutController();
                            if (nsslc && nsslc.getView()) pv = Java.cast(nsslc.getView().getParent(), Java.use("android.view.View"));
                        } catch (_) {}
                    }
                    if (pv) {
                        setViewAlpha(pv, 0.0);
                        suppressedPanelView = Java.retain(pv);
                    }
                    try { npvc.getKeyguardStatusViewController().setAlpha(0.0); } catch (_) {}
                }
            }
        } else {
            if (suppressedPanelView) {
                try { setViewAlpha(suppressedPanelView, 1.0); } catch (_) {}
                suppressedPanelView = null;
            }
            if (centralSurfaces) {
                try {
                    const npvc = centralSurfaces.getNotificationPanelViewController();
                    if (npvc) npvc.getKeyguardStatusViewController().setAlpha(1.0);
                } catch (_) {}
            }
        }
    } catch (_) {}
}

function removeWakeOverlayImmediate() {
    activeWakeSeq += 1;
    const ov = activeWakeOverlay;
    const wm = activeWakeWm;
    const holdWp = activeWakeWpBmp;
    const holdClk = activeWakeClkBmp;
    activeWakeOverlay = null;
    activeWakeWm = null;
    activeWakeVeil = null;
    activeWakeWpIv = null;
    activeWakeClkIv = null;
    activeWakeWpBmp = null;
    activeWakeClkBmp = null;
    activeWakeIsFpHold = false;
    if (ov && wm) {
        try { wm.removeViewImmediate(ov); } catch (_) {}
    }
    if (activeBloomWpBmp === holdWp) activeBloomWpBmp = null;
    if (holdWp && holdWp !== cachedWpBitmap && holdWp !== wpBitmap) {
        try { holdWp.recycle(); } catch (_) {}
    }
    if (holdClk && holdClk !== clockBitmap) {
        try { holdClk.recycle(); } catch (_) {}
    }
}

function releaseFpHoldOverlayToDesktop(durMs) {
    if (!activeWakeOverlay || !activeWakeIsFpHold) return;
    activeWakeIsFpHold = false;
    const seq = ++activeWakeSeq;
    const d = Math.max(140, durMs || 195);
    try {
        const PathInterpolator = Java.use("android.view.animation.PathInterpolator");
        const easeOut = PathInterpolator.$new(0.20, 0.92, 0.32, 1.0);
        if (activeWakeVeil) {
            activeWakeVeil.animate()
                .alpha(0.0)
                .setDuration(Math.max(120, d - 20))
                .setInterpolator(easeOut)
                .start();
        }
        if (activeWakeWpIv) {
            activeWakeWpIv.setPivotX(SCREEN_W * 0.5);
            activeWakeWpIv.setPivotY(SCREEN_H * 0.5);
            activeWakeWpIv.animate()
                .alpha(0.0)
                .scaleX(1.042)
                .scaleY(1.042)
                .setDuration(d)
                .setInterpolator(easeOut)
                .start();
        }
        if (activeWakeClkIv) {
            const curY = activeWakeClkIv.getTranslationY();
            activeWakeClkIv.animate()
                .alpha(0.0)
                .translationY(curY - 22.0)
                .setDuration(Math.max(110, d - 45))
                .setInterpolator(easeOut)
                .start();
        }
    } catch (_) {}
    postToMainDelayed(() => {
        if (seq === activeWakeSeq) {
            removeWakeOverlayImmediate();
        }
    }, d + 40);
}

function playWakeUpBloomTransition(ctx) {
    if (config.exit_anim_enabled === false || !sparseActive || !wpBitmap) return false;
    try {
        const App = Java.use("com.android.systemui.SystemUIApplication");
        const appCtx = App.getContext() || ctx;
        if (!appCtx) return false;

        const fpHold = isAodFingerprintPreWake();
        const PowerManager = Java.use("android.os.PowerManager");
        const pm = Java.cast(appCtx.getSystemService("power"), PowerManager);
        // Only play wake bloom when screen is actually turning ON (or pre-waking for AOD UDFPS!)
        if (!fpHold && (!pm || !pm.isInteractive())) return false;

        const WindowManager = Java.use("android.view.WindowManager");
        const WMLP = Java.use("android.view.WindowManager$LayoutParams");
        const FrameLayout = Java.use("android.widget.FrameLayout");
        const ViewGroupLP = Java.use("android.view.ViewGroup$LayoutParams");
        const View = Java.use("android.view.View");
        const ImageView = Java.use("android.widget.ImageView");
        const ScaleType = Java.use("android.widget.ImageView$ScaleType");
        const PathInterpolator = Java.use("android.view.animation.PathInterpolator");
        const JString = Java.use("java.lang.String");

        const wm = Java.cast(appCtx.getSystemService("window"), WindowManager);
        if (!wm) return false;

        removeWakeOverlayImmediate();

        const seq = ++activeWakeSeq;
        const dur = Math.max(320, config.exit_anim_ms || 580);
        const effAlpha = getEffectiveAlpha();
        const clkAlpha = getClockAlpha();
        const clockBaseY = config.clock_top_y || 98;
        const sx = lastShiftX;
        const sy = lastShiftY;

        // Transfer bitmap ownership across the transition before recycling!
        const holdWpBmp = wpBitmap;
        const holdClkBmp = clockBitmap;
        activeBloomWpBmp = holdWpBmp;
        wpBitmap = null;
        clockBitmap = null;

        const root = FrameLayout.$new(appCtx);
        try { root.setForceDarkAllowed(false); } catch (_) {}

        // [0] Pure black veil: smoothly lifts (1.0 -> 0.0) or holds steady over BlackMaskView during UDFPS scan!
        const veil = View.$new(appCtx);
        veil.setBackgroundColor(-16777216);
        setViewAlpha(veil, 1.0);
        root.addView(veil, ViewGroupLP.$new(SCREEN_W, SCREEN_H));

        // [1] 1:1 Aligned Pastel Line-Art
        const wIv = ImageView.$new(appCtx);
        wIv.setScaleType(ScaleType.MATRIX.value);
        wIv.setImageAlpha(255);
        wIv.setImageBitmap(holdWpBmp);
        wIv.setTranslationX(sx);
        wIv.setTranslationY(sy);
        setViewAlpha(wIv, effAlpha);
        root.addView(wIv, ViewGroupLP.$new(SCREEN_W, SCREEN_H));

        // [2] AOD Clock
        let cIv = null;
        if (holdClkBmp && config.custom_editorial_clock) {
            cIv = ImageView.$new(appCtx);
            cIv.setScaleType(ScaleType.MATRIX.value);
            cIv.setImageAlpha(255);
            cIv.setImageBitmap(holdClkBmp);
            cIv.setTranslationX(sx);
            cIv.setTranslationY(clockBaseY + sy);
            setViewAlpha(cIv, clkAlpha);
            root.addView(cIv, ViewGroupLP.$new(SCREEN_W, CLOCK_H));
        }

        const lp = WMLP.$new();
        lp.width.value = SCREEN_W;
        lp.height.value = SCREEN_H;
        lp.format.value = -3; // TRANSLUCENT
        lp.type.value = 2009; // TYPE_KEYGUARD_DIALOG (above BlackMaskView & Keyguard, below 0x100000 UDFPS HBM!)
        lp.layoutInDisplayCutoutMode.value = 3;
        lp.flags.value = 8 | 16 | 256 | 512 | 16777216;
        lp.setTitle(JString.$new("z60u_aod_wake_bloom"));
        try { lp.setFitInsetsTypes(0); } catch (_) {}
        try { lp.setTrustedOverlay(); } catch (_) {}

        wm.addView(root, lp);
        activeWakeOverlay = Java.retain(root);
        activeWakeWm = Java.retain(wm);
        activeWakeVeil = Java.retain(veil);
        activeWakeWpIv = Java.retain(wIv);
        activeWakeClkIv = cIv ? Java.retain(cIv) : null;
        activeWakeWpBmp = holdWpBmp;
        activeWakeClkBmp = holdClkBmp;

        if (fpHold) {
            // AOD Fingerprint Pre-Wake: Hold AOD crisp & steady (zero black screen!) while optical UDFPS scans,
            // then dissolve straight into Desktop the instant StatusBarKeyguardViewManager hides Keyguard!
            aodFpSession = true;
            aodFpStartMs = Date.now();
            activeWakeIsFpHold = true;
            postToMainDelayed(() => {
                if (seq === activeWakeSeq) {
                    aodFpSession = false;
                    setLockscreenSuppressed(null, false);
                    releaseFpHoldOverlayToDesktop(180);
                }
            }, 1350);
            send({ event: "wake_fp_hold_started" });
            return true;
        }

        activeWakeIsFpHold = false;
        const easeOut = PathInterpolator.$new(0.20, 0.92, 0.32, 1.0);
        const easeBloom = PathInterpolator.$new(0.32, 0.0, 0.24, 1.0);

        veil.animate()
            .alpha(0.0)
            .setStartDelay(30)
            .setDuration(dur - 30)
            .setInterpolator(easeOut)
            .start();

        wIv.animate()
            .alpha(Math.min(1.0, effAlpha + 0.24))
            .translationX(0.0)
            .translationY(0.0)
            .setDuration(110)
            .setInterpolator(easeOut)
            .start();

        postToMainDelayed(() => {
            if (seq !== activeWakeSeq) return;
            wIv.animate()
                .alpha(0.0)
                .setDuration(Math.max(210, dur - 110))
                .setInterpolator(easeBloom)
                .start();
        }, 110);

        if (cIv) {
            cIv.animate()
                .alpha(0.0)
                .translationY(clockBaseY + sy - 22.0)
                .setDuration(Math.min(250, Math.floor(dur * 0.45)))
                .setInterpolator(easeOut)
                .start();
        }

        postToMainDelayed(() => {
            if (seq === activeWakeSeq) {
                removeWakeOverlayImmediate();
            }
        }, dur + 85);

        send({ event: "wake_bloom_started", dur: dur });
        return true;
    } catch (e) {
        send({ event: "wake_bloom_err", err: String(e) });
        return false;
    }
}

function hideOurViews() {
    try {
        if (wpViewRef) { wpViewRef.animate().cancel(); wpViewRef.setVisibility(8); }
        if (wpCrossViewRef) { wpCrossViewRef.animate().cancel(); wpCrossViewRef.setVisibility(8); }
        if (dimViewRef) { dimViewRef.setVisibility(8); }
        if (clockViewRef) { clockViewRef.animate().cancel(); clockViewRef.setVisibility(8); }
        if (clockCrossViewRef) { clockCrossViewRef.animate().cancel(); clockCrossViewRef.setVisibility(8); }
    } catch (_) {}
}

function playOneShotEntryAnimation(aodView) {
    if (!wpViewRef || !sparseActive) return false;
    if (!config.entry_anim_enabled) {
        applyStaticTransforms(aodView);
        return false;
    }
    if (entryAnimPlayed) return false;
    entryAnimPlayed = true;

    const dur = Math.max(120, Math.min(600, config.entry_anim_ms || 240));
    const effAlpha = getEffectiveAlpha();
    const clkAlpha = getClockAlpha();
    const clockBaseY = config.clock_top_y || 98;

    try {
        const PathInterpolator = Java.use("android.view.animation.PathInterpolator");
        // Fast-attack curve: visible immediately on frame 1 (~42-48%), reaches ~88% within 80ms!
        const fastOut = PathInterpolator.$new(0.08, 0.96, 0.22, 1.0);

        wpViewRef.animate().cancel();
        wpViewRef.setImageAlpha(255);
        setViewAlpha(wpViewRef, effAlpha * 0.42);
        wpViewRef.setPivotX(SCREEN_W / 2.0);
        wpViewRef.setPivotY(SCREEN_H / 2.0);
        wpViewRef.setScaleX(1.010);
        wpViewRef.setScaleY(1.010);
        wpViewRef.setTranslationX(lastShiftX);
        wpViewRef.setTranslationY(lastShiftY);
        wpViewRef.setVisibility(0);
        wpViewRef.animate()
            .alpha(effAlpha)
            .scaleX(1.0)
            .scaleY(1.0)
            .setDuration(dur)
            .setInterpolator(fastOut)
            .start();

        if (clockViewRef && config.custom_editorial_clock) {
            clockViewRef.animate().cancel();
            clockViewRef.setImageAlpha(255);
            setViewAlpha(clockViewRef, clkAlpha * 0.48);
            clockViewRef.setPivotX(SCREEN_W / 2.0);
            clockViewRef.setPivotY(CLOCK_H / 2.0);
            clockViewRef.setScaleX(0.985);
            clockViewRef.setScaleY(0.985);
            clockViewRef.setTranslationX(lastShiftX);
            clockViewRef.setTranslationY(clockBaseY + lastShiftY - 10.0);
            clockViewRef.setVisibility(0);
            clockViewRef.animate()
                .alpha(clkAlpha)
                .scaleX(1.0)
                .scaleY(1.0)
                .translationY(clockBaseY + lastShiftY)
                .setDuration(Math.max(110, dur - 20))
                .setInterpolator(fastOut)
                .start();
        }

        if (aodView) {
            try {
                aodView.animate().cancel();
                setViewAlpha(aodView, 0.45);
                aodView.animate()
                    .alpha(1.0)
                    .setDuration(Math.max(110, dur - 20))
                    .setInterpolator(fastOut)
                    .start();
            } catch (_) {}
        }

        send({
            event: "entry_anim_started",
            dur: dur,
            variant: currentVariant,
            shift: [lastShiftX, lastShiftY],
            blLevel: currentBlLevel,
            effAlpha: effAlpha,
            clkAlpha: clkAlpha,
            font: config.clock_font
        });
        return true;
    } catch (e) {
        send({ event: "anim_err", err: String(e) });
        applyStaticTransforms(aodView);
        return false;
    }
}

function applyStaticTransforms(aodView) {
    if (!wpViewRef || !sparseActive) return;
    const effAlpha = getEffectiveAlpha();
    const clkAlpha = getClockAlpha();
    const clockBaseY = config.clock_top_y || 98;

    wpViewRef.animate().cancel();
    wpViewRef.setImageAlpha(255);
    wpViewRef.setScaleX(1.0);
    wpViewRef.setScaleY(1.0);
    wpViewRef.setTranslationX(lastShiftX);
    wpViewRef.setTranslationY(lastShiftY);
    setViewAlpha(wpViewRef, effAlpha);
    wpViewRef.setVisibility(0);

    if (clockViewRef && config.custom_editorial_clock) {
        clockViewRef.animate().cancel();
        clockViewRef.setImageAlpha(255);
        clockViewRef.setScaleX(1.0);
        clockViewRef.setScaleY(1.0);
        clockViewRef.setTranslationX(lastShiftX);
        clockViewRef.setTranslationY(clockBaseY + lastShiftY);
        setViewAlpha(clockViewRef, clkAlpha);
        clockViewRef.setVisibility(0);
    }

    if (aodView) {
        try {
            aodView.animate().cancel();
            setViewAlpha(aodView, 1.0);
        } catch (_) {}
    }
}

function applyFrame(ctx, aodView, deferUntilShowAnim, tickController, variantChanged) {
    if (!wpViewRef) return;
    const pol = evaluateAdaptivePolicy(ctx);
    sparseActive = pol.allow;

    if (!pol.allow) {
        hideOurViews();
        send({ event: "adaptive_fallback", reason: pol.reason, sessionMins: sessionMins });
        return;
    }

    const animateBurnInTick = Boolean(!deferUntilShowAnim && tickController && entryAnimPlayed);
    const prevShiftX = lastShiftX;
    const prevShiftY = lastShiftY;
    const prevWpBmp = wpBitmap;
    const prevClkBmp = clockBitmap;

    // 1. Load sparse wallpaper variant bitmap (0.0ms hit from mtime-checked cache!)
    const newWp = loadVariantBitmap(currentVariant, animateBurnInTick && variantChanged);
    if (newWp) {
        wpBitmap = Java.retain(newWp);
        wpViewRef.setImageBitmap(newWp);
    }

    // 2. Render editorial gradient clock bitmap
    let newClk = null;
    if (clockViewRef && config.custom_editorial_clock) {
        newClk = renderEditorialClockBitmap(ctx, pol.bat);
        if (newClk) {
            clockBitmap = Java.retain(newClk);
            clockViewRef.setImageBitmap(newClk);
            if (!animateBurnInTick && prevClkBmp) {
                try { prevClkBmp.recycle(); } catch (_) {}
            }
        }
    }

    // 3. Aging proxy conservative dimming overlay
    if (dimViewRef) {
        const dBmp = buildAgingDimBitmap();
        if (dBmp) {
            const oldD = dimBitmap;
            dimBitmap = Java.retain(dBmp);
            dimViewRef.setImageBitmap(dBmp);
            dimViewRef.setImageAlpha(255);
            setViewAlpha(dimViewRef, 1.0);
            dimViewRef.setVisibility(0);
            if (oldD) { try { oldD.recycle(); } catch (_) {} }
        } else {
            dimViewRef.setVisibility(8);
        }
    }

    const shift = computePixelShift(tickCount);
    lastShiftX = shift.dx;
    lastShiftY = shift.dy;

    if (deferUntilShowAnim && config.entry_anim_enabled) {
        positionNotificationStrip(aodView);
        if (wpCrossViewRef) wpCrossViewRef.setVisibility(8);
        if (clockCrossViewRef) clockCrossViewRef.setVisibility(8);
        // Hold invisible until startShowAodAnimation fires so there's zero pre-reveal flash
        setViewAlpha(wpViewRef, 0.0);
        wpViewRef.setVisibility(0);
        if (clockViewRef && config.custom_editorial_clock) {
            setViewAlpha(clockViewRef, 0.0);
            clockViewRef.setVisibility(0);
        }
        send({
            event: "frame_prepared",
            variant: currentVariant,
            shift: [lastShiftX, lastShiftY],
            blLevel: currentBlLevel,
            font: config.clock_font,
            bat: pol.bat
        });
        return;
    }

    // 4. Smooth 360ms Burn-In Protection Transition (Sub-pixel Glide + 5-min Variant Crossfade + Minute Clock Dissolve!)
    if (animateBurnInTick) {
        try {
            const dur = 360;
            tickController.acquireWakeLock(dur + 40);
            const PathInterpolator = Java.use("android.view.animation.PathInterpolator");
            const silk = PathInterpolator.$new(0.33, 0.0, 0.20, 1.0);
            const effAlpha = getEffectiveAlpha();
            const clkAlpha = getClockAlpha();
            const clockBaseY = config.clock_top_y || 98;
            const seq = ++crossCleanupSeq;

            if (variantChanged && prevWpBmp && prevWpBmp !== newWp && wpCrossViewRef) {
                activeCrossWpBmp = prevWpBmp;
                wpCrossViewRef.animate().cancel();
                wpCrossViewRef.setImageBitmap(prevWpBmp);
                wpCrossViewRef.setImageAlpha(255);
                wpCrossViewRef.setScaleX(1.0);
                wpCrossViewRef.setScaleY(1.0);
                wpCrossViewRef.setTranslationX(prevShiftX);
                wpCrossViewRef.setTranslationY(prevShiftY);
                setViewAlpha(wpCrossViewRef, effAlpha);
                wpCrossViewRef.setVisibility(0);
                wpCrossViewRef.animate()
                    .alpha(0.0)
                    .translationX(lastShiftX)
                    .translationY(lastShiftY)
                    .setDuration(dur)
                    .setInterpolator(silk)
                    .start();

                wpViewRef.animate().cancel();
                wpViewRef.setImageAlpha(255);
                wpViewRef.setScaleX(1.0);
                wpViewRef.setScaleY(1.0);
                wpViewRef.setTranslationX(prevShiftX);
                wpViewRef.setTranslationY(prevShiftY);
                setViewAlpha(wpViewRef, 0.0);
                wpViewRef.setVisibility(0);
                wpViewRef.animate()
                    .alpha(effAlpha)
                    .translationX(lastShiftX)
                    .translationY(lastShiftY)
                    .setDuration(dur)
                    .setInterpolator(silk)
                    .start();
            } else {
                if (wpCrossViewRef) wpCrossViewRef.setVisibility(8);
                wpViewRef.animate().cancel();
                wpViewRef.setImageAlpha(255);
                wpViewRef.setScaleX(1.0);
                wpViewRef.setScaleY(1.0);
                setViewAlpha(wpViewRef, effAlpha);
                wpViewRef.setVisibility(0);
                wpViewRef.animate()
                    .translationX(lastShiftX)
                    .translationY(lastShiftY)
                    .setDuration(dur)
                    .setInterpolator(silk)
                    .start();
            }

            if (clockViewRef && config.custom_editorial_clock) {
                if (prevClkBmp && clockCrossViewRef) {
                    clockCrossViewRef.animate().cancel();
                    clockCrossViewRef.setImageBitmap(prevClkBmp);
                    clockCrossViewRef.setImageAlpha(255);
                    clockCrossViewRef.setScaleX(1.0);
                    clockCrossViewRef.setScaleY(1.0);
                    clockCrossViewRef.setTranslationX(prevShiftX);
                    clockCrossViewRef.setTranslationY(clockBaseY + prevShiftY);
                    setViewAlpha(clockCrossViewRef, clkAlpha);
                    clockCrossViewRef.setVisibility(0);
                    clockCrossViewRef.animate()
                        .alpha(0.0)
                        .translationX(lastShiftX)
                        .translationY(clockBaseY + lastShiftY - 4.0)
                        .setDuration(dur - 30)
                        .setInterpolator(silk)
                        .start();

                    clockViewRef.animate().cancel();
                    clockViewRef.setImageAlpha(255);
                    clockViewRef.setScaleX(1.0);
                    clockViewRef.setScaleY(1.0);
                    clockViewRef.setTranslationX(prevShiftX);
                    clockViewRef.setTranslationY(clockBaseY + prevShiftY + 4.0);
                    setViewAlpha(clockViewRef, 0.0);
                    clockViewRef.setVisibility(0);
                    clockViewRef.animate()
                        .alpha(clkAlpha)
                        .translationX(lastShiftX)
                        .translationY(clockBaseY + lastShiftY)
                        .setDuration(dur)
                        .setInterpolator(silk)
                        .start();
                } else {
                    clockViewRef.animate().cancel();
                    setViewAlpha(clockViewRef, clkAlpha);
                    clockViewRef.setVisibility(0);
                    clockViewRef.animate()
                        .translationX(lastShiftX)
                        .translationY(clockBaseY + lastShiftY)
                        .setDuration(dur)
                        .setInterpolator(silk)
                        .start();
                }
            }

            if (aodView && config.custom_editorial_clock) {
                try {
                    const notifBaseY = (config.clock_top_y || 136) + 292;
                    aodView.animate().cancel();
                    aodView.animate()
                        .translationX(lastShiftX)
                        .translationY(notifBaseY + lastShiftY)
                        .setDuration(dur)
                        .setInterpolator(silk)
                        .start();
                } catch (_) {
                    positionNotificationStrip(aodView);
                }
            }

            postToMainDelayed(() => {
                if (seq === crossCleanupSeq) {
                    if (wpCrossViewRef) {
                        try { wpCrossViewRef.setVisibility(8); wpCrossViewRef.setImageBitmap(null); } catch (_) {}
                    }
                    if (clockCrossViewRef) {
                        try { clockCrossViewRef.setVisibility(8); clockCrossViewRef.setImageBitmap(null); } catch (_) {}
                    }
                }
                if (activeCrossWpBmp === prevWpBmp) activeCrossWpBmp = null;
                if (prevWpBmp && prevWpBmp !== cachedWpBitmap && prevWpBmp !== activeBloomWpBmp) {
                    try { prevWpBmp.recycle(); } catch (_) {}
                }
                if (prevClkBmp && prevClkBmp !== clockBitmap) {
                    try { prevClkBmp.recycle(); } catch (_) {}
                }
            }, dur + 45);

            send({
                event: "burnin_tick_animated",
                variant: currentVariant,
                variantChanged: Boolean(variantChanged),
                shift: [lastShiftX, lastShiftY],
                dur: dur
            });
            return;
        } catch (e) {
            if (prevClkBmp && prevClkBmp !== clockBitmap) {
                try { prevClkBmp.recycle(); } catch (_) {}
            }
            send({ event: "burnin_anim_fallback", err: String(e) });
        }
    }

    positionNotificationStrip(aodView);
    applyStaticTransforms(aodView);

    send({
        event: "frame_applied",
        variant: currentVariant,
        shift: [lastShiftX, lastShiftY],
        blLevel: currentBlLevel,
        effAlpha: getEffectiveAlpha(),
        clkAlpha: getClockAlpha(),
        sessionMins: sessionMins,
        agingTotalMins: agingState ? agingState.total_mins : 0,
        bat: pol.bat
    });
}

function injectIntoAod(controller, rootView) {
    try {
        if (!rootView) return;
        const aodView = controller.mAodView.value;
        const ViewGroup = Java.use("android.view.ViewGroup");
        const container = (aodView && aodView.getParent())
            ? Java.cast(aodView.getParent(), ViewGroup)
            : Java.cast(rootView, ViewGroup);
        const ctx = container.getContext();

        reloadConfigAndPalette();
        loadTileAndAgingData(ctx);

        const ImageView = Java.use("android.widget.ImageView");
        const ScaleType = Java.use("android.widget.ImageView$ScaleType");
        const ViewGroupLP = Java.use("android.view.ViewGroup$LayoutParams");
        const JString = Java.use("java.lang.String");

        for (const t of [TAG_WP_CROSS, TAG_WP, TAG_DIM, TAG_CLOCK_CROSS, TAG_CLOCK]) {
            const old = container.findViewWithTag(JString.$new(t));
            if (old) container.removeView(old);
        }

        const dozeFeature = controller.mDozeFeature.value;
        const stockAodOn = dozeFeature ? dozeFeature.getDozeInDisplayTime() : false;

        if (!stockAodOn || !config.enabled) {
            wpViewRef = null;
            wpCrossViewRef = null;
            dimViewRef = null;
            clockViewRef = null;
            clockCrossViewRef = null;
            notifViewRef = null;
            sparseActive = false;
            send({ event: "skip_aod", stockAodOn: stockAodOn, enabled: config.enabled });
            return;
        }

        if (aodView) {
            prepareStockViewsForEditorialMode(controller, aodView, true);
        }

        const ivCross = ImageView.$new(ctx);
        ivCross.setTag(JString.$new(TAG_WP_CROSS));
        ivCross.setScaleType(ScaleType.MATRIX.value);
        ivCross.setImageAlpha(255);
        ivCross.setVisibility(8);
        try { ivCross.setForceDarkAllowed(false); } catch (_) {}

        const iv = ImageView.$new(ctx);
        iv.setTag(JString.$new(TAG_WP));
        iv.setScaleType(ScaleType.MATRIX.value);
        iv.setImageAlpha(255);
        try { iv.setForceDarkAllowed(false); } catch (_) {}

        const dimIv = ImageView.$new(ctx);
        dimIv.setTag(JString.$new(TAG_DIM));
        dimIv.setScaleType(ScaleType.FIT_XY.value);
        dimIv.setImageAlpha(255);
        dimIv.setVisibility(8);
        try { dimIv.setForceDarkAllowed(false); } catch (_) {}

        const clkCrossIv = ImageView.$new(ctx);
        clkCrossIv.setTag(JString.$new(TAG_CLOCK_CROSS));
        clkCrossIv.setScaleType(ScaleType.MATRIX.value);
        clkCrossIv.setImageAlpha(255);
        clkCrossIv.setVisibility(8);
        try { clkCrossIv.setForceDarkAllowed(false); } catch (_) {}

        const clkIv = ImageView.$new(ctx);
        clkIv.setTag(JString.$new(TAG_CLOCK));
        clkIv.setScaleType(ScaleType.MATRIX.value);
        clkIv.setImageAlpha(255);
        try { clkIv.setForceDarkAllowed(false); } catch (_) {}

        container.addView(ivCross, 0, ViewGroupLP.$new(SCREEN_W, SCREEN_H));
        container.addView(iv, 1, ViewGroupLP.$new(SCREEN_W, SCREEN_H));
        container.addView(dimIv, 2, ViewGroupLP.$new(SCREEN_W, SCREEN_H));
        container.addView(clkCrossIv, 3, ViewGroupLP.$new(SCREEN_W, CLOCK_H));
        container.addView(clkIv, 4, ViewGroupLP.$new(SCREEN_W, CLOCK_H));

        wpCrossViewRef = Java.retain(ivCross);
        wpViewRef = Java.retain(iv);
        dimViewRef = Java.retain(dimIv);
        clockCrossViewRef = Java.retain(clkCrossIv);
        clockViewRef = Java.retain(clkIv);

        sessionMins = 0;
        entryAnimPlayed = false;
        const cnt = Math.max(1, config.variant_count || 4);
        const sv = typeof config.start_variant === "number" ? config.start_variant : 1;
        currentVariant = ((sv % cnt) + cnt) % cnt;
        applyFrame(ctx, aodView, true, null, false);
    } catch (e) {
        send({ event: "inject_error", err: String(e), stack: e.stack ? String(e.stack) : "" });
    }
}

if (!globalThis.__z60uFullAodLoaded) {
    globalThis.__z60uFullAodLoaded = true;
    Java.perform(() => {

    const AodViewController = Java.use("com.android.systemui.doze.AodViewController");

    AodViewController.initAodView.overload("android.view.View").implementation = function (view) {
        this.initAodView(view);
        injectIntoAod(this, view);
    };

    AodViewController.loadAodContentStyle.implementation = function (styleData) {
        this.loadAodContentStyle(styleData);
        try {
            const aodView = this.mAodView.value;
            if (aodView && config.enabled) {
                prepareStockViewsForEditorialMode(this, aodView, true);
                positionNotificationStrip(aodView);
            }
        } catch (_) {}
    };

    // Synchronize fast-attack 240ms entry animation with stock AOD reveal & WakeLock (zero black-scrim occlusion!)
    AodViewController.startShowAodAnimation.overload("android.view.View", "int").implementation = function (view, dur) {
        if (view === null && wpViewRef && sparseActive && config.enabled) {
            const wasFpHold = activeWakeIsFpHold;
            const animDur = wasFpHold
                ? 32
                : (config.entry_anim_enabled ? Math.max(120, Math.min(600, config.entry_anim_ms || 240)) : 32);
            this.startShowAodAnimation(view, animDur);
            try {
                const scrim = this.mAodInoutAlphaView.value;
                if (scrim) {
                    setViewAlpha(scrim, 0.0);
                    scrim.setVisibility(4);
                }
                const aodView = this.mAodView.value;
                if (aodView) {
                    prepareStockViewsForEditorialMode(this, aodView, true);
                    positionNotificationStrip(aodView);
                }
                if (wasFpHold) {
                    // Returning directly to AOD after a failed UDFPS tap -> seamless zero-blink handoff!
                    aodFpSession = false;
                    setLockscreenSuppressed(null, false);
                    applyStaticTransforms(aodView);
                    entryAnimPlayed = true;
                    postToMainDelayed(() => { removeWakeOverlayImmediate(); }, 24);
                } else if (!playOneShotEntryAnimation(aodView)) {
                    applyStaticTransforms(aodView);
                }
            } catch (e) {
                send({ event: "show_anim_err", err: String(e) });
            }
            return;
        }
        this.startShowAodAnimation(view, dur);
    };

    AodViewController.changeAodContentVisibility.overload("boolean").implementation = function (dozing) {
        this.changeAodContentVisibility(dozing);
        try {
            if (!wpViewRef) return;
            if (!dozing) {
                hideOurViews();
                entryAnimPlayed = false;
            } else if (sparseActive && config.enabled && !entryAnimPlayed) {
                const aodView = this.mAodView.value;
                if (!playOneShotEntryAnimation(aodView)) {
                    applyStaticTransforms(aodView);
                }
            }
        } catch (_) {}
    };

    AodViewController.changeAodVisibility.overload("boolean").implementation = function (visible) {
        this.changeAodVisibility(visible);
        try {
            if (!wpViewRef) return;
            if (!visible) {
                hideOurViews();
                entryAnimPlayed = false;
            } else if (sparseActive && config.enabled) {
                applyStaticTransforms(this.mAodView.value);
            }
        } catch (_) {}
    };

    AodViewController.hideAodViewInner.implementation = function () {
        this.hideAodViewInner();
        hideOurViews();
        entryAnimPlayed = false;
    };

    AodViewController.backToAod.implementation = function () {
        entryAnimPlayed = false;
        this.backToAod();
    };

    // Eliminate stock 1000ms minute-tick position-change WakeLock & multi-frame animator!
    // Our discrete single-frame pixel-shift already shifts wallpaper + editorial clock + notifications together.
    AodViewController.startPositionChangeAnimation.implementation = function () {
        if (config.enabled && config.custom_editorial_clock && sparseActive) {
            return;
        }
        this.startPositionChangeAnimation();
    };

    AodViewController.dozeTimeTick.implementation = function () {
        this.dozeTimeTick();
        try {
            if (!wpViewRef) return;
            const ctx = wpViewRef.getContext();
            const aodView = this.mAodView.value;
            tickCount += 1;
            sessionMins += 1;

            if (sparseActive) {
                const bat = getBatteryInfo(ctx);
                accumulateAgingMinute(currentVariant, getEffectiveAlpha(), bat.temp);
                if (agingState && agingState.total_mins % 5 === 0) saveAgingState(ctx);
            }

            const autoRot = config.variant_auto_rotate !== false;
            const rot = Math.max(1, config.variant_rotate_mins || 5);
            const cnt = Math.max(1, config.variant_count || 4);
            let variantChanged = false;
            if (autoRot && cnt > 1 && sessionMins > 0 && sessionMins % rot === 0) {
                currentVariant = (currentVariant + 1) % cnt;
                variantChanged = true;
            }

            applyFrame(ctx, aodView, false, this, variantChanged);
        } catch (e) {
            send({ event: "tick_err", err: String(e) });
        }
    };

    AodViewController.onDreamingStopped.implementation = function () {
        try {
            const ctx = wpViewRef ? wpViewRef.getContext() : null;
            saveAgingState(ctx);
            // Spawn zero-flash AOD -> Screen-On sunlight bloom dissolve BEFORE AodWindow is removed!
            playWakeUpBloomTransition(ctx);
            for (const b of [dimBitmap, clockBitmap]) {
                if (b) { try { b.recycle(); } catch (_) {} }
            }
            if (wpBitmap && wpBitmap !== cachedWpBitmap && wpBitmap !== activeBloomWpBmp) {
                try { wpBitmap.recycle(); } catch (_) {}
            }
            wpBitmap = null;
            activeCrossWpBmp = null;
            dimBitmap = null;
            clockBitmap = null;
            wpViewRef = null;
            wpCrossViewRef = null;
            dimViewRef = null;
            clockViewRef = null;
            clockCrossViewRef = null;
            notifViewRef = null;
            sparseActive = false;
            entryAnimPlayed = false;
            send({ event: "session_ended", sessionMins: sessionMins, agingTotalMins: agingState ? agingState.total_mins : 0 });
        } catch (_) {}
        this.onDreamingStopped();
    };

    // Eliminate stock 4.3fps GIF render loop & 4s PLAY_AOD_GIF WakeLock!
    try {
        const StyleGif = Java.use("com.zte.feature.doze.nubia.style.gif.NubiaAodStyleGif");
        StyleGif.updateBackgroundView.implementation = function () {
            if (config.enabled && config.hide_stock_media) {
                try {
                    const bgv = this.mBgView.value;
                    if (bgv) bgv.setVisibility(8);
                } catch (_) {}
                return;
            }
            this.updateBackgroundView();
        };
    } catch (e) {
        send({ event: "warn", msg: "StyleGif hook skipped: " + e });
    }

    // Smooth Optical-Compensated AOD Auto-Brightness Transition + Intra-Band Lux Curve + Hysteresis
    // (Runs strictly inside stock DozeScreenBrightnessAdapt's existing 1000ms "lightsensor wakelock" -> 0 extra wakeups!)
    try {
        const BrightAdapt = Java.use("com.zte.adapt.mifavor.keyguard.DozeScreenBrightnessAdapt");

        BrightAdapt.computeBrightness.overload("int").implementation = function (lux) {
            let nextLevel = this.computeBrightness(lux);
            if (typeof lux === "number" && lux >= 0) {
                currentLux = lux;
            }
            if (config.enabled && sparseActive && entryAnimPlayed) {
                try {
                    const prevHw = this.mLightValue.value;
                    const midThr = Math.max(1, this.THREE_LEVEL_MIDDLE_LIGHT.value || 1);
                    // Anti-flicker hysteresis near band boundaries
                    if (prevHw === 1 && nextLevel === 0 && lux >= Math.max(1, Math.floor(midThr * 0.72))) {
                        nextLevel = 1;
                    } else if (prevHw === 2 && nextLevel === 1 && lux >= 780) {
                        nextLevel = 2;
                    }
                    // Smooth intra-band glide when lux shifts inside the same hardware DBV band
                    if ((nextLevel === -1 || nextLevel === prevHw) && wpViewRef && (prevHw === 0 || prevHw === 1 || prevHw === 2)) {
                        currentBlLevel = prevHw;
                        const targetWp = getEffectiveAlpha();
                        const curWp = getViewAlpha(wpViewRef, targetWp);
                        if (Math.abs(targetWp - curWp) >= 0.025) {
                            const PathInterpolator = Java.use("android.view.animation.PathInterpolator");
                            const ease = PathInterpolator.$new(0.25, 0.10, 0.25, 1.0);
                            wpViewRef.animate().cancel();
                            wpViewRef.animate().alpha(targetWp).setDuration(380).setInterpolator(ease).start();
                            if (clockViewRef && config.custom_editorial_clock) {
                                clockViewRef.animate().cancel();
                                clockViewRef.animate().alpha(getClockAlpha()).setDuration(380).setInterpolator(ease).start();
                            }
                        }
                    }
                } catch (_) {}
            }
            return nextLevel;
        };

        BrightAdapt.setLightValueToLcd.overload("int").implementation = function (level) {
            if (bypassBlHook) {
                return this.setLightValueToLcd(level);
            }
            if (level !== 0 && level !== 1 && level !== 2) {
                blRampSeq += 1;
                return this.setLightValueToLcd(level);
            }

            const oldLevel = currentBlLevel;
            if (!config.enabled || !sparseActive || !entryAnimPlayed || !wpViewRef || oldLevel === level ||
                (oldLevel !== 0 && oldLevel !== 1 && oldLevel !== 2)) {
                blRampSeq += 1;
                currentBlLevel = level;
                const res = this.setLightValueToLcd(level);
                try {
                    if (wpViewRef && sparseActive) setViewAlpha(wpViewRef, getEffectiveAlpha());
                    if (clockViewRef && sparseActive && config.custom_editorial_clock) setViewAlpha(clockViewRef, getClockAlpha());
                } catch (_) {}
                return res;
            }

            try {
                const seq = ++blRampSeq;
                const oldWpA = getViewAlpha(wpViewRef, getEffectiveAlpha());
                const oldClkA = clockViewRef ? getViewAlpha(clockViewRef, getClockAlpha()) : getClockAlpha();
                const oldNotifA = notifViewRef ? getViewAlpha(notifViewRef, 0.92) : 0.92;

                currentBlLevel = level;
                const targetWp = getEffectiveAlpha();
                const targetClk = getClockAlpha();
                const targetNotif = level === 0 ? 0.86 : (level === 1 ? 0.94 : 1.0);

                const PathInterpolator = Java.use("android.view.animation.PathInterpolator");
                const easeSmooth = PathInterpolator.$new(0.25, 0.10, 0.25, 1.0);

                if (level > oldLevel) {
                    // Dim -> Bright: Pre-attenuate software alpha to optically cancel the hardware DBV step-up,
                    // commit hardware DBV immediately, then smoothly ramp alpha up over 460ms!
                    const ratio = HW_GAMMA_WEIGHT[oldLevel] / HW_GAMMA_WEIGHT[level];
                    const startWp = Math.max(0.14, Math.min(targetWp, oldWpA * ratio));
                    const startClk = Math.max(0.20, Math.min(targetClk, oldClkA * ratio));
                    const startNotif = Math.max(0.24, Math.min(targetNotif, oldNotifA * ratio));

                    wpViewRef.animate().cancel();
                    setViewAlpha(wpViewRef, startWp);
                    if (clockViewRef && config.custom_editorial_clock) {
                        clockViewRef.animate().cancel();
                        setViewAlpha(clockViewRef, startClk);
                    }
                    if (notifViewRef) {
                        notifViewRef.animate().cancel();
                        setViewAlpha(notifViewRef, startNotif);
                    }

                    const res = this.setLightValueToLcd(level);

                    wpViewRef.animate().alpha(targetWp).setDuration(460).setInterpolator(easeSmooth).start();
                    if (clockViewRef && config.custom_editorial_clock) {
                        clockViewRef.animate().alpha(targetClk).setDuration(460).setInterpolator(easeSmooth).start();
                    }
                    if (notifViewRef) {
                        notifViewRef.animate().alpha(targetNotif).setDuration(460).setInterpolator(easeSmooth).start();
                    }
                    send({ event: "bl_smooth_ramp_up", from: oldLevel, to: level, startWp: startWp, targetWp: targetWp });
                    return res;
                } else {
                    // Bright -> Dim: Hold current hardware DBV for 420ms while smoothly dimming software alpha down
                    // to the optically matched brightness of the lower band, then commit hardware step-down seamlessly!
                    const ratio = HW_GAMMA_WEIGHT[level] / HW_GAMMA_WEIGHT[oldLevel];
                    const preDimWp = Math.max(0.12, Math.min(oldWpA, targetWp * ratio));
                    const preDimClk = Math.max(0.18, Math.min(oldClkA, targetClk * ratio));
                    const preDimNotif = Math.max(0.22, Math.min(oldNotifA, targetNotif * ratio));

                    wpViewRef.animate().cancel();
                    wpViewRef.animate().alpha(preDimWp).setDuration(420).setInterpolator(easeSmooth).start();
                    if (clockViewRef && config.custom_editorial_clock) {
                        clockViewRef.animate().cancel();
                        clockViewRef.animate().alpha(preDimClk).setDuration(420).setInterpolator(easeSmooth).start();
                    }
                    if (notifViewRef) {
                        notifViewRef.animate().cancel();
                        notifViewRef.animate().alpha(preDimNotif).setDuration(420).setInterpolator(easeSmooth).start();
                    }

                    const selfRef = Java.retain(this);
                    postToMainDelayed(() => {
                        if (seq !== blRampSeq || !sparseActive) return;
                        try {
                            if (wpViewRef) { wpViewRef.animate().cancel(); setViewAlpha(wpViewRef, targetWp); }
                            if (clockViewRef && config.custom_editorial_clock) {
                                clockViewRef.animate().cancel();
                                setViewAlpha(clockViewRef, targetClk);
                            }
                            if (notifViewRef) { notifViewRef.animate().cancel(); setViewAlpha(notifViewRef, targetNotif); }
                            bypassBlHook = true;
                            try {
                                selfRef.setLightValueToLcd(level);
                            } finally {
                                bypassBlHook = false;
                            }
                            send({ event: "bl_smooth_ramp_down_committed", from: oldLevel, to: level, targetWp: targetWp });
                        } catch (err) {
                            send({ event: "bl_ramp_down_err", err: String(err) });
                        }
                    }, 425);
                    return true;
                }
            } catch (e) {
                send({ event: "bl_sync_err", err: String(e) });
                return this.setLightValueToLcd(level);
            }
        };
    } catch (e) {
        send({ event: "warn", msg: "BrightAdapt hook skipped: " + e });
    }

    // Seamless Zero-Black / Zero-Lockscreen AOD Optical UDFPS Direct Unlock
    try {
        const FpFeature = Java.use("com.zte.feature.fingerprintlcd.FingerprintUnderLcdFeature");
        FpFeature.setAodAreameetStart.overload("boolean").implementation = function (z) {
            if (z && config.enabled && (sparseActive || activeWakeIsFpHold)) {
                aodFpSession = true;
                aodFpStartMs = Date.now();
            }
            this.setAodAreameetStart(z);
        };
    } catch (e) {
        send({ event: "warn", msg: "FpFeature hook skipped: " + e });
    }

    try {
        const BioCtrl = Java.use("com.android.systemui.statusbar.phone.BiometricUnlockController");
        BioCtrl.calculateModeForFingerprint.overload("boolean").implementation = function (isStrong) {
            let mode = this.calculateModeForFingerprint(isStrong);
            // BIOMETRIC_PRE_WAKEUP pre-wakes the screen before auth completes, tricking stock into MODE_UNLOCK_COLLAPSING (5).
            // Upgrade to MODE_WAKE_AND_UNLOCK (1) so Keyguard skips the Lockscreen collapse animation and unlocks directly!
            if (mode === 5 && config.enabled && aodFpSession && (Date.now() - aodFpStartMs) < 1800) {
                mode = 1;
            }
            return mode;
        };
        BioCtrl.startWakeAndUnlock.overload("int", "com.android.systemui.keyguard.shared.model.BiometricUnlockSource").implementation = function (mode, src) {
            if (mode === 3 && (aodFpSession || activeWakeIsFpHold)) {
                // Bouncer fallback (e.g. consecutive failed fingerprints) -> reveal Bouncer cleanly
                aodFpSession = false;
                setLockscreenSuppressed(null, false);
                releaseFpHoldOverlayToDesktop(180);
            }
            this.startWakeAndUnlock(mode, src);
        };
    } catch (e) {
        send({ event: "warn", msg: "BioCtrl hook skipped: " + e });
    }

    try {
        const BioAdapt = Java.use("com.zte.adapt.mifavor.keyguard.BiometricUnlockControllerAdapt");
        BioAdapt.onAuthFailedShowBounce.overload("boolean").implementation = function (show) {
            if (aodFpSession || activeWakeIsFpHold) {
                aodFpSession = false;
                setLockscreenSuppressed(null, false);
                releaseFpHoldOverlayToDesktop(180);
            }
            this.onAuthFailedShowBounce(show);
        };
    } catch (_) {}

    try {
        const CsAdapt = Java.use("com.zte.adapt.mifavor.statusbar.CentralSurfacesImplAdapt");
        CsAdapt.onStartedWakingUpFirst.implementation = function () {
            this.onStartedWakingUpFirst();
            if (config.enabled && (aodFpSession || isAodFingerprintPreWake())) {
                try {
                    const lrm = this.mLightRevealMaskView.value;
                    if (lrm) lrm.setVisibility(8);
                    setLockscreenSuppressed(this.getOwner(), true);
                } catch (_) {}
            }
        };
        CsAdapt.onFinishedWakingUp.implementation = function () {
            this.onFinishedWakingUp();
            if (config.enabled && (aodFpSession || activeWakeIsFpHold)) {
                try {
                    const lrm = this.mLightRevealMaskView.value;
                    if (lrm) lrm.setVisibility(8);
                    setLockscreenSuppressed(this.getOwner(), true);
                } catch (_) {}
            }
        };
    } catch (e) {
        send({ event: "warn", msg: "CsAdapt hook skipped: " + e });
    }

    try {
        const KgMgrAdapt = Java.use("com.zte.adapt.mifavor.keyguard.StatusBarKeyguardViewManagerAdapt");
        KgMgrAdapt.onHide.overload("com.android.systemui.shade.NotificationPanelViewController").implementation = function (npvc) {
            this.onHide(npvc);
            if (aodFpSession || activeWakeIsFpHold) {
                aodFpSession = false;
                const cs = this.getOwner() ? this.getOwner().getStatusBar() : null;
                // Wait 1 frame (20ms) for UdfpsMessageService IPC to hide FloatWindowBlackMaskView, then dissolve straight to Desktop!
                postToMainDelayed(() => {
                    releaseFpHoldOverlayToDesktop(195);
                }, 20);
                postToMainDelayed(() => {
                    setLockscreenSuppressed(cs, false);
                }, 90);
            }
        };
    } catch (e) {
        send({ event: "warn", msg: "KgMgrAdapt hook skipped: " + e });
    }

    reloadConfigAndPalette();
    send({ event: "full_aod_v2_ready", font: config.clock_font, variant: config.start_variant });
    });
}
