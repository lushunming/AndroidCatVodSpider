# Spider 模板与项目速查

## 1. 普通网页源（继承 `Spider`）

```java
package com.github.catvod.spider;

import android.content.Context;

import com.github.catvod.bean.Class;
import com.github.catvod.bean.Result;
import com.github.catvod.bean.Vod;
import com.github.catvod.crawler.Spider;
import com.github.catvod.crawler.SpiderDebug;
import com.github.catvod.net.OkHttp;
import com.github.catvod.utils.Json;
import com.github.catvod.utils.Util;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

public class Xxx extends Spider {

    private static final String SITE = "https://example.com";
    private String extend = "";

    @Override
    public void init(Context context, String extend) throws Exception {
        this.extend = extend == null ? "" : extend;
    }

    private HashMap<String, String> header() {
        HashMap<String, String> header = new HashMap<>();
        header.put("User-Agent", Util.CHROME);
        header.put("Referer", SITE + "/");
        return header;
    }

    @Override
    public String homeContent(boolean filter) throws Exception {
        List<Class> classes = new ArrayList<>();
        classes.add(new Class("1", "电影"));
        classes.add(new Class("2", "电视剧"));
        List<Vod> list = new ArrayList<>();
        try {
            String html = OkHttp.string(SITE + "/", header());
            // TODO: 解析首页列表
        } catch (Throwable e) {
            SpiderDebug.log("Xxx homeContent 失败：" + e);
        }
        return Result.string(classes, list);
    }

    @Override
    public String categoryContent(String tid, String pg, boolean filter, HashMap<String, String> extend) throws Exception {
        List<Vod> list = new ArrayList<>();
        int page = Integer.parseInt(pg);
        try {
            String html = OkHttp.string(SITE + "/list/" + tid + "/" + page + ".html", header());
            // TODO: 解析列表，拿到分页总数
        } catch (Throwable e) {
            SpiderDebug.log("Xxx categoryContent 失败：" + e);
        }
        int pageCount = 1; // TODO: 换成真实总页数，不能漏，否则客户端无限加载
        return Result.get().vod(list).page(page, pageCount, 20).string();
    }

    @Override
    public String detailContent(List<String> ids) throws Exception {
        Vod vod = new Vod();
        try {
            String id = ids.get(0);
            String html = OkHttp.string(SITE + id, header());
            // TODO: 解析详情 + 播放列表
            vod.setVodId(id);
            vod.setVodName("");
            vod.setVodPlayFrom("线路1");
            vod.setVodPlayUrl("第1集$" + id + "#第2集$" + id + "?ep=2");
        } catch (Throwable e) {
            SpiderDebug.log("Xxx detailContent 失败：" + e);
        }
        return Result.string(vod);
    }

    @Override
    public String searchContent(String key, boolean quick) throws Exception {
        return searchContent(key, quick, "1");
    }

    @Override
    public String searchContent(String key, boolean quick, String pg) throws Exception {
        List<Vod> list = new ArrayList<>();
        try {
            String html = OkHttp.string(SITE + "/search?wd=" + Util.URLEncoder(key), header());
            // TODO: 解析搜索结果
        } catch (Throwable e) {
            SpiderDebug.log("Xxx searchContent 失败：" + e);
        }
        return Result.string(list);
    }

    @Override
    public String playerContent(String flag, String id, List<String> vipFlags) throws Exception {
        try {
            // 页面里能直接拿到 m3u8/mp4 时直接返回
            String url = "";
            if (url.contains(".m3u8")) {
                return Result.get().url(url).header(header()).string();
            }
            return Result.get().url(url).string();
        } catch (Throwable e) {
            return Result.error("播放失败：" + e.getMessage());
        }
    }
}
```

## 2. 网盘源（继承 `Cloud`）

参考 `spider/Wogg.java`、`spider/Quark.java`、`spider/Introduce.java`：

```java
public class Xxx extends Cloud {
    private String siteUrl = "https://example.com/";

    @Override
    public void init(Context context, String extend) throws Exception {
        // 站点探测失败保留默认站点；网盘初始化失败不影响本类初始化
        String site = pickSite(extend, "电影");
        if (site != null) siteUrl = site;
        initCloud(context, extend);
    }
}
```

