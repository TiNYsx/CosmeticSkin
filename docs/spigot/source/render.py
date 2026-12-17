"""Render CosmeticSkin's cosmic glass pixel-art title pack. Requires Pillow.

Run: py -3.14 docs/spigot/source/render.py
"""
from pathlib import Path
import json
import math
from PIL import Image, ImageDraw

HERE = Path(__file__).resolve().parent
OUT = HERE.parent
GLYPHS = json.loads((HERE / "lettering.json").read_text(encoding="utf-8"))
INK = "#EBDDFF"
SHADOW = "#69418E"
HEADINGS = [
    ("Information", "information.png"),
    ("Functions", "functions.png"),
    ("Compatibility", "compatibility.png"),
    ("Installation & Commands", "installation.png"),
    ("Thank you!", "end.png"),
]


def mix(a, b, t):
    return tuple(round(x + (y - x) * t) for x, y in zip(a, b))


def background(width, height, stars=True):
    """A quiet violet glow beneath a glass rim, with crisp 2px details."""
    small = Image.new("RGB", (width // 2, height // 2))
    pixels = small.load()
    for y in range(small.height):
        v = y / max(1, small.height - 1)
        for x in range(small.width):
            u = x / max(1, small.width - 1)
            glow = math.exp(-((u - 0.25) / 0.48) ** 2 - ((v - 0.9) / 1.4) ** 2)
            opposite = math.exp(-((u - 0.92) / 0.27) ** 2 - ((v - 0.05) / 1.2) ** 2)
            color = mix((24, 15, 41), (61, 31, 86), 0.7 * glow)
            color = mix(color, (79, 44, 112), 0.32 * opposite)
            # Very light diagonal reflections, restrained to the outer sides.
            if 0.04 < u - 0.13 * v < 0.065 or 0.80 < u - 0.13 * v < 0.84:
                color = mix(color, (167, 132, 209), 0.065)
            pixels[x, y] = color
    art = small.resize((width, height), Image.Resampling.NEAREST).convert("RGBA")
    draw = ImageDraw.Draw(art, "RGBA")
    draw.line((4, 0, width - 5, 0), fill=(184, 148, 227, 105), width=2)
    draw.line((0, 4, 0, height - 5), fill=(140, 102, 183, 80), width=2)
    draw.line((width - 2, 4, width - 2, height - 5), fill=(140, 102, 183, 80), width=2)
    draw.line((4, height - 2, width - 5, height - 2), fill=(8, 5, 18, 180), width=2)
    if stars:
        for u, v, size in [(0.055, 0.28, 2), (0.13, 0.74, 1),
                           (0.865, 0.24, 1), (0.946, 0.68, 2), (0.80, 0.82, 1)]:
            x = round(u * width / 2) * 2
            y = round(v * height / 2) * 2
            color = (184, 148, 227, 120 if size == 2 else 85)
            draw.rectangle((x - size * 2, y, x + size * 2 - 1, y + 1), fill=color)
            draw.rectangle((x, y - size * 2, x + 1, y + size * 2 - 1), fill=color)
    # Blend the translucent detail layer into the background before returning.
    base = small.resize((width, height), Image.Resampling.NEAREST).convert("RGBA")
    return Image.alpha_composite(base, art)


def lettering(text, scale=5):
    widths = [3 if ch == " " else len(GLYPHS[ch][0]) for ch in text]
    total = sum(widths) + len(text) - 1
    art = Image.new("RGBA", (total, 8))
    draw = ImageDraw.Draw(art)
    for offset, color in [(1, SHADOW), (0, INK)]:
        left = 0
        for ch, width in zip(text, widths):
            if ch != " ":
                rows = GLYPHS[ch]
                assert len(rows) == 7 and all(len(row) == width for row in rows)
                for y, row in enumerate(rows):
                    # A subtle lilac shift; the original pixel shapes stay exact.
                    fill = mix((245, 236, 255), (209, 187, 243), y / 6) if offset == 0 else color
                    for x, value in enumerate(row):
                        if value == "1":
                            draw.point((left + x, y + offset), fill=fill)
            left += width + 1
    return art.resize((total * scale, 8 * scale), Image.Resampling.NEAREST)


def symbol(max_width, max_height=None):
    """Fit the shared multi-skin hat asset into a layout box, retaining alpha."""
    with Image.open(HERE / "hat-master.png") as source:
        art = source.convert("RGBA")
    bounds = art.getchannel("A").getbbox()
    assert bounds is not None, "Hat artwork is empty"
    art = art.crop(bounds)
    art.thumbnail((max_width, max_height or max_width), Image.Resampling.LANCZOS)
    return art


def centered(canvas, art, top):
    assert art.width <= canvas.width, "Artwork exceeds canvas width"
    assert 0 <= top and top + art.height <= canvas.height, "Artwork is clipped"
    canvas.alpha_composite(art, ((canvas.width - art.width) // 2, top))


def save(canvas, name, transparent=False):
    (canvas if transparent else canvas.convert("RGB")).save(OUT / name, optimize=True)


def render():
    title = background(1000, 170)
    centered(title, symbol(94, 80), 12)
    centered(title, lettering("CosmeticSkin"), 101)
    save(title, "banner.png")
    for text, name in HEADINGS:
        canvas = background(1000, 170)
        centered(canvas, lettering(text), 67)
        save(canvas, name)
    for size in (96, 512):
        canvas = background(size, size, stars=False)
        mark = symbol(round(size * 0.84))
        centered(canvas, mark, (size - mark.height) // 2)
        save(canvas, f"icon_{size}.png")
    transparent = Image.new("RGBA", (512, 512))
    mark = symbol(round(512 * 0.84))
    centered(transparent, mark, (512 - mark.height) // 2)
    save(transparent, "icon_transparent_512.png", transparent=True)
    # Contact sheet for review; the individual exports are the publishing assets.
    preview = Image.new("RGB", (1032, 1680), "#130C21")
    for index, name in enumerate(["banner.png"] + [name for _, name in HEADINGS]):
        with Image.open(OUT / name) as banner:
            preview.paste(banner, (16, 16 + index * 186))
    with Image.open(OUT / "icon_512.png") as large:
        preview.paste(large, (16, 1148))
    with Image.open(OUT / "icon_96.png") as small:
        preview.paste(small, (560, 1148))
    with Image.open(OUT / "icon_transparent_512.png") as cutout:
        preview.paste(cutout, (520, 1148), cutout)
    preview.save(OUT / "preview.png", optimize=True)


if __name__ == "__main__":
    render()
