"""Optional font maintenance. Normal builds consume the checked-in subset."""
import argparse
import json
from pathlib import Path
from fontTools import subset
from fontTools.ttLib import TTFont

ROOT = Path(__file__).resolve().parents[1]
parser = argparse.ArgumentParser()
parser.add_argument("--font", required=True, type=Path)
args = parser.parse_args()
characters = set(range(0x20, 0x7f))
for directory in ("app/src/main/cpp", "app/src/main/java", "app/src/main/res"):
    for path in (ROOT / directory).rglob("*"):
        if path.suffix in (".h", ".cpp", ".java", ".xml"):
            characters.update(ord(c) for c in path.read_text(encoding="utf-8") if ord(c) >= 0x20)
font = TTFont(args.font)
cmap = font.getBestCmap()
required = sorted(c for c in characters if c in cmap)
missing_cjk = [hex(c) for c in characters if 0x4e00 <= c <= 0x9fff and c not in cmap]
if missing_cjk:
    raise SystemExit("Missing menu characters: " + repr(missing_cjk))
subsetter = subset.Subsetter(options=subset.Options())
subsetter.populate(unicodes=required)
subsetter.subset(font)
out = ROOT / "third_party/fonts"
out.mkdir(parents=True, exist_ok=True)
# The subset is a renamed derivative under the font's OFL license.
for record in font["name"].names:
    if record.nameID in (1, 3, 4, 6):
        name = "MihayouMenu" if record.nameID == 6 else "Mihayou Menu"
        record.string = name.encode(record.getEncoding(), errors="replace")
font.save(out / "menu.otf")
(out / "glyphs.json").write_text(json.dumps(required) + "\n", encoding="utf-8")
print("Subset menu font:", (out / "menu.otf").stat().st_size, "bytes;", len(required), "glyphs")
