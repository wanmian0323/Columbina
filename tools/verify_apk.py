"""Verify the signed standalone mobile-game optimization module without installing it."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import struct
import subprocess
import xml.etree.ElementTree as ET
import zipfile

ROOT = Path(__file__).resolve().parents[1]
PACKAGE = "Columbina.Hyposelenia"
GAME = "com.miHoYo.Yuanshen"
CERTIFICATE = "3169dca530c62e7b2631fb805e38062ca1b341de4ee250eee84c1874a2ed33bd"
parser = argparse.ArgumentParser()
parser.add_argument("--sdk", required=True)
parser.add_argument("--jdk", required=True)
parser.add_argument("--apk", required=True)
args = parser.parse_args()
apk = Path(args.apk).resolve()
tools = Path(args.sdk) / "build-tools/36.0.0"
reports = ROOT / ".build/verification"
java = ROOT / "app/src/main/java/Columbina/Hyposelenia"


def require(condition, message):
    if not condition:
        raise SystemExit(message)


def digest(data):
    return hashlib.sha256(data).hexdigest()


def run(*command):
    env = os.environ.copy()
    env["JAVA_HOME"] = args.jdk
    return subprocess.check_output(
        list(map(str, command)), env=env, text=True, encoding="utf-8"
    )


def class_definitions(data):
    """Read actual defined classes, distinguishing them from SDK references."""
    count, offset = struct.unpack_from("<II", data, 56)
    strings = []
    for i in range(count):
        start = struct.unpack_from("<I", data, offset + i * 4)[0]
        while data[start] & 0x80:
            start += 1
        start += 1
        strings.append(data[start:data.index(0, start)].decode("utf-8", "replace"))
    count, offset = struct.unpack_from("<II", data, 64)
    types = [
        strings[struct.unpack_from("<I", data, offset + i * 4)[0]]
        for i in range(count)
    ]
    count, offset = struct.unpack_from("<II", data, 96)
    return {
        types[struct.unpack_from("<I", data, offset + i * 32)[0]]
        for i in range(count)
    }


signed = run(tools / "apksigner.bat", "verify", "--verbose", "--print-certs", apk)
certificates = re.findall(
    r"^Signer #\d+ certificate SHA-256 digest:\s*([0-9a-fA-F]{64})\s*$", signed, re.M
)
require([value.lower() for value in certificates] == [CERTIFICATE], "Signing certificate differs")
schemes = dict(re.findall(
    r"^Verified using (v[0-9.]+) scheme\b[^\r\n]*:\s*(true|false)\s*$", signed, re.M
))
require(any(schemes.get(key) == "true" for key in ("v2", "v3", "v3.1")), "No modern APK signature")
badging = run(tools / "aapt.exe", "dump", "badging", apk)
package_line = next(line for line in badging.splitlines() if line.startswith("package:"))
require(f"name='{PACKAGE}'" in package_line, "Wrong package")
require("versionCode='19'" in package_line and "versionName='1.7.0'" in package_line, "Wrong version")
require("application-label:'Columbina'" in badging, "Wrong application label")
require(f"launchable-activity: name='{PACKAGE}.MainActivity'" in badging, "Missing account/content dashboard")
require("application-debuggable" not in badging, "Release APK is debuggable")
permissions = run(tools / "aapt.exe", "dump", "permissions", apk)
declared_permissions = re.findall(r"uses-permission(?:-sdk-\d+)?: name='([^']+)'", permissions)
require(declared_permissions == ["android.permission.INTERNET"] and "\npermission:" not in permissions,
        "Only INTERNET is needed by the account/content hub")
manifest_dump = run(tools / "aapt.exe", "dump", "xmltree", apk, "AndroidManifest.xml")
require(all(f'E: {tag} ' not in manifest_dump for tag in ("service", "receiver", "provider", "instrumentation")),
        "Unexpected Android component")
require(len(re.findall(r"^\s+E: activity\s", manifest_dump, re.M)) == 1, "Unexpected extra activity")
for marker in ("xposedmodule", "xposeddescription", "xposedminversion", "xposedscope"):
    require(f'"{marker}"' in manifest_dump, "Missing packaged LSPosed metadata: " + marker)
resources = run(tools / "aapt.exe", "dump", "--values", "resources", apk)
require("array/xposed_scope" in resources and GAME in resources, "Missing packaged game scope")

# Check the declared single scope and module metadata in the build input too.
android = "{http://schemas.android.com/apk/res/android}"
manifest = ET.parse(ROOT / "app/src/main/AndroidManifest.xml").getroot()
application = manifest.find("application")
metadata = {node.get(android + "name"): node for node in application.findall("meta-data")}
require(metadata["xposedmodule"].get(android + "value") == "true", "Module flag differs")
require(metadata["xposedminversion"].get(android + "value") == "93", "Xposed API level differs")
require("xposedsharedprefs" not in metadata, "Obsolete cross-app preference sharing remains")
require(metadata["xposedscope"].get(android + "resource") == "@array/xposed_scope", "Scope resource differs")
require(application.get(android + "allowBackup") == "false", "Backup setting differs")
require(application.get(android + "icon") == "@drawable/ic_columbina" and
        application.get(android + "roundIcon") == "@drawable/ic_columbina",
        "User-provided icon is not configured for both launcher variants")
icon_bytes = (ROOT / "app/src/main/res/drawable-nodpi/ic_columbina.jpg").read_bytes()
require(digest(icon_bytes) == "84a3f3d448b2bc4c4171cfc089d1112f4fe82fc74b12b730a8bfca3cea25ffe3",
        "User-provided original icon changed")
source_resources = ET.parse(ROOT / "app/src/main/res/values/strings.xml").getroot()
scopes = [node.text for node in source_resources.find("./string-array[@name='xposed_scope']").findall("item")]
require(scopes == [GAME], "Standalone scope must contain only the official CN game")

with zipfile.ZipFile(apk) as archive:
    names = archive.namelist()
    require(len(names) == len(set(names)), "Duplicate ZIP entries")
    require(any(archive.read(name) == icon_bytes for name in names if name.endswith(".jpg")),
            "Original user-provided icon is missing from APK")
    require(archive.read("assets/xposed_init").decode().strip() == PACKAGE + ".Entry", "Wrong Xposed entry")
    libraries = [name for name in names if name.endswith(".so")]
    require(libraries == ["lib/arm64-v8a/libmihayou_input.so"], "Unexpected native library")
    native = archive.read(libraries[0])
    require(native == (ROOT / "app/src/main/jniLibs/arm64-v8a/libmihayou_input.so").read_bytes(),
            "Packaged library differs from loader checksum input")
    require(archive.getinfo(libraries[0]).compress_type == zipfile.ZIP_STORED,
            "Native library should remain uncompressed")
    require(not any("flutter" in name.lower() for name in names), "Flutter assets were included")
    require(not any(name.endswith((".jks", ".keystore", ".dpapi")) for name in names), "Private signing file packaged")
    dex_files = [archive.read(name) for name in names if re.fullmatch(r"classes\d*\.dex", name)]
    require(dex_files, "Missing DEX")
    defined = set().union(*(class_definitions(data) for data in dex_files))
    require("LColumbina/Hyposelenia/Entry;" in defined, "Xposed entry was renamed or removed")
    require("LColumbina/Hyposelenia/MainActivity;" in defined, "Dashboard Activity was removed")
    require("LColumbina/Hyposelenia/InputNative;" in defined, "JNI bridge was renamed or removed")
    require(not any(name.startswith("assets/hub/") for name in names), "Obsolete browser dashboard still bundled")
    for asset in ("licenses/FufuLauncher.txt", "licenses/ZXing.txt"):
        require(archive.read("assets/" + asset) == (ROOT / "app/src/main/assets" / asset).read_bytes(),
                "Missing/stale dashboard or license: " + asset)
    require(not any(name.startswith((
        "Lde/robv/android/xposed/", "Lcom/tokai/", "Lio/flutter/", "Lrikka/",
        "Lcom/mihoyo/", "Lcom/miHoYo/", "Lwanmian/kook/",
    )) for name in defined), "Unrelated code, API stubs or game SDK implementation packaged")
    dex = b"".join(dex_files)
    require(b"addJavascriptInterface" not in dex and b"evaluateJavascript" not in dex,
            "Native launcher must not contain the old page bridge")
    for marker in (
        b"createQRLogin", b"queryQRLoginStatus", b"token_types", b"loginVerify",
        b"getLoginBaseUrl$passport_sdk_release", b"createSign", b"setTokenStr",
        b"com.mihoyo.platform.account.sdk.network.RequestUtils",
        b"com.mihoyo.platform.account.sdk.login.LoginManager",
    ):
        require(marker in dex, "QR integration missing: " + marker.decode())
    require(digest(native).encode() in dex, "Loader SHA-256 differs from actual packaged input library")
    for marker in (
        b"requestPointerCapture", b"releasePointerCapture", b"dispatchCapturedPointerEvent",
        b"dispatchPointerCaptureChanged", b"dispatchKeyEvent", b"lib/arm64-v8a/libmihayou_input.so",
        b"configure", b"stateText", b"pointerMode", b"pointerCapture", b"pointerMotion",
        b"mapPointerState", b"diagnosticText", b"keyboardState", b"onGenericMotionEvent",
        b"dispatchTouchEvent", b"getActionButton",
        b"mihayou-helper-imgui", b"setEGLContextClientVersion", b"setZOrderOnTop",
        b"menuCreate", b"menuRender", b"menuConfigure", b"menuInput", b"menuDestroy",
        b"fov_enabled", b"fps_enabled",
        b"paimon_follow", b"disable_fog", b"disable_event_camera",
        b"hide_uid", b"hide_profile_uid", b"instant_transmit",
    ):
        require(marker in dex, "Input integration missing: " + marker.decode())
    for marker in (
        b"loginByGameToken", b"fetchQRCode", b"queryQRCode", b"libmodglass",
        b"GameVipTransport", b"LicenseProvider",
        b"com.tokai.modglass", b"ShizukuProvider",
    ):
        require(marker not in dex, "Unrelated or obsolete feature remains: " + marker.decode())

expected_sources = {
    "Entry.java", "MainActivity.java", "QrLog.java", "GameQrLogin.java",
    "QrLoginProtocol.java", "QrLoginGate.java", "QrLoginSdk.java",
    "InputNative.java", "GameInput.java", "GamePointerCapture.java", "KeyboardMousePointer.java",
    "QrLoginDialog.java",
    "InputSettings.java", "GameSettings.java", "GameKeys.java", "WheelPointer.java",
    "GameMenu.java",
    "HubApi.java", "HubVault.java", "HubController.java", "HubAuthApi.java", "HubLogin.java",
    "LauncherView.java", "LauncherTheme.java", "LauncherBackdrop.java", "LauncherImages.java",
}
require({path.name for path in java.glob("*.java")} == expected_sources, "Unexpected standalone source class")
protocol = json.loads((reports / "protocol-tests.json").read_text(encoding="utf-8"))
contract = json.loads((reports / "sdk-contract.json").read_text(encoding="utf-8"))
for hashes in (protocol["source_sha256"], contract["bridge_source_sha256"]):
    for name, expected in hashes.items():
        require(digest((java / name).read_bytes()) == expected, "Stale verification: " + name)
require(protocol["assertions_passed"] == 126, "Protocol assertions not complete")
hub_tests = json.loads((reports / "hub-tests.json").read_text(encoding="utf-8"))
hub_ui = json.loads((reports / "hub-ui.json").read_text(encoding="utf-8"))
hub_state = json.loads((reports / "hub-state.json").read_text(encoding="utf-8"))
hub_auth = json.loads((reports / "hub-auth.json").read_text(encoding="utf-8"))
require(hub_tests["assertions"] >= 68 and hub_tests.get("live_read_only"), "Account/content API checks missing")
require(hub_ui["assertions"] >= 300 and hub_ui.get("native_android_widgets") and
        hub_ui.get("test_methods", 0) >= 12, "Native launcher UI/rendering checks missing")
require(hub_state["assertions"] >= 52 and hub_state.get("android_boundaries_mocked"),
        "Account lifecycle/storage host checks missing")
require(hub_auth["assertions"] >= 64 and hub_auth.get("live_unconfirmed_qr"),
        "Credential acquisition and unconfirmed QR checks missing")
for report in (hub_tests, hub_ui, hub_state, hub_auth):
    for path, expected in report["source_sha256"].items():
        require(digest((ROOT / path).read_bytes()) == expected, "Stale hub verification: " + path)
input_tests = json.loads((reports / "input-tests.json").read_text(encoding="utf-8"))
require(input_tests["total_assertions"] >= 800, "Input tests incomplete")
require(input_tests["assertions"].get("test_hook_compatibility.py", 0) >= 80,
        "Missing coexistence trampoline validation")
for path, expected in input_tests["source_sha256"].items():
    require(digest((ROOT / path).read_bytes()) == expected, "Stale input verification: " + path)
native_build = json.loads((reports / "native-build.json").read_text(encoding="utf-8"))
require(digest(native) == native_build["sha256"], "Native build report is stale")
for name, expected in native_build["source_sha256"].items():
    require(digest((ROOT / "app/src/main/cpp" / name).read_bytes()) == expected,
            "Native library needs rebuilding: " + name)
for name, expected in native_build["imgui_source_sha256"].items():
    require(digest((ROOT / "third_party/imgui" / name).read_bytes()) == expected,
            "Stale ImGui source verification: " + name)
require(digest((ROOT / "third_party/fonts/menu.otf").read_bytes()) ==
        native_build["menu_font_sha256"], "Stale bundled menu font")
require(digest((ROOT / "third_party/fonts/glyphs.json").read_bytes()) ==
        native_build["menu_glyphs_sha256"], "Stale menu glyph ranges")
require(input_tests["assertions"].get("test_ingame_menu.py", 0) >= 41,
        "Missing actual ImGui interaction tests")
abi = json.loads((reports / "keyboard-abi.json").read_text(encoding="utf-8"))
require(abi["instruction_guards_verified"] == 49 and abi["relative_mouse_guards_verified"] == 15,
        "Missing game binary ABI verification")
require(abi.get("keyboard_bridge_guards_verified") == 13, "Missing keyboard bridge ABI verification")
require(abi.get("open_paimon_guards_verified") == 4,
        "Missing OpenPaimon action ABI verification")
require(abi.get("graphics_guards_verified") == 23, "Missing graphics ABI verification")
require(abi.get("camera_state_fov_offset") == 0 and abi.get("camera_state_argument_bytes") == 360,
        "Missing unboxed CameraStateData FOV ABI verification")
require(input_tests["assertions"].get("test_camera_state.py", 0) >= 20,
        "Missing camera-state argument regression tests")
require(input_tests["assertions"].get("test_transmit_features.py", 0) >= 250,
        "Missing production transmit hook regression tests")
require(input_tests["assertions"].get("test_loading_ui.py", 0) >= 880,
        "Missing loading UI ownership/lifecycle regression tests")
require(input_tests["assertions"].get("test_loading_completion.py", 0) >= 700,
        "Missing production loading completion scheduler tests")
require(abi.get("loading_completion_guards_verified") == 32 and
        abi.get("loading_completion_scheduler_rva") == "0xc23af30" and
        abi.get("loading_completion_wait_seconds") == 0.5 and
        abi.get("loading_completion_callbacks") == ["0x9ef7978", "0x8a43b84"],
        "Missing post-completion timer/callback ABI verification")
require(abi.get("loading_ui_guards_verified") == 45 and
        abi.get("loading_ui_class_handle_rva") == "0x158345a8", "Missing loading UI ABI verification")
require(abi.get("loading_renderer_backend_rva") == "0x5d12040" and
        abi.get("loading_renderer_color_offset") == 72, "Missing renderer backend/color ABI verification")
require(abi.get("transmit_guards_verified") == 23 and abi.get("transmit_request_bytes") == 192,
        "Missing transmit request ABI verification")
require(abi.get("transmit_unboxed_offsets") == {
    "showBlackScreen": 140, "useWhiteScreen": 141,
    "disableTPAudio": 142, "loadCtxCloseDelay": 160}, "Wrong transmit field layout")
require(abi.get("map_pointer_guards_verified") == 16, "Missing map pointer ABI verification")
require(abi.get("visual_feature_guards_verified") == 29,
        "Missing visual feature ABI verification")
require(abi.get("event_camera_build_id_guarded_rva") == "0xa090d1c",
        "Missing lower-level event-camera ABI verification")
require(contract.get("unity_input_method_contracts") == 3, "Missing Unity event forwarding verification")
require(abi["build_id"] == "6d85e3141bcd6b508f3e853bab508cc407278eac", "Unexpected game ABI")
# ELF headers: ARM64, 16 KiB load alignment, no writable-executable segment.
require(native[:6] == b"\x7fELF\x02\x01" and struct.unpack_from("<H", native, 18)[0] == 183,
        "Wrong native architecture")
phoff = struct.unpack_from("<Q", native, 32)[0]
phsize, phnum = struct.unpack_from("<HH", native, 54)
loads = []
for index in range(phnum):
    segment = struct.unpack_from("<IIQQQQQQ", native, phoff + index * phsize)
    if segment[0] == 1:
        loads.append(segment)
        require(segment[7] >= 16384 and segment[2] % 16384 == segment[3] % 16384,
                "Native load segment is not 16 KiB aligned")
        require(segment[1] & 3 != 3, "Writable-executable load segment")
require(loads, "Missing native load segments")
require(b"JNI_OnLoad\0" in native and b"Columbina/Hyposelenia/InputNative\0" in native,
        "JNI registration missing")
for marker in (
    "Columbina".encode(), "鼠标灵敏度".encode(), b"mihayou-ingame-surface",
    b"Dear ImGui", b"FOV", b"FPS", "秒传送（去黑白屏与过渡延迟）".encode(),
    b"(ZFZFZIZZZZZZ)V", b"MonoLoadingCanvas", b"CanvasRenderer", "加载页识别".encode(), "动画拦截".encode(),
    b"CILHGKEIOOJ", b"LOBFMJEGLMP", "加载收尾延迟缩短".encode(),
    b"/BetaWatermarkCanvas(Clone)/Panel/TxtUID",
    b"/Canvas/Pages/PlayerProfilePage/GrpProfile/Right/GrpPlayerCard/UID",
    b"NPC_Guide_Paimon(Clone)", b"NPC_Guide_Paimon_Dive(Clone)",
    b"Beyd_NPC_Kanban_Paimon(Clone)",
):
    require(marker in native, "Visual feature path missing: " + marker.decode())
for marker in (b"libmodglass", b"esp_license", b"GameVipTransport", b"wanmian/kook/"):
    require(marker not in native, "Unrelated native integration: " + marker.decode())
run(tools / "zipalign.exe", "-c", "-P", "16", "4", apk)

report = {
    "package": PACKAGE,
    "version_name": "1.7.0",
    "version_code": 19,
    "label": "Columbina",
    "scope": scopes,
    "apk": str(apk),
    "bytes": apk.stat().st_size,
    "sha256": digest(apk.read_bytes()),
    "certificate_sha256": CERTIFICATE,
    "signature_schemes": schemes,
    "permission_count": 1,
    "permissions": declared_permissions,
    "hub_api_assertions": hub_tests["assertions"],
    "hub_ui_assertions": hub_ui["assertions"],
    "launcher_native_ui": True,
    "launcher_actual_device_tested": False,
    "coexistence_device_tested": False,
    "hub_state_assertions": hub_state["assertions"],
    "hub_auth_assertions": hub_auth["assertions"],
    "community_qr_create_and_poll_live_verified": True,
    "community_qr_confirmed_device_verified": False,
    "cloud_credential_capture_device_verified": False,
    "android_keystore_device_verified": False,
    "authenticated_checkin_device_verified": False,
    "official_login_device_verified": False,
    "native_library_count": 1,
    "native_sha256": digest(native),
    "input_assertions": input_tests["total_assertions"],
    "game_abi": abi,
    "defined_dex_class_count": len(defined),
    "protocol_assertions": protocol["assertions_passed"],
    "sdk_contracts": {key: contract[key] for key in (
        "public_method_contracts", "private_method_contracts", "public_field_contracts",
        "unity_input_method_contracts"
    )},
    "source_sha256": {name: digest((java / name).read_bytes()) for name in sorted(expected_sources)},
    "baseline_user_confirmed_success": True,
    "standalone_device_login_verified": False,
    "combined_standalone_device_input_verified": False,
    "escape_device_behavior_verified": False,
    "map_drag_device_behavior_verified": False,
    "fov_device_behavior_verified": False,
    "fps_device_behavior_verified": False,
    "graphics_restore_device_verified": False,
    "paimon_follow_device_verified": False,
    "fog_disable_device_verified": False,
    "event_camera_disable_device_verified": False,
    "uid_hiding_device_verified": False,
    "in_game_imgui_menu": True,
    "in_game_menu_device_verified": False,
    "transmit_transition_device_behavior_verified": False,
    "loading_ui_device_behavior_verified": False,
    "loading_completion_device_behavior_verified": False,
    "settings_storage": "game_private",
    "credential_storage": "app_private_android_keystore_aes_gcm",
    "public_content_cache": "app_private",
    "account_api_destination": "official_mihoyo_miyoushe_only",
    "remote_account_sync": False,
}
(reports / "apk-verification.json").write_text(
    json.dumps(report, ensure_ascii=False, indent=2) + "\n", encoding="utf-8"
)
print(json.dumps({key: report[key] for key in (
    "package", "version_name", "bytes", "sha256", "scope",
    "permission_count", "native_library_count", "protocol_assertions", "input_assertions",
)}, ensure_ascii=True, indent=2))
