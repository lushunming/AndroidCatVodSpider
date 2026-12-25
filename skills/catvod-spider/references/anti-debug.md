# 反 F12 / 反调试 / 混淆 / 加密参数处理手册

目标：在目标站点做了"反抓包/反调试"时，仍能用 Playwright + CDP 稳定拿到接口与播放地址，并还原到 Java。

> 合规边界：以下手段仅用于分析你有权访问的公开页面或自有账号，不用于绕过付费墙、DRM、验证码或未授权访问控制。遇到验证码/滑块/风控，人工在 headful 浏览器完成并保存登录态，不要写自动破解。

## 0. 总体策略

1. **不依赖 F12**：直接由 Playwright/CDP 控制浏览器，右键禁用、F12 快捷键拦截自然失效。
2. **优先在"页面脚本之前"注入**（`context.addInitScript`），把检测函数先改掉。
3. **优先改源码/跳过断点**，而不是和 `debugger` 死循环对抗。
4. **加密参数优先 hook 现场取数**：先看明文/密文/key，再决定 Java 重写还是走 JS 引擎。
5. **抓不到就降级**：直接 `page.evaluate` 在页面上下文里调接口/调签名函数，拿到结果即可，不必完全还原算法。

## 1. 禁用右键 / 选择 / 复制 / F12 快捷键

常见写法：`document.oncontextmenu = () => false`、`keydown` 里判断 `keyCode === 123` 或 `ctrl+shift+i`。

Playwright 本来就不靠键盘操作页面，所以 **直接无视**；需要键盘时用 `page.keyboard` 也不会触发页面拦截（Playwright 走 CDP 原生输入）。如果页面脚本会因为按键拦截抛错，可在 `addInitScript` 里清理：

```js
(() => {
  // 去掉右键/选择/复制/拖拽限制
  const noop = (e) => e.stopImmediatePropagation && e.stopImmediatePropagation();
  ['contextmenu', 'selectstart', 'copy', 'cut', 'dragstart'].forEach((ev) => {
    window.addEventListener(ev, (e) => e.stopImmediatePropagation(), true);
  });
  // 关键：覆盖属性赋值（站点常写 document.oncontextmenu = ...）
  Object.defineProperty(document, 'oncontextmenu', { get: () => null, set: () => {} });
  Object.defineProperty(document, 'onselectstart', { get: () => null, set: () => {} });
  // 放行 F12 / ctrl+shift+i 等按键
  window.addEventListener('keydown', (e) => {
    if (e.key === 'F12' || (e.ctrlKey && e.shiftKey && ['I', 'J', 'C'].includes(e.key.toUpperCase()))) {
      e.stopImmediatePropagation();
    }
  }, true);
})();
```

## 2. 无限 `debugger` / 死循环

站点把 `debugger;` 放在定时器、`setInterval`、事件回调或 `toString` 检测里。

**方式 A：CDP 跳过所有断点（最省事）**

```js
const cdp = await context.newCDPSession(page);
await cdp.send('Debugger.enable');
await cdp.send('Debugger.setSkipAllPauses', { skip: true });
```

**方式 B：拦截 JS 源码去掉 `debugger` 语句**（对 `eval`/内联脚本无效时用 A 兜底）

```js
await context.route('**/*.js', async (route) => {
  const res = await route.fetch();
  let body = await res.text();
  if (/\bdebugger\b/.test(body)) body = body.replace(/\bdebugger\s*;?/g, ';');
  await route.fulfill({ response: res, body });
});
```

**方式 C：页面内改写 `Function`/`eval`**（针对动态拼接的 debugger 代码）

```js
const _eval = window.eval;
window.eval = (code) => _eval(String(code).replace(/\bdebugger\s*;?/g, ';'));
const _Function = window.Function;
window.Function = function (...args) {
  return _Function(...args.map((a) => String(a).replace(/\bdebugger\s*;?/g, ';')));
};
```

## 3. devtools / console 检测

常见检测点与处理：

