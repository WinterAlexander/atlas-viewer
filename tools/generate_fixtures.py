#!/usr/bin/env python3
"""Generate deterministic test atlases and page images."""
from PIL import Image, ImageDraw, ImageFont
import os

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))
OUT = os.path.join(ROOT, "test-fixtures")
os.makedirs(OUT, exist_ok=True)

FONT_PATH = "/usr/share/fonts/TTF/DejaVuSans.ttf"
font_small = ImageFont.truetype(FONT_PATH, 11)
font_big = ImageFont.truetype(FONT_PATH, 18)

# ---------------------------------------------------------------------------
# Basic, single-page feature sampler.
# ---------------------------------------------------------------------------
W = H = 512
img = Image.new("RGBA", (W, H), (24, 29, 38, 255))
draw = ImageDraw.Draw(img)

# Subtle grid so scale/positioning is easy to judge.
for x in range(0, W, 32):
    draw.line([(x, 0), (x, H)], fill=(38, 45, 58, 255))
for y in range(0, H, 32):
    draw.line([(0, y), (W, y)], fill=(38, 45, 58, 255))
for x in range(0, W, 128):
    draw.line([(x, 0), (x, H)], fill=(52, 62, 80, 255), width=1)
for y in range(0, H, 128):
    draw.line([(0, y), (W, y)], fill=(52, 62, 80, 255), width=1)
draw.text((20, 460), "BASIC ATLAS  ·  512 x 512  ·  test fixture", font=font_big, fill=(120, 135, 158, 255))

# name, x, y, packed w, h, color, text
tiles = [
    ("hero_idle", 16, 16, 96, 64, (52, 101, 164), "idle"),
    ("hero_walk", 128, 16, 96, 64, (53, 145, 104), "walk"),
    ("rock", 240, 16, 48, 48, (171, 88, 62), "rock"),
    ("rotated_true", 300, 16, 40, 80, (156, 72, 148), "R90"),
    ("rotated_180", 352, 16, 64, 32, (187, 133, 45), "R180"),
    ("rotated_270", 432, 16, 32, 64, (73, 127, 178), "R270"),
    ("frame_0", 16, 112, 40, 40, (89, 124, 58), "0"),
    ("frame_1", 64, 112, 40, 40, (112, 146, 70), "1"),
    ("frame_2", 112, 112, 40, 40, (135, 168, 90), "2"),
    ("ninepatch", 160, 112, 48, 48, (132, 82, 150), "9patch"),
    ("long_region_name_is_long", 224, 112, 128, 40, (43, 116, 130), "long name"),
    ("tiny", 368, 112, 8, 8, (204, 82, 90), ""),
    ("café", 384, 112, 64, 32, (164, 123, 54), "café"),
    ("wide", 16, 176, 472, 24, (73, 82, 112), "wide region"),
    ("modern_trim", 16, 224, 32, 48, (139, 75, 101), "trim"),
    ("padded", 64, 224, 64, 64, (58, 106, 117), "pad"),
    ("repeat_edge", 144, 224, 64, 64, (96, 96, 140), "repeat"),
    ("alpha_blob", 224, 224, 64, 64, (106, 168, 192), "alpha"),
    ("custom_extra", 304, 224, 32, 32, (165, 143, 72), "extra"),
    ("edge_bleed", 504, 488, 16, 16, (201, 110, 66), ""),
]

for name, x, y, w, h, color, label in tiles:
    draw.rectangle([x, y, x + w - 1, y + h - 1], fill=color + (255,))
    draw.rectangle([x, y, x + w - 1, y + h - 1], outline=(245, 248, 255, 255), width=1)
    if label:
        draw.text((x + 3, y + 2), label, font=font_small, fill=(255, 255, 255, 255))

# Transparent window inside alpha_blob so the app's checkerboard is visible.
mask = Image.new("L", (W, H), 0)
mask_draw = ImageDraw.Draw(mask)
mask_draw.ellipse([238, 238, 274, 274], fill=255)
img.putalpha(Image.composite(Image.new("L", (W, H), 0), img.getchannel("A"), mask))

# Rotated markers.
draw = ImageDraw.Draw(img)
draw.line([(300 + 20, 16 + 8), (300 + 20, 16 + 72)], fill=(255, 230, 100, 255), width=2)
draw.polygon([(300 + 20, 16 + 8), (300 + 15, 16 + 18), (300 + 25, 16 + 18)], fill=(255, 230, 100, 255))
img.save(os.path.join(OUT, "basic.png"))

