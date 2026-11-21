"""Check the keyboard adapter's instruction guards against its actual ARM64 ELF."""
import argparse
import json
from pathlib import Path
import re
import struct

parser = argparse.ArgumentParser()
parser.add_argument("library", type=Path)
parser.add_argument("--output", type=Path)
args = parser.parse_args()
header = (Path(__file__).resolve().parents[1] /
          "app/src/main/cpp/current_keyboard_mouse.h").read_text(encoding="utf-8")
table = header.split("inline constexpr Entry entries[] = {", 1)[1].split("};", 1)[0]
entries = [(int(a, 16), int(b, 16)) for a, b in re.findall(
    r"\{(0x[0-9a-f]+),\s*(0x[0-9a-f]+)\}", table)]
assert len(entries) >= 20, "Incomplete ABI table"
relative_header = (Path(__file__).resolve().parents[1] /
                   "app/src/main/cpp/keyboard_mouse_relative.h").read_text(encoding="utf-8")
relative_table = relative_header.split("inline constexpr Entry entries[] = {", 1)[1].split("};", 1)[0]
relative_entries = [(int(a, 16), int(b, 16)) for a, b in re.findall(
    r"\{(0x[0-9a-f]+),\s*(0x[0-9a-f]+)\}", relative_table)]
assert len(relative_entries) >= 11, "Incomplete mouse capture ABI table"
keys_header = (Path(__file__).resolve().parents[1] /
               "app/src/main/cpp/keyboard_keys.h").read_text(encoding="utf-8")
keys_table = keys_header.split("inline constexpr Entry entries[] = {", 1)[1].split("};", 1)[0]
key_entries = [(int(a, 16), int(b, 16)) for a, b in re.findall(
    r"\{(0x[0-9a-f]+),\s*(0x[0-9a-f]+)\}", keys_table)]
assert len(key_entries) == 13, "Incomplete targeted key bridge ABI table"
escape_table = keys_header.split("inline constexpr Entry escapeEntries[] = {", 1)[1].split("};", 1)[0]
escape_entries = [(int(a, 16), int(b, 16)) for a, b in re.findall(
    r"\{(0x[0-9a-f]+),\s*(0x[0-9a-f]+)\}", escape_table)]
assert len(escape_entries) == 4, "Incomplete OpenPaimon action ABI table"
graphics_header = (Path(__file__).resolve().parents[1] /
                   "app/src/main/cpp/graphics_settings.h").read_text(encoding="utf-8")
graphics_table = graphics_header.split("inline constexpr Entry entries[] = {", 1)[1].split("};", 1)[0]
graphics_entries = [(int(a, 16), int(b, 16)) for a, b in re.findall(
    r"\{(0x[0-9a-f]+),\s*(0x[0-9a-f]+)\}", graphics_table)]
assert len(graphics_entries) == 23, "Incomplete FOV/FPS ABI table"
graphics_words = dict(graphics_entries)
fov_load = graphics_words[0x7d7dea0]
fov_store = graphics_words[0x7d7debc]
fov_getter = graphics_words[0xc805600]
arg_size = graphics_words[0x7d7df0c]
# Decode the exact load/store operands in addition to comparing ELF words.
# A64 unsigned-immediate LDR D0,[X19] has an 8-byte scaled immediate.
assert fov_load & 0xffc00000 == 0xfd400000, "Expected a scalar double FOV load"
assert (fov_load >> 5) & 31 == 19, "FOV must load from the value-type argument"
fov_offset = ((fov_load >> 10) & 0xfff) * 8
assert fov_offset == 0, "FlushStateData FOV is unboxed, not Dutch at +0x10"
assert fov_store & 0xffc00000 == 0xbd000000, "Expected a scalar float native FOV store"
assert fov_getter & 0xffc00000 == 0xbd400000, "Expected a scalar float native FOV getter"
assert ((fov_store >> 10) & 0xfff) == ((fov_getter >> 10) & 0xfff), (
    "Camera flush and Camera.get_fieldOfView must access the same native field")
assert arg_size & 0xffe0001f == 0x52800002, "Expected MOV W2 for value-type copy length"
camera_state_size = (arg_size >> 5) & 0xffff
assert camera_state_size == 0x168, "Unexpected CameraStateData argument size"
map_header = (Path(__file__).resolve().parents[1] /
              "app/src/main/cpp/map_pointer.h").read_text(encoding="utf-8")
