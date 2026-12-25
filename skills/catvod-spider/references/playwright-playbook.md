# Playwright 动态分析手册

用于在静态分析拿不到接口/参数时，用真实 Chromium 跑一遍目标站点，抓请求、抓播放地址、hook 加密函数、复用登录态。

## 0. 环境准备

```bash
# Node.js 18+；在仓库根目录或任意工作目录执行
npm i -D playwright
npx playwright install chromium
# 需要系统依赖（Linux）时：npx playwright install-deps chromium
```

Python 方案等价（`pip install playwright && playwright install chromium`），下文以 JS 为主，Python 只给最小示例。

## 1. 最小抓包模板

仓库已带脚本：`skills/catvod-spider/scripts/pw-capture.mjs`

```bash
node skills/catvod-spider/scripts/pw-capture.mjs https://example.com --headful --wait 8000
# 常用参数：
#   --headful          有界面（首次登录 / 过验证码 / 看页面状态）
#   --wait 8000        页面加载后再等多久（毫秒），默认 8000
#   --mobile           iPhone 13 设备模拟
#   --storage a.json   复用上次保存的登录态
#   --out ./capture    输出目录（默认 ./capture）
```

输出目录内容：

| 文件 | 说明 |
|---|---|
| `requests.json` | 所有 xhr/fetch/document/media 请求与响应摘要（method、url、status、postData、响应片段） |
| `page.png` | 页面截图 |
| `media.txt` | 命中的 m3u8/mp4 链接（一行一个） |
| `storage.json` | 浏览器登录态（cookie + localStorage），可被 `--storage` 复用 |
| `bodies/` | 命中的 JSON / m3u8 / JS 响应原文 |

## 2. 手写脚本时的关键 API

```js
import { chromium, devices } from 'playwright';

const browser = await chromium.launch({
  headless: false,                         // 调试期建议 headful
  args: ['--disable-blink-features=AutomationControlled'],
});
const context = await browser.newContext({
  locale: 'zh-CN',
  timezoneId: 'Asia/Shanghai',
  viewport: { width: 1440, height: 900 },
  userAgent: 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36',
  storageState: fs.existsSync('state.json') ? 'state.json' : undefined,
});

// 1) 页面脚本执行前注入 hook（必须在 goto 之前）
await context.addInitScript({ path: 'skills/catvod-spider/scripts/pw-hook.js' });

const page = await context.newPage();
const logs = [];
page.on('request', req => {
  if (['xhr', 'fetch', 'media', 'document'].includes(req.resourceType())) {
    logs.push({ type: 'req', method: req.method(), url: req.url(), postData: req.postData() || '' });
  }
});
page.on('response', async res => {
  const ct = res.headers()['content-type'] || '';
  if (/json|mpegurl|javascript|text\/html/.test(ct)) {
    const body = await res.text().catch(() => '');
    if (body.includes('#EXTM3U')) console.log('[m3u8]', res.url());
  }
});
page.on('console', msg => console.log('[console]', msg.type(), msg.text()));
page.on('pageerror', err => console.log('[pageerror]', err.message));
page.on('websocket', ws => {
  console.log('[ws]', ws.url());
  ws.on('framereceived', f => console.log('[ws<-]', String(f.payload).slice(0, 500)));
});

await page.goto('https://example.com', { waitUntil: 'domcontentloaded', timeout: 60000 });
await page.waitForTimeout(8000);
```

## 3. 常见交互

### 点击"播放"才发请求

```js
await page.goto(detailUrl, { waitUntil: 'domcontentloaded' });
await page.waitForTimeout(2000);
// 选第一个播放源 / 第一集
const playBtn = page.locator('a:has-text("立即播放"), .play-btn, .playlist a').first();
await playBtn.click({ timeout: 5000 }).catch(() => {});
await page.waitForTimeout(5000);
// 在 response 监听里拿 m3u8 / player 接口
```

### 搜索框搜索

```js
await page.fill('input[type="search"], input[name="wd"], .search-input', '关键词');
await page.keyboard.press('Enter');
await page.waitForTimeout(3000);
```

### 滚动加载 / 懒加载

```js
for (let i = 0; i < 6; i++) {
  await page.mouse.wheel(0, 1500);
  await page.waitForTimeout(800);
}
```

### 直接请求接口（跳过页面渲染）

抓到的接口用 `page.evaluate` 在页面上下文里发，可自动带上 cookie / 签名函数：

```js
const data = await page.evaluate(async () => {
  const res = await fetch('/api/vod/list?pg=1', { headers: { 'X-Token': window.__token } });
  return res.text();
});
console.log(data);
```

或让页面里的签名函数帮你算参数：

```js
const signed = await page.evaluate((id) => window.sign ? window.sign(id) : null, '12345');
```

### 保存 / 复用登录态

