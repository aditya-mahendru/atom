// Exports design/atom-display-prototype.html's boot scene (demoBoot(), 5.2s) as PNG frames for
// Android's bootanimation.zip format - see pack.sh and device/README.md. Captures continuously
// as fast as the browser allows, then resamples to exactly FPS frames over the real 5.2s window,
// rather than pacing screenshots at fixed intervals: demoBoot()'s own 5200ms cutoff runs on real
// wall-clock time regardless of how long each screenshot+save takes, so pacing off our own
// capture loop would drift out of sync with the page's actual animation state over many frames.
const { chromium } = require("playwright");
const fs = require("fs");
const path = require("path");

const WIDTH = 1080;
const HEIGHT = 2400;
const FPS = 30;
const DURATION_MS = 5200;
const OUT_DIR = path.join(__dirname, "frames");

async function main() {
  fs.rmSync(OUT_DIR, { recursive: true, force: true });
  fs.mkdirSync(OUT_DIR, { recursive: true });

  // --force-color-profile=srgb: without it, headless Chromium on macOS tags screenshots with a
  // wide-gamut color profile that most viewers misread as plain sRGB, washing out the design's
  // deliberately dark theme into a near-white image (confirmed by comparing getComputedStyle,
  // which already reported the correct #0b0706 background, against the screenshot pixels).
  const browser = await chromium.launch({ args: ["--no-sandbox", "--force-color-profile=srgb"] });
  const page = await browser.newPage({ viewport: { width: WIDTH, height: HEIGHT } });

  const htmlPath = path.join(__dirname, "..", "..", "design", "atom-display-prototype.html");
  await page.goto("file://" + htmlPath);
  await page.evaluate(() => document.body.classList.add("nodemo")); // hides the prototype's own demo nav buttons

  const startedAt = Date.now();
  await page.evaluate(() => demoBoot());

  const raw = [];
  while (Date.now() - startedAt < DURATION_MS + 400) {
    const t = Date.now() - startedAt;
    const buffer = await page.screenshot({ type: "png" });
    raw.push({ t, buffer });
  }

  await browser.close();

  const frameCount = Math.round(DURATION_MS / (1000 / FPS));
  for (let i = 0; i < frameCount; i++) {
    const targetT = i * (1000 / FPS);
    let best = raw[0];
    for (const sample of raw) {
      if (Math.abs(sample.t - targetT) < Math.abs(best.t - targetT)) best = sample;
    }
    const name = "part" + String(i).padStart(4, "0") + ".png";
    fs.writeFileSync(path.join(OUT_DIR, name), best.buffer);
  }

  console.log(`wrote ${frameCount} frames (${raw.length} raw samples captured) to ${OUT_DIR}`);
}

main();
