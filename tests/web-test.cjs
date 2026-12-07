/*
 * End-to-end tests for the GWT build.
 *
 * Prerequisites:
 *   ./gradlew :html:dist
 *   npm install
 *   npm run test:web
 *
 * Chromium is used through Playwright's executablePath, so no browser download is needed.
 * Override CHROMIUM_PATH if your Chromium lives somewhere else.
 */
const assert = require('assert');
const fs = require('fs');
const http = require('http');
const os = require('os');
const path = require('path');
const { chromium } = require('playwright-core');

const ROOT = path.resolve(__dirname, '..');
const DIST = path.join(ROOT, 'html', 'build', 'dist');
const FIXTURES = path.join(ROOT, 'test-fixtures');
const MAKERKING = process.env.MAKERKING_ASSETS
  || path.join(os.homedir(), 'git', 'MakerKing', 'client', 'assets');
const SHOTS = process.env.SHOT_DIR
  || path.join(os.tmpdir(), 'atlas-viewer-shots');
const CHROMIUM = process.env.CHROMIUM_PATH || '/usr/bin/chromium';

const MIME = {
  '.html': 'text/html; charset=utf-8',
  '.js': 'application/javascript; charset=utf-8',
  '.css': 'text/css; charset=utf-8',
  '.json': 'application/json; charset=utf-8',
  '.png': 'image/png',
  '.jpg': 'image/jpeg',
  '.jpeg': 'image/jpeg',
  '.webp': 'image/webp',
  '.gif': 'image/gif',
  '.svg': 'image/svg+xml',
  '.ico': 'image/x-icon',
  '.fnt': 'text/plain; charset=utf-8',
  '.txt': 'text/plain; charset=utf-8',
  '.glsl': 'text/plain; charset=utf-8',
  '.map': 'application/json; charset=utf-8',
  '.woff2': 'font/woff2'
};

function startServer() {
  assert(fs.existsSync(DIST), `Missing ${DIST}. Run ./gradlew :html:dist first.`);
  const server = http.createServer((req, res) => {
    try {
      let urlPath = decodeURIComponent((req.url || '/').split('?')[0]);
      if (urlPath.endsWith('/')) urlPath += 'index.html';
      const file = path.resolve(DIST, '.' + urlPath);
      if (!file.startsWith(DIST + path.sep) && file !== DIST) {
        res.writeHead(403);
        res.end('Forbidden');
        return;
      }
      if (!fs.existsSync(file) || !fs.statSync(file).isFile()) {
        res.writeHead(404, { 'Content-Type': 'text/plain' });
        res.end('Not found');
        return;
      }
      res.writeHead(200, {
        'Content-Type': MIME[path.extname(file).toLowerCase()] || 'application/octet-stream',
        'Cache-Control': 'no-store'
      });
      fs.createReadStream(file).pipe(res);
    } catch (err) {
      res.writeHead(500);
      res.end(String(err));
    }
  });
  return new Promise((resolve, reject) => {
    server.once('error', reject);
    server.listen(0, '127.0.0.1', () => {
      resolve({ server, port: server.address().port });
    });
  });
}


async function loadFiles(page, files, expectedRevision) {
  const before = await page.evaluate(() => window.atlasViewer.getDebug().revision);
  await page.setInputFiles('#file-input', files);
  const wanted = expectedRevision === undefined ? before + 1 : expectedRevision;
  await page.waitForFunction(rev => {
    const d = window.atlasViewer.getDebug();
    return d.revision >= rev && !d.loading;
  }, wanted, { timeout: 30000 });
  await page.waitForTimeout(350);
  return page.evaluate(() => window.atlasViewer.getDebug());
}

async function getDebug(page) {
  return page.evaluate(() => window.atlasViewer.getDebug());
}

async function getUi(page) {
  return page.evaluate(() => window.atlasViewer.getUi());
}

async function waitForUi(page) {
  await page.waitForFunction(() => {
    const ui = window.atlasViewer && window.atlasViewer.getUi();
    return ui && !ui.busy && !ui.loading;
  }, null, { timeout: 10000 });
  await page.waitForTimeout(250);
}

async function screenshot(page, name) {
  fs.mkdirSync(SHOTS, { recursive: true });
  await page.screenshot({ path: path.join(SHOTS, name + '.png') });
}

