#!/usr/bin/env python3
"""Compile hook/agent_full_aod.js and hook/agent_sensorui.js into ksu_module/ bundles.

Automatically patches frida-java-bridge/lib/android.js with:
  1. Disable OpenjdkJvmTi (`temporaryApi.jvmti = null`) on Android ART so `libopenjdkjvmti.so`
     (`kArtTiVersion = 0x70010200`) is NEVER loaded into non-debuggable processes (`SystemUI` /
     `sensorservice`), preventing `Runtime::DeoptimizeBootImage()` + C++ `ExecuteSwitchImplCpp`
     + `HaveLocalsChanged()` deoptimization!
  2. LSPlant-style In-Place kAccNative Method Swap for pure Java methods (Android 11+ / API >= 30):
     hooks target ArtMethods directly in-place via quickGenericJniTrampoline + cloned backup ArtMethod
     with ZERO global libart.so call-path hooks.
  3. Lock-free 64-bit Bloom + Min/Max range fast-path (fast_filter[6]) inside CModule.
"""
import pathlib
import shutil
import subprocess
import frida

ROOT = pathlib.Path(__file__).resolve().parent.parent
HOOK_DIR = ROOT / "hook"
KSU_DIR = ROOT / "ksu_module"
PATCHED_ANDROID_JS = HOOK_DIR / "patches" / "frida_java_bridge_android.js"

TARGETS = [
    ("agent_full_aod.js", KSU_DIR / "agent_bundle.js"),
    ("agent_sensorui.js", KSU_DIR / "agent_sensorui_bundle.js"),
]


def ensure_high_perf_art_patches() -> None:
    android_js = HOOK_DIR / "node_modules" / "frida-java-bridge" / "lib" / "android.js"
    if not android_js.exists():
        return
    src = android_js.read_text(encoding="utf-8")
    required = (
        "temporaryApi.jvmti = null;",
        "this.backupMethodId = backupMethodId;",
        "extern gsize fast_filter[6];",
    )
    if all(token in src for token in required):
        return
    if PATCHED_ANDROID_JS.exists():
        shutil.copyfile(PATCHED_ANDROID_JS, android_js)
        print("Applied zero-JVMTI + zero-global-hook LSPlant patch to frida-java-bridge/lib/android.js")
        return
    raise RuntimeError(
        "frida-java-bridge/lib/android.js is missing the zero-JVMTI + LSPlant + fast_filter patch."
    )


def main() -> None:
    if not (HOOK_DIR / "node_modules" / "frida-java-bridge").exists():
        print("Installing frida-java-bridge in hook/...")
        subprocess.run(["npm", "install", "--no-audit", "--no-fund"], cwd=HOOK_DIR, check=True)

    ensure_high_perf_art_patches()

    for entry, out_path in TARGETS:
        compiler = frida.Compiler()
        compiler.on("diagnostics", lambda diag: print(f"DIAG ({entry}):", diag))
        bundle = compiler.build(
            entry,
            project_root=str(HOOK_DIR),
            compression="terser",
        )
        out_path.write_text(bundle, encoding="utf-8")
        print(f"Compiled {out_path} ({out_path.stat().st_size:,} bytes)")


if __name__ == "__main__":
    main()
