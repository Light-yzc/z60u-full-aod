#!/system/bin/sh
MODDIR="${0%/*}"
CACHE="/data/theme/diyaod/z60u_full_aod"
CFG="$CACHE/config.json"
PIDFILE="/dev/z60u_aod_injected_pid"
FP_PIDFILE="/dev/z60u_sensorui_injected_pid"

echo "=== Z60 Ultra Full-Screen Neural Line-Art AOD ==="
echo "lcd_state=$(cat /proc/driver/lcd_state 2>/dev/null) aod_bl=$(cat /proc/driver/lcd_aod_bl 2>/dev/null)"
echo "temp=$(cat /sys/class/power_supply/battery/temp 2>/dev/null) cap=$(cat /sys/class/power_supply/battery/capacity 2>/dev/null)%"
echo "SystemUI PID=$(pidof com.android.systemui) (injected=$(cat "$PIDFILE" 2>/dev/null))"
echo "SensorUI PID=$(pidof com.fingerprint.sensorservice) (injected=$(cat "$FP_PIDFILE" 2>/dev/null))"
AGING="/data/user_de/0/com.android.systemui/files/z60u_aging_proxy.json"
if [ -f "$AGING" ]; then
    echo "aging_proxy: $(head -c 120 "$AGING")..."
fi