约定：
- 子类 `init` 里用 `initCloud(context, extend)`，不要直接 `super.init(...)`（`Cloud.init` 已做失败隔离）。
- 播放 id 里需要拼多个字段时，用 `Util.encodeParam(a, b, c)` 生成、`Util.decodeParamCompat(id, 字段数)` 解析，不要裸拼 `++` 或 `$`（字段内容可能包含分隔符）。
- 网盘 cookie/token 状态检查用 `CloudCookieChecker`（`utils/CloudCookieChecker.java`）。

## 3. 返回 JSON 速查

| 方法 | 关键字段 |
|---|---|
| `homeContent` | `class: [{type_id, type_name}]`、`list: [Vod]`、可选 `filters` |
| `categoryContent` | `page`、`pagecount`、`limit`、`total`、`list: [Vod]`；`Result.get().vod(list).page(pg, pageCount, limit).string()` |
| `detailContent` | `list: [Vod]`，含 `vod_play_from`（`$$$` 分源）、`vod_play_url`（`$$$` 分源、`#` 分集、`$` 分名称与地址） |
| `searchContent` | `list: [Vod]` |
| `playerContent` | `Result.get().url(url).header(header).string()`；解析失败 `Result.error(msg)` |

`Vod` 常用字段：`vod_id`、`vod_name`、`vod_pic`、`vod_remarks`、`vod_content`、`vod_play_from`、`vod_play_url`、`type_name`。

## 4. 项目内常用工具

| 需求 | 用法 |
|---|---|
| GET 字符串 | `OkHttp.string(url)` / `OkHttp.string(url, header)` |
| 带参数 GET | `OkHttp.get(url, params, header)` → `OkResult`（`getCode()` / `getBody()`） |
| POST JSON | `OkHttp.post(url, json, header)` |
| JSON 解析 | `Json.safeObject(str)`、`Json.parse(str)`、`Json.toJson(obj)` |
| MD5 / base64 | `Util.MD5(str)`、`Util.base64Encode/Decode`（注意 minSdk 16，勿用 `java.util.Base64`、`java.nio.charset.StandardCharsets`） |
| URL 编码 | `Util.URLEncoder(str)` / `URLEncoder.encode(str, "UTF-8")` |
| 日志 | `SpiderDebug.log(msg)`（会输出到宿主日志） |
| 本地缓存文件 | `Path.tv(name)` / `Path.read(file)` / `Path.write(file, text)` |
| 代理加 header | `Proxy.buildProxyUrl(url, header, type)`、`proxyLocal(Map<String,String>)` |
| 错误返回 | `Result.error("提示")` |

## 5. 调试与打包

1. `app/src/main/java/com/github/catvod/debug/MainActivity.java`：`initSpider()` 里换成你的类，点按钮逐项验证。
2. 编译：`gradlew :app:compileDebugJavaWithJavac`；AS 直接 Run debug 即可。
3. 单元测试：在 `app/src/test/java/...` 新增 `XxxTest`（`CONTRIBUTING.md` 要求 PR 必须带测试类）。
4. 打包发布：`build.bat` / `gradlew :app:buildCustomSpiderJar` → `jar/custom_spider.jar`。
5. 未混淆调试产物：`gradlew :app:buildDebugArtifacts` → `build/dist/catvod-debug.jar`（配合 TVBoxOS 调试，见根 README）。
6. 注册源：`json/index.json` 里加 `key`、`api: "csp_Xxx"`、`type: 3`。

## 6. 常见坑

- **漏 `pagecount`**：客户端会认为还有下一页，无限重复请求同一页。
- **Referer/UA 缺失**：浏览器抓包能过、Java 里 403，优先补齐请求头。
- **m3u8 防盗链**：返回 `Result.get().url(m3u8).header(header).string()`，需要代理时走 `Proxy`。
- **字段拼接**：`++`、`$`、`#`、`$$$` 都是 CatVod 的分隔符，播放 id 里出现会切错；用 `Util.encodeParam`。
- **异常外抛**：任何网络/解析失败都要 catch，返回空列表或 `Result.error`，不要让整页崩溃。
- **编码**：`new String(bytes, Charset.forName("UTF-8"))`，不要用 API 19+ 的 `StandardCharsets`。
- **只改 `com.github.catvod.spider` 包**：其他包在宿主里会被内置实现替换。
