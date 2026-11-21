"""Run real input lifecycle, capture and relative-motion tests and record their sources."""
import concurrent.futures
import hashlib
import json
from pathlib import Path
import re
import subprocess
import sys

ROOT = Path(__file__).resolve().parents[1]
REPORTS = ROOT / ".build/verification"
REPORTS.mkdir(parents=True, exist_ok=True)
NAMES = (
    "test_keyboard_mouse.py", "test_keyboard_pointer.py", "test_mouse_relative.py",
    "test_input_keys.py", "test_graphics_settings.py", "test_visual_features.py",
    "test_ingame_menu.py", "test_camera_state.py", "test_transmit_features.py", "test_loading_ui.py",
    "test_loading_completion.py",
    "test_hook_compatibility.py",
)


def run(name):
    result = subprocess.run([sys.executable, str(ROOT / "tests" / name)],
                            stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
                            text=True, encoding="utf-8", errors="replace")
    (REPORTS / (Path(name).stem + ".log")).write_text(result.stdout, encoding="utf-8")
    if result.returncode:
        raise RuntimeError(name + "\n" + result.stdout)
    counts = re.findall(r"PASS: (\d+) .* assertions", result.stdout)
    if not counts:
        raise RuntimeError("Missing test result: " + name)
    return name, int(counts[-1])


with concurrent.futures.ThreadPoolExecutor(max_workers=4) as executor:
    results = dict(executor.map(run, NAMES))
sources = list((ROOT / "app/src/main/cpp").glob("*"))
sources += [ROOT / "app/src/main/java/Columbina/Hyposelenia" / name for name in (
    "KeyboardMousePointer.java", "GamePointerCapture.java", "GameInput.java",
    "InputNative.java", "Entry.java",
    "GameKeys.java", "WheelPointer.java", "InputSettings.java", "GameSettings.java", "MainActivity.java",
    "GameMenu.java",
)]
sources += [ROOT / "tests" / name for name in NAMES]
report = {
    "assertions": results,
    "total_assertions": sum(results.values()),
    "source_sha256": {
        path.relative_to(ROOT).as_posix(): hashlib.sha256(path.read_bytes()).hexdigest()
        for path in sorted(sources) if path.is_file()
    },
    "device_tested": False,
}
(REPORTS / "input-tests.json").write_text(json.dumps(report, indent=2) + "\n", encoding="utf-8")
print(json.dumps(results))