basic_atlas = """basic.png
size: 512, 512
format: RGBA8888
filter: Linear, Linear
repeat: none
hero_idle
  rotate: false
  xy: 16, 16
  size: 96, 64
  orig: 96, 64
  offset: 0, 0
  index: -1
hero_walk
  rotate: false
  xy: 128, 16
  size: 96, 64
  orig: 96, 64
  offset: 0, 0
  index: -1
rock
  rotate: false
  xy: 240, 16
  size: 48, 48
  orig: 64, 64
  offset: 8, 8
  index: -1
rotated_true
  rotate: true
  xy: 300, 16
  size: 80, 40
  orig: 80, 40
  offset: 0, 0
  index: -1
rotated_180
  rotate: 180
  xy: 352, 16
  size: 64, 32
  orig: 64, 32
  offset: 0, 0
  index: -1
rotated_270
  rotate: 270
  xy: 432, 16
  size: 32, 64
  orig: 32, 64
  offset: 0, 0
  index: -1
frame
  rotate: false
  xy: 16, 112
  size: 40, 40
  orig: 40, 40
  offset: 0, 0
  index: 0
frame
  rotate: false
  xy: 64, 112
  size: 40, 40
  orig: 40, 40
  offset: 0, 0
  index: 1
frame
  rotate: false
  xy: 112, 112
  size: 40, 40
  orig: 40, 40
  offset: 0, 0
  index: 2
ninepatch
  rotate: false
  xy: 160, 112
  size: 48, 48
  split: 8, 8, 8, 8
  pad: 4, 4, 4, 4
  orig: 64, 64
  offset: 8, 8
  index: -1
long_region_name_is_long
  rotate: false
  xy: 224, 112
  size: 128, 40
  orig: 128, 40
  offset: 0, 0
  index: -1
tiny
  rotate: false
  xy: 368, 112
  size: 8, 8
  orig: 8, 8
  offset: 0, 0
  index: -1
café
  rotate: false
  xy: 384, 112
  size: 64, 32
  orig: 64, 32
  offset: 0, 0
  index: -1
wide
  rotate: false
  xy: 16, 176
  size: 472, 24
  orig: 472, 24
  offset: 0, 0
  index: -1
modern_trim
  rotate: false
  bounds: 16, 224, 32, 48
  offsets: 8, 8, 48, 64
  index: -1
padded
  rotate: false
  xy: 64, 224
  size: 64, 64
  split: 12, 12, 12, 12
  pad: 4, 4, 4, 4
  orig: 72, 72
  offset: 4, 4
  index: -1
repeat_edge
  rotate: false
  xy: 144, 224
  size: 64, 64
  orig: 64, 64
  offset: 0, 0
  index: -1
alpha_blob
  rotate: false
  xy: 224, 224
  size: 64, 64
  orig: 64, 64
  offset: 0, 0
  index: -1
custom_extra
  rotate: false
  xy: 304, 224
  size: 32, 32
  orig: 32, 32
  offset: 0, 0
  index: -1
  custom: 7, 8, 9
edge_bleed
  rotate: false
  xy: 504, 488
  size: 16, 16
  orig: 16, 16
  offset: 0, 0
  index: -1
"""
with open(os.path.join(OUT, "basic.atlas"), "w", encoding="utf-8") as fh:
    fh.write(basic_atlas)

# ---------------------------------------------------------------------------
# Multi-page atlas. Page files intentionally live in a subdirectory in the
# atlas but the browser only provides their basenames.
# ---------------------------------------------------------------------------
p0 = Image.new("RGBA", (256, 128), (36, 48, 62, 255))
d0 = ImageDraw.Draw(p0)
for x in range(0, 256, 16):
    d0.line([(x, 0), (x, 128)], fill=(45, 59, 75, 255))
for y in range(0, 128, 16):
    d0.line([(0, y), (256, y)], fill=(45, 59, 75, 255))
for name, x, y, w, h, color in [
    ("spark_0", 8, 8, 48, 24, (219, 151, 47)),
    ("spark_1", 8, 40, 48, 24, (235, 178, 74)),
    ("flare", 80, 8, 24, 56, (213, 90, 54)),
    ("smoke", 120, 8, 40, 40, (105, 119, 140)),
    ("trail", 176, 8, 64, 24, (75, 135, 189)),
]:
    d0.rectangle([x, y, x + w - 1, y + h - 1], fill=color + (255,), outline=(255, 255, 255, 255))
    d0.text((x + 2, y + 2), name, font=font_small, fill=(255, 255, 255, 255))