async function sampleCanvas(page, x, y) {
  return page.evaluate(({ x, y }) => {
    const canvas = document.querySelector('canvas');
    if (!canvas) return null;
    const tmp = document.createElement('canvas');
    tmp.width = canvas.width;
    tmp.height = canvas.height;
    const ctx = tmp.getContext('2d');
    ctx.drawImage(canvas, 0, 0);
    const data = ctx.getImageData(Math.max(0, Math.min(tmp.width - 1, Math.floor(x))),
      Math.max(0, Math.min(tmp.height - 1, Math.floor(y))), 1, 1).data;
    return [data[0], data[1], data[2], data[3]];
  }, { x, y });
}

function colorDistance(a, b) {
  return Math.abs(a[0] - b[0]) + Math.abs(a[1] - b[1]) + Math.abs(a[2] - b[2]);
}

async function screenPointFor(page, atlasX, atlasY) {
  const d = await getDebug(page);
  return {
    x: d.view.x + atlasX * d.view.scale,
    y: d.view.y + atlasY * d.view.scale
  };
}

async function hoverAtlasPoint(page, atlasX, atlasY) {
  const p = await screenPointFor(page, atlasX, atlasY);
  await page.mouse.move(p.x, p.y);
  await page.waitForTimeout(250);
  return getUi(page);
}

async function hoverRegion(page, regionName) {
  const d = await getDebug(page);
  const region = d.regions.find(r => r.displayName === regionName || r.name === regionName);
  assert(region, 'Region not found: ' + regionName);
  const atlasX = region.x + region.width / 2;
  const atlasY = region.y + region.height / 2;
  const ui = await hoverAtlasPoint(page, atlasX, atlasY);
  assert(ui.hoverInfo.toLowerCase().startsWith(regionName.toLowerCase()),
    `Expected hover for ${regionName}, got: ${ui.hoverInfo}`);
  return { region, ui };
}

async function countBrightPixels(page) {
  return page.evaluate(() => {
    const canvas = document.querySelector('canvas');
    const tmp = document.createElement('canvas');
    tmp.width = canvas.width;
    tmp.height = canvas.height;
    const ctx = tmp.getContext('2d');
    ctx.drawImage(canvas, 0, 0);
    const data = ctx.getImageData(0, 0, tmp.width, tmp.height).data;
    let count = 0;
    for (let i = 0; i < data.length; i += 4) {
      if (data[i] > 225 && data[i + 1] > 225 && data[i + 2] > 225 && data[i + 3] > 200) count++;
    }
    return count;
  });
}

function writeTempAtlas(name, text) {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'atlas-viewer-test-'));
  const file = path.join(dir, name);
  fs.writeFileSync(file, text, 'utf8');
  return { dir, file };
}

