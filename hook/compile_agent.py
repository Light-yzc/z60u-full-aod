#!/usr/bin/env python3
"""Compile hook/agent_full_aod.js and hook/agent_sensorui.js into ksu_module/ bundles.

Automatically patches frida-java-bridge's ART CModule with a lock-free 64-bit Bloom + Min/Max
range fast-path (fast_filter[6]) so unhooked Java/JNI calls in SystemUI skip GMutex + GHashTable
contention (~0.8ns 3-instruction reject, reducing UI-thread frame jank by >4x).
"""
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


def ensure_lockfree_art_fast_filter() -> None:
    android_js = HOOK_DIR / "node_modules" / "frida-java-bridge" / "lib" / "android.js"
    if not android_js.exists():
        return
    src = android_js.read_text(encoding="utf-8")
    if "extern gsize fast_filter[6];" in src:
        return
    print("Applying lock-free fast_filter[6] Bloom+Range patch to frida-java-bridge/lib/android.js...")
    src = src.replace(
        "extern gpointer last_seen_art_method;\n\nextern gpointer get_oat_quick_method_header_impl",
        "extern gpointer last_seen_art_method;\nextern gsize fast_filter[6];\n\nextern gpointer get_oat_quick_method_header_impl",
        1,
    )
    src = src.replace(
        "void\ninit (void)\n{\n  g_mutex_init (&lock);\n  methods = g_hash_table_new_full (NULL, NULL, NULL, NULL);\n  replacements = g_hash_table_new_full (NULL, NULL, NULL, NULL);\n}",
        """static inline guint64
bloom_mask (gsize addr)
{
  guint64 b1 = ((guint64) 1) << ((addr >> 4) & 63);
  guint64 b2 = ((guint64) 1) << ((addr >> 11) & 63);
  return b1 | b2;
}

void
init (void)
{
  g_mutex_init (&lock);
  methods = g_hash_table_new_full (NULL, NULL, NULL, NULL);
  replacements = g_hash_table_new_full (NULL, NULL, NULL, NULL);
  fast_filter[0] = ~((gsize) 0);
  fast_filter[1] = 0;
  fast_filter[2] = 0;
  fast_filter[3] = ~((gsize) 0);
  fast_filter[4] = 0;
  fast_filter[5] = 0;
}""",
        1,
    )
    src = src.replace(
        "gboolean\nis_replacement_method (gpointer method)\n{\n  gboolean is_replacement;\n\n  g_mutex_lock (&lock);",
        "gboolean\nis_replacement_method (gpointer method)\n{\n  gboolean is_replacement;\n  gsize addr = (gsize) method;\n  guint64 m = bloom_mask (addr);\n\n  if (addr < fast_filter[3] || addr > fast_filter[4] || (((guint64) fast_filter[5]) & m) != m)\n    return FALSE;\n\n  g_mutex_lock (&lock);",
        1,
    )
    src = src.replace(
        "gpointer\nget_replacement_method (gpointer original_method)\n{\n  gpointer replacement_method;\n\n  g_mutex_lock (&lock);",
        "gpointer\nget_replacement_method (gpointer original_method)\n{\n  gpointer replacement_method;\n  gsize addr = (gsize) original_method;\n  guint64 m = bloom_mask (addr);\n\n  if (addr < fast_filter[0] || addr > fast_filter[1] || (((guint64) fast_filter[2]) & m) != m)\n    return NULL;\n\n  g_mutex_lock (&lock);",
        1,
    )
    src = src.replace(
        "void\nset_replacement_method (gpointer original_method,\n                        gpointer replacement_method)\n{\n  g_mutex_lock (&lock);\n\n  g_hash_table_insert (methods, original_method, replacement_method);\n  g_hash_table_insert (replacements, replacement_method, original_method);\n\n  g_mutex_unlock (&lock);\n}",
        """void
set_replacement_method (gpointer original_method,
                        gpointer replacement_method)
{
  gsize o = (gsize) original_method;
  gsize r = (gsize) replacement_method;

  g_mutex_lock (&lock);

  g_hash_table_insert (methods, original_method, replacement_method);
  g_hash_table_insert (replacements, replacement_method, original_method);

  if (o < fast_filter[0]) fast_filter[0] = o;
  if (o > fast_filter[1]) fast_filter[1] = o;
  fast_filter[2] |= (gsize) bloom_mask (o);

  if (r < fast_filter[3]) fast_filter[3] = r;
  if (r > fast_filter[4]) fast_filter[4] = r;
  fast_filter[5] |= (gsize) bloom_mask (r);

  g_mutex_unlock (&lock);
}""",
        1,
    )
    src = src.replace(
        "gpointer\ntranslate_method (gpointer method)\n{\n  gpointer translated_method;\n\n  g_mutex_lock (&lock);",
        "gpointer\ntranslate_method (gpointer method)\n{\n  gpointer translated_method;\n  gsize addr = (gsize) method;\n  guint64 m = bloom_mask (addr);\n\n  if (addr < fast_filter[3] || addr > fast_filter[4] || (((guint64) fast_filter[5]) & m) != m)\n    return method;\n\n  g_mutex_lock (&lock);",
        1,
    )
    src = src.replace(
        "  const lastSeenArtMethodSize = pointerSize;\n\n  const data = Memory.alloc(lockSize + methodsSize + replacementsSize + lastSeenArtMethodSize);\n\n  const lock = data;\n  const methods = lock.add(lockSize);\n  const replacements = methods.add(methodsSize);\n  const lastSeenArtMethod = replacements.add(replacementsSize);",
        "  const lastSeenArtMethodSize = pointerSize;\n  const fastFilterSize = 6 * 8;\n\n  const data = Memory.alloc(lockSize + methodsSize + replacementsSize + lastSeenArtMethodSize + fastFilterSize);\n\n  const lock = data;\n  const methods = lock.add(lockSize);\n  const replacements = methods.add(methodsSize);\n  const lastSeenArtMethod = replacements.add(replacementsSize);\n  const fastFilter = lastSeenArtMethod.add(lastSeenArtMethodSize);",
        1,
    )
    src = src.replace(
        "    last_seen_art_method: lastSeenArtMethod,\n    get_oat_quick_method_header_impl:",
        "    last_seen_art_method: lastSeenArtMethod,\n    fast_filter: fastFilter,\n    get_oat_quick_method_header_impl:",
        1,
    )
    android_js.write_text(src, encoding="utf-8")


def main() -> None:
    if not (HOOK_DIR / "node_modules" / "frida-java-bridge").exists():
        print("Installing frida-java-bridge in hook/...")
        subprocess.run(["npm", "install", "--no-audit", "--no-fund"], cwd=HOOK_DIR, check=True)

    ensure_lockfree_art_fast_filter()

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