p0.save(os.path.join(OUT, "particles.png"))

p1 = Image.new("RGBA", (128, 256), (48, 35, 58, 255))
d1 = ImageDraw.Draw(p1)
for y in range(0, 256, 16):
    d1.line([(0, y), (128, y)], fill=(60, 44, 72, 255))
for x in range(0, 128, 16):
    d1.line([(x, 0), (x, 256)], fill=(60, 44, 72, 255))
for name, x, y, w, h, color in [
    ("ember", 8, 8, 32, 64, (215, 103, 43)),
    ("ash", 48, 8, 48, 32, (126, 113, 105)),
    ("cinder", 8, 88, 32, 64, (190, 65, 76)),
]:
    d1.rectangle([x, y, x + w - 1, y + h - 1], fill=color + (255,), outline=(255, 255, 255, 255))
    d1.text((x + 2, y + 2), name, font=font_small, fill=(255, 255, 255, 255))
p1.save(os.path.join(OUT, "embers.png"))

multipage_atlas = """textures/particles.png
size: 256, 128
format: RGBA8888
filter: MipMapLinearLinear, Linear
repeat: none
pma: false
spark
  rotate: false
  xy: 8, 8
  size: 48, 24
  orig: 48, 24
  offset: 0, 0
  index: 0
spark
  rotate: false
  xy: 8, 40
  size: 48, 24
  orig: 48, 24
  offset: 0, 0
  index: 1
flare
  rotate: true
  xy: 80, 8
  size: 56, 24
  orig: 56, 24
  offset: 0, 0
  index: -1
smoke
  rotate: false
  xy: 120, 8
  size: 40, 40
  orig: 64, 64
  offset: 12, 12
  index: -1
trail
  rotate: false
  bounds: 176, 8, 64, 24
  offsets: 4, 6, 80, 40
  index: -1

textures/embers.png
size: 128, 256
format: RGBA8888
filter: Linear, Linear
repeat: xy
pma: false
ember
  rotate: false
  xy: 8, 8
  size: 32, 64
  orig: 32, 64
  offset: 0, 0
  index: -1
ash
  rotate: false
  xy: 48, 8
  size: 48, 32
  orig: 48, 32
  offset: 0, 0
  index: -1
cinder
  rotate: true
  xy: 8, 88
  size: 64, 32
  orig: 64, 32
  offset: 0, 0
  index: -1
"""
with open(os.path.join(OUT, "multipage.atlas"), "w", encoding="utf-8") as fh:
    fh.write(multipage_atlas)

# ---------------------------------------------------------------------------
# A page whose atlas metadata is stale. Region coordinates use the real
# 96x128 texture, while the header (incorrectly) says 96x96.
# ---------------------------------------------------------------------------
mismatch = Image.new("RGBA", (96, 128), (22, 27, 35, 255))
md = ImageDraw.Draw(mismatch)
md.rectangle([0, 0, 31, 31], fill=(219, 121, 47, 255), outline=(255, 255, 255, 255))
md.rectangle([0, 96, 31, 127], fill=(70, 155, 208, 255), outline=(255, 255, 255, 255))
md.text((2, 2), "top", font=font_small, fill=(255, 255, 255, 255))
md.text((2, 98), "bottom", font=font_small, fill=(255, 255, 255, 255))
md.text((36, 102), "real height: 128", font=font_small, fill=(190, 200, 215, 255))
mismatch.save(os.path.join(OUT, "mismatch.png"))
with open(os.path.join(OUT, "mismatch.atlas"), "w", encoding="utf-8") as fh:
    fh.write("""mismatch.png
size: 96, 96
format: RGBA8888
filter: Nearest, Nearest
repeat: none
top
  rotate: false
  xy: 0, 0
  size: 32, 32
  orig: 32, 32
  offset: 0, 0
  index: -1
bottom
  rotate: false
  xy: 0, 96
  size: 32, 32
  orig: 32, 32
  offset: 0, 0
  index: -1
""")

print("Generated fixtures in", OUT)
for name in sorted(os.listdir(OUT)):
    print(" ", name, os.path.getsize(os.path.join(OUT, name)))