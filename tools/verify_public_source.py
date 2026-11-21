"""Check the exact Git index or a distributable source ZIP before publication.

This is a targeted leak/identity check, not a comprehensive secret scanner.
Only paths and rule names are printed, never matching credential contents.
"""
import argparse
import hashlib
from pathlib import Path, PurePosixPath
import re
import subprocess
import xml.etree.ElementTree as ET
import zipfile

ROOT = Path(__file__).resolve().parents[1]
parser = argparse.ArgumentParser()
parser.add_argument("--archive", type=Path)
args = parser.parse_args()
if args.archive:
    with zipfile.ZipFile(args.archive) as archive:
        names = archive.namelist()
        if len(names) != len(set(names)) or any(not name.startswith("Columbina/") for name in names):
            raise SystemExit("Invalid source archive entries/root")
        files = {name[len("Columbina/"):]: archive.read(name) for name in names if not name.endswith("/")}
else:
    names = subprocess.check_output(["git", "ls-files", "-z"], cwd=ROOT).decode("utf-8").split("\0")
    files = {name: subprocess.check_output(["git", "show", ":" + name], cwd=ROOT)
             for name in names if name}
if not files:
    raise SystemExit("No indexed source files")

rules = {
    "private-key": re.compile(rb"-----BEGIN (?:RSA |EC |OPENSSH |DSA )?PRIVATE KEY-----"),
    "github-token": re.compile(rb"(?:gh[pousr]_[A-Za-z0-9]{30,}|github_pat_[A-Za-z0-9_]{30,})"),
    "aws-access-key": re.compile(rb"\b(?:AKIA|ASIA)[A-Z0-9]{16}\b"),
    "slack-token": re.compile(rb"\bxox[baprs]-[A-Za-z0-9-]{20,}"),
}
failures = []
for name, data in files.items():
    path = PurePosixPath(name)
    if path.is_absolute() or ".." in path.parts or "\\" in name:
        failures.append((name, "unsafe-path"))
    if any(part in {".git", ".build", ".gradle", "build", "__pycache__", ".idea", ".vscode"}
           for part in path.parts):
        failures.append((name, "private-or-generated-directory"))
    if (path.suffix.lower() in {".jks", ".keystore", ".dpapi", ".p12", ".pfx", ".key", ".pem",
                               ".apk", ".apks", ".aab", ".zip", ".pyc", ".log"}
            or re.fullmatch(r"(?:local\.properties|.*signing.*\.properties|password\..*|"
                            r"\.env(?:\..*)?|account-vault.*)", path.name, re.I)):
        failures.append((name, "private-or-build-artifact"))
    if len(data) > 20 * 1024 * 1024:
        failures.append((name, "unexpected-large-file"))
    for label, pattern in rules.items():
        if pattern.search(data):
            failures.append((name, label))
    if re.search(rb"(?:[A-Za-z]:[/\\]+Users[/\\]+|D:[/\\]+modglass-private[/\\]+)", data, re.I):
        failures.append((name, "private-machine-path"))
if failures:
    for name, label in failures:
        print(f"FAIL {name}: {label}")
    raise SystemExit("Public-source checks failed; contents withheld")

def require(condition, message):
    if not condition:
        raise SystemExit(message)

def text(name):
    require(name in files, "Missing file: " + name)
    return files[name].decode("utf-8")

build = text("app/build.gradle")
require("namespace 'Columbina.Hyposelenia'" in build and
        "applicationId 'Columbina.Hyposelenia'" in build, "Wrong Android identity")
require("versionCode 19" in build and "versionName '1.7.0'" in build, "Wrong release version")
require("rootProject.name = 'Columbina'" in text("settings.gradle"), "Wrong project name")
require(text("app/src/main/assets/xposed_init").strip() == "Columbina.Hyposelenia.Entry",
        "Wrong Xposed entry")
require('FindClass("Columbina/Hyposelenia/InputNative")' in text("app/src/main/cpp/input_runtime.cpp"),
        "Wrong JNI lookup")
require('ImGui::Begin("Columbina"' in text("app/src/main/cpp/menu_ui.cpp"), "Wrong in-game name")
require("* @wanmian0323" in text(".github/CODEOWNERS"), "Missing repository owner")
java = [name for name in files if name.startswith("app/src/") and name.endswith(".java")]
require(len(java) == 27, "Unexpected Java source count")
require(all("/Columbina/Hyposelenia/" in name and "package Columbina.Hyposelenia;" in text(name)
            for name in java), "Stale Java package")
icon = files["app/src/main/res/drawable-nodpi/ic_columbina.jpg"]
require(hashlib.sha256(icon).hexdigest() ==
        "84a3f3d448b2bc4c4171cfc089d1112f4fe82fc74b12b730a8bfca3cea25ffe3",
        "Original icon differs")
application = ET.fromstring(text("app/src/main/AndroidManifest.xml")).find("application")
android = "{http://schemas.android.com/apk/res/android}"
require(application.get(android + "icon") == "@drawable/ic_columbina", "Wrong launcher icon")
for name in ("CONTRIBUTING.md", "SECURITY.md", "THIRD_PARTY_NOTICES.md", "docs/branding.md",
             "app/libs/LICENSE.txt", "gradle/wrapper/LICENSE.txt"):
    require(name in files, "Missing publication notice: " + name)
print(f"PASS: {len(files)} public source files; identity, original icon and targeted leak checks")
