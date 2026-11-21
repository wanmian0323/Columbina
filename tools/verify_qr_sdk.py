"""Check reflected declarations against the official game's DEX, without execution."""
import argparse
import hashlib
import json
from pathlib import Path
import struct
import zipfile

ROOT = Path(__file__).resolve().parents[1]
parser = argparse.ArgumentParser()
parser.add_argument("--apk", required=True, help="Game APK or a static DEX-only archive")
args = parser.parse_args()
apk = Path(args.apk)
methods, fields = {}, {}


def uleb(data, offset):
    result = 0
    shift = 0
    while True:
        value = data[offset]
        offset += 1
        result |= (value & 127) << shift
        if not value & 128:
            return result, offset
        shift += 7


with zipfile.ZipFile(apk) as archive:
    for entry in archive.namelist():
        if not entry.endswith(".dex"):
            continue
        data = archive.read(entry)
        count, offset = struct.unpack_from("<II", data, 56)
        strings = []
        for i in range(count):
            start = struct.unpack_from("<I", data, offset + i * 4)[0]
            _, start = uleb(data, start)
            strings.append(data[start:data.index(0, start)].decode("utf-8", "replace"))
        count, offset = struct.unpack_from("<II", data, 64)
        types = [strings[struct.unpack_from("<I", data, offset + i * 4)[0]]
                 for i in range(count)]
        count, offset = struct.unpack_from("<II", data, 72)
        prototypes = []
        for i in range(count):
            _, result, parameters = struct.unpack_from("<III", data, offset + i * 12)
            size = struct.unpack_from("<I", data, parameters)[0] if parameters else 0
            parameters = [
                types[struct.unpack_from("<H", data, parameters + 4 + j * 2)[0]]
                for j in range(size)
            ]
            prototypes.append("(" + "".join(parameters) + ")" + types[result])
        count, offset = struct.unpack_from("<II", data, 88)
        method_ids = []
        for i in range(count):
            owner, proto, name = struct.unpack_from("<HHI", data, offset + i * 8)
            method_ids.append((types[owner], strings[name], prototypes[proto]))
        count, offset = struct.unpack_from("<II", data, 80)
        field_ids = []
        for i in range(count):
            owner, field_type, name = struct.unpack_from("<HHI", data, offset + i * 8)
            field_ids.append((types[owner], strings[name], types[field_type]))
        count, offset = struct.unpack_from("<II", data, 96)
        for i in range(count):
            definitions = struct.unpack_from("<I", data, offset + i * 32 + 24)[0]
            if not definitions:
                continue
            sizes = []
            for _ in range(4):
                size, definitions = uleb(data, definitions)
                sizes.append(size)
            for size in sizes[:2]:
                index = 0
                for _ in range(size):
                    delta, definitions = uleb(data, definitions)
                    access, definitions = uleb(data, definitions)
                    index += delta
                    fields[field_ids[index]] = access
            for size in sizes[2:]:
                index = 0
                for _ in range(size):
                    delta, definitions = uleb(data, definitions)
                    access, definitions = uleb(data, definitions)
                    _, definitions = uleb(data, definitions)
                    index += delta
                    methods[method_ids[index]] = access

