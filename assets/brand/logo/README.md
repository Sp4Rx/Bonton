# Bonton logo kit

The logo is the **wordmark**: "bonton" in lime, each **o** cut into two equal halves (the fair split), with a violet dot after the last **n**. There is no separate symbol: the app icon is the wordmark too (owner's call, 2026-12-08).

Everything here is generated. **Don't edit the SVG or XML files by hand**; change `build_logo.py` and rebuild:

```sh
pip install fonttools uharfbuzz   # only needed for the tagline lockups and social card
python build_logo.py              # writes master/ and android/
node render_png.js                # writes png/ (uses the pre-installed Chromium via Playwright)
```

## Files

| File | Use |
|---|---|
| `master/wordmark-color.svg` | The logo. Lime + violet dot, on dark backgrounds only (Night `#07080A` or darker photos) |
| `master/wordmark-white.svg` | One colour, on dark or busy backgrounds |
| `master/wordmark-black.svg` | One colour, on light backgrounds, print, stamps |
| `master/wordmark-small-*.svg` | **Small cut**: use whenever the wordmark is under 32 px tall |
| `master/lockup-tagline-*.svg` | Wordmark over "Split expenses. No network needed." (Baloo 2 Medium, as outlines) |
| `master/icon-tile.svg` | Rounded app tile for README, website, docs |
| `master/icon-square.svg` | Full-bleed square; source for the Play Store icon (Play adds the rounded mask) |
| `master/social-card.svg` | 1200×630 link preview / README banner |
| `android/` | Drop into `app/src/main/res/` in Phase 6: adaptive icon (API 26+), themed monochrome icon (Android 13+), background colour |
| `png/` | Ready-made exports: Play Store 512, tiles 1024/192, favicons 32/48, wordmarks 1600 wide, lockup, social card |
| `../fonts/Baloo2-wght.ttf` | Baloo 2 variable font (SIL OFL 1.1, licence next to it) |

## Two cuts

| Cut | O gap | Dot radius | Letter spacing | Use |
|---|---|---|---|---|
| Regular | 10 | 13 | normal | 32 px tall or more |
| Small | 16 | 16 | +6 | under 32 px tall, and every app icon |

At small sizes the regular gap closes up and the o's read as plain rings. The small cut keeps the split visible.

## Rules

- **Clear space:** keep at least the height of one **o** empty around the wordmark.
- **Minimum size:** 16 px tall (glyph height) on screen, 6 mm in print.
- **Colour:** lime + violet only on dark backgrounds. On light backgrounds use the black version. Never lime on white (it fails contrast).
- **Don't:** recolour the letters, change the dot colour on the colour version, close the gaps in the o's, stretch, rotate, outline, add shadows or gradients, or set "bonton" in another font as a logo.
- **Spelling in text:** "Bonton", capital B. The logo itself is all lower case.

## App icon

- 108 dp adaptive canvas; the wordmark is 60 dp wide, inside the 66 dp safe circle, so no launcher mask (circle, squircle, teardrop) clips it.
- Background is Night `#07080A`. The themed icon uses the same shapes in one colour; Android tints it.
- **Decided (2026-12-08):** the icon is the same one-line "bonton" wordmark at every size, launcher and favicons included. It is small on a 48 dp launcher icon (about 7 dp tall); this was accepted. No stacked or lettermark variant.
