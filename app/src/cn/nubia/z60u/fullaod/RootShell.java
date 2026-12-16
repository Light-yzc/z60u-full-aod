package cn.nubia.z60u.fullaod;

import android.net.LocalSocket;
import android.net.LocalSocketAddress;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;

public class RootShell {
    public static class ExecResult {
        public final int code;
        public final String stdout;
        public final String stderr;

        public ExecResult(int code, String stdout, String stderr) {
            this.code = code;
            this.stdout = stdout;
            this.stderr = stderr;
        }
    }

    /**
     * Primary path: Instant authenticated IPC to KernelSU Module RootBridgeServer (@z60u_full_aod_bridge).
     * Works out-of-the-box without requiring manual su toggle in KernelSU Manager!
     */
    public static ExecResult callBridge(String command) {
        try (LocalSocket sock = new LocalSocket()) {
            sock.connect(new LocalSocketAddress(RootBridgeServer.SOCKET_NAME, LocalSocketAddress.Namespace.ABSTRACT));
            sock.setSoTimeout(15000);
            OutputStreamWriter bw = new OutputStreamWriter(sock.getOutputStream(), StandardCharsets.UTF_8);
            bw.write(command + "\n");
            bw.flush();
            BufferedReader br = new BufferedReader(new InputStreamReader(sock.getInputStream(), StandardCharsets.UTF_8));
            String line = br.readLine();
            if (line != null && line.startsWith("OK:")) {
                return new ExecResult(0, line, "");
            }
            return new ExecResult(1, "", line != null ? line : "Empty response");
        } catch (Throwable t) {
            return new ExecResult(-1, "", String.valueOf(t));
        }
    }

    public static ExecResult runSu(String script) {
        try {
            Process p = new ProcessBuilder("su").start();
            try (OutputStream os = p.getOutputStream()) {
                os.write((script + "\nexit\n").getBytes(StandardCharsets.UTF_8));
                os.flush();
            }
            StringBuilder out = new StringBuilder();
            StringBuilder err = new StringBuilder();
            Thread tErr = new Thread(() -> {
                try (BufferedReader br = new BufferedReader(new InputStreamReader(p.getErrorStream(), StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = br.readLine()) != null) err.append(line).append('\n');
                } catch (Throwable ignored) {}
            });
            tErr.start();
            try (BufferedReader br = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = br.readLine()) != null) out.append(line).append('\n');
            }
            tErr.join(2000);
            int code = p.waitFor();
            return new ExecResult(code, out.toString().trim(), err.toString().trim());
        } catch (Throwable t) {
            return new ExecResult(-1, "", String.valueOf(t));
        }
    }
}
