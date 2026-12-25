#!/usr/bin/env node
/**
 * Playwright 抓包脚本：打开目标页面，抓 xhr/fetch/media 请求、保存 m3u8/mp4 链接、
 * 落盘 JSON/m3u8/JS 响应原文，方便后续还原接口。
 *
 * 用法:
 *   node skills/catvod-spider/scripts/pw-capture.mjs <url> [选项]
 * 选项:
 *   --headful           有界面运行（默认 headless）
 *   --wait <ms>         页面加载后额外等待时间，默认 8000
 *   --mobile            使用 iPhone 13 设备模拟
 *   --storage <file>    复用已保存的登录态（storageState json）
 *   --out <dir>         输出目录，默认 ./capture
 *   --scroll <n>        自动滚动次数，默认 3
 *
 * 依赖: npm i -D playwright && npx playwright install chromium
 */
import { chromium, devices } from 'playwright';
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const argv = process.argv.slice(2);
const url = argv.find((a) => !a.startsWith('--'));
const flag = (name, def) => {
  const i = argv.indexOf(name);
  return i >= 0 && argv[i + 1] && !argv[i + 1].startsWith('--') ? argv[i + 1] : def;
};
const has = (name) => argv.includes(name);

if (!url) {
  console.error('用法: node pw-capture.mjs <url> [--headful] [--wait 8000] [--mobile] [--storage state.json] [--out ./capture] [--scroll 3]');
  process.exit(1);
}

const headless = !has('--headful');
const mobile = has('--mobile');
const waitMs = Number(flag('--wait', 8000));
const scrollTimes = Number(flag('--scroll', 3));
const storageFile = flag('--storage', '');
const outDir = path.resolve(flag('--out', './capture'));
const bodiesDir = path.join(outDir, 'bodies');
fs.mkdirSync(bodiesDir, { recursive: true });

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const hookPath = path.join(__dirname, 'pw-hook.js');

const MEDIA_RE = /\.(m3u8|mp4|flv|mkv|ts)(\?|$)/i;
const KEEP_TYPE = new Set(['xhr', 'fetch', 'media', 'document']);
const SAVE_TYPE = /json|mpegurl|javascript|text\/html|text\/plain/;

const browser = await chromium.launch({
  headless,
  args: ['--disable-blink-features=AutomationControlled'],
});
const context = await browser.newContext({
  ...(mobile ? devices['iPhone 13'] : {}),
  locale: 'zh-CN',
  timezoneId: 'Asia/Shanghai',
  viewport: mobile ? undefined : { width: 1440, height: 900 },
  storageState: storageFile && fs.existsSync(storageFile) ? storageFile : undefined,
});

if (fs.existsSync(hookPath)) {
  await context.addInitScript({ path: hookPath });
}

const page = await context.newPage();
const records = [];
const media = new Set();
let bodySeq = 0;

page.on('request', (req) => {
  try {
    if (!KEEP_TYPE.has(req.resourceType()) && !MEDIA_RE.test(req.url())) return;
    records.push({
      type: 'request',
      resourceType: req.resourceType(),
      method: req.method(),
      url: req.url(),
      postData: req.postData() || '',
      headers: req.headers(),
    });
    if (MEDIA_RE.test(req.url())) media.add(req.url());
  } catch (_) {}
});

page.on('response', async (res) => {
  try {
    const req = res.request();
    const contentType = (res.headers()['content-type'] || '').toLowerCase();
    const url = res.url();
    const entry = {
      type: 'response',
      resourceType: req.resourceType(),
      status: res.status(),
      url,
      contentType,
    };
    records.push(entry);
    if (MEDIA_RE.test(url)) media.add(url);
    if (!SAVE_TYPE.test(contentType) && !/m3u8|\.js(\?|$)/i.test(url)) return;
    const body = await res.text().catch(() => '');
    if (!body) return;
    if (body.includes('#EXTM3U')) {
      media.add(url);
      const file = path.join(bodiesDir, `${String(++bodySeq).padStart(3, '0')}.m3u8`);
      fs.writeFileSync(file, body, 'utf8');
      entry.bodyFile = path.relative(outDir, file);
      return;
    }
    const ext = contentType.includes('json') ? '.json'
      : contentType.includes('javascript') ? '.js'
      : contentType.includes('html') ? '.html' : '.txt';
    const file = path.join(bodiesDir, `${String(++bodySeq).padStart(3, '0')}${ext}`);
    fs.writeFileSync(file, body.slice(0, 2 * 1024 * 1024), 'utf8');
    entry.bodyFile = path.relative(outDir, file);
    entry.bodyPreview = body.slice(0, 300);
  } catch (_) {}
});

page.on('console', (msg) => {
  const text = msg.text();
  if (text.startsWith('[PW-HOOK]')) console.log('[hook]', text.slice(9, 400));
});
page.on('pageerror', (err) => console.log('[pageerror]', err.message));
page.on('websocket', (ws) => {
  console.log('[ws]', ws.url());
  ws.on('framereceived', (f) => console.log('[ws<-]', String(f.payload).slice(0, 300)));
  ws.on('framesent', (f) => console.log('[ws->]', String(f.payload).slice(0, 300)));
});

console.log(`[pw-capture] goto ${url} (headless=${headless})`);
try {
  await page.goto(url, { waitUntil: 'domcontentloaded', timeout: 60000 });
} catch (e) {
  console.log('[pw-capture] goto 失败:', e.message);
}
await page.waitForTimeout(waitMs);

for (let i = 0; i < scrollTimes; i++) {
  await page.mouse.wheel(0, 1500).catch(() => {});
  await page.waitForTimeout(600);
}

await page.screenshot({ path: path.join(outDir, 'page.png'), fullPage: false }).catch(() => {});
fs.writeFileSync(path.join(outDir, 'requests.json'), JSON.stringify(records, null, 2), 'utf8');
fs.writeFileSync(path.join(outDir, 'media.txt'), [...media].join('\n') + (media.size ? '\n' : ''), 'utf8');
try {
  await context.storageState({ path: path.join(outDir, 'storage.json') });
} catch (_) {}

console.log(`[pw-capture] 请求记录 ${records.length} 条，媒体 ${media.size} 条`);
if (media.size) console.log('[pw-capture] 媒体链接:\n' + [...media].join('\n'));
console.log(`[pw-capture] 输出目录: ${outDir}`);

await browser.close();
