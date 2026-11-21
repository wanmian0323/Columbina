"""Exercise and render the actual Android launcher, not a browser mockup."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import subprocess
import urllib.request
import urllib.parse
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]
REPORTS = ROOT / ".build/verification"
parser = argparse.ArgumentParser()
parser.add_argument("--public-art", action="store_true", help="Cache anonymous official art for native screenshots")
args = parser.parse_args()

if args.public_art:
    public = json.loads((REPORTS / "hub-tests.json").read_text(encoding="utf-8"))
    urls = {"launcher-wallpaper.webp": public.get("live_wallpaper", "")}
    banners = public.get("live_public_content", {}).get("banners", [])
    if banners:
        urls["launcher-banner.image"] = banners[0]["url"]
    for name, url in urls.items():
        parsed = urllib.parse.urlparse(url)
        assert parsed.scheme == "https" and parsed.hostname.endswith(".mihoyo.com") and not parsed.username
        class NoRedirect(urllib.request.HTTPRedirectHandler):
            def redirect_request(self, *args, **kwargs):
                return None
        with urllib.request.build_opener(NoRedirect).open(url, timeout=20) as response:
            assert response.headers.get_content_type().startswith("image/")
            data = response.read(8 * 1024 * 1024 + 1)
        assert len(data) <= 8 * 1024 * 1024
        (REPORTS / name).write_bytes(data)

env = os.environ.copy()
env.setdefault("JAVA_HOME", "C:/Program Files/Java/jdk-17")
env.setdefault("ANDROID_HOME", "D:/Android/Sdk")
with (REPORTS / "launcher-native-tests.log").open("w", encoding="utf-8") as log:
    result = subprocess.run([str(ROOT / "gradlew.bat"), "--no-daemon", "--console=plain",
                             ":app:testDebugUnitTest", "--tests", "*.LauncherViewTest", "--rerun-tasks"],
                            cwd=ROOT, env=env, stdout=log, stderr=subprocess.STDOUT)
if result.returncode:
    raise SystemExit("Native UI tests failed; see .build/verification/launcher-native-tests.log")
xml = ET.parse(ROOT / "app/build/test-results/testDebugUnitTest/TEST-Columbina.Hyposelenia.LauncherViewTest.xml").getroot()
assert int(xml.attrib["failures"]) == 0 and int(xml.attrib["errors"]) == 0
report = json.loads((REPORTS / "launcher-native-count.json").read_text(encoding="utf-8"))
report.update(test_methods=int(xml.attrib["tests"]), widths_dp=[320, 392, 768, 800, 1100],
              large_font_scale=1.3, short_landscape_dp=[800, 420])
sources = list((ROOT / "app/src/main/java/Columbina/Hyposelenia").glob("Launcher*.java"))
sources += [ROOT / "app/src/main/java/Columbina/Hyposelenia/MainActivity.java",
            ROOT / "app/src/test/java/Columbina/Hyposelenia/LauncherViewTest.java",
            ROOT / "app/src/main/res/values/styles.xml",
            ROOT / "app/src/main/res/drawable-nodpi/ic_columbina.jpg", Path(__file__).resolve()]
report["source_sha256"] = {p.relative_to(ROOT).as_posix(): hashlib.sha256(p.read_bytes()).hexdigest() for p in sources}
report["screenshots_sha256"] = {p.name: hashlib.sha256(p.read_bytes()).hexdigest() for p in REPORTS.glob("launcher-*.png")}
(REPORTS / "hub-ui.json").write_text(json.dumps(report, ensure_ascii=False, indent=2), encoding="utf-8")
print(f'PASS: {report["assertions"]} native UI assertions in {report["test_methods"]} tests; no real account used')
