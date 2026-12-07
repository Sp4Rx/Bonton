"""Builds the Bonton logo kit from simple geometry.

Run: python build_logo.py   (needs: pip install fonttools uharfbuzz, only for the tagline lockups)
Writes ./master/ (SVG) and ./android/ (vector drawables). Then run `node render_png.js` for PNGs.

Construction (units): stroke 30, x-height band y 45..150, ascender top y 0, baseline y 150.
Round letters overshoot by 2 above and below. Each 'o' is a ring cut into two equal halves
by a vertical gap: the fair split. A violet dot sits after the last 'n'.

Two cuts of the same wordmark:
  regular  gap 10, dot r13, normal spacing   -> anything 32 px tall or more
  small    gap 16, dot r16, +6 spacing       -> under 32 px tall, and every app icon
"""
import math, os

INK, LIME, VIOLET, NIGHT, PAPER = "#000000", "#C8FF3D", "#A78BFA", "#07080A", "#F6F7F4"
W = 30            # stroke
XH, BASE = 45, 150
R = 54.5          # o / b bowl outer radius (overshoot 2 each side)
CY = (XH + BASE) / 2
GLYPH_H = 152     # glyphs span y 0..152
CUTS = {"regular": dict(gap=10, dot_r=13, track=0), "small": dict(gap=16, dot_r=16, track=6)}
TAGLINE = "Split expenses. No network needed."
HERE = os.path.dirname(os.path.abspath(__file__))
FONT = os.path.join(HERE, "..", "fonts", "Baloo2-wght.ttf")


def f(v):
    return f"{round(v, 2):g}"


def rect(x0, y0, x1, y1):
    return f"M{f(x0)} {f(y0)}H{f(x1)}V{f(y1)}H{f(x0)}Z"


def ring(cx, cy, ro, ri):
    # full ring as one path with a hole (evenodd)
    return (f"M{f(cx-ro)} {f(cy)}A{ro} {ro} 0 1 0 {f(cx+ro)} {f(cy)}A{ro} {ro} 0 1 0 {f(cx-ro)} {f(cy)}Z"
            f"M{f(cx-ri)} {f(cy)}A{ri} {ri} 0 1 1 {f(cx+ri)} {f(cy)}A{ri} {ri} 0 1 1 {f(cx-ri)} {f(cy)}Z")


def disc(cx, cy, r):
    # a circle as a path, so Android vector drawables can use it too
    return f"M{f(cx-r)} {f(cy)}A{r} {r} 0 1 0 {f(cx+r)} {f(cy)}A{r} {r} 0 1 0 {f(cx-r)} {f(cy)}Z"


def split_ring(cx, cy, ro, ri, gap):
    h = gap / 2
    yo, yi = math.sqrt(ro * ro - h * h), math.sqrt(ri * ri - h * h)
    left = (f"M{f(cx-h)} {f(cy-yo)}A{ro} {ro} 0 0 0 {f(cx-h)} {f(cy+yo)}"
            f"L{f(cx-h)} {f(cy+yi)}A{ri} {ri} 0 0 1 {f(cx-h)} {f(cy-yi)}Z")
    right = (f"M{f(cx+h)} {f(cy-yo)}A{ro} {ro} 0 0 1 {f(cx+h)} {f(cy+yo)}"
             f"L{f(cx+h)} {f(cy+yi)}A{ri} {ri} 0 0 0 {f(cx+h)} {f(cy-yi)}Z")
    return left + right


def arch(x0, width):
    # upper half ring for 'n', outer radius width/2, centred on the stem tops
    ro = width / 2
    ri = ro - W
    cy = XH + ro
    return (f"M{f(x0)} {f(cy)}A{ro} {ro} 0 0 1 {f(x0+width)} {f(cy)}H{f(x0+width-W)}"
            f"A{ri} {ri} 0 0 0 {f(x0+W)} {f(cy)}Z")


def letter_b(x, cut):
    return [rect(x, 0, x + W, BASE), ring(x + R, CY, R, R - W)]


def letter_o(x, cut):
    return [split_ring(x + R, CY, R, R - W, cut["gap"])]


def letter_n(x, cut, width=100):
    # right stem starts 1 unit inside the arch so no anti-alias seam shows
    return [rect(x, XH, x + W, BASE), arch(x, width), rect(x + width - W, XH + width / 2 - 1, x + width, BASE)]


