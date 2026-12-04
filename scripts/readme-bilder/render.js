// Rendert die Collagen für die README aus collage.html nach docs/bilder/.
// Aufruf aus dem Repo-Wurzelordner: node scripts/readme-bilder/render.js
// Braucht Playwright mit Chromium und Pillow (python3) für den Export als WebP.
const {chromium} = require('playwright');
const {execFileSync} = require('child_process');
const path = require('path');

const ziele = {
  hero: 'hero', 'duo-home': 'home-detail', 'duo-quellen': 'quellen', 'duo-xray': 'xray',
  'duo-setup': 'einrichtung', phones: 'iphone', player: 'player', farben: 'farbschemata', icons: 'symbole',
};

(async () => {
  const hier = __dirname;
  const raus = path.join(hier, '..', '..', 'docs', 'bilder');
  const browser = await chromium.launch();
  const page = await browser.newPage({viewport: {width: 1240, height: 900}, deviceScaleFactor: 2});
  await page.goto('file://' + path.join(hier, 'collage.html'));
  await page.waitForLoadState('networkidle');
  await page.evaluate(() => document.fonts.ready);
  for (const [id, name] of Object.entries(ziele)) {
    const png = path.join(hier, 'quelle', `_${name}.png`);
    await (await page.$('#' + id)).screenshot({path: png, omitBackground: id !== 'hero'});
    execFileSync('python3', ['-c', `
from PIL import Image
im = Image.open(${JSON.stringify(png)})
w = 1600 if ${JSON.stringify(id)} == 'icons' else 1800
if im.width > w: im = im.resize((w, round(im.height * w / im.width)), Image.LANCZOS)
if ${JSON.stringify(id)} == 'hero': im = im.convert('RGB')
im.save(${JSON.stringify(path.join(raus, name + '.webp'))}, quality=86, method=6)
`]);
    console.log('docs/bilder/' + name + '.webp');
  }
  await browser.close();
})();