map_table = map_header.split("inline constexpr Entry entries[] = {", 1)[1].split("};", 1)[0]
map_entries = [(int(a, 16), int(b, 16)) for a, b in re.findall(
    r"\{(0x[0-9a-f]+),\s*(0x[0-9a-f]+)\}", map_table)]
assert len(map_entries) == 16, "Incomplete map pointer ABI table"
visual_header = (Path(__file__).resolve().parents[1] /
                 "app/src/main/cpp/visual_features.h").read_text(encoding="utf-8")
visual_table = visual_header.split("inline constexpr Entry entries[] = {", 1)[1].split("};", 1)[0]
visual_entries = [(int(a, 16), int(b, 16)) for a, b in re.findall(
    r"\{(0x[0-9a-f]+),\s*(0x[0-9a-f]+)\}", visual_table)]
assert len(visual_entries) == 29, "Incomplete visual feature ABI table"

transmit_header = (Path(__file__).resolve().parents[1] /
                   "app/src/main/cpp/transmit_features.h").read_text(encoding="utf-8")
transmit_table = transmit_header.split("inline constexpr Entry entries[] = {", 1)[1].split("};", 1)[0]
transmit_entries = [(int(a, 16), int(b, 16)) for a, b in re.findall(
    r"\{(0x[0-9a-f]+),\s*(0x[0-9a-f]+)\}", transmit_table)]
assert len(transmit_entries) == 23, "Incomplete transmit ABI table"
loading_header = (Path(__file__).resolve().parents[1] /
                  "app/src/main/cpp/loading_ui.h").read_text(encoding="utf-8")
loading_table = loading_header.split("inline constexpr Entry entries[] = {", 1)[1].split("};", 1)[0]
loading_entries = [(int(a, 16), int(b, 16)) for a, b in re.findall(
    r"\{(0x[0-9a-f]+),\s*(0x[0-9a-f]+)\}", loading_table)]
assert len(loading_entries) == 45, "Incomplete loading UI ABI table"
completion_header = (Path(__file__).resolve().parents[1] /
                     "app/src/main/cpp/loading_completion.h").read_text(encoding="utf-8")
completion_table = completion_header.split("inline constexpr Entry entries[] = {", 1)[1].split("};", 1)[0]
completion_entries = [(int(a, 16), int(b, 16)) for a, b in re.findall(
    r"\{(0x[0-9a-f]+),\s*(0x[0-9a-f]+)\}", completion_table)]
assert len(completion_entries) == 32, "Incomplete loading completion ABI table"
completion_words = dict(completion_entries)
def branch_target(pc, word):
    assert word & 0x7c000000 == 0x14000000, "Expected B/BL immediate"
    displacement = word & 0x3ffffff
    if displacement & (1 << 25): displacement -= 1 << 26
    return pc + displacement * 4

for call in (0x9ef78dc, 0x8a43b24):
    assert branch_target(call, completion_words[call]) == 0xc23af30
for close in (0x9ef7978, 0x8a43b84):
    assert branch_target(close, completion_words[close]) == 0xad6a618
assert completion_words[0x9ef78d0] == completion_words[0x8a43b18] == 0x1e2c1000
loading_words = dict(loading_entries)
# ADRP X8 at c2707c4 plus LDR X1,[X8,#5a8] locates the exact class handle
# passed to GetComponentFastPathClass by the game's loading-view SetupView.
word = loading_words[0xc2707c4]
immediate = (((word >> 5) & 0x7ffff) << 2) | ((word >> 29) & 3)
if immediate & (1 << 20):
    immediate -= 1 << 21
page = (0xc2707c4 & ~0xfff) + (immediate << 12)
word = loading_words[0xc2707c8]
assert word & 0xffc003ff == 0xf9400101, "Expected loading class-handle LDR X1,[X8]"
loading_class_handle = page + (((word >> 10) & 0xfff) * 8)
assert loading_class_handle == 0x158345a8, "Unexpected MonoLoadingCanvas class-handle slot"
assert int(re.search(r"classHandleRva = (0x[0-9a-f]+)", loading_header)[1], 16) == loading_class_handle
# Resolve CanvasRenderer.SetColor's bridge to its actual non-inlined backend.
def adrp_target(pc, word):
    value = (((word >> 5) & 0x7ffff) << 2) | ((word >> 29) & 3)
    if value & (1 << 20): value -= 1 << 21
    return (pc & ~0xfff) + (value << 12)