def letter_t(x, cut):
    return [rect(x + 15, 12, x + 15 + W, BASE), rect(x, XH, x + 62, XH + 26)]


def wordmark(cut_name="regular"):
    """Returns (letter paths, dot path, total width). Everything sits in y 0..152, x from 0."""
    cut = CUTS[cut_name]
    parts, x = [], 0
    for ch, adv, gap in (("b", 2 * R, 16), ("o", 2 * R, 16), ("n", 100, 12), ("t", 62, 10), ("o", 2 * R, 16), ("n", 100, 0)):
        parts += {"b": letter_b, "o": letter_o, "n": letter_n, "t": letter_t}[ch](x, cut)
        x += adv + (gap + cut["track"] if gap else 0)
    r = cut["dot_r"]
    dcx, dcy = x + 6 + r, XH + r - 6
    return parts, disc(dcx, dcy, r), dcx + r


def svg(view, body, title):
    return (f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="{view}" role="img">'
            f"<title>{title}</title>{body}</svg>\n")


def path(d, fill):
    return f'<path fill="{fill}" fill-rule="evenodd" d="{d}"/>'


def mark(cut, fill, dot_fill):
    # each sub-path is its own <path> so overlapping shapes don't cancel under evenodd
    parts, dot, width = wordmark(cut)
    return "".join(path(p, fill) for p in parts) + path(dot, dot_fill), width


def tagline_paths(text, size):
    """The tagline in Baloo 2 Medium as outlines (no font needed to view). Returns (svg path d, width)."""
    import uharfbuzz as hb
    from fontTools.pens.svgPathPen import SVGPathPen
    from fontTools.pens.transformPen import TransformPen
    from fontTools.ttLib import TTFont
    from fontTools.varLib import instancer
    blob = open(FONT, "rb").read()
    font = hb.Font(hb.Face(blob))
    font.set_variations({"wght": 500})
    buf = hb.Buffer()
    buf.add_str(text)
    buf.guess_segment_properties()
    hb.shape(font, buf, {"kern": True, "liga": True})
    tt = instancer.instantiateVariableFont(TTFont(FONT), {"wght": 500})
    gs, order, upem = tt.getGlyphSet(), tt.getGlyphOrder(), tt["head"].unitsPerEm
    k = size / upem
    pen, x = SVGPathPen(gs), 0
    for info, pos in zip(buf.glyph_infos, buf.glyph_positions):
        # y flips: font units go up, SVG goes down; baseline at y=0
        gs[order[info.codepoint]].draw(TransformPen(pen, (k, 0, 0, -k, (x + pos.x_offset) * k, -pos.y_offset * k)))
        x += pos.x_advance
    return pen.getCommands(), x * k


def vector_drawable(body_paths, tx, ty, s, name):
    lines = [f'    <path android:fillColor="{c}" android:fillType="evenOdd" android:pathData="{d}"/>' for d, c in body_paths]
    return ("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n"
            f"<!-- {name}: generated by assets/brand/logo/build_logo.py. Do not edit by hand. -->\n"
            '<vector xmlns:android="http://schemas.android.com/apk/res/android"\n'
            '    android:width="108dp" android:height="108dp"\n'
            '    android:viewportWidth="108" android:viewportHeight="108">\n'
            f'  <group android:translateX="{tx:.3f}" android:translateY="{ty:.3f}"\n'
            f'      android:scaleX="{s:.5f}" android:scaleY="{s:.5f}">\n'
            + "\n".join(lines) + "\n  </group>\n</vector>\n")


def write(folder, name, text):
    full = os.path.join(folder, name)
    os.makedirs(os.path.dirname(full), exist_ok=True)
    open(full, "w", newline="\n").write(text)
    return name


