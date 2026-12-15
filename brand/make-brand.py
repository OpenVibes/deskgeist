"""Draws the Deskgeist mark and writes every size the apps need.

    python brand/make-brand.py        (needs Pillow)

The mark: a bone-white ghost under a green desk, on ink. Everything comes from the paths below (a 100 × 100 grid),
so the icon, the in-app ghost and the Android vector are always the same drawing.
"""

import re
from pathlib import Path

from PIL import Image, ImageDraw

HERE = Path(__file__).resolve().parent
ROOT = HERE.parent
INK, BONE, GREEN = "#0B0E0C", "#F1E9D6", "#7CE38B"

# the ghost alone: a round head, two soft folds and a tail that curls off to the right
GHOST = ("M50 12 C32 12 20 25 20 43 L20 79 C20 86 27 88 31 83 C35 78 40 79 43 84 C47 90 54 90 58 84 "
         "C61 79.5 65 79 69 82.5 C75 88 86 88 91 79 C92.5 76 89.5 74.5 87 76 C83 78 80 75 80 69 L80 43 C80 25 68 12 50 12 Z")
EYES = [(40, 43), (60, 43)]            # centres
EYE = (5.4, 7.6)                       # radii
DESK = [(3, 12, 94, 13, 6.5), (9, 18, 10, 74, 5), (81, 18, 10, 74, 5)]     # x, y, w, h, r: the top and two legs
SCALE, AT = 0.74, (9.6, 25.5)         # where the ghost sits under the desk in the icon


def points(d, n=28):
    """A path made of M, L, C and Z as a polygon."""
    out, cur = [], (0, 0)
    for cmd, args in re.findall(r"([MLCZ])([^MLCZ]*)", d):
        v = [float(x) for x in re.findall(r"-?[\d.]+", args)]
        if cmd in "ML":
            cur = (v[0], v[1])
            out.append(cur)
        elif cmd == "C":
            for k in range(0, len(v), 6):
                a, b, c, e = cur, (v[k], v[k + 1]), (v[k + 2], v[k + 3]), (v[k + 4], v[k + 5])
                for i in range(1, n + 1):
                    t, u = i / n, 1 - i / n
                    out.append(tuple(u**3 * a[j] + 3 * u * u * t * b[j] + 3 * u * t * t * c[j] + t**3 * e[j] for j in (0, 1)))
                cur = e
    return out


def moved(d, s, at):
    """The same path scaled and shifted, written with two decimals."""
    i = [0]

    def f(m):
        v = float(m.group()) * s + at[i[0] % 2]
        i[0] += 1
        return f"{v:.2f}".rstrip("0").rstrip(".")
    return re.sub(r"-?\d+(?:\.\d+)?", f, d)


def rrect(x, y, w, h, r):
    k = r * 0.4477
    return (f"M{x + r} {y} L{x + w - r} {y} C{x + w - k} {y} {x + w} {y + k} {x + w} {y + r} L{x + w} {y + h - r} "
            f"C{x + w} {y + h - k} {x + w - k} {y + h} {x + w - r} {y + h} L{x + r} {y + h} "
            f"C{x + k} {y + h} {x} {y + h - k} {x} {y + h - r} L{x} {y + r} C{x} {y + k} {x + k} {y} {x + r} {y} Z")


def oval(cx, cy, rx, ry):
    k = 0.5523
    return (f"M{cx} {cy - ry} C{cx + rx * k} {cy - ry} {cx + rx} {cy - ry * k} {cx + rx} {cy} "
            f"C{cx + rx} {cy + ry * k} {cx + rx * k} {cy + ry} {cx} {cy + ry} "
            f"C{cx - rx * k} {cy + ry} {cx - rx} {cy + ry * k} {cx - rx} {cy} "
            f"C{cx - rx} {cy - ry * k} {cx - rx * k} {cy - ry} {cx} {cy - ry} Z")


def mark(ghost=BONE, desk=GREEN, eye=INK):
    """(colour, path) pairs of the icon, back to front."""
    layers = [(desk, rrect(*r)) for r in DESK[1:]]
    layers.append((ghost, moved(GHOST, SCALE, AT)))
    layers += [(eye, moved(oval(*c, *EYE), SCALE, AT)) for c in EYES]
    layers.append((desk, rrect(*DESK[0])))
    return layers