bridge_page = adrp_target(0xfb0cec4, loading_words[0xfb0cec4])
bridge_add = loading_words[0xfb0cec8]
assert bridge_add & 0xffc003ff == 0x91000210, "Expected ADD X16,X16"
renderer_backend = bridge_page + ((bridge_add >> 10) & 0xfff)
assert renderer_backend == 0x5d12040 and loading_words[0xfb0cecc] == 0xd61f0200
assert int(re.search(r"nativeSetColorRva = (0x[0-9a-f]+)", loading_header)[1], 16) == renderer_backend
# Getter confirms native RGBA float storage at 0x48..0x54. The backend takes
# a native object in X0 and Color* in X1, not an IL2CPP object or boxed color.
assert loading_words[0x124f5e40] == 0x2d490500 and loading_words[0x124f5e44] == 0x2d4a0d02
assert loading_words[0x5d12074] == 0xbd405442 and loading_words[0x5d12078] == 0xbd400c23
transmit_words = dict(transmit_entries)
for address, offset in ((0xabbf4e0, 0x8c), (0xabbfa14, 0x8d),
                        (0xabbf518, 0x8e), (0xabbfadc, 0x8e)):
    word = transmit_words[address]
    assert word & 0xffc00000 == 0x39400000, "Expected LDRB for transmit flag"
    assert ((word >> 10) & 0xfff) == offset, "Unexpected unboxed transmit flag offset"
delay_word = transmit_words[0xabbfa94]
assert delay_word & 0xffc00000 == 0xbd400000, "Expected float close-delay load"
assert ((delay_word >> 10) & 0xfff) * 4 == 0xa0, "Unexpected close-delay offset"
for address in (0x82cdc94, 0xabbf588, 0xabbfb1c):
    word = transmit_words[address]
    assert word & 0xffe0001f == 0x52800002 and ((word >> 5) & 0xffff) == 0xc0, (
        "All three handlers must copy an unboxed 192-byte TransmitRequest")
event_camera_rva = int(re.search(
    r"eventCameraHandlerRva = (0x[0-9a-f]+)", visual_header)[1], 16)
fixture = json.loads(Path(__file__).with_name(
    "keyboard_mouse_native_fixture.json").read_text(encoding="utf-8"))
vtable = int(fixture["cursor_vtable_rva"], 16)
expected_slots = {vtable + int(item["offset"], 16): int(item["function_rva"], 16)
                  for item in fixture["cursor_slots"]}
code_begin = int(re.search(r"codeBeginRva = (0x[0-9a-f]+)", header)[1], 16)
code_end = int(re.search(r"codeEndRva = (0x[0-9a-f]+)", header)[1], 16)
assert code_begin <= event_camera_rva < code_end, "Event-camera RVA outside executable image"


def packed_relocations(data):
    """Decode Android APS2 RELA groups (bionic linker_reloc_iterators.h)."""
    assert data[:4] == b"APS2", "Unexpected Android relocation encoding"
    position = 4

    def signed_integer():
        nonlocal position
        result, shift = 0, 0
        while True:
            byte = data[position]
            position += 1
            result |= (byte & 127) << shift
            shift += 7
            assert shift <= 70, "Invalid SLEB128"
            if not byte & 128:
                return result - (1 << shift) if byte & 64 else result

    remaining, offset = signed_integer(), signed_integer()
    addend = info = 0
    while remaining:
        count, flags = signed_integer(), signed_integer()
        assert 0 < count <= remaining and flags & ~15 == 0, "Invalid relocation group"
        delta = signed_integer() if flags & 2 else None
        if flags & 1:
            info = signed_integer()
        if flags & 8:
            if flags & 4:
                addend += signed_integer()
        else:
            addend = 0
        for _ in range(count):
            offset += delta if delta is not None else signed_integer()
            if not flags & 1:
                info = signed_integer()
            if flags & 8 and not flags & 4:
                addend += signed_integer()
            yield offset, info, addend
        remaining -= count


