"""Builds the Bonton logo SVGs from simple geometry. Run: python build_logo.py (writes ./master/).

Construction (units): stroke 30, x-height band y 45..150, ascender top y 0, baseline y 150.
Round letters overshoot by 2 above and below. Each 'o' is a ring cut into two equal halves
by a vertical gap: the fair split. A violet dot sits after the last 'n'.
"""
import math, os

INK, LIME, VIOLET, NIGHT = "#000000", "#C8FF3D", "#A78BFA", "#07080A"
W = 30            # stroke
XH, BASE = 45, 150
R = 54.5          # o / b bowl outer radius (overshoot 2 each side)
CY = (XH + BASE) / 2
GAP = 10          # width of the cut through each o
DOT_R = 13


def rect(x0, y0, x1, y1):
    return f"M{x0} {y0}H{x1}V{y1}H{x0}Z"


def ring(cx, cy, ro, ri):
    # full ring as one path with a hole (evenodd)
    return (f"M{cx-ro} {cy}A{ro} {ro} 0 1 0 {cx+ro} {cy}A{ro} {ro} 0 1 0 {cx-ro} {cy}Z"
            f"M{cx-ri} {cy}A{ri} {ri} 0 1 1 {cx+ri} {cy}A{ri} {ri} 0 1 1 {cx-ri} {cy}Z")


def split_ring(cx, cy, ro, ri, gap):
    h = gap / 2
    yo, yi = math.sqrt(ro * ro - h * h), math.sqrt(ri * ri - h * h)
    f = lambda v: round(v, 2)
    left = (f"M{f(cx-h)} {f(cy-yo)}A{ro} {ro} 0 0 0 {f(cx-h)} {f(cy+yo)}"
            f"L{f(cx-h)} {f(cy+yi)}A{ri} {ri} 0 0 1 {f(cx-h)} {f(cy-yi)}Z")
    right = (f"M{f(cx+h)} {f(cy-yo)}A{ro} {ro} 0 0 1 {f(cx+h)} {f(cy+yo)}"
             f"L{f(cx+h)} {f(cy+yi)}A{ri} {ri} 0 0 0 {f(cx+h)} {f(cy-yi)}Z")
    return left + right


def arch(x0, width):
    # upper half ring for 'n', outer radius width/2, centred on the stem tops
    ro = width / 2
    ri = ro - W
    cx, cy = x0 + ro, XH + ro
    return (f"M{x0} {cy}A{ro} {ro} 0 0 1 {x0+width} {cy}H{x0+width-W}"
            f"A{ri} {ri} 0 0 0 {x0+W} {cy}Z")


def letter_b(x):
    return [rect(x, 0, x + W, BASE), ring(x + R, CY, R, R - W)]


def letter_o(x):
    return [split_ring(x + R, CY, R, R - W, GAP)]


def letter_n(x, width=100):
    # right stem starts 1 unit inside the arch so no anti-alias seam shows
    return [rect(x, XH, x + W, BASE), arch(x, width), rect(x + width - W, XH + width / 2 - 1, x + width, BASE)]


def letter_t(x):
    return [rect(x + 15, 12, x + 15 + W, BASE), rect(x, XH, x + 62, XH + 26)]


def wordmark():
    parts, x = [], 0
    for ch, adv, gap in (("b", 2 * R, 16), ("o", 2 * R, 16), ("n", 100, 12), ("t", 62, 10), ("o", 2 * R, 16), ("n", 100, 0)):
        parts += {"b": letter_b, "o": letter_o, "n": letter_n, "t": letter_t}[ch](x)
        x += adv + gap
    return parts, x  # x = right edge of last n


def svg(view, body, title):
    return (f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="{view}" role="img">'
            f"<title>{title}</title>{body}</svg>\n")


def path(d, fill, evenodd=True):
    rule = ' fill-rule="evenodd"' if evenodd else ""
    return f'<path fill="{fill}"{rule} d="{d}"/>'


def main():
    out = os.path.join(os.path.dirname(os.path.abspath(__file__)), "master")
    os.makedirs(out, exist_ok=True)
    parts, right = wordmark()
    # each sub-path is its own <path> so overlapping shapes don't cancel under evenodd
    letters = lambda fill: "".join(path(p, fill) for p in parts)
    dot_cx, dot_cy = right + 6 + DOT_R, XH + DOT_R - 6
    dot = lambda fill: f'<circle cx="{dot_cx}" cy="{dot_cy}" r="{DOT_R}" fill="{fill}"/>'
    pad = 24
    vw = dot_cx + DOT_R + pad * 2
    view = f"{-pad} -50 {vw} 256"  # lockup height 256; glyphs span y 0..152, sitting a touch above centre
    files = {
        "wordmark-black.svg": letters(INK) + dot(INK),
        "wordmark-white.svg": letters("#FFFFFF") + dot("#FFFFFF"),
        "wordmark-color.svg": letters(LIME) + dot(VIOLET),
    }
    for name, body in files.items():
        open(os.path.join(out, name), "w").write(svg(view, body, "bonton"))
    # app icon: the full wordmark is the logo, centred on a night tile (owner's call, 2026-12-08)
    ww = dot_cx + DOT_R                      # wordmark width, glyphs span y 0..152
    s = 208 / ww                             # 208 of 256 wide
    tx, ty = (256 - ww * s) / 2, (256 - 152 * s) / 2 - 2   # a touch above centre
    icon = (f'<rect width="256" height="256" rx="56" fill="{NIGHT}"/>'
            f'<g transform="translate({tx:.2f} {ty:.2f}) scale({s:.4f})">{letters(LIME)}{dot(VIOLET)}</g>')
    open(os.path.join(out, "icon-tile.svg"), "w").write(svg("0 0 256 256", icon, "Bonton"))
    print("wrote", sorted(os.listdir(out)))


if __name__ == "__main__":
    main()
