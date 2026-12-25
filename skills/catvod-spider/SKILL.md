---
name: catvod-spider
description: 用于分析影视/网盘类目标站点并编写、调试 CatVod/TVBox Spider（AndroidCatVodSpider 工程）的完整工作流。覆盖静态侦察、Playwright 动态分析（抓接口、抓 m3u8、hook 加密参数）、反 F12 / 反调试绕过、接口还原、Java/Kotlin Spider 编写、本地调试与打包。当用户要求"分析某个站点/写一个 spider/抓某个接口/绕过 F12 或 debugger 检测/解析加密参数"时使用。
---

# CatVod Spider 分析与编写

本 skill 面向 **AndroidCatVodSpider** 工程（`D:\ideaProjects\AndroidCatVodSpider`），目标是把一个影视站点或网盘分享站，从"只有网址"变成"可用的 `com.github.catvod.spider.*` 爬虫类"。

> 合规边界：只分析你有权访问的公开页面或自己的账号，遵守目标站点条款与当地法律；不用于绕过付费墙、DRM、验证码或未授权的访问控制。遇到验证码/滑块/登录风控，保留人工操作 + 复用登录态（见 `references/anti-debug.md`）。

## 适用场景

- 用户给出站点域名/分享链接，要求新增一个 `csp_XXX` 爬虫。
- 现有爬虫接口失效（站点改版、签名变化、加密参数变化），需要重新分析。
- 页面有 F12 禁用、无限 `debugger`、console 检测、JS 混淆、接口参数加密，需要动态调试还原。
- 需要从网页/播放器里提取 m3u8、mp4 直链或网盘直链。

## 工程速查

| 项 | 位置 |
|---|---|
| Spider 基类 | `app/src/main/java/com/github/catvod/crawler/Spider.java` |
| 网盘基类 | `app/src/main/java/com/github/catvod/spider/Cloud.java` |
| 爬虫目录 | `app/src/main/java/com/github/catvod/spider/`（只改这个包，其余包会被宿主内置代码覆盖） |
| 调试入口 | `app/src/main/java/com/github/catvod/debug/MainActivity.java`（`new XXX(); spider.init(this, "");` 逐方法调用） |
| 网络/JSON/工具 | `com.github.catvod.net.OkHttp`、`com.github.catvod.utils.Json/Util/Path`、`com.github.catvod.crawler.SpiderDebug` |
| 返回模型 | `com.github.catvod.bean.Result/Vod/Class` |
| 示例爬虫 | `spider/Wogg.java`、`spider/Ddrk.java`、`spider/Quark.java`、`spider/Introduce.java` |
| 打包 | 根目录 `build.bat` / `buildCustomSpiderJar`（release 混淆），调试产物见 `app/build.gradle` 的 `buildDebugArtifacts` |
| 源配置 | `json/index.json`、`json/index2.json`、`json/test.json` |

## 标准工作流

### 1. 明确目标与边界
- 目标：站点首页、分类页、详情页、搜索页、播放页/接口各是什么形态。
- 用户要的 `key`/`api` 名称（`api` 必须以 `csp_` 开头，对应类名）。
- 是否需要网盘能力（夸克/UC/天翼/移动/百度/123，继承 `Cloud`），还是普通网页源（继承 `Spider`）。
- 是否已有登录态（cookie/token）；没有的话先让用户手动登录后再复用。

### 2. 静态侦察（先不启动浏览器）
1. `curl`/`OkHttp` 或直接看首页 HTML：判断 SSR 还是 CSR（HTML 里有没有视频列表、分类链接）。
2. 抓 JS 包：`<script src>` 列表；搜索关键词 `m3u8`、`voddetail`、`api`、`search`、`sign`、`encrypt`、`token`、`play`、`/list`。
3. 找线索：页面内联 JSON（`window.__NUXT__`、`__INITIAL_STATE__`、`preload`）、接口路径规律（`/api.php/provide/vod/`、`/index.php/ajax/data`、`/vodtype/1.html`）。
4. 记录：请求方法、URL、必填 header（`Referer`/`User-Agent`/`Origin`/`Cookie`）、参数、返回结构。

### 3. 动态分析（Playwright）
静态拿不到接口/参数时，用 Playwright 真实浏览器跑一遍：

```bash
# 一次性准备
npm i -D playwright && npx playwright install chromium
# 抓包模板（见 scripts/pw-capture.mjs）
node skills/catvod-spider/scripts/pw-capture.mjs https://example.com --headful --wait 8000
```

要点（完整代码与技巧见 `references/playwright-playbook.md`）：
- `page.on('request')` / `page.on('response')` 过滤 `xhr/fetch/media`，落盘 `requests.json`。
- 响应体里搜 `#EXTM3U` 直接拿 m3u8；`page.on('websocket')` 看弹幕/播放地址。
- 播放页要"点击播放按钮"后才发请求：先 `page.click()` 播放器/剧集，再等响应。
- 用 `context.addInitScript()` 注入 `scripts/pw-hook.js`，在页面脚本执行前 hook `fetch`/`XMLHttpRequest`/`atob`/`btoa`/`CryptoJS`。
- 登录态：`--headful` 人工登录后 `context.storageState({ path })` 落盘，下次 `--storage` 复用。
- 移动端接口：`--mobile` 用 `devices['iPhone 13']` 模拟。

### 4. 反 F12 / 反调试绕过
遇到右键禁用、F12 快捷键拦截、无限 `debugger`、console 检测、`navigator.webdriver` 检测、JS 混淆、参数加密时，**不要硬刚，按层绕过**：

| 防护 | 绕过方式（细节见 `references/anti-debug.md`） |
|---|---|
| 禁用右键/选择/复制/按键 | 用 Playwright/CDP 直接驱动，不依赖键盘；`addInitScript` 覆盖事件监听 |
| 无限 `debugger` / 死循环 | CDP `Debugger.setSkipAllPauses {skip:true}`；或用 `page.route` 拦截 JS 源码正则去掉 `debugger` |
| console / devtools 检测 | `addInitScript` 覆写 `console.*`、`outerWidth/outerHeight`、`navigator.webdriver`、`Function.prototype.toString` |
| JS 混淆 | beautify + AST 还原 + 关键词定位 + 动态 hook（CryptoJS / fetch / JSON.stringify） |
| 接口参数加密/签名 | hook 加密函数入参出参；或在页面上下文 `page.evaluate` 直接调用页面函数生成签名 |
| 验证码 / 滑块 / 登录风控 | 人工在 headful 浏览器完成，保存 `storageState` / cookie，不写自动破解 |

### 5. 还原接口
- 用 OkHttp 复现：URL、方法、header、body、签名参数，先在 `MainActivity` 或临时单测里跑通。
- 加密参数二选一：
  1. Java 重写算法（MD5/AES/HMAC 等，项目内 `Util` 有 `MD5/base64Encode/base64Decode`，注意 minSdk 16 不要用 `java.util.Base64`/`StandardCharsets`）；
  2. 复杂 JS 算法走 `QuickJS` 或直接请求已签好的接口（参考项目里 jsSpider 方案）。
- 分页：确认页码参数（`pg`/`page`/`pageNo`）和总页数字段，必须返回 `pagecount`。

### 6. 编写 Spider
- 类名 = `csp_` 后的名字，放在 `com.github.catvod.spider` 包下。
- 普通网页源：`extends Spider`，按需实现 `init(Context, String)`、`homeContent`、`categoryContent`、`detailContent`、`searchContent`、`playerContent`。
- 网盘源：`extends Cloud`，`init` 里调用 `initCloud(context, extend)`（不要直接 `super.init`），云盘字段拼接用 `Util.encodeParam(...)` / `Util.decodeParamCompat(...)`，不要裸拼 `++`/`$`。
- 返回 JSON 必须符合 `CONTRIBUTING.md` 的格式：`class`/`list`、`vod_play_from`（`$$$` 分隔）、`vod_play_url`（`$$$` 分源、`#` 分集、`$` 分名称和地址）。
- 模板、常用 API、返回字段对照表见 `references/spider-template.md`。
- 所有外部请求都要 try/catch + `SpiderDebug.log`，单个失败不要拖垮整页。

### 7. 本地调试与交付
1. 改 `debug/MainActivity.java` 的 `initSpider()` 为你的类，逐个按钮验证 `homeContent/categoryContent/detailContent/searchContent/playerContent`。
2. 用 `gradle :app:compileDebugJavaWithJavac`（或 AS 直接运行 debug）确认编译；单元测试类 `XxxTest` 按 `CONTRIBUTING.md` 要求一并提交。
3. 打包：`build.bat` 生成 `jar/custom_spider.jar`；需要未混淆调试包时用 `gradle :app:buildDebugArtifacts`（输出 `build/dist/catvod-debug.jar` 等）。
4. 在 `json/index.json` / 对应配置里登记 `key`、`api: "csp_Xxx"`。
5. 交付前自查：分页是否正确、空列表是否返回合法 JSON、图片/播放地址是否需要 Referer/UA、是否泄漏账号 cookie。

## 输出规范（给 AI 的要求）

- 先给结论：站点形态（SSR/CSR/接口型/网盘型）、关键接口列表、需要的 header/签名。
- 再给证据：抓到的请求/响应片段、定位到的 JS 文件与行号/函数名。
- 代码只改 `com.github.catvod.spider` 包；新增爬虫必须附测试类。
- 不能确认的接口/算法明确标注"待验证"，不要编造 URL 或字段。
- 涉及绕过反调试时只描述分析手段，不绕过付费/DRM/验证码。

## 参考文档

- `references/playwright-playbook.md`：Playwright 动态分析完整手册（脚本模板、抓包、hook、登录态、移动端模拟）。
- `references/anti-debug.md`：反 F12 / 反调试 / 混淆 / 加密参数的处理手册。
- `references/spider-template.md`：Spider 模板、项目 API 速查、常见坑。
- `scripts/pw-capture.mjs`：Playwright 抓包脚本（请求/响应/m3u8/console 落盘）。
- `scripts/pw-hook.js`：注入页面的 hook 脚本（fetch/XHR/atob/CryptoJS/webdriver）。
