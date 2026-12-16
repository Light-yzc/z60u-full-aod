#!/usr/bin/env python3
"""Compile hook/agent_full_aod.js and hook/agent_sensorui.js into ksu_module/ bundles."""
import pathlib
import subprocess
import frida

ROOT = pathlib.Path(__file__).resolve().parent.parent
HOOK_DIR = ROOT / "hook"
KSU_DIR = ROOT / "ksu_module"

TARGETS = [
    ("agent_full_aod.js", KSU_DIR / "agent_bundle.js"),
    ("agent_sensorui.js", KSU_DIR / "agent_sensorui_bundle.js"),
]


def main() -> None:
    if not (HOOK_DIR / "node_modules" / "frida-java-bridge").exists():
        print("Installing frida-java-bridge in hook/...")
        subprocess.run(["npm", "install", "--no-audit", "--no-fund"], cwd=HOOK_DIR, check=True)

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