(async () => {
  const { server, port } = await startServer();
  fs.mkdirSync(SHOTS, { recursive: true });
  const browser = await chromium.launch({
    headless: true,
    executablePath: CHROMIUM,
    args: [
      '--no-sandbox',
      '--use-gl=angle',
      '--use-angle=swiftshader',
      '--enable-unsafe-swiftshader',
      '--disable-gpu-sandbox'
    ]
  });
  const context = await browser.newContext({
    viewport: { width: 1440, height: 900 },
    deviceScaleFactor: 1
  });
  const page = await context.newPage();
  const pageErrors = [];
  const consoleErrors = [];
  const badResponses = [];
  page.on('pageerror', err => pageErrors.push(String(err)));
  page.on('console', msg => {
    if (msg.type() === 'error') {
      const text = msg.text();
      // Chromium's headless mode emits this policy warning about GWT's unload hook.
      if (text.includes('Permissions policy violation: unload')) return;
      consoleErrors.push(text);
    }
  });
  page.on('response', res => {
    if (res.status() >= 400) badResponses.push(res.status() + ' ' + res.url());
  });

  console.log('Serving', DIST, 'at http://127.0.0.1:' + port);
  await page.goto('http://127.0.0.1:' + port + '/', { waitUntil: 'load' });
  await page.waitForFunction(() => window.atlasViewer, null, { timeout: 30000 });
  await page.waitForFunction(() => {
    const ui = window.atlasViewer.getUi();
    return ui && !ui.busy && !ui.loading;
  }, null, { timeout: 30000 });

  // ------------------------------------------------------------------
  // Initial state
  // ------------------------------------------------------------------
  console.log('\n[1] Initial state');
  assert.strictEqual(await page.title(), 'libGDX Atlas Viewer');
  assert(await page.isVisible('#empty-state'));
  assert(await page.isVisible('#toolbar'));
  assert(await page.isVisible('#statusbar'));
  let ui = await getUi(page);
  assert.strictEqual(ui.hasModel, false);
  assert.strictEqual(ui.pageCount, 0);
  assert.strictEqual(await page.evaluate(() => window.atlasViewer.getStartupError()), null);
  assert(await page.locator('#fatal-overlay').evaluate(el => !el.classList.contains('visible')));
  await screenshot(page, '01-empty');

  // ------------------------------------------------------------------
  // Basic atlas features
  // ------------------------------------------------------------------
  console.log('\n[2] Basic single-page atlas with all feature fields');
  let debug = await loadFiles(page, [
    path.join(FIXTURES, 'basic.atlas'),
    path.join(FIXTURES, 'basic.png')
  ]);
  assert.strictEqual(debug.source, 'basic.atlas');
  assert.strictEqual(debug.pageCount, 1);
  assert.strictEqual(debug.totalRegions, 20);
  assert.strictEqual(debug.pages[0].missing, false);
  assert.strictEqual(debug.pages[0].filter, 'Linear,Linear');
  assert.strictEqual(debug.pages[0].width, 512);
  await waitForUi(page);
  ui = await getUi(page);
  assert.strictEqual(ui.hasModel, true);
  assert.strictEqual(ui.pageCount, 1);
  assert(ui.pageInfo.indexOf('20 regions') >= 0, ui.pageInfo);
  assert(await page.locator('#empty-state').evaluate(el => el.classList.contains('hidden')));
  assert(await page.isVisible('#page-control'));
  assert.strictEqual(await page.locator('#page-select option').count(), 1);
  assert((await page.locator('#page-select option').first().textContent()).includes('basic.png'));
  assert.strictEqual(await page.locator('#label-mode').count(), 0);
  assert.strictEqual(await page.locator('#zoom-in').count(), 0);
  assert.strictEqual(await page.locator('#fit-btn').count(), 0);
  assert(await page.locator('#size-warning').evaluate(el => el.classList.contains('hidden')));

  const rotated = debug.regions.find(r => r.name === 'rotated_true');
  assert(rotated && rotated.rotate && rotated.degrees === 90);
  assert.strictEqual(rotated.width, 40);
  assert.strictEqual(rotated.height, 80);
  assert.strictEqual(rotated.rawWidth, 80);
  const r180 = debug.regions.find(r => r.name === 'rotated_180');
  assert(r180 && !r180.rotate && r180.degrees === 180);
  const r270 = debug.regions.find(r => r.name === 'rotated_270');
  assert(r270 && !r270.rotate && r270.degrees === 270);
  const frames = debug.regions.filter(r => r.name === 'frame');
  assert.deepStrictEqual(frames.map(f => f.index), [0, 1, 2]);
  assert.deepStrictEqual(frames.map(f => f.displayName), ['frame [0]', 'frame [1]', 'frame [2]']);
  const nine = debug.regions.find(r => r.name === 'ninepatch');
  assert(nine.extras && nine.extras.split && nine.extras.pad);
  assert.deepStrictEqual(nine.extras.split, [8, 8, 8, 8]);
  const trim = debug.regions.find(r => r.name === 'rock');
  assert.strictEqual(trim.origWidth, 64);
  assert.strictEqual(trim.origHeight, 64);
  assert.strictEqual(trim.offsetX, 8);
  const modern = debug.regions.find(r => r.name === 'modern_trim');
  assert.strictEqual(modern.origWidth, 48);
  assert.strictEqual(modern.origHeight, 64);
  const edge = debug.regions.find(r => r.name === 'edge_bleed');
  assert(edge.x + edge.width > debug.pages[0].width, 'edge_bleed should extend past the page');
  const cafe = debug.regions.find(r => r.name === 'café');
  assert(cafe, 'non-ASCII region should parse');

  await page.waitForTimeout(300);
  const background = await sampleCanvas(page, 20, 200);
  const pageEmpty = await sampleCanvas(page,
    debug.view.x + 450 * debug.view.scale,
    debug.view.y + 420 * debug.view.scale);
  const heroCenter = await sampleCanvas(page,
    debug.view.x + 64 * debug.view.scale,
    debug.view.y + 48 * debug.view.scale);
  assert(colorDistance(background, pageEmpty) > 12, 'page should render over the background');
  assert(colorDistance(pageEmpty, heroCenter) > 12, 'region overlay should alter the page pixels');

  const labelPixels = await countBrightPixels(page);
  assert(labelPixels > 500, `labels should be rendered (${labelPixels} bright pixels)`);

  const hover = await hoverRegion(page, 'hero_idle');
  assert(hover.ui.hoverInfo.includes('96x64'), hover.ui.hoverInfo);
  await hoverRegion(page, 'rotated_true');
  await hoverRegion(page, 'rock');
  const nineHover = await hoverRegion(page, 'ninepatch');
  assert(nineHover.ui.hoverInfo.includes('split'), nineHover.ui.hoverInfo);
  assert(nineHover.ui.hoverInfo.includes('pad'), nineHover.ui.hoverInfo);
  await hoverRegion(page, 'café');
  await screenshot(page, '02-basic');

  console.log('\n[3] Zoom, pan and resize');
  await page.evaluate(() => window.atlasViewer.fit());
  let before = await getDebug(page);
  await page.evaluate(() => window.atlasViewer.zoom(1.25));
  await page.waitForTimeout(120);
  let after = await getDebug(page);
  assert(after.view.scale > before.view.scale * 1.1, 'zoom-in should increase scale');
  await page.evaluate(() => window.atlasViewer.actualSize());
  await page.waitForTimeout(120);
  after = await getDebug(page);
  assert(Math.abs(after.view.scale - 1) < 0.01, '1:1 should use scale 1');
  await page.evaluate(() => window.atlasViewer.fit());
  await page.waitForTimeout(120);
  const fitScale = (await getDebug(page)).view.scale;
  await page.mouse.move(720, 450);
  await page.mouse.wheel(0, -2);
  await page.waitForTimeout(200);
  assert((await getDebug(page)).view.scale > fitScale, 'wheel should zoom in');
  await page.evaluate(() => window.atlasViewer.fit());
  await page.waitForTimeout(150);
  before = await getDebug(page);
  await page.mouse.move(720, 450);
  await page.mouse.down();
  await page.mouse.move(820, 500, { steps: 5 });
  await page.mouse.up();
  await page.waitForTimeout(200);
  after = await getDebug(page);
  assert(Math.abs((after.view.x - before.view.x) - 100) < 8,
    `drag should pan x (moved ${after.view.x - before.view.x})`);
  assert(Math.abs((after.view.y - before.view.y) - 50) < 8,
    `drag should pan y (moved ${after.view.y - before.view.y})`);
  await page.evaluate(() => window.atlasViewer.fit());
  await page.waitForTimeout(150);

  await page.setViewportSize({ width: 1060, height: 720 });
  await page.waitForTimeout(500);
  const resized = await getDebug(page);
  assert.strictEqual(Math.round(resized.view.width), 1060);
  assert.strictEqual(Math.round(resized.view.height), 720);
  assert(resized.view.y >= resized.view.insetTop - 1);
  assert(resized.view.y + resized.pages[0].height * resized.view.scale
    <= 720 - resized.view.insetBottom + 1);
  await screenshot(page, '04-resized');
  await page.setViewportSize({ width: 1440, height: 900 });
  await page.waitForTimeout(400);
  await page.evaluate(() => window.atlasViewer.fit());

  // ------------------------------------------------------------------
  // Multi-page atlas and page switching
  // ------------------------------------------------------------------
  console.log('\n[4] Multi-page atlas');
  debug = await loadFiles(page, [
    path.join(FIXTURES, 'multipage.atlas'),
    path.join(FIXTURES, 'particles.png'),
    path.join(FIXTURES, 'embers.png')
  ]);
  assert.strictEqual(debug.pageCount, 2);
  assert.strictEqual(debug.totalRegions, 8);
  assert.strictEqual(debug.pages[0].file, 'textures/particles.png');
  assert.strictEqual(debug.pages[1].file, 'textures/embers.png');
  assert.strictEqual(debug.pages[0].missing, false);
  assert.strictEqual(debug.pages[1].missing, false);
  await waitForUi(page);
  assert.strictEqual(await page.locator('#page-select option').count(), 2);
  assert((await page.locator('#page-select option').nth(1).textContent()).includes('embers.png'));

  const p0background = await sampleCanvas(page,
    debug.view.x + 243 * debug.view.scale,
    debug.view.y + 115 * debug.view.scale);
  await page.selectOption('#page-select', '1');
  await page.waitForFunction(() => window.atlasViewer.getDebug().currentPage === 1);
  await page.waitForTimeout(350);
  debug = await getDebug(page);
  assert.strictEqual(debug.currentPage, 1);
  assert.strictEqual(await page.locator('#page-select').inputValue(), '1');
  const cinder = debug.regions.find(r => r.name === 'cinder');
  assert(cinder && cinder.rotate && cinder.width === 32 && cinder.height === 64);
  const p1background = await sampleCanvas(page,
    debug.view.x + 110 * debug.view.scale,
    debug.view.y + 220 * debug.view.scale);
  assert(colorDistance(p0background, p1background) > 10,
    'switching pages should display a different page texture');
  const multiHover = await hoverRegion(page, 'cinder');
  assert(multiHover.ui.hoverInfo.includes('rotated 90'));
  ui = await getUi(page);
  assert(ui.pageInfo.includes('textures/embers.png'), ui.pageInfo);
  await screenshot(page, '05-multipage');

  await page.selectOption('#page-select', '0');
  await page.waitForFunction(() => window.atlasViewer.getDebug().currentPage === 0);
  await page.waitForTimeout(250);
  await screenshot(page, '06-multipage-page0');

  // ------------------------------------------------------------------
  // Missing textures and adding pages later
  // ------------------------------------------------------------------
  console.log('\n[5] Missing page textures, then add them');
  const beforeMissing = (await getDebug(page)).revision;
  await page.setInputFiles('#file-input', [path.join(FIXTURES, 'multipage.atlas')]);
  await page.waitForFunction(rev => {
    const d = window.atlasViewer.getDebug();
    return d.revision > rev && !d.loading;
  }, beforeMissing, { timeout: 30000 });
  await page.waitForTimeout(500);
  debug = await getDebug(page);
  assert.strictEqual(debug.pages[0].missing, true);
  assert.strictEqual(debug.pages[1].missing, true);
  assert(debug.totalRegions === 8);
  assert(debug.warnings.includes('Missing page texture'));
  ui = await getUi(page);
  assert(ui.pageInfo.includes('missing texture'));
  assert(await page.isVisible('#toast.visible'));
  assert((await page.textContent('#toast-text')).includes('page textures are missing'));
  const missingRegion = await sampleCanvas(page,
    debug.view.x + 32 * debug.view.scale,
    debug.view.y + 20 * debug.view.scale);
  assert(colorDistance(missingRegion, background) > 10,
    'region overlays should still be drawn for a missing page');
  await screenshot(page, '07-missing-textures');

  const beforeParticles = debug.revision;
  await page.setInputFiles('#file-input', [path.join(FIXTURES, 'particles.png')]);
  await page.waitForFunction(rev => {
    const d = window.atlasViewer.getDebug();
    return d.revision > rev && d.pages[0].missing === false;
  }, beforeParticles, { timeout: 30000 });
  await page.waitForTimeout(400);
  debug = await getDebug(page);
  assert.strictEqual(debug.pages[0].missing, false);
  assert.strictEqual(debug.pages[1].missing, true);
  assert((await page.locator('#page-select option').nth(1).textContent()).includes('missing'));
  await screenshot(page, '08-half-missing');

  const beforeEmbers = debug.revision;
  await page.setInputFiles('#file-input', [path.join(FIXTURES, 'embers.png')]);
  await page.waitForFunction(rev => {
    const d = window.atlasViewer.getDebug();
    return d.revision > rev && d.pages[1].missing === false;
  }, beforeEmbers, { timeout: 30000 });
  await page.waitForTimeout(400);
  debug = await getDebug(page);
  assert.strictEqual(debug.pages[0].missing, false);
  assert.strictEqual(debug.pages[1].missing, false);

  // ------------------------------------------------------------------
  // Premultiplied alpha pages
  // ------------------------------------------------------------------
  console.log('\n[6] Premultiplied alpha pages render like straight alpha');
  debug = await loadFiles(page, [
    path.join(FIXTURES, 'pma.atlas'),
    path.join(FIXTURES, 'pma.png')
  ]);
  assert.strictEqual(debug.pages[0].pma, true);
  const pmaPixel = await sampleCanvas(page,
    debug.view.x + 32 * debug.view.scale,
    debug.view.y + 32 * debug.view.scale);
  await screenshot(page, '09a-pma');
  debug = await loadFiles(page, [
    path.join(FIXTURES, 'straight.atlas'),
    path.join(FIXTURES, 'straight.png')
  ]);
  assert.strictEqual(debug.pages[0].pma, false);
  const straightPixel = await sampleCanvas(page,
    debug.view.x + 32 * debug.view.scale,
    debug.view.y + 32 * debug.view.scale);
  await screenshot(page, '09b-straight-alpha');
  assert(colorDistance(pmaPixel, straightPixel) <= 3,
    `PMA and straight pages should composite the same (${pmaPixel} vs ${straightPixel})`);
  assert(pmaPixel[0] > 100 && pmaPixel[3] === 255, 'transparent page should blend over the checkerboard');

  // ------------------------------------------------------------------
  // Stale atlas page size metadata
  // ------------------------------------------------------------------
  console.log('\n[7] Stale page metadata uses real texture dimensions');
  debug = await loadFiles(page, [
    path.join(FIXTURES, 'mismatch.atlas'),
    path.join(FIXTURES, 'mismatch.png')
  ]);
  assert.strictEqual(debug.pages[0].width, 96);
  assert.strictEqual(debug.pages[0].height, 96);
  assert.strictEqual(debug.pages[0].textureHeight, 128);
  assert.strictEqual(debug.pages[0].displayHeight, 128);
  assert.strictEqual(debug.pages[0].sizeMismatch, true);
  const sizeWarning = page.locator('#size-warning');
  assert(await sizeWarning.isVisible());
  assert((await sizeWarning.textContent()).includes('image size differs from atlas'));
  assert.strictEqual(await sizeWarning.evaluate(el => getComputedStyle(el).color), 'rgb(255, 122, 122)');
  const bottomRegion = debug.regions.find(r => r.name === 'bottom');
  assert.strictEqual(bottomRegion.y, 96);
  const bottomPixel = await sampleCanvas(page,
    debug.view.x + 16 * debug.view.scale,
    debug.view.y + 112 * debug.view.scale);
  assert(colorDistance(bottomPixel, background) > 15,
    'regions below the stale metadata height should still be inside the rendered page');
  await screenshot(page, '09c-stale-page-metadata');

  // ------------------------------------------------------------------
  // Real MakerKing atlases
  // ------------------------------------------------------------------
  console.log('\n[8] Real MakerKing atlas files');
  const real = path.join(MAKERKING, 'gfx_1080', 'objectthumbnail');
  if (fs.existsSync(path.join(real, 'objectthumbnail.atlas'))) {
    debug = await loadFiles(page, [
      path.join(real, 'objectthumbnail.atlas'),
      path.join(real, 'objectthumbnail.png')
    ]);
    assert.strictEqual(debug.source, 'objectthumbnail.atlas');
    assert.strictEqual(debug.totalRegions, 80);
    assert.strictEqual(debug.pages[0].filter, 'MipMapLinearLinear,Linear');
    await hoverRegion(page, 'beartrap');
    await screenshot(page, '09-makerking-objectthumbnail');

    const layers = path.join(MAKERKING, 'gfx_1080', 'background', 'mountains', 'desert');
    debug = await loadFiles(page, [
      path.join(layers, 'layers.atlas'),
      path.join(layers, 'layers.png')
    ]);
    const foreground = debug.regions.find(r => r.name === 'foreground');
    assert(foreground);
    assert.strictEqual(foreground.x, -1);
    assert(foreground.x + foreground.width > debug.pages[0].width,
      'real atlas region can bleed outside its page');
    await screenshot(page, '10-makerking-layers-bleed');

    const npot = path.join(MAKERKING, 'gfx', 'circuits', 'wires');
    debug = await loadFiles(page, [
      path.join(npot, 'normal.atlas'),
      path.join(npot, 'normal.png')
    ]);
    assert.strictEqual(debug.pages[0].missing, false);
    assert(debug.warningList.some(w => w.includes('not power-of-two')), debug.warnings);
    assert(debug.warningList.some(w => w.includes('repeat was clamped')), debug.warnings);
    await screenshot(page, '11-makerking-npot-repeat');

    const brick = path.join(MAKERKING, 'gfx_src', 'block', 'brick');
    if (fs.existsSync(path.join(brick, 'flat.atlas'))) {
      debug = await loadFiles(page, [
        path.join(brick, 'flat.atlas'),
        path.join(brick, 'flat.png')
      ]);
      assert.strictEqual(debug.pages[0].height, 1148);
      assert.strictEqual(debug.pages[0].textureHeight, 1341);
      assert.strictEqual(debug.pages[0].displayHeight, 1341);
      assert.strictEqual(debug.pages[0].sizeMismatch, true);
      await hoverRegion(page, 'plains_topleftcorner');
      await screenshot(page, '11b-makerking-brick-stale-metadata');
    }

    const menu = path.join(MAKERKING, 'gfx_1080', 'menu');
    const menuStart = Date.now();
    debug = await loadFiles(page, [
      path.join(menu, 'menu.atlas'),
      path.join(menu, 'menu.png')
    ], undefined);
    assert.strictEqual(debug.totalRegions, 403);
    assert.strictEqual(debug.pages[0].width, 2048);
    assert(Date.now() - menuStart < 30000, 'large atlas should load in a reasonable time');
    await waitForUi(page);
    await screenshot(page, '12-makerking-menu-403-regions');
    console.log('  Loaded MakerKing menu with 403 regions in', Date.now() - menuStart, 'ms');
  } else {
    console.log('  Skipping real-asset checks: MakerKing assets not found at', MAKERKING);
  }

  // ------------------------------------------------------------------
  // Filename fallback: one atlas + one differently named texture
  // ------------------------------------------------------------------
  console.log('\n[9] Single-page filename fallback');
  const temp = writeTempAtlas('renamed.atlas', fs.readFileSync(path.join(FIXTURES, 'basic.atlas'), 'utf8'));
  const renamedTexture = path.join(temp.dir, 'totally-different-name.png');
  fs.copyFileSync(path.join(FIXTURES, 'basic.png'), renamedTexture);
  debug = await loadFiles(page, [temp.file, renamedTexture]);
  assert.strictEqual(debug.pages[0].missing, false,
    'a single page atlas should accept a single arbitrarily named texture');

  // ------------------------------------------------------------------
  // Error handling
  // ------------------------------------------------------------------
  console.log('\n[10] Error handling');
  const broken = writeTempAtlas('broken.atlas', [
    'broken.png',
    'size: 64, 64',
    'format: NOPE',
    'filter: Linear, Linear',
    'r',
    '  rotate: false',
    '  xy: 0, 0',
    '  size: 16, 16',
    ''
  ].join('\n'));
  const beforeError = await getUi(page);
  await page.setInputFiles('#file-input', [broken.file, path.join(FIXTURES, 'basic.png')]);
  await page.waitForFunction(rev => window.atlasViewer.getUi().errorRevision > rev,
    beforeError.errorRevision, { timeout: 20000 });
  await page.waitForTimeout(350);
  ui = await getUi(page);
  assert(ui.error.includes('invalid page field'), ui.error);
  assert(await page.isVisible('#toast.visible'));
  assert((await page.textContent('#toast-text')).includes('invalid page field'));
  // The last good atlas remains visible.
  assert.strictEqual(ui.hasModel, true);
  await screenshot(page, '13-error-malformed');

  const revBeforeMultiple = (await getUi(page)).errorRevision;
  await page.setInputFiles('#file-input', [
    path.join(FIXTURES, 'basic.atlas'),
    path.join(FIXTURES, 'multipage.atlas'),
    path.join(FIXTURES, 'basic.png')
  ]);
  await page.waitForFunction(rev => window.atlasViewer.getUi().errorRevision > rev,
    revBeforeMultiple, { timeout: 20000 });
  await page.waitForTimeout(300);
  ui = await getUi(page);
  assert(ui.error.includes('only one .atlas'), ui.error);

  // Selecting only images before ever choosing an atlas is a friendly error.
  const fresh = await context.newPage();
  await fresh.goto('http://127.0.0.1:' + port + '/', { waitUntil: 'load' });
  await fresh.waitForFunction(() => window.atlasViewer, null, { timeout: 30000 });
  await fresh.setInputFiles('#file-input', [path.join(FIXTURES, 'basic.png')]);
  await fresh.waitForFunction(() => window.atlasViewer.getUi().error.length > 0, null, { timeout: 20000 });
  assert((await fresh.evaluate(() => window.atlasViewer.getUi().error)).includes('Select a .atlas file'));
  await fresh.close();

  // ------------------------------------------------------------------
  // Responsive layout
  // ------------------------------------------------------------------
  console.log('\n[11] Responsive layout');
  await page.setViewportSize({ width: 430, height: 820 });
  await page.waitForTimeout(600);
  if (await page.isVisible('#toast.visible')) await page.click('#toast-close');
  await page.waitForTimeout(250);
  debug = await getDebug(page);
  assert.strictEqual(Math.round(debug.view.width), 430);
  assert(debug.view.insetTop >= 50);
  assert(await page.isVisible('#toolbar'));
  assert(await page.isVisible('#statusbar'));
  const overflow = await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth + 1);
  assert(overflow, 'mobile layout should not overflow horizontally');
  await screenshot(page, '14-mobile');
  await page.setViewportSize({ width: 1440, height: 900 });
  await page.waitForTimeout(400);

  // ------------------------------------------------------------------
  // Startup diagnostics
  // ------------------------------------------------------------------
  console.log('\n[12] Startup diagnostics');
  const noGlBrowser = await chromium.launch({
    headless: true,
    executablePath: CHROMIUM,
    args: ['--no-sandbox', '--disable-webgl', '--disable-webgl2']
  });
  const noGlPage = await noGlBrowser.newPage({ viewport: { width: 1200, height: 800 } });
  await noGlPage.goto('http://127.0.0.1:' + port + '/', { waitUntil: 'load' });
  await noGlPage.waitForFunction(() => window.atlasViewer && window.atlasViewer.getStartupError(), null, { timeout: 15000 });
  const noGlError = await noGlPage.evaluate(() => window.atlasViewer.getStartupError());
  assert(noGlError.includes('WebGL'), noGlError);
  assert(await noGlPage.locator('#fatal-overlay').evaluate(el => el.classList.contains('visible')));
  fs.mkdirSync(SHOTS, { recursive: true });
  await noGlPage.screenshot({ path: path.join(SHOTS, '15-startup-webgl-error.png') });
  await noGlBrowser.close();

  const fileBrowser = await chromium.launch({
    headless: true,
    executablePath: CHROMIUM,
    args: ['--no-sandbox', '--use-gl=angle', '--use-angle=swiftshader', '--enable-unsafe-swiftshader']
  });
  const filePage = await fileBrowser.newPage({ viewport: { width: 1200, height: 800 } });
  await filePage.goto('file://' + path.join(DIST, 'index.html'), { waitUntil: 'load' });
  await filePage.waitForFunction(() => window.atlasViewer && window.atlasViewer.getStartupError(), null, { timeout: 15000 });
  const fileError = await filePage.evaluate(() => window.atlasViewer.getStartupError());
  assert(fileError.includes('file://'), fileError);
  assert(await filePage.locator('#fatal-overlay').evaluate(el => el.classList.contains('visible')));
  await filePage.screenshot({ path: path.join(SHOTS, '16-startup-file-protocol.png') });
  await fileBrowser.close();

  // ------------------------------------------------------------------
  // Console / network cleanliness
  // ------------------------------------------------------------------
  console.log('\n[13] Console and network health');
  assert.deepStrictEqual(pageErrors, [], 'no uncaught page errors');
  assert.deepStrictEqual(badResponses, [], 'no failed HTTP responses');
  assert.deepStrictEqual(consoleErrors, [], 'no browser console errors');

  await browser.close();
  server.close();
  console.log('\nAll web tests passed. Screenshots:', SHOTS);
})().catch(async err => {
  console.error('\nWEB TEST FAILURE');
  console.error(err);
  process.exit(1);
});