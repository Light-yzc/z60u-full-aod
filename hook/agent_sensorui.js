import Java from "frida-java-bridge";

const CONFIG_PATH = "/data/theme/diyaod/z60u_full_aod/config.json";

function readAodConfig() {
    try {
        const JFile = Java.use("java.io.File");
        const FileInputStream = Java.use("java.io.FileInputStream");
        const JString = Java.use("java.lang.String");
        const f = JFile.$new(CONFIG_PATH);
        if (!f.exists()) return { enabled: true, aod_fp_wake_to_lockscreen: true };
        const len = Number(f.length());
        if (len <= 0 || len > 65536) return { enabled: true, aod_fp_wake_to_lockscreen: true };
        const fis = FileInputStream.$new(f);
        const buf = Java.array("byte", new Array(len).fill(0));
        fis.read(buf);
        fis.close();
        const txt = String(JString.$new(buf, "UTF-8"));
        const cfg = JSON.parse(txt);
        return {
            enabled: cfg.enabled !== false,
            aod_fp_wake_to_lockscreen: cfg.aod_fp_wake_to_lockscreen !== false
        };
    } catch (_) {
        return { enabled: true, aod_fp_wake_to_lockscreen: true };
    }
}

if (!globalThis.__z60uSensorUiLoaded_v2) {
    globalThis.__z60uSensorUiLoaded_v2 = true;
    Java.perform(() => {
        try {
            const FloatWindowManager = Java.use("com.fingerprint.sensorservice.view.FloatWindowManager");
            const FingerprintStateMachine = Java.use("com.fingerprint.sensorservice.manager.FingerprintStateMachine");
            const StateEnum = Java.use("com.fingerprint.sensorservice.manager.FingerprintStateMachine$State");
            const UdfpsMessageService = Java.use("com.fingerprint.sensorservice.UdfpsMessageService");
            const SensorKgMgr = Java.use("com.fingerprint.sensorservice.manager.KeyguardManager");
            const KeyguardUtils = Java.use("com.fingerprint.sensorservice.utils.KeyguardUtils");
            const SystemClock = Java.use("android.os.SystemClock");

            // 1. Always suppress the opaque black mask window (Window #12) when Full AOD is enabled
            FloatWindowManager.showBlackMaskView.implementation = function () {
                const cfg = readAodConfig();
                if (cfg.enabled) {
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

            // 2. Prevent SystemUI from entering AOD black-scrim unlock mode when waking to Lockscreen
            SensorKgMgr.setAodAreameetStart.overload("boolean").implementation = function (isStart) {
                const cfg = readAodConfig();
                if (isStart && cfg.enabled && cfg.aod_fp_wake_to_lockscreen) {
                    return this.setAodAreameetStart(false);
                }
                return this.setAodAreameetStart(isStart);
            };

            // 3. Touching UDFPS while in AOD -> Pure zero-HBM wake into Color Lockscreen!
            //    - Skips Global HBM (DBV=4095) & Fingerprint_MaskView dark veil during wake
            //    - Keeps FingerprintStateMachine in INITIALIZED so Lockscreen UDFPS is immediately ready
            //      to unlock once the Monochrome -> Full-Color Lockscreen bloom lands!
            FingerprintStateMachine.handleTpActionDownState.overload("boolean").implementation = function (isAodDown) {
                const cfg = readAodConfig();
                if (cfg.enabled && cfg.aod_fp_wake_to_lockscreen) {
                    try {
                        const handlerObj = this.mStateHandler.value;
                        if (handlerObj && UdfpsMessageService.class.isInstance(handlerObj)) {
                            const svc = Java.cast(handlerObj, UdfpsMessageService);
                            const inDoze = Boolean(isAodDown || svc.mIsDoze.value);
                            if (inDoze) {
                                const kgMgr = svc.mKeyguardManager.value;
                                const kgShowing = kgMgr ? Boolean(kgMgr.getKeyguardShowing()) : true;
                                const fpDisabled = Boolean(svc.isFingerprintDisabled.value);
                                if (!fpDisabled && kgShowing) {
                                    const pm = svc.mPowerManager.value;
                                    if (pm) {
                                        try {
                                            if (KeyguardUtils.isNewUdfps()) {
                                                KeyguardUtils.preSetDisplayPowerMode(pm, 2);
                                            }
                                        } catch (_) {}
                                        pm.wakeUp(SystemClock.uptimeMillis(), 4, "android.policy:BIOMETRIC_PRE_WAKEUP");
                                    }
                                    try {
                                        if (kgMgr) kgMgr.setAodAreameetStart(false);
                                    } catch (_) {}
                                }
                                // Ensure state stays INITIALIZED (not WAITTING/AUTHENTICATE) for clean Lockscreen UDFPS handoff
                                if (this.getState() === StateEnum.WAITTING.value) {
                                    this.mState.value = StateEnum.INITIALIZED.value;
                                }
                                send({ event: "aod_fp_pure_wake_to_lockscreen", isAodDown: isAodDown });
                                return;
                            }
                        }
                    } catch (err) {
                        send({ event: "aod_fp_wake_err", err: String(err) });
                    }
                }
                return this.handleTpActionDownState(isAodDown);
            };

            send({ event: "z60u_sensorui_hook_v2_ready" });
        } catch (e) {
            send({ event: "z60u_sensorui_hook_err", err: String(e) });
        }
    });
}
