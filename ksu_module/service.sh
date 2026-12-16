#!/system/bin/sh
MODDIR="${0%/*}"
CACHE="/data/theme/diyaod/z60u_full_aod"

# Apply official KernelSU module SELinux policy rule for companion App LocalSocket IPC
if [ -x /data/adb/ksud ] && [ -f "$MODDIR/sepolicy.rule" ]; then
    /data/adb/ksud sepolicy apply "$MODDIR/sepolicy.rule" >/dev/null 2>&1
fi

i=0
while [ "$i" -lt 60 ]; do
    SPID="$(pidof com.android.systemui)"
    [ -n "$SPID" ] && [ "$(getprop sys.boot_completed)" = "1" ] && break
    sleep 1
    i=$((i + 1))
done

mkdir -p "$CACHE"
[ -f "$CACHE/variant_0.png" ] || cp -f "$MODDIR"/variants/variant_*.png "$CACHE/" 2>/dev/null
[ -f "$CACHE/palette.json" ] || cp -f "$MODDIR"/variants/palette.json "$CACHE/" 2>/dev/null
[ -f "$CACHE/variant_tile_rgb.json" ] || cp -f "$MODDIR"/variants/variant_tile_rgb.json "$CACHE/" 2>/dev/null
[ -f "$CACHE/config.json" ] || cp -f "$MODDIR/config.json" "$CACHE/config.json"

chown -R system:system "$CACHE"
chmod 0755 "$CACHE"
chmod 0644 "$CACHE"/* 2>/dev/null
chcon -R u:object_r:nubia_theme_data_file:s0 "$CACHE" 2>/dev/null

# Restart watchdog cleanly so RootBridgeServer picks up latest APK path
if [ -f /dev/z60u_aod_watchdog.pid ]; then
    kill $(cat /dev/z60u_aod_watchdog.pid) 2>/dev/null
    rm -f /dev/z60u_aod_watchdog.pid
fi
if [ -f /dev/z60u_aod_bridge.pid ]; then
    kill $(cat /dev/z60u_aod_bridge.pid) 2>/dev/null
    rm -f /dev/z60u_aod_bridge.pid
fi

chmod 755 "$MODDIR/watchdog.sh" 2>/dev/null
nohup "$MODDIR/watchdog.sh" >/dev/null 2>&1 &