| 检测点 | 处理 |
|---|---|
| `window.outerWidth - window.innerWidth` / `outerHeight - innerHeight` 判断停靠面板 | Playwright 默认不打开 devtools 面板，天然通过；必要时在 init script 里把 `outerWidth/innerWidth` 改回一致 |
| `console.log` 里带 `toString` getter / 正则检测 | init script 覆写 `console.*` 为无副作用函数（Playwright 仍能通过 CDP 拿到 console 事件） |
| `console.profile` / `console.table` 计时 | 同上覆写为 noop |
| `navigator.webdriver` | `Object.defineProperty(navigator, 'webdriver', { get: () => undefined })` |
| `Error().stack` 里含 `puppeteer`/`playwright` | 启动参数 `--disable-blink-features=AutomationControlled`，必要时覆写 `Error.prepareStackTrace` |
| `debugger` 触发次数 / 时间差 | 用第 2 节跳过断点 + 覆写 `Date.now`/`performance.now` 差值过大时修正（谨慎） |
| 检测到 devtools 就跳转 `about:blank` | 用 `page.on('framenavigated')` 记录，或直接把跳转 URL 的脚本路由掉 |

通用 init script：

```js
(() => {
  // webdriver
  Object.defineProperty(navigator, 'webdriver', { get: () => undefined });
  // plugins / languages / platform
  Object.defineProperty(navigator, 'plugins', { get: () => [1, 2, 3, 4, 5] });
  Object.defineProperty(navigator, 'languages', { get: () => ['zh-CN', 'zh', 'en'] });

  // console 静默（保留原函数到 window.__origConsole 供自己调用）
  const orig = {};
  ['log', 'warn', 'error', 'info', 'debug', 'table', 'profile', 'profileEnd', 'clear', 'dir', 'group', 'groupEnd'].forEach((k) => {
    orig[k] = console[k];
    console[k] = function () {};
  });
  window.__origConsole = orig;

  // 让 patch 过的函数 toString 看起来像原生的
  const nativeToString = Function.prototype.toString;
  const patched = new WeakSet();
  window.__markPatched = (fn) => { patched.add(fn); return fn; };
  Function.prototype.toString = function () {
    if (patched.has(this)) return 'function () { [native code] }';
    return nativeToString.call(this);
  };
})();
```

## 4. JS 混淆（obfuscator.io / eval 打包 / 字符串数组）

1. **先格式化**：`npx js-beautify page.js > pretty.js` 或 prettier；看结构（字符串数组、`_0x` 变量、控制流平坦化）。
2. **搜索关键词**：`m3u8`、`/api/`、`sign`、`token`、`encrypt`、`CryptoJS`、`md5`、`sha`、`aes`、`deviceId`、`timestamp`。
3. **动态定位比静态还原快**：
   - 在 Playwright 里用 CDP `Debugger.setBreakpointByUrl` 对可疑函数下断点，看调用栈与入参；
   - 或 init script hook 常见库：`CryptoJS`、`JSEncrypt`、`md5`、`sha256`、`btoa/atob`、`JSON.stringify`。
4. **AST 还原**：`babel`（`@babel/parser` + `@babel/traverse` + `@babel/generator`）把字符串数组解密、去控制流平坦化；小脚本直接手动跑。
5. **还原不了就 `page.evaluate` 调页面函数**：在页面上下文里 `window.xxx(...)` 生成签名，或者直接发请求拿最终结果。
6. 部分站点把算法放进 `eval`/`new Function`/WebAssembly：用第 2 节 C 的方式打印 `eval` 源码，再分析。

## 5. 加密参数 / 签名

典型链路：明文参数 → `sign = md5(a+b+c+盐)` 或 `AES(明文, key, iv)` → 请求头/参数/body。

**第一步：抓请求拿密文**

`page.on('request')` 里看 `postData`、URL query、header（`x-sign`、`x-token`、`timestamp`、`nonce`）。

**第二步：hook 加密库取 key/明文**