def draw(size, ground=INK, radius=0.0, inset=0.0, layers=None, transparent=False):
    ss = 4
    n = size * ss
    im = Image.new("RGBA", (n, n), (0, 0, 0, 0))
    d = ImageDraw.Draw(im)
    if not transparent:
        d.rounded_rectangle((0, 0, n - 1, n - 1), radius * n, fill=ground)
    k, off = n * (1 - 2 * inset) / 100, n * inset
    for colour, path in layers or mark():
        d.polygon([(off + x * k, off + y * k) for x, y in points(path)], fill=colour)
    return im.resize((size, size), Image.LANCZOS)


def svg(layers, ground=None, radius=0, inset=0.0):
    k = 1 - 2 * inset
    body = "".join(f'<path fill="{c}" d="{p}"/>' for c, p in layers)
    if inset:
        body = f'<g transform="translate({100 * inset:g} {100 * inset:g}) scale({k:g})">{body}</g>'
    bg = f'<rect width="100" height="100" rx="{radius}" fill="{ground}"/>' if ground else ""
    return f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 100 100">{bg}{body}</svg>\n'


def vector(layers, inset, size=108):
    """An Android vector drawable."""
    body = "\n".join(f'        <path android:fillColor="{c}" android:pathData="{p}"/>' for c, p in layers)
    return f'''<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="{size}dp" android:height="{size}dp" android:viewportWidth="100" android:viewportHeight="100">
    <group android:translateX="{100 * inset:g}" android:translateY="{100 * inset:g}" android:scaleX="{1 - 2 * inset:g}" android:scaleY="{1 - 2 * inset:g}">
{body}
    </group>
</vector>
'''


def write(path, data):
    path.parent.mkdir(parents=True, exist_ok=True)
    data.save(path) if isinstance(data, Image.Image) else path.write_text(data)
    print(path.relative_to(ROOT))


def main():
    PAD = 0.15
    write(HERE / "icon.svg", svg(mark(), INK, 22.5, PAD))
    write(HERE / "mark.svg", svg(mark()))
    write(HERE / "icon-1024.png", draw(1024, radius=0.225, inset=PAD))
    app = ROOT / "deskgeist_server/web/app"
    write(app / "icon.svg", svg(mark(), INK, 22.5, PAD))
    write(app / "favicon.png", draw(64, radius=0.225, inset=0.10))
    write(app / "icon-256.png", draw(256, radius=0.225, inset=PAD))
    write(app / "icon-512.png", draw(512, inset=0.22))
    write(app / "apple-touch-icon.png", draw(180, inset=PAD))
    write(ROOT / "macos/Icon-1024.png", mac_icon())
    white = mark("#FFFFFF", "#FFFFFF", None)
    write(ROOT / "macos/MenuBar.png", menubar())
    if (ROOT / "android/app/src/main").exists():
        res = ROOT / "android/app/src/main/res"
        write(res / "drawable/ic_launcher_foreground.xml", vector(mark(), 0.27))
        write(res / "drawable/ic_mark.xml", vector(mark(), 0))
        write(res / "drawable/ic_stat.xml", vector([x for x in white if x[0]], 0.04, 24))


def mac_icon():
    """1024 with the margin and corner macOS expects (an 824 square in the middle)."""
    im = Image.new("RGBA", (1024, 1024), (0, 0, 0, 0))
    im.alpha_composite(draw(824, radius=0.225, inset=PAD_MAC), (100, 100))
    return im


PAD_MAC = 0.15


def menubar():
    """A black template image with see-through eyes, 2× of 18 pt."""
    big = draw(36 * 8, layers=[(c, p) for c, p in mark("#000", "#000", "#F00")], transparent=True, inset=0.02)
    px = big.load()
    for y in range(big.height):
        for x in range(big.width):
            if px[x, y][0] > 60:
                px[x, y] = (0, 0, 0, 0)
    return big.resize((36, 36), Image.LANCZOS)


if __name__ == "__main__":
    main()
