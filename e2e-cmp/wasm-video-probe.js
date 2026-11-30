// bd FunnyEnglish-e6l (видео-часть): живой тест видео на WASM-бандле против staging.
// Протокол: онбординг гость -> Library -> карточка «Everyday English (ComfyUI test)»
// (5-я, ~y=673) -> первый топик (~y=115) -> play (центр видео-зоны ~y=211).
// Снимаем: src/error/paused/currentTime DOM-<video>, сеть (видео-запросы), консоль.
// Запуск из e2e-cmp: node wasm-video-probe.js [--url=http://localhost:3201/wasm/index.html]
const { chromium } = require('playwright');
const fs = require('fs');

const args = process.argv.slice(2);
const getOpt = (name, def) => {
  const hit = args.find((a) => a.startsWith('--' + name + '='));
  return hit ? hit.split('=').slice(1).join('=') : def;
};
const opt = { url: getOpt('url', 'http://localhost:3201/wasm/index.html') };
const shotsDir = __dirname + '/wasm-repro-shots';
fs.mkdirSync(shotsDir, { recursive: true });

(async () => {
  const browser = await chromium.launch({ headless: false });
  const ctx = await browser.newContext({ viewport: { width: 1280, height: 720 } });
  const page = await ctx.newPage();

  const consoleErrors = [];
  const videoRequests = [];
  page.on('console', (m) => {
    if (m.type() === 'error') consoleErrors.push(m.text().slice(0, 300));
  });
  page.on('request', (r) => {
    if (/\.(mp4|webm|m3u8|mpd)|video|9100|minio/i.test(r.url()))
      videoRequests.push({ url: r.url().slice(0, 200), method: r.method() });
  });
  page.on('response', (r) => {
    if (/\.(mp4|webm|m3u8|mpd)|video|9100|minio/i.test(r.url()))
      videoRequests.push({ url: r.url().slice(0, 200), status: r.status() });
  });
  page.on('requestfailed', (r) => {
    if (/\.(mp4|webm|m3u8|mpd)|video|9100|minio/i.test(r.url()))
      videoRequests.push({ url: r.url().slice(0, 200), failed: (r.failure() || {}).errorText });
  });
  page.on('pageerror', (e) => consoleErrors.push('[pageerror] ' + (e.message || String(e)).slice(0, 300)));

  const shot = (n) => page.screenshot({ path: `${shotsDir}/video-${n}.png` });
  const videoState = () =>
    page.evaluate(() => {
      const v = document.querySelector('video');
      if (!v) return { present: false };
      return {
        present: true,
        src: (v.src || '').slice(0, 200),
        paused: v.paused,
        currentTime: v.currentTime,
        duration: v.duration,
        readyState: v.readyState,
        networkState: v.networkState,
        error: v.error ? v.error.code + '/' + v.error.message : null,
        display: v.style.display,
        rect: JSON.stringify(v.getBoundingClientRect()),
      };
    });

  await page.goto(opt.url, { waitUntil: 'load', timeout: 60000 });
  await page.waitForSelector('canvas', { timeout: 60000 });
  await page.waitForTimeout(8000);

  // онбординг: Далее x2 + Начать
  for (const label of ['next1', 'next2', 'start']) {
    await page.mouse.click(640, 648);
    await page.waitForTimeout(2500);
    await shot(label);
  }
  await page.waitForTimeout(5000);
  await shot('library');

  // 5-я карточка «Everyday English (ComfyUI test)» — частично видна внизу
  await page.mouse.click(640, 673);
  await page.waitForTimeout(3000);
  await shot('lib-detail');

  // первый топик списка
  await page.mouse.click(640, 115);
  await page.waitForTimeout(3500);
  await shot('topic');

  console.log('STATE before play:', JSON.stringify(await videoState()));

  // play: центр зоны видео (по dark-0.png: x 25..1255, y 157..322 -> центр ~ (640,211))
  await page.mouse.click(640, 211);
  await page.waitForTimeout(1500);
  await page.mouse.click(640, 211);
  await page.waitForTimeout(4000);
  await shot('after-play');
  const state1 = await videoState();
  console.log('STATE after play:', JSON.stringify(state1));
  await page.waitForTimeout(3000);
  await shot('after-play-7s');
  const state2 = await videoState();
  console.log('STATE after +7s:', JSON.stringify(state2));

  console.log(
    JSON.stringify(
      {
        consoleErrors: consoleErrors.slice(0, 12),
        videoRequests: videoRequests.slice(0, 20),
        verdict: {
          videoPresent: state2.present || state1.present,
          playing: (state2.currentTime || 0) > (state1.currentTime || 0) && !(state2.paused ?? true),
          error: state2.error || state1.error,
        },
      },
      null,
      2,
    ),
  );
  await browser.close();
})().catch((e) => {
  console.error('HARNESS FAIL:', e.message);
  process.exit(1);
});