with args.library.open("rb") as library:
    elf = library.read(64)
    assert elf[:6] == b"\x7fELF\x02\x01", "Expected a little-endian ELF64"
    assert struct.unpack_from("<H", elf, 18)[0] == 183, "Expected AArch64"
    phoff = struct.unpack_from("<Q", elf, 32)[0]
    shoff = struct.unpack_from("<Q", elf, 40)[0]
    phsize, phnum, shsize, shnum = struct.unpack_from("<HHHH", elf, 54)
    segments, notes, sections = [], [], []
    for index in range(phnum):
        library.seek(phoff + index * phsize)
        p = struct.unpack("<IIQQQQQQ", library.read(56))
        if p[0] == 1:
            segments.append((p[3], p[2], p[5]))
        if p[0] == 4:
            notes.append((p[2], p[5]))
    for index in range(shnum):
        library.seek(shoff + index * shsize)
        s = struct.unpack("<IIQQQQIIQQ", library.read(64))
        sections.append(s)
        if s[1] == 7:
            notes.append((s[4], s[5]))
    build_ids = set()
    for offset, size in set(notes):
        library.seek(offset)
        data = library.read(size)
        cursor = 0
        while cursor + 12 <= len(data):
            namesize, descsize, kind = struct.unpack_from("<III", data, cursor)
            cursor += 12
            name = data[cursor:cursor + namesize].rstrip(b"\0")
            cursor += (namesize + 3) & ~3
            desc = data[cursor:cursor + descsize]
            cursor += (descsize + 3) & ~3
            if name == b"GNU" and kind == 3:
                build_ids.add(desc.hex())
    expected = "6d85e3141bcd6b508f3e853bab508cc407278eac"
    assert build_ids == {expected}, f"Unexpected build ID: {build_ids}"
    assert fixture["build_id"] == expected, "Native fixture build differs"
    executable_sections = [s for s in sections if s[2] & 4]
    assert min(s[3] for s in executable_sections) == code_begin, "Wrong code start"
    assert max(s[3] + s[5] for s in executable_sections) == code_end, "Wrong code end"
    relocations = {}
    for section in sections:
        if section[1] != 0x60000002:  # SHT_ANDROID_RELA
            continue
        library.seek(section[4])
        for address, info, addend in packed_relocations(library.read(section[5])):
            if address in expected_slots:
                assert info == 1027, "Cursor slot is not R_AARCH64_RELATIVE"
                relocations[address] = addend
    assert relocations == expected_slots, "Cursor fixture differs from actual ELF relocations"
    for address in relocations.values():
        assert address % 4 == 0 and code_begin <= address < code_end, (
            f"Adapter rejects actual Android cursor function {address:#x}")
    for rva, word in (entries + relative_entries + key_entries + escape_entries +
                      graphics_entries + map_entries + visual_entries + transmit_entries + loading_entries + completion_entries):
        va, offset, size = next(s for s in segments if s[0] <= rva < s[0] + s[2])
        library.seek(offset + rva - va)
        actual = struct.unpack("<I", library.read(4))[0]
        assert actual == word, f"ABI mismatch at {rva:#x}: {actual:#x} != {word:#x}"
report = {"build_id": expected, "instruction_guards_verified": len(entries),
          "relative_mouse_guards_verified": len(relative_entries),
          "keyboard_bridge_guards_verified": len(key_entries),
          "open_paimon_guards_verified": len(escape_entries),
          "graphics_guards_verified": len(graphics_entries),
          "camera_state_fov_offset": fov_offset,
          "camera_state_argument_bytes": camera_state_size,
          "map_pointer_guards_verified": len(map_entries),
          "visual_feature_guards_verified": len(visual_entries),
          "transmit_guards_verified": len(transmit_entries),
          "transmit_request_bytes": 192,
          "loading_ui_guards_verified": len(loading_entries),
          "loading_ui_class_handle_rva": hex(loading_class_handle),
          "loading_renderer_backend_rva": hex(renderer_backend),
          "loading_renderer_color_offset": 72,
          "loading_completion_guards_verified": len(completion_entries),
          "loading_completion_scheduler_rva": "0xc23af30",
          "loading_completion_wait_seconds": 0.5,
          "loading_completion_callbacks": ["0x9ef7978", "0x8a43b84"],
          "transmit_unboxed_offsets": {"showBlackScreen": 140, "useWhiteScreen": 141,
                                       "disableTPAudio": 142, "loadCtxCloseDelay": 160},
          "event_camera_build_id_guarded_rva": hex(event_camera_rva),
          "executable_bounds": [hex(code_begin), hex(code_end)],
          "cursor_vtable_slots_verified": len(relocations)}
if args.output:
    args.output.write_text(json.dumps(report, indent=2) + "\n", encoding="utf-8")
print(json.dumps(report))
