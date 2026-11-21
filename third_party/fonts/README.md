# In-game menu font

`menu.otf` is an OFL subset of Noto Sans CJK SC Regular, renamed Mihayou Menu.
Upstream: https://github.com/notofonts/noto-cjk/blob/main/Sans/OTF/SimplifiedChinese/NotoSansCJKsc-Regular.otf
License: LICENSE.txt (SIL Open Font License 1.1).

Only glyphs used by the module sources are retained. `glyphs.json` lists the
embedded Unicode code points. A normal build needs no font downloads or Python
font packages: tools/build_native.py embeds the checked-in font and ranges.

After adding menu text, regenerate using tools/subset_menu_font.py --font
<full Noto Sans CJK SC Regular font>. This optional maintenance step needs fontTools.
