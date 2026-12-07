// Renders the PNG exports from ./master/*.svg with the pre-installed Chromium.
// Run after build_logo.py:  node render_png.js
const { chromium } = require('playwright');
const fs = require('fs');
const path = require('path');

const here = __dirname;
const master = path.join(here, 'master');
const out = path.join(here, 'png');

// [svg file, output name, width px, height px, background or null for transparent]
const jobs = [
  ['icon-square.svg', 'play-store-icon-512.png', 512, 512, null],   // Play Console: 512x512, full square
  ['icon-tile.svg', 'icon-tile-1024.png', 1024, 1024, null],
  ['icon-tile.svg', 'icon-tile-192.png', 192, 192, null],
  ['icon-tile.svg', 'favicon-48.png', 48, 48, null],
  ['icon-tile.svg', 'favicon-32.png', 32, 32, null],
  ['wordmark-color.svg', 'wordmark-color-1600.png', 1600, 0, null],
  ['wordmark-white.svg', 'wordmark-white-1600.png', 1600, 0, null],
  ['wordmark-black.svg', 'wordmark-black-1600.png', 1600, 0, null],
  ['lockup-tagline-color.svg', 'lockup-tagline-color-1600.png', 1600, 0, null],
  ['social-card.svg', 'social-card-1200x630.png', 1200, 630, null],
];

function viewBox(svg) {
  const [, , w, h] = svg.match(/viewBox="([^"]+)"/)[1].split(/\s+/).map(Number);
  return { w, h };
}

(async () => {
  fs.mkdirSync(out, { recursive: true });
  const browser = await chromium.launch();
  const page = await browser.newPage();
  for (const [file, name, w, hIn] of jobs) {
    const svg = fs.readFileSync(path.join(master, file), 'utf8');
    const vb = viewBox(svg);
    const h = hIn || Math.round((w * vb.h) / vb.w);
    await page.setViewportSize({ width: w, height: h });
    await page.setContent(
      `<html><body style="margin:0;background:transparent">` +
        svg.replace('<svg ', `<svg width="${w}" height="${h}" style="display:block" `) +
        `</body></html>`
    );
    await page.screenshot({ path: path.join(out, name), omitBackground: true });
    console.log('png/' + name, `${w}x${h}`);
  }
  await browser.close();
})();
