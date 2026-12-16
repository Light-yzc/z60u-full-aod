#!/usr/bin/env python3
"""Compile hook/agent_full_aod.js -> ksu_module/agent_bundle.js using frida.Compiler."""
import pathlib
import subprocess
import frida

ROOT = pathlib.Path(__file__).resolve().parent.parent
HOOK_DIR = ROOT / "hook"
OUT_PATH = ROOT / "ksu_module" / "agent_bundle.js"


def main() -> None:
    if not (HOOK_DIR / "node_modules" / "frida-java-bridge").exists():
        print("Installing frida-java-bridge in hook/...")
        subprocess.run(["npm", "install", "--no-audit", "--no-fund"], cwd=HOOK_DIR, check=True)

    compiler = frida.Compiler()
    compiler.on("diagnostics", lambda diag: print("DIAG:", diag))
    bundle = compiler.build(
        "agent_full_aod.js",
        project_root=str(HOOK_DIR),
        compression="terser",
    )
    OUT_PATH.write_text(bundle, encoding="utf-8")
    print(f"Compiled {OUT_PATH} ({OUT_PATH.stat().st_size:,} bytes)")


if __name__ == "__main__":
    main()
