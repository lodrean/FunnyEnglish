// bd FunnyEnglish-e6l: repro-зонд для WASM-краша по клику (RuntimeError: array element access out of bounds).
// Headless 2026-11-29 краш НЕ дал — зонд варьирует headed/DPR/клики, чтобы зафиксировать условия repro.
// UI — Compose canvas: текстовые селекторы не работают, клики по координатам (CTA «Далее»/«Начать» — низ по центру).
//
// Запуск из e2e-cmp (playwright из локальных node_modules):
//   node wasm-click-repro.js --tag=headless-dpr1
//   node wasm-click-repro.js --tag=headed-dpr1 --headed
//   node wasm-click-repro.js --tag=headed-dpr2 --headed --dpr=2
const { chromium } = require('playwright');
const fs = require('fs');

const args = process.argv.slice(2);
const getOpt = (name, def) => {
  const hit = args.find((a) => a.startsWith('--' + name + '='));
  return hit ? hit.split('=').slice(1).join('=') : def;
};
const opt = {
  headed: args.includes('--headed'),
  insecure: args.includes('--insecure'),
  dpr: Number(getOpt('dpr', '1')),
  clicks: Number(getOpt('clicks', '3')),
  url: getOpt('url', 'http://127.0.0.1:8085/index.html'),
  channel: getOpt('channel', ''),
  tag: getOpt('tag', 'run'),
};
const shotsDir = __dirname + '/wasm-repro-shots';
fs.mkdirSync(shotsDir, { recursive: true });

(async () => {
  const launchArgs = opt.insecure ? ['--disable-web-security', '--disable-site-isolation-trials'] : [];
  const browser = await chromium.launch({
    headless: !opt.headed,
    args: launchArgs,
    ...(opt.channel ? { channel: opt.channel } : {}),
  });
  const ctx = await browser.newContext({
    viewport: { width: 1280, height: 720 },
    deviceScaleFactor: opt.dpr,
  });
  const page = await ctx.newPage();
  const errors = [];
  page.on('console', (m) => {
    if (m.type() === 'error') errors.push('[console.error] ' + m.text());
  });
  page.on('pageerror', (e) => errors.push('[pageerror] ' + (e.stack || e.message || String(e))));
  page.on('crash', () => errors.push('[page CRASH]'));
  page.on('requestfailed', (r) =>
    errors.push('[requestfailed] ' + r.url() + ' :: ' + (r.failure() || {}).errorText),
  );

  await page.goto(opt.url, { waitUntil: 'load', timeout: 60000 });
  await page.waitForSelector('canvas', { timeout: 60000 });
  // wasm-инстанцирование + первый кадр (спиннер оболочки -> UI онбординга)
  await page.waitForTimeout(8000);

  const shot = (n) => page.screenshot({ path: `${shotsDir}/${opt.tag}-${n}.png` });
  await shot('0-loaded');

  const X = 640;
  const Y = 648;
  let crashed = false;
  const fatalCheck = (label) => {
    // №148: net::ERR_ABORTED оборванного fetch (API недоступен) — не краш; сигнатуры ищем только в pageerror/console.
    const fatal = errors.filter(
      (e) => !e.startsWith('[requestfailed]') && /RuntimeError|array element|out of bounds|wasm-function/i.test(e),
    );
    if (fatal.length) {
      crashed = true;
      console.error('FATAL at ' + label);
      return true;
    }
    return false;
  };

  // Фаза 1: онбординг — CTA «Далее»×2, затем «Начать» (навигация в Library)
  for (let i = 1; i <= opt.clicks; i++) {
    await page.mouse.click(X, Y);
    await page.waitForTimeout(2500);
    await shot('click' + i);
    if (fatalCheck('cta' + i)) break;
  }

  // Фаза 2 (только если онбординг пройден): контентный экран — карточки «Тем»
  if (!crashed) {
    await page.waitForTimeout(5000); // загрузка контента с живого API
    await shot('library');
    if (fatalCheck('library')) {
      crashed = true;
    } else {
      // клик в первую карточку списка «Тем» (десктоп-лейаут 1280x720, карточка ~y=85..210)
      await page.mouse.click(640, 147);
      await page.waitForTimeout(4000);
      await shot('topic');
      if (fatalCheck('topic')) crashed = true;
    }
  }

  console.log(
    JSON.stringify({ tag: opt.tag, headed: opt.headed, dpr: opt.dpr, crashed, errors }, null, 2),
  );
  await browser.close();
  process.exit(crashed ? 2 : 0);
})().catch((e) => {
  console.error('HARNESS FAIL:', e.message);
  process.exit(1);
});