def main():
    out, droid = os.path.join(HERE, "master"), os.path.join(HERE, "android")
    written = []
    colours = {"color": (LIME, VIOLET), "black": (INK, INK), "white": ("#FFFFFF", "#FFFFFF")}

    # 1. Wordmarks, both cuts. Clear space = one 'o' height (105) is too much for files; keep 24 + 50 padding.
    for cut, suffix in (("regular", ""), ("small", "-small")):
        for cname, (fill, dot) in colours.items():
            body, width = mark(cut, fill, dot)
            pad = 24
            view = f"{-pad} -50 {f(width + pad * 2)} 256"   # glyphs y 0..152, a touch above centre
            written.append(write(out, f"wordmark{suffix}-{cname}.svg", svg(view, body, "bonton")))

    # 2. Tagline lockups: wordmark over the main tagline, left aligned, tagline as wide as the wordmark.
    try:
        _, _, width = wordmark("regular")
        d0, w0 = tagline_paths(TAGLINE, 100)
        size = 100 * width / w0                       # scale tagline to the wordmark's width
        d, _ = tagline_paths(TAGLINE, size)
        base = GLYPH_H + 40 + size * 0.75             # gap of 40 under the wordmark, then cap height
        tag_colour = {"color": PAPER, "black": INK, "white": "#FFFFFF"}
        for cname, (fill, dot) in colours.items():
            body, _ = mark("regular", fill, dot)
            body += f'<path fill="{tag_colour[cname]}" transform="translate(0 {f(base)})" d="{d}"/>'
            h = base + size * 0.3 + 40
            written.append(write(out, f"lockup-tagline-{cname}.svg",
                                 svg(f"-40 -40 {f(width + 80)} {f(h + 40)}", body, f"bonton: {TAGLINE}")))
    except ImportError:
        print("skipped tagline lockups: pip install fonttools uharfbuzz")
        d = None

    # 3. App icon tile (docs, web, README) and full-bleed square (Play Store masks it itself).
    #    Both use the small cut at the same size as the Android adaptive icon below.
    body, width = mark("small", LIME, VIOLET)
    s = 160 / width                                   # 160 of 256 wide = 60 of 108dp
    tx, ty = (256 - width * s) / 2, (256 - GLYPH_H * s) / 2 - 2
    g = f'<g transform="translate({tx:.2f} {ty:.2f}) scale({s:.4f})">{body}</g>'
    written.append(write(out, "icon-tile.svg", svg("0 0 256 256", f'<rect width="256" height="256" rx="56" fill="{NIGHT}"/>' + g, "Bonton")))
    written.append(write(out, "icon-square.svg", svg("0 0 256 256", f'<rect width="256" height="256" fill="{NIGHT}"/>' + g, "Bonton")))

    # 4. Social card 1200x630 (link previews, README banner).
    if d:
        _, _, wr = wordmark("regular")
        s2 = 760 / wr
        bodyr, _ = mark("regular", LIME, VIOLET)
        ts = size * s2
        card = (f'<rect width="1200" height="630" fill="{NIGHT}"/>'
                f'<g transform="translate({(1200 - wr * s2) / 2:.2f} 190) scale({s2:.4f})">{bodyr}'
                f'<path fill="{PAPER}" transform="translate(0 {f(base)})" d="{d}"/></g>')
        written.append(write(out, "social-card.svg", svg("0 0 1200 630", card, f"Bonton: {TAGLINE}")))

    # 5. Android adaptive icon (API 26+) and themed monochrome icon (API 33+).
    #    108dp canvas, 66dp safe circle in the middle. Wordmark 60dp wide fits inside it with margin.
    parts, dot, width = wordmark("small")
    s = 60 / width
    tx, ty = (108 - width * s) / 2, (108 - GLYPH_H * s) / 2
    fg = [(p, LIME) for p in parts] + [(dot, VIOLET)]
    mono = [(p, "#FFFFFFFF") for p in parts] + [(dot, "#FFFFFFFF")]
    written.append(write(droid, "drawable/ic_launcher_foreground.xml", vector_drawable(fg, tx, ty, s, "Adaptive icon foreground")))
    written.append(write(droid, "drawable/ic_launcher_monochrome.xml", vector_drawable(mono, tx, ty, s, "Themed icon (Android 13+)")))
    written.append(write(droid, "values/ic_launcher_background.xml",
                         '<?xml version="1.0" encoding="utf-8"?>\n<resources>\n'
                         f'    <color name="ic_launcher_background">{NIGHT}</color>\n</resources>\n'))
    adaptive = ('<?xml version="1.0" encoding="utf-8"?>\n'
                '<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">\n'
                '    <background android:drawable="@color/ic_launcher_background"/>\n'
                '    <foreground android:drawable="@drawable/ic_launcher_foreground"/>\n'
                '    <monochrome android:drawable="@drawable/ic_launcher_monochrome"/>\n'
                '</adaptive-icon>\n')
    written.append(write(droid, "mipmap-anydpi-v26/ic_launcher.xml", adaptive))
    written.append(write(droid, "mipmap-anydpi-v26/ic_launcher_round.xml", adaptive))
    print("wrote", len(written), "files:", ", ".join(written))


if __name__ == "__main__":
    main()
