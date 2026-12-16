#!/system/bin/sh
# Zero-wakeup KernelSU Dual-Process PID Watchdog + Authenticated Companion App IPC Bridge
# - Monitors & eternalize-injects com.android.systemui (Full AOD + Smooth Brightness + Bloom)
#   AND com.fingerprint.sensorservice (Suppresses FloatWindowBlackMaskView during AOD UDFPS wake)
# - Uses CLOCK_MONOTONIC sleep (freezes during SoC suspend -> ZERO Deep-Sleep wakeups!)
MODDIR="${0%/*}"
PIDFILE="/dev/z60u_aod_injected_pid"
FP_PIDFILE="/dev/z60u_sensorui_injected_pid"
WD_PIDFILE="/dev/z60u_aod_watchdog.pid"
BR_PIDFILE="/dev/z60u_aod_bridge.pid"
INJECTOR="$MODDIR/bin/frida-inject"
BUNDLE="$MODDIR/agent_bundle.js"
FP_BUNDLE="$MODDIR/agent_sensorui_bundle.js"

if [ -f "$WD_PIDFILE" ]; then
    OLD_WD="$(cat "$WD_PIDFILE" 2>/dev/null)"
    if [ -n "$OLD_WD" ] && [ "$OLD_WD" != "$$" ] && kill -0 "$OLD_WD" 2>/dev/null; then
        exit 0
    fi
fi
echo "$$" > "$WD_PIDFILE"

ensure_bridge() {
    BPID="$(cat "$BR_PIDFILE" 2>/dev/null)"
    if [ -n "$BPID" ] && kill -0 "$BPID" 2>/dev/null; then
        return
    fi
    APK_PATH="$(pm path cn.nubia.z60u.fullaod 2>/dev/null | head -n 1 | cut -d: -f2)"
    if [ -n "$APK_PATH" ] && [ -f "$APK_PATH" ]; then
        CLASSPATH="$APK_PATH" nohup app_process /system/bin --nice-name=z60u_aod_bridge cn.nubia.z60u.fullaod.RootBridgeServer >/data/local/tmp/z60u_aod_bridge.log 2>&1 &
        echo "$!" > "$BR_PIDFILE"
    fi
}

inject_if_needed() {
    PROC_NAME="$1"
    SCRIPT_PATH="$2"
    TRACK_FILE="$3"
    LOG_PATH="$4"

    [ -x "$INJECTOR" ] && [ -f "$SCRIPT_PATH" ] || return
    TPID="$(pidof "$PROC_NAME")"
    OLD_TPID="$(cat "$TRACK_FILE" 2>/dev/null)"
    if [ -n "$TPID" ] && [ "$TPID" != "$OLD_TPID" ]; then
        sleep 5
        TPID2="$(pidof "$PROC_NAME")"
        if [ "$TPID" = "$TPID2" ]; then
            "$INJECTOR" -p "$TPID" -s "$SCRIPT_PATH" --eternalize >"$LOG_PATH" 2>&1
            if [ "$?" = "0" ]; then
                echo "$TPID" > "$TRACK_FILE"
            fi
        fi
    fi
}

while true; do
    if [ ! -f "$MODDIR/disable" ]; then
        ensure_bridge
        inject_if_needed "com.android.systemui" "$BUNDLE" "$PIDFILE" "/data/local/tmp/z60u_aod_inject.log"
        inject_if_needed "com.fingerprint.sensorservice" "$FP_BUNDLE" "$FP_PIDFILE" "/data/local/tmp/z60u_sensorui_inject.log"
    fi
    sleep 25
done
