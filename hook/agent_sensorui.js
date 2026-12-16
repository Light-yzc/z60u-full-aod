import Java from "frida-java-bridge";

const CONFIG_PATH = "/data/theme/diyaod/z60u_full_aod/config.json";

function isFullAodEnabled() {
    try {
        const JFile = Java.use("java.io.File");
        const FileInputStream = Java.use("java.io.FileInputStream");
        const JString = Java.use("java.lang.String");
        const f = JFile.$new(CONFIG_PATH);
        if (!f.exists()) return true;
        const len = Number(f.length());
        if (len <= 0 || len > 65536) return true;
        const fis = FileInputStream.$new(f);
        const buf = Java.array("byte", new Array(len).fill(0));
        fis.read(buf);
        fis.close();
        const txt = String(JString.$new(buf, "UTF-8"));
        const cfg = JSON.parse(txt);
        return cfg.enabled !== false;
    } catch (_) {
        return true;
    }
}

if (!globalThis.__z60uSensorUiLoaded) {
    globalThis.__z60uSensorUiLoaded = true;
    Java.perform(() => {
        try {
            try {
                const JClass = Java.use("java.lang.Class");
                const JThread = Java.use("java.lang.Thread");
                const FwmCls = Java.use("com.fingerprint.sensorservice.view.FloatWindowManager").class;
                JClass.forName("com.fingerprint.sensorservice.view.FloatWindowManager", true, FwmCls.getClassLoader());
                JThread.sleep(80);
            } catch (_) {}
            const FloatWindowManager = Java.use("com.fingerprint.sensorservice.view.FloatWindowManager");
            FloatWindowManager.showBlackMaskView.implementation = function () {
                if (isFullAodEnabled()) {
                    try {
                        const bmv = this.mBlackMaskView.value;
                        if (bmv) {
                            const rv = bmv.getRootView();
                            if (rv) rv.setVisibility(8);
                        }
                    } catch (_) {}
                    send({ event: "suppressed_sensorui_black_mask" });
                    return;
                }
                this.showBlackMaskView();
            };
            send({ event: "z60u_sensorui_hook_ready" });
        } catch (e) {
            send({ event: "z60u_sensorui_hook_err", err: String(e) });
        }
    });
}