```js
// 人工在 headful 里登录完成后：
await context.storageState({ path: 'state.json' });
// 下次 newContext({ storageState: 'state.json' })
```

## 4. Hook 加密参数（`scripts/pw-hook.js` 已内置）

`addInitScript` 在页面任何脚本之前执行，因此可以包住：

- `window.fetch`、`XMLHttpRequest.prototype.open/send`：打印请求 URL、body，必要时篡改。
- `window.atob/btoa`：查看 base64 编解码前后内容。
- `window.CryptoJS`：通过 `Object.defineProperty(window, 'CryptoJS', {set})` 在脚本赋值时包住 `AES.encrypt/decrypt`、`MD5`、`SHA256`、`enc.Utf8.parse`，打印 key/iv/明文/密文。
- `navigator.webdriver`：置为 `undefined`，规避自动化检测。

进阶（写在你自己的 `addInitScript` 里）：

```js
// 截获 JSON.stringify 用于找签名前参数
const _stringify = JSON.stringify;
JSON.stringify = function (v, ...rest) {
  if (v && typeof v === 'object' && /sign|token|device|timestamp/i.test(JSON.stringify(v))) {
    console.log('[stringify]', _stringify(v));
  }
  return _stringify.call(this, v, ...rest);
};
```

```js
// 截获动态插入的 <script> 内联代码（部分站点把算法写在 eval / new Function 里）
const _eval = window.eval;
window.eval = function (code) { console.log('[eval]', String(code).slice(0, 1000)); return _eval.call(this, code); };
const _Function = window.Function;
window.Function = function (...args) { console.log('[Function]', args.join(',').slice(0, 1000)); return _Function.apply(this, args); };
```

## 5. 移动端页面

```js
import { devices } from 'playwright';
const context = await browser.newContext({ ...devices['iPhone 13'], locale: 'zh-CN' });
```

或抓包脚本加 `--mobile`。

## 6. CDP 进阶（Playwright 覆盖不到的）

```js
const cdp = await context.newCDPSession(page);
await cdp.send('Network.enable');
await cdp.send('Network.setExtraHTTPHeaders', { headers: { 'X-Debug': '1' } });

// 跳过所有断点（应对无限 debugger）
await cdp.send('Debugger.enable');
await cdp.send('Debugger.setSkipAllPauses', { skip: true });

// 修改 JS 响应（去 debugger / 注入日志）
await cdp.send('Fetch.enable', { patterns: [{ urlPattern: '*.js', requestStage: 'Response' }] });
cdp.on('Fetch.requestPaused', async (evt) => {
  const body = await cdp.send('Fetch.getResponseBody', { requestId: evt.requestId });
  const text = Buffer.from(body.body, body.base64Encoded ? 'base64' : 'utf8').toString('utf8')
    .replace(/\bdebugger\s*;?/g, ';');
  await cdp.send('Fetch.fulfillRequest', {
    requestId: evt.requestId,
    responseCode: evt.responseStatusCode,
    responseHeaders: evt.responseHeaders,
    body: Buffer.from(text, 'utf8').toString('base64'),
  });
});
```

## 7. 调试技巧

- 卡住时加 `PWDEBUG=1` 启动（会打开 Playwright Inspector，可单步）；或代码里 `await page.pause()`。
- 看不清页面时 `await page.screenshot({ path: 'x.png', fullPage: true })`。
- 请求太多时只保留你关心的 URL 正则：`if (!/api|vod|play|m3u8/.test(req.url())) return;`。
- 页面有 iframe：`for (const frame of page.frames())` 逐个监听 / 取 DOM。
- Worker 里的请求：`page.on('worker', w => console.log('worker', w.url()))`，必要时用 CDP `Target.setAutoAttach`。
- 站点对 headless 有检测时：`headless: false`，或 `channel: 'chrome'` 使用本机 Chrome。
- 页面报错导致脚本不执行：看 `pageerror` 和 `console` 输出，常见是缺少 UA / 某个接口 403。

## 8. 从抓包结果到 Java 请求

把 Playwright 抓到的请求逐项对照：

| 抓包字段 | OkHttp 写法 |
|---|---|
| URL | `OkHttp.string(url, header)` / `OkHttp.get(url, params, header)` |
| method=POST, content-type=application/json | `OkHttp.post(url, json, header)` |
| cookie | `header.put("Cookie", cookie)` |
| referer / origin / UA | 必须照抄，很多站点靠这个防盗链 |
| 签名参数 | 先尝试固定值/时间戳；不行再还原算法或走页面函数 |
| m3u8 | 返回 `Result.get().url(m3u8).header(header).string()`，必要时走 `Proxy.buildProxyUrl(...)` 加 header |

> 注意：抓到的是浏览器请求，Java 里没有浏览器的默认头，`Referer`、`Origin`、`User-Agent`、`Accept` 往往缺一不可。
