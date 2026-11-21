"""Build only the local keyboard/mouse adapter, using the pinned Dobby archive."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import subprocess

ROOT = Path(__file__).resolve().parents[1]
parser = argparse.ArgumentParser()
parser.add_argument("--ndk", default=os.environ.get("ANDROID_NDK_HOME") or os.environ.get("ANDROID_NDK_ROOT"),
                    help="Android NDK r27 path (or set ANDROID_NDK_HOME)")
args = parser.parse_args()
if not args.ndk:
    parser.error("--ndk or ANDROID_NDK_HOME is required")
compiler = Path(args.ndk) / "toolchains/llvm/prebuilt/windows-x86_64/bin/clang++.exe"
source = ROOT / "app/src/main/cpp"
vendor = ROOT / "third_party/dobby"
imgui = ROOT / "third_party/imgui"
output = ROOT / "app/src/main/jniLibs/arm64-v8a/libmihayou_input.so"
output.parent.mkdir(parents=True, exist_ok=True)
reports = ROOT / ".build/verification"
reports.mkdir(parents=True, exist_ok=True)
generated = ROOT / ".build/generated"
generated.mkdir(parents=True, exist_ok=True)
font = ROOT / "third_party/fonts/menu.otf"
glyphs = ROOT / "third_party/fonts/glyphs.json"
font_bytes = font.read_bytes()
codepoints = json.loads(glyphs.read_text(encoding="utf-8"))
ranges = []
for codepoint in codepoints:
    if ranges and codepoint == ranges[-1] + 1:
        ranges[-1] = codepoint
    else:
        ranges.extend((codepoint, codepoint))
(generated / "menu_font.h").write_text(
    "#pragma once\nstatic const unsigned char menuFont[] = {\n" +
    "\n".join(",".join(str(v) for v in font_bytes[i:i + 32]) + ","
              for i in range(0, len(font_bytes), 32)) +
    "\n};\nstatic const unsigned short menuFontRanges[] = {" +
    ",".join(map(str, ranges + [0])) + "};\n", encoding="utf-8")
command = [
    str(compiler), "--target=aarch64-linux-android26", "-std=c++17", "-O2",
    "-shared", "-fPIC", "-static-libstdc++", "-fvisibility=hidden",
    "-ffunction-sections", "-fdata-sections", "-Wall", "-Wextra",
    "-ffile-prefix-map=" + ROOT.as_posix() + "=Columbina",
    "-ffile-prefix-map=" + str(ROOT) + "=Columbina",
    "-I", str(vendor / "include"), "-I", str(imgui), "-I", str(imgui / "backends"),
    "-I", str(generated), str(source / "input_runtime.cpp"),
    str(source / "menu_ui.cpp"), str(source / "menu_native.cpp"),
    *[str(imgui / name) for name in (
        "imgui.cpp", "imgui_draw.cpp", "imgui_tables.cpp", "imgui_widgets.cpp",
        "backends/imgui_impl_opengl3.cpp")],
    str(vendor / "lib/arm64-v8a/libdobby.a"), "-ldl", "-llog", "-lGLESv3",
    "-Wl,--gc-sections", "-Wl,--exclude-libs,ALL", "-Wl,--strip-all",
    "-Wl,-z,max-page-size=16384", "-Wl,-z,common-page-size=16384",
    "-Wl,--version-script=" + str(source / "exports.map"),
    "-Wl,-soname,libmihayou_input.so", "-o", str(output),
]
result = subprocess.run(command, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True)
(reports / "native-build.log").write_text(result.stdout, encoding="utf-8")
if result.returncode:
    raise SystemExit(result.stdout)
sha = lambda path: hashlib.sha256(path.read_bytes()).hexdigest()
report = {
    "output": str(output), "sha256": sha(output), "bytes": output.stat().st_size,
    "abi": "arm64-v8a", "api": 26, "page_size": 16384,
    "source_sha256": {p.name: sha(p) for p in sorted(source.iterdir()) if p.is_file()},
    "dobby_archive_sha256": sha(vendor / "lib/arm64-v8a/libdobby.a"),
    "ndk": args.ndk,
    "menu_font_sha256": sha(font),
    "menu_glyphs_sha256": sha(glyphs),
    "imgui_source_sha256": {
        p.relative_to(imgui).as_posix(): sha(p) for p in sorted(imgui.rglob("*")) if p.is_file()
    },
}
(reports / "native-build.json").write_text(json.dumps(report, indent=2) + "\n", encoding="utf-8")
print(json.dumps({k: report[k] for k in ("output", "sha256", "bytes")}))
