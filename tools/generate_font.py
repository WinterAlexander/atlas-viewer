#!/usr/bin/env python3
"""Generate a compact BMFont (ui.fnt + ui.png) used by the atlas overlays.

The glyphs are white with a dark outline so labels stay readable on top of any
atlas artwork without needing a separate shadow pass at runtime.
"""
from PIL import Image, ImageDraw, ImageFont
import math
import os

FONT_PATH = "/usr/share/fonts/TTF/DejaVuSans-Bold.ttf"
FONT_SIZE = 30
STROKE = 2
PAD = 3
PAGE_SIZE = 1024

OUT_DIR = os.path.join(os.path.dirname(__file__), "..", "assets", "fonts")
os.makedirs(OUT_DIR, exist_ok=True)

font = ImageFont.truetype(FONT_PATH, FONT_SIZE)
ascent, descent = font.getmetrics()
line_height = ascent + descent + 2

# ASCII, Latin-1, and a few common typographic characters.
codepoints = list(range(32, 127)) + list(range(160, 256))
codepoints += [0x2013, 0x2014, 0x2018, 0x2019, 0x201C, 0x201D, 0x2022, 0x2026, 0x2192]
codepoints = sorted(set(codepoints))

# Measure using the stroke-expanded bounding boxes.
glyphs = {}
max_w = 0
max_h = 0
for cp in codepoints:
    ch = chr(cp)
    if ch == " ":
        bbox = (0, 0, 0, 0)
    else:
        bbox = font.getbbox(ch, stroke_width=STROKE)
    w = max(0, bbox[2] - bbox[0])
    h = max(0, bbox[3] - bbox[1])
    if w > 0 and h > 0:
        max_w = max(max_w, w + 2)
        max_h = max(max_h, h + 2)
    glyphs[cp] = {
        "bbox": bbox,
        "width": w,
        "height": h,
        "xoffset": bbox[0],
        "yoffset": bbox[1],
        "xadvance": max(1, int(round(font.getlength(ch)))) if ch != " " else max(1, int(round(font.getlength(" ")))),
    }

cell_w = max_w + PAD * 2
cell_h = max(line_height, max_h) + PAD * 2
cols = max(1, PAGE_SIZE // cell_w)
rows = max(1, PAGE_SIZE // cell_h)
if len(glyphs) > cols * rows:
    raise SystemExit(f"font atlas too small: need {len(glyphs)} cells, have {cols * rows}")

image = Image.new("RGBA", (PAGE_SIZE, PAGE_SIZE), (0, 0, 0, 0))
draw = ImageDraw.Draw(image)

out_lines = []
out_lines.append(
    f'info face="DejaVu Sans Bold" size={FONT_SIZE} bold=1 italic=0 charset="" '
    f"unicode=1 stretchH=100 smooth=1 aa=1 padding=0,0,0,0 spacing=0,0"
)
out_lines.append(
    f"common lineHeight={line_height} base={ascent} scaleW={PAGE_SIZE} scaleH={PAGE_SIZE} "
    f'pages=1 packed=0 alphaChnl=0 redChnl=4 greenChnl=4 blueChnl=4'
)
out_lines.append('page id=0 file="ui.png"')

char_lines = []
missing = None
for index, cp in enumerate(sorted(glyphs)):
    g = glyphs[cp]
    col = index % cols
    row = index // cols
    cell_x = col * cell_w
    cell_y = row * cell_h

    if g["width"] > 0 and g["height"] > 0:
        ch = chr(cp)
        bbox = g["bbox"]
        draw_x = cell_x + PAD - bbox[0]
        draw_y = cell_y + PAD - bbox[1]
        draw.text(
            (draw_x, draw_y),
            ch,
            font=font,
            fill=(255, 255, 255, 255),
            stroke_width=STROKE,
            stroke_fill=(8, 10, 14, 255),
        )
        src_x = cell_x + PAD
        src_y = cell_y + PAD
        width = g["width"]
        height = g["height"]
    else:
        src_x = 0
        src_y = 0
        width = 0
        height = 0

    entry = (
        f"char id={cp} x={src_x} y={src_y} width={width} height={height} "
        f"xoffset={g['xoffset']} yoffset={g['yoffset']} xadvance={g['xadvance']} "
        f"page=0 chnl=15"
    )
    char_lines.append(entry)
    if cp == ord("?"):
        missing = entry.replace("id=63", "id=0", 1)

if missing is None:
    raise SystemExit("font has no question mark for missing glyph")

out_lines.append(f"chars count={len(char_lines) + 1}")
out_lines.extend(char_lines)
out_lines.append(missing)

image.save(os.path.join(OUT_DIR, "ui.png"), optimize=True)
with open(os.path.join(OUT_DIR, "ui.fnt"), "w", encoding="utf-8") as fh:
    fh.write("\n".join(out_lines) + "\n")

print(f"Wrote {len(char_lines) + 1} glyphs to {os.path.abspath(OUT_DIR)}")