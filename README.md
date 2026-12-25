# CatVodSpider  for TVBOX android 

## 提示
本项目不提供网盘账号，需要自己登录网盘账号，如果无法使用确保自己的网盘是有空间的，需要高清视频需要自己开通网盘会员，谢谢！！！

## Based on CatVod

fork from https://github.com/FongMi/CatVodSpider

spider 参考 https://github.com/bizhangjie/CatVodSpider

jsSpider 参考 https://github.com/jadehh/TVSpider

源链接：https://ghproxy.net/https://raw.githubusercontent.com/lushunming/AndroidCatVodSpider/mine/json/index.json
或者 https://android.lushunming.qzz.io/json/index.json


## 贡献
请参考 [CONTRIBUTING.md](/CONTRIBUTING.md)

## 教程
请参考 [USE.md](/USE.md)

## AI 辅助开发（Spider Skill）

仓库内置了一份面向 AI 的爬虫开发 skill 文档，指导 AI 完成“分析目标站点 → Playwright 动态抓包 → 绕过反 F12/反调试 → 还原接口 → 编写/调试 Spider”的完整流程：

- 主文档：[skills/catvod-spider/SKILL.md](skills/catvod-spider/SKILL.md)
- 动态分析手册：[references/playwright-playbook.md](skills/catvod-spider/references/playwright-playbook.md)
- 反 F12 / 反调试 / 混淆 / 加密参数：[references/anti-debug.md](skills/catvod-spider/references/anti-debug.md)
- Spider 模板与项目速查：[references/spider-template.md](skills/catvod-spider/references/spider-template.md)
- 抓包脚本：`skills/catvod-spider/scripts/pw-capture.mjs`、`pw-hook.js`

### 使用方式

1. 让 AI 工具加载该 skill：把 `skills/catvod-spider` 复制到你的 AI 工具 skills 目录（如 `.agents/skills/`、`.claude/skills/` 或 SCNet 客户端技能目录），或在对话中直接说“阅读 `skills/catvod-spider/SKILL.md` 后按它的流程做”。
2. 直接描述需求，例如：
   - `参考 skills/catvod-spider，帮我分析 https://xxx.com 并新增 csp_Xxx 爬虫`
   - `这个站点禁用了 F12 还有无限 debugger，用 Playwright 帮我抓到它的列表和播放接口`
   - `现有 Wogg 爬虫接口失效了，按 skill 重新抓包并修复`
3. 需要动态抓包时，本机需安装 Node.js 18+ 与 Playwright：

```bash
npm i -D playwright && npx playwright install chromium
node skills/catvod-spider/scripts/pw-capture.mjs https://example.com --headful --wait 8000
```

输出目录默认 `./capture`（含 `requests.json`、`media.txt`、`page.png`、`bodies/`、`storage.json`）。首次需要登录或过验证码时加 `--headful` 人工完成，之后用 `--storage capture/storage.json` 复用登录态。

> 仅用于分析你有权访问的公开页面或自己的账号，请遵守目标站点条款与当地法律法规，不用于绕过付费内容、DRM 或验证码。

## ✨ Star 数

[![Star History Chart](https://api.star-history.com/svg?repos=lushunming/AndroidCatVodSpider&type=Date)](https://star-history.com/#lushunming/AndroidCatVodSpider&Date)
---


## 公众号
关注公众号，获取最新更新。

![pAW8wwV.jpg](wechat.png)

## 备注
该项目仅为自己自用开发，如果发现bug，可以提issues，但是基本不接受新需求（除非我感兴趣的新需求）。

## 群组
为了方便讨论可以加群组，但不保证及时回复 https://t.me/+YLvmJsZoFmcyN2M1
