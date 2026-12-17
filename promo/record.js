const { chromium } = require('playwright');
const path = require('path');
const fs = require('fs');
(async () => {
  const browser = await chromium.launch();
  const ctx = await browser.newContext({
    viewport: { width: 720, height: 1280 },
    recordVideo: { dir: __dirname, size: { width: 720, height: 1280 } },
  });
  const page = await ctx.newPage();
  await page.goto('file://' + path.join(__dirname, 'promo.html'));
  await page.waitForTimeout(25500);
  const video = page.video();
  await ctx.close();
  const src = await video.path();
  const dst = path.join(__dirname, 'TiketeFactura-promo.webm');
  fs.renameSync(src, dst);
  await browser.close();
  console.log('OK', dst);
})();
