package cn.nubia.z60u.fullaod;

import android.net.Credentials;
import android.net.LocalServerSocket;
import android.net.LocalSocket;
import android.system.Os;
import android.system.StructStat;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;

/**
 * Zero-wakeup KernelSU Module Companion IPC Server.
 * Launched by /data/adb/modules/z60u_full_aod/watchdog.sh via app_process.
 * Blocks strictly on LocalServerSocket.accept() (0% CPU, 0 timers, 0 Deep-Sleep wakeups)
 * and authenticates peer UID == cn.nubia.z60u.fullaod so the companion App works
 * out-of-the-box with zero manual root setup!
 */
public class RootBridgeServer {
    public static final String SOCKET_NAME = "z60u_full_aod_bridge";
    private static final String PKG = "cn.nubia.z60u.fullaod";
    private static final String APP_DATA_DIR = "/data/user/0/" + PKG;
    private static final String CACHE_DIR = "/data/theme/diyaod/z60u_full_aod";
    private static final String MOD_DIR = "/data/adb/modules/z60u_full_aod";

    public static void main(String[] args) {
        try {
            LocalServerSocket server = new LocalServerSocket(SOCKET_NAME);
            System.out.println("Z60U RootBridgeServer listening on @" + SOCKET_NAME);
            while (true) {
                final LocalSocket client = server.accept();
                new Thread(() -> handleClient(client)).start();
            }
        } catch (Throwable t) {
            System.err.println("RootBridgeServer exit: " + t);
            System.exit(1);
        }
    }

    private static int getAllowedAppUid() {
        try {
            StructStat st = Os.stat(APP_DATA_DIR);
            return st.st_uid;
        } catch (Throwable ignored) {
            return -1;
        }
    }

    private static void handleClient(LocalSocket sock) {
        try (LocalSocket s = sock;
             BufferedReader br = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8));
             OutputStreamWriter bw = new OutputStreamWriter(s.getOutputStream(), StandardCharsets.UTF_8)) {
            Credentials cred = s.getPeerCredentials();
            int peerUid = cred.getUid();
            int allowedUid = getAllowedAppUid();
            if (peerUid != 0 && peerUid != 2000 && (allowedUid < 10000 || peerUid != allowedUid)) {
                bw.write("ERR:UNAUTHORIZED_UID_" + peerUid + "\n");
                bw.flush();
                return;
            }

            String cmd = br.readLine();
            if (cmd == null) return;
            cmd = cmd.trim();
            String resp;

            if ("STATUS".equals(cmd)) {
                resp = runSh(
                        "echo OK:UID=$(id -u) " +
                        "SPID=$(pidof com.android.systemui) " +
                        "IPID=$(cat /dev/z60u_aod_injected_pid 2>/dev/null) " +
                        "WALIVE=$([ -n \"$(cat /dev/z60u_aod_watchdog.pid 2>/dev/null)\" ] && kill -0 $(cat /dev/z60u_aod_watchdog.pid) 2>/dev/null && echo 1 || echo 0)"
                );
            } else if ("CAPTURE".equals(cmd)) {
                String dst = APP_DATA_DIR + "/files/last_captured_wp.png";
                String tag = RootWallpaperCapturer.captureToFile(dst);
                if (allowedUid >= 10000) {
                    try { Os.chown(dst, allowedUid, allowedUid); } catch (Throwable ignored) {}
                }
                resp = "OK:" + tag;
            } else if ("DEPLOY".equals(cmd)) {
                String stage = APP_DATA_DIR + "/files/stage";
                resp = runSh(
                        "mkdir -p " + CACHE_DIR + " " + MOD_DIR + "/variants && " +
                        "cp -f '" + stage + "'/variant_*.png " + CACHE_DIR + "/ && " +
                        "if [ -f '" + stage + "'/wallpaper_gray.jpg ]; then cp -f '" + stage + "'/wallpaper_gray.jpg " + CACHE_DIR + "/ && cp -f '" + stage + "'/wallpaper_gray.jpg " + MOD_DIR + "/variants/; fi && " +
                        "cp -f '" + stage + "'/palette.json '" + stage + "'/variant_tile_rgb.json '" + stage + "'/config.json " + CACHE_DIR + "/ && " +
                        "cp -f '" + stage + "'/variant_*.png '" + stage + "'/palette.json '" + stage + "'/variant_tile_rgb.json " + MOD_DIR + "/variants/ && " +
                        "cp -f '" + stage + "'/config.json " + MOD_DIR + "/config.json && " +
                        "chown -R system:system " + CACHE_DIR + " && " +
                        "chmod 0755 " + CACHE_DIR + " && chmod 0644 " + CACHE_DIR + "/* && " +
                        "chcon -R u:object_r:nubia_theme_data_file:s0 " + CACHE_DIR + " 2>/dev/null && " +
                        "echo OK:DEPLOY_OK"
                );
            } else if ("SYNC_CONFIG".equals(cmd)) {
                String cfg = APP_DATA_DIR + "/files/config.json";
                resp = runSh(
                        "mkdir -p " + CACHE_DIR + " " + MOD_DIR + " && " +
                        "cp -f '" + cfg + "' " + CACHE_DIR + "/config.json && " +
                        "cp -f '" + cfg + "' " + MOD_DIR + "/config.json && " +
                        "chown system:system " + CACHE_DIR + "/config.json && " +
                        "chmod 0644 " + CACHE_DIR + "/config.json && " +
                        "chcon u:object_r:nubia_theme_data_file:s0 " + CACHE_DIR + "/config.json 2>/dev/null && " +
                        "echo OK:CONFIG_OK"
                );
            } else if ("REPAIR".equals(cmd)) {
                resp = runSh(
                        "SPID=$(pidof com.android.systemui); IPID=$(cat /dev/z60u_aod_injected_pid 2>/dev/null); " +
                        "if [ -n \"$SPID\" ] && [ \"$SPID\" != \"$IPID\" ] && [ -x " + MOD_DIR + "/bin/frida-inject ]; then " +
                        "  " + MOD_DIR + "/bin/frida-inject -p \"$SPID\" -s " + MOD_DIR + "/agent_bundle.js --eternalize >/data/local/tmp/z60u_aod_inject.log 2>&1 && echo \"$SPID\" > /dev/z60u_aod_injected_pid; " +
                        "fi; " +
                        "echo OK:REPAIR_OK:SPID=$SPID"
                );
            } else {
                resp = "ERR:UNKNOWN_CMD";
            }

            bw.write(resp.replace('\n', ' ') + "\n");
            bw.flush();
        } catch (Throwable t) {
            try {
                OutputStreamWriter bw = new OutputStreamWriter(sock.getOutputStream(), StandardCharsets.UTF_8);
                bw.write("ERR:" + t.getMessage() + "\n");
                bw.flush();
            } catch (Throwable ignored) {}
        }
    }

    private static String runSh(String cmd) throws Exception {
        Process p = new ProcessBuilder("/system/bin/sh", "-c", cmd).redirectErrorStream(true).start();
        StringBuilder sb = new StringBuilder();
        try (BufferedReader br = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = br.readLine()) != null) sb.append(line).append(' ');
        }
        p.waitFor();
        return sb.toString().trim();
    }
}