S = "Ljava/lang/String;"
I = "Ljava/lang/Integer;"
ACTIVITY = "Landroid/app/Activity;"
M = "Lcom/miHoYo/sdk/platform/module/login/LoginManager;"
CONFIG = "Lcom/mihoyo/combo/config/ConfigCenter;"
ENV = "Lcom/mihoyo/combo/config/EnvConfig;"
REQUEST = "Lcom/mihoyo/platform/account/sdk/network/RequestUtils;"
INFO = "Lcom/mihoyo/platform/account/sdk/PorteInfo;"
GSON = "Lcom/google/gson/Gson;"
PASSPORT_LOGIN = "Lcom/mihoyo/platform/account/sdk/login/LoginManager;"
CALLBACK = "Lcom/mihoyo/platform/account/sdk/callback/ILoginCallback;"
ACCOUNT = "Lcom/mihoyo/platform/account/sdk/bean/Account;"
MDK = "Lcom/miHoYo/sdk/platform/module/passport/MDKAccountManager;"
MDK_ACCOUNT = "Lcom/miHoYo/sdk/platform/entity/Account;"
LOGIN_CALLBACK = "Lcom/miHoYo/sdk/platform/callback/LoginCallback;"
FORMAT = "Lcom/google/zxing/BarcodeFormat;"
MATRIX = "Lcom/google/zxing/common/BitMatrix;"
expected = [
    (M, "getCallback", "()" + LOGIN_CALLBACK),
    (M, "autoLogin", "()V"),
    (M, "login", "(" + LOGIN_CALLBACK + ")V"),
    (M, "loginResult", "(" + S + S + "Z)V"),
    (M, "loginFailed", "(I" + S + ")V"),
    (M, "loginCancel", "()V"),
    ("Lcom/miHoYo/sdk/platform/MDKInternal;", "isOpenPassport", "()Z"),
    (CONFIG, "currentConfig", "()" + ENV),
    (ENV, "getGameBiz", "()" + S),
    (ENV, "getArea", "()" + S),
    (ENV, "getAppId", "()I"),
    (ENV, "getPassportAppId", "()" + S),
    (INFO, "getLoginBaseUrl$passport_sdk_release", "()" + S),
    (REQUEST, "getHeader", "()Ljava/util/Map;"),
    (REQUEST, "createSign", "(Ljava/util/HashMap;)" + S),
    (GSON, "<init>", "()V"),
    (GSON, "toJson", "(Ljava/lang/Object;)" + S),
    (ACCOUNT, "getAid", "()" + S),
    (ACCOUNT, "getMid", "()" + S),
    (ACCOUNT, "<init>", "()V"),
    (ACCOUNT, "setAid", "(" + S + ")V"),
    (ACCOUNT, "setMid", "(" + S + ")V"),
    (ACCOUNT, "setTokenStr", "(" + S + ")V"),
    (ACCOUNT, "setTokenType", "(I)V"),
    (ACCOUNT, "setLoginType", "(I)V"),
    (MDK, "getFirstAccount", "(Z)" + MDK_ACCOUNT),
    (MDK_ACCOUNT, "getUid", "()" + S),
    ("Lcom/google/zxing/qrcode/QRCodeWriter;", "<init>", "()V"),
    ("Lcom/google/zxing/qrcode/QRCodeWriter;", "encode", "(" + S + FORMAT + "II)" + MATRIX),
    (MATRIX, "get", "(II)Z"),
    (CALLBACK, "onSuccess", "(" + ACCOUNT + ")V"),
    (CALLBACK, "onFailed", "(I" + S + ")V"),
    (CALLBACK, "onCancel", "(I)V"),
    (CALLBACK, "onClose", "(I)V"),
]
for declaration in expected:
    if declaration not in methods or not methods[declaration] & 1:
        raise SystemExit("Missing public SDK declaration: " + repr(declaration))
expected_fields = [(M, "logining", "Z"), (INFO, "INSTANCE", INFO),
                   (CONFIG, "INSTANCE", CONFIG), (MDK, "INSTANCE", MDK),
                   (FORMAT, "QR_CODE", FORMAT), (REQUEST, "INSTANCE", REQUEST),
                   (PASSPORT_LOGIN, "INSTANCE", PASSPORT_LOGIN)]
for declaration in expected_fields:
    if declaration not in fields or not fields[declaration] & 1:
        raise SystemExit("Missing public SDK field: " + repr(declaration))
private_expected = [
    (PASSPORT_LOGIN, "loginVerify", "(" + ACTIVITY + ACCOUNT + CALLBACK + "Z)V"),
]
for declaration in private_expected:
    if declaration not in methods or not methods[declaration] & 2 or methods[declaration] & 8:
        raise SystemExit("Missing private instance SDK verifier: " + repr(declaration))
production = ROOT / "app/src/main/java/Columbina/Hyposelenia"
input_expected = [
    ("Lcom/unity3d/player/UnityPlayerActivity;", "onGenericMotionEvent", "(Landroid/view/MotionEvent;)Z"),
    ("Lcom/unity3d/player/UnityPlayerActivity;", "dispatchKeyEvent", "(Landroid/view/KeyEvent;)Z"),
    ("Lcom/unity3d/player/UnityPlayer;", "injectEvent", "(Landroid/view/InputEvent;)Z"),
]
for declaration in input_expected:
    if declaration not in methods or not methods[declaration] & 1:
        raise SystemExit("Missing Unity input declaration: " + repr(declaration))
report = {
    "static_archive_sha256": hashlib.sha256(apk.read_bytes()).hexdigest(),
    "public_method_contracts": len(expected),
    "public_field_contracts": len(expected_fields),
    "private_method_contracts": len(private_expected),
    "unity_input_method_contracts": len(input_expected),
    "bridge_source_sha256": {
        name: hashlib.sha256((production / name).read_bytes()).hexdigest()
        for name in ("GameQrLogin.java", "QrLoginSdk.java", "GameInput.java")
    },
    "runtime_login_verified": False,
}
output = ROOT / ".build/verification/sdk-contract.json"
output.parent.mkdir(parents=True, exist_ok=True)
output.write_text(json.dumps(report, indent=2) + "\n", encoding="utf-8")
print("PASS:", len(expected), "public SDK method contracts,", len(private_expected),
      "private verifier,", len(expected_fields), "SDK fields,", len(input_expected), "Unity input methods")