```js
(() => {
  const wrap = (obj, name, label) => {
    if (!obj || !obj[name] || obj[name].__wrapped) return;
    const orig = obj[name];
    const wrapped = function (...args) {
      try {
        const out = orig.apply(this, args);
        console.log('[HOOK]', label, 'args=', safe(args), 'out=', safe(out));
        return out;
      } catch (e) { throw e; }
    };
    wrapped.__wrapped = true;
    obj[name] = wrapped;
  };
  const safe = (v) => { try { return typeof v === 'string' ? v : JSON.stringify(v); } catch (e) { return String(v); } };

  // CryptoJS 在脚本执行后才挂到 window，用 defineProperty 拦截赋值
  let _cjs;
  Object.defineProperty(window, 'CryptoJS', {
    configurable: true,
    get: () => _cjs,
    set: (v) => {
      _cjs = v;
      try {
        wrap(v.AES, 'encrypt', 'AES.encrypt');
        wrap(v.AES, 'decrypt', 'AES.decrypt');
        wrap(v, 'MD5', 'MD5');
        wrap(v, 'SHA256', 'SHA256');
        wrap(v.enc.Utf8, 'parse', 'Utf8.parse');
      } catch (e) {}
    },
  });
})();
```

`args` 里通常能看到 `key`/`iv`/`明文`，`out` 是 `CipherParams`（`.toString()` 是 base64 密文）。

**第三步：决定实现方式**

- 简单算法（MD5/SHA/HMAC/固定 AES 参数）：在 Java 里用 `Util.MD5`、`javax.crypto` 重写；
- 依赖复杂 JS 环境（`window`、`CryptoJS`、时间戳+随机数+设备指纹）：在 `app` 内用 QuickJS 执行（参考 `jsSpider` 方案），或直接走页面可复现的接口；
- 时间戳/nonce 类参数：先确认服务端是否校验有效期；能固定就固定，不能就用 `System.currentTimeMillis()` 按同规则生成。

## 6. WebSocket / 实时接口

```js
page.on('websocket', (ws) => {
  console.log('[ws]', ws.url());
  ws.on('framereceived', (f) => console.log('[ws<-]', String(f.payload).slice(0, 500)));
  ws.on('framesent', (f) => console.log('[ws->]', String(f.payload).slice(0, 500)));
});
```

Java 侧 OkHttp 也支持 WebSocket，但多数播放地址通过 HTTP 接口就能拿到，优先找 HTTP 接口。

## 7. 验证码 / 滑块 / 登录风控

- 不写自动破解。用 `--headful` 打开，人工登录/过验证码，然后 `context.storageState({ path: 'state.json' })` 保存；
- 下次抓包带 `--storage state.json`，或把 cookie 复制到爬虫的 `extend`/缓存里；
- 若站点按 IP/设备风控，放慢请求频率，复用同一浏览器上下文（同一 cookie、UA、时区、语言）。

## 8. 字体反爬 / 图片混淆

- 字体反爬：下载 `@font-face` 的 woff/ttf，用 `fonttools` 或 `opentype.js` 把字形映射到真实字符，再做替换。
- 图片地址加密（如 `data-original`、懒加载）：在 DOM 里取属性，或 `page.evaluate` 读取渲染后的 `img.src`。
- 列表数据用图片拼字：优先找同数据的 JSON 接口。

## 9. 移动 App 接口（可选）

如果网页端实在拿不到，而站点有 App：

- 用 `mitmproxy` / Charles 抓包（Android 7+ 需把用户证书装到系统信任区或用可调试 App），复现接口；
- 签名算法常见 `md5(params + salt)`、AES、`X-Sign` 头，同样用 hook/静态分析处理；
- 仍然遵守合规边界，不绕过付费/DRM。

## 10. 快速排查清单

1. 请求没发出来？→ 是不是要点击播放/切集/滚动；是不是在 iframe/worker 里。
2. 请求 403？→ 缺 `Referer`/`Origin`/`User-Agent`/`Cookie`，用抓包里的原样复制。
3. 页面白屏？→ 看 `pageerror`/`console`；多半是 `debugger` 或检测跳转，按第 2/3 节处理。
4. 参数每次变？→ hook 加密函数/时间戳/nonce；确认服务端是否校验。
5. 接口返回加密串？→ 看响应头/JS 解密函数，hook `decrypt` 或搜索 `AES`/`DES`/`base64`。
