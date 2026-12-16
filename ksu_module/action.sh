#!/system/bin/sh
MODDIR="${0%/*}"
CACHE="/data/theme/diyaod/z60u_full_aod"
CFG="$CACHE/config.json"
PIDFILE="/dev/z60u_aod_injected_pid"

echo "=== Z60 Ultra Full-Screen Sparse AOD ==="
echo "lcd_state=$(cat /proc/driver/lcd_state 2>/dev/null) aod_bl=$(cat /proc/driver/lcd_aod_bl 2>/dev/null)"
echo "temp=$(cat /sys/class/power_supply/battery/temp 2>/dev/null) cap=$(cat /sys/class/power_supply/battery/capacity 2>/dev/null)%"
AGING="/data/user_de/0/com.android.systemui/files/z60u_aging_proxy.json"
if [ -f "$AGING" ]; then
    echo "aging_proxy: $(head -c 120 "$AGING")..."
fi

# Cycle clean clock font: CNZH_Light (clean modern sans) <-> HYZhengYuan-Regular (rounded sans) <-> ZrozhaOne (serif)
if [ -f "$CFG" ]; then
    if grep -q "CNZH_Light.ttf" "$CFG"; then
        sed -i 's|/system/fonts/CNZH_Light.ttf|/system/fonts/HYZhengYuan-Regular.ttf|g' "$CFG"
        echo "Switched clock font -> HYZhengYuan-Regular (Clean Rounded Sans)"
    elif grep -q "HYZhengYuan-Regular.ttf" "$CFG"; then
        sed -i 's|/system/fonts/HYZhengYuan-Regular.ttf|/system/fonts/Roboto-Regular.ttf|g' "$CFG"
        echo "Switched clock font -> Roboto-Regular (Classic Android Sans)"
    else
        sed -i 's|/system/fonts/Roboto-Regular.ttf|/system/fonts/CNZH_Light.ttf|g' "$CFG"
        echo "Switched clock font -> CNZH_Light (Clean Light Sans)"
    fi
    chown system:system "$CFG"
    chmod 0644 "$CFG"
    chcon u:object_r:nubia_theme_data_file:s0 "$CFG" 2>/dev/null
    echo "Takes effect automatically on next screen-off (lock)!"
fi

# Inject only if SystemUI PID has not yet been injected
SPID="$(pidof com.android.systemui)"
OLD_PID="$(cat "$PIDFILE" 2>/dev/null)"
if [ -x "$MODDIR/bin/frida-inject" ] && [ -n "$SPID" ] && [ "$OLD_PID" != "$SPID" ]; then
    "$MODDIR/bin/frida-inject" -p "$SPID" -s "$MODDIR/agent_bundle.js" --eternalize >/data/local/tmp/z60u_aod_inject.log 2>&1 &
    echo "$SPID" > "$PIDFILE"
    echo "Injected standalone into SystemUI ($SPID)"
else
    echo "SystemUI ($SPID) already active (config reloads automatically on next lock)"
fi
