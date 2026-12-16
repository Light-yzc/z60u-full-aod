#!/system/bin/sh
# Zero-wakeup KernelSU PID Watchdog + Authenticated Companion App IPC Bridge
# - Watchdog uses CLOCK_MONOTONIC sleep (freezes during SoC suspend -> ZERO Deep-Sleep wakeups!)
# - RootBridgeServer blocks strictly on LocalServerSocket.accept() (0% CPU, 0 timers, 0 wakeups!)
MODDIR="${0%/*}"
PIDFILE="/dev/z60u_aod_injected_pid"
WD_PIDFILE="/dev/z60u_aod_watchdog.pid"
BR_PIDFILE="/dev/z60u_aod_bridge.pid"
INJECTOR="$MODDIR/bin/frida-inject"
BUNDLE="$MODDIR/agent_bundle.js"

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

while true; do
    if [ ! -f "$MODDIR/disable" ]; then
        ensure_bridge
        if [ -x "$INJECTOR" ] && [ -f "$BUNDLE" ]; then
            SPID="$(pidof com.android.systemui)"
            OLD_PID="$(cat "$PIDFILE" 2>/dev/null)"
            if [ -n "$SPID" ] && [ "$SPID" != "$OLD_PID" ]; then
                sleep 3
                SPID2="$(pidof com.android.systemui)"
                if [ "$SPID" = "$SPID2" ]; then
                    "$INJECTOR" -p "$SPID" -s "$BUNDLE" --eternalize >/data/local/tmp/z60u_aod_inject.log 2>&1
                    if [ "$?" = "0" ]; then
                        echo "$SPID" > "$PIDFILE"
                    fi
                fi
            fi
        fi
    fi
    sleep 25
done
