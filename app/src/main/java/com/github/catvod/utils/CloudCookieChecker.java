package com.github.catvod.utils;

import android.util.Base64;

import com.github.catvod.api.TianYiHandler;
import com.github.catvod.crawler.SpiderDebug;
import com.github.catvod.net.OkHttp;
import com.github.catvod.net.OkResult;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.time.DateFormatUtils;

import java.io.File;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * 网盘 cookie / token 状态检查。
 *
 * <p>默认只读缓存文件，不实例化各网盘 Api，也不会触发扫码、登录弹窗或阻塞式登录流程；
 * 在线检测（{@link #probe(String)}）直接拿缓存里的 cookie/token 请求各网盘的用户信息接口，
 * 只有拿到明确的业务码才判定“有效 / 已失效”，其余一律返回“无法确认”，避免误报。
 */
public final class CloudCookieChecker {

    public static final String QUARK = "quark";
    public static final String UC = "uc";
    public static final String TIANYI = "tianyi";
    public static final String YUN = "yun139";
    public static final String BD = "bd";
    public static final String PAN123 = "pan123";

    private static final String UA_QUARK = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) quark-cloud-drive/2.5.20 Chrome/100.0.4896.160 Electron/18.3.5.4-b478491100 Safari/537.36 Channel/pckk_other_ch";
    private static final String UA_UC = "Mozilla/5.0 (Linux; Android 8.0.0; SM-G955U Build/R16NW) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/116.0.0.0 Mobile Safari/537.36";

    private static final String MEMBER_QUARK = "https://drive-pc.quark.cn/1/clouddrive/member?pr=ucpro&fr=pc&uc_param_str=&fetch_subscribe=true&_ch=home&fetch_identity=true";
    private static final String MEMBER_UC = "https://pc-api.uc.cn/1/clouddrive/member?pr=UCBrowser&fr=pc&fetch_subscribe=true&_ch=home";
    private static final String USER_PAN123 = "https://www.123684.com/b/api/user/info";
    private static final String BDSTOKEN_BAIDU = "https://pan.baidu.com/api/gettemplatevariable?fields=%5B%22bdstoken%22%5D&channel=chunlei&clienttype=0&web=1";

    private CloudCookieChecker() {
    }

    /**
     * 单个网盘的状态
     */
    public static class Status {

        public final String drive;
        public final String name;
        public boolean configured;
        public boolean expired;
        public long expireAt;
        public long updatedAt;
        public String account = "";
        public String note = "";
        public String online = "";

        Status(String drive, String name) {
            this.drive = drive;
            this.name = name;
        }
    }

    /**
     * Introduce 分类 tid 对应的网盘
     */
    public static String driveOf(String tid) {
        switch (tid == null ? "" : tid) {
            case "1":
                return UC;
            case "2":
                return QUARK;
            case "3":
                return TIANYI;
            case "4":
                return YUN;
            case "5":
                return BD;
            case "6":
                return PAN123;
            default:
                return null;
        }
    }

    public static List<Status> all() {
        List<Status> list = new ArrayList<>();
        list.add(checkQuark());
        list.add(checkUC());
        list.add(checkTianYi());
        list.add(checkYun());
        list.add(checkBaiDu());
        list.add(checkPan123());
        return list;
    }

    public static Status check(String drive) {
        if (drive == null) return null;
        for (Status status : all()) if (status.drive.equals(drive)) return status;
        return null;
    }

    /**
     * 展示文本：夸克：已配置 · 更新于 12-19 10:22
     */
    public static String text(Status status) {
        if (status == null) return "未知网盘";
        StringBuilder builder = new StringBuilder(status.name).append("：");
        if (!status.configured) builder.append("未配置");
        else if (status.expired) builder.append("已过期");
        else builder.append("已配置");
        if (StringUtils.isNotBlank(status.account)) builder.append("（").append(status.account).append("）");
        if (status.expired && status.expireAt > 0) builder.append(" · 过期时间 ").append(format(status.expireAt));
        else if (status.configured && status.updatedAt > 0) builder.append(" · 更新于 ").append(format(status.updatedAt));
        if (StringUtils.isNotBlank(status.note)) builder.append(" · ").append(status.note);
        if (StringUtils.isNotBlank(status.online)) builder.append(" · ").append(status.online);
        return builder.toString();
    }

    /**
     * 首页汇总：夸克✓ UC✗ 天翼✓ 移动✗ 百度✓ 123(已过期)
     */
    public static String summary() {
        StringBuilder builder = new StringBuilder();
        for (Status status : all()) {
            if (builder.length() > 0) builder.append("  ");
            builder.append(status.name);
            if (!status.configured) builder.append("✗");
            else if (status.expired) builder.append("(已过期)");
            else builder.append("✓");
        }
        return builder.toString();
    }

    /**
     * 在线检测单个网盘，返回可直接展示的一行文本
     */
    public static String probe(String drive) {
        Status status = check(drive);
        if (status == null) return "未知网盘";
        if (!status.configured) return status.name + "：未配置";
        try {
            switch (drive) {
                case QUARK:
                    return status.name + "：" + judge(OkHttp.get(MEMBER_QUARK, new HashMap<>(), quarkHeaders()), "code");
                case UC:
                    return status.name + "：" + judge(OkHttp.get(MEMBER_UC, new HashMap<>(), ucHeaders()), "code");
                case PAN123:
                    return status.name + "：" + judge(OkHttp.get(USER_PAN123, new HashMap<>(), pan123Headers()), "code");
                case BD:
                    return status.name + "：" + judgeBaiDu(OkHttp.get(BDSTOKEN_BAIDU, new HashMap<>(), baiduHeaders()));
                case TIANYI:
                    return status.name + "：" + probeTianYi();
                case YUN:
                    return status.name + "：" + probeYun();
                default:
                    return status.name + "：未知网盘";
            }
        } catch (Throwable e) {
            SpiderDebug.log("网盘状态检测失败：" + drive + " " + e);
            return status.name + "：检测失败（" + e.getMessage() + "）";
        }
    }

    /**
     * 并行在线探测全部网盘，返回 有序 drive -&gt; 结论；单项超时降级为“无法确认”，不阻塞整体
     * <p>供 Introduce “状态检测”分类页使用：进入即拿到全部结论，无需逐项点击。
     */
    public static Map<String, String> probeAllMap() {
        List<Status> all = all();
        Map<String, String> results = new LinkedHashMap<>();
        ExecutorService service = Executors.newFixedThreadPool(Math.max(1, all.size()), runnable -> {
            Thread thread = new Thread(runnable, "cloud-cookie-probe");
            thread.setDaemon(true);
            return thread;
        });
        try {
            Map<String, Future<String>> futures = new LinkedHashMap<>();
            for (Status status : all) futures.put(status.drive, service.submit(() -> probe(status.drive)));
            for (Status status : all) {
                String text;
                try {
                    text = futures.get(status.drive).get(10, TimeUnit.SECONDS);
                } catch (Exception e) {
                    text = status.name + "：无法确认（检测超时）";
                }
                results.put(status.drive, text);
            }
        } finally {
            service.shutdownNow();
        }
        return results;
    }

    /**
     * 在线检测全部网盘，返回多行文本
     */
    public static String probeAll() {
        StringBuilder builder = new StringBuilder();
        for (Status status : all()) {
            if (builder.length() > 0) builder.append('\n');
            builder.append(probe(status.drive));
        }
        return builder.toString();
    }

    /**
     * 天翼：没有可复用的 cookie，必须先账号密码登录，再用业务接口校验登录态
     */
    private static String probeTianYi() {
        JsonObject user = parse(find(read(TIANYI), "cookie"));
        String username = str(user, "username");
        String password = str(user, "password");
        if (StringUtils.isAnyBlank(username, password)) return "未配置账号或密码";
        TianYiHandler handler = TianYiHandler.get();
        //setCookie 预置 cookie，loginWithPassword 内部异常只提示不抛出
        //handler.setCookie(user);
        handler.loginWithPassword(username, password);
        Map<String, String> headers = new HashMap<>();
        headers.put("User-Agent", UA_QUARK);
        headers.put("Accept", "application/json;charset=UTF-8");
        headers.put("cookie", handler.getCookieJar().loadForRequest("https://cloud.189.cn/api/portal/getNewVlcVideoPlayUrl.action"));
        OkResult result = OkHttp.get("https://cloud.189.cn/api/portal/v2/getUserBriefInfo.action", new HashMap<>(), headers);
        if (result == null) return "无法确认（没有响应）";
        int code = result.getCode();
        if (code == 401 || code == 403) return "已失效（HTTP " + code + "）";
        JsonObject json = parse(result.getBody());
        if (json != null) {
            if (StringUtils.isNotBlank(str(json, "sessionKey"))) return "有效";
            String errorCode = str(json, "errorCode");
            if (StringUtils.isBlank(errorCode)) errorCode = str(json, "res_code");
            if (StringUtils.isNotBlank(errorCode) && !"0".equals(errorCode)) return "已失效（" + errorCode + "）";
        }
        //实测：无 cookie 时天翼返回空对象 {}，等同于未登录
        if (json != null && json.size() == 0) return "已失效（未登录，返回空结果）";
        return code == 200 ? "无法确认（HTTP 200，未返回 sessionKey）" : "无法确认（HTTP " + code + "）";
    }

    /**
     * 移动：用缓存里的 Token 调用户信息业务接口
     */
    private static String probeYun() {
        String token = find(read(YUN), "cookie", "token");
        if (StringUtils.isBlank(token)) return "未配置 Token";
        String phone = phone(token);
        Map<String, String> headers = new HashMap<>();
        headers.put("Authorization", "Basic " + token);
        headers.put("hcy-cool-flag", "1");
        headers.put("x-yun-api-version", "v1");
        headers.put("x-yun-app-channel", "001032");
        headers.put("X-Deviceinfo", "||3|12.27.0|safari|13.1.2|1||macos 10.15.6|1324X381|zh-cn|||");
        headers.put("Accept", "application/json");
        headers.put("Content-Type", "application/json");
        JsonObject account = new JsonObject();
        account.addProperty("account", phone);
        account.addProperty("accountType", 1);
        JsonObject body = new JsonObject();
        body.add("commonAccountInfo", account);
        return judgeYun(OkHttp.post("https://yun.139.com/orchestration/personalCloud/user/v1.0/qryUserInfo", Json.toJson(body), headers));
    }

    /**
     * 移动：服务端可能返回 JSON，也可能返回 XML(BaseResult)，两种都要能判
     */
    private static String judgeYun(OkResult result) {
        if (result == null) return "无法确认（没有响应）";
        int code = result.getCode();
        if (code == 401 || code == 403) return "已失效（HTTP " + code + "）";
        String body = result.getBody();
        JsonObject json = parse(body);
        //实测：移动云盘响应体是 AES 加密的（密钥与 YunDrive 一致），先解一次再判
        if (json == null && StringUtils.isNotBlank(body) && body.length() > 32) json = parse(decryptYun(body));
        String success = json != null ? str(json, "success") : between(body, "<success>", "</success>");
        String resCode = json != null ? str(json, "code") : between(body, "<code>", "</code>");
        String message = json != null ? str(json, "message") : between(body, "<message>", "</message>");
        if (StringUtils.isBlank(resCode) && json != null) resCode = str(json, "res_code");
        if (StringUtils.isBlank(message) && json != null) message = str(json, "msg");
        if ("true".equalsIgnoreCase(success)) return "有效";
        if ("false".equalsIgnoreCase(success)) {
            boolean authFailed = "401".equals(resCode) || "403".equals(resCode)
                    || StringUtils.containsAny(StringUtils.defaultString(message), "登录", "token", "Token", "授权", "鉴权");
            if (authFailed) return "已失效（" + (StringUtils.isBlank(message) ? "code=" + resCode : message) + "）";
            return "无法确认（业务接口返回：" + (StringUtils.isBlank(message) ? "success=false" : message) + "）";
        }
        if (StringUtils.isNotBlank(resCode) && !"0".equals(resCode)) {
            return "已失效（code=" + resCode + (StringUtils.isBlank(message) ? "" : "，" + message) + "）";
        }
        return code == 200 ? "无法确认（HTTP 200，未返回业务状态）" : "无法确认（HTTP " + code + "）";
    }

    /**
     * 移动云盘响应体 AES 解密（密钥与格式同 YunDrive：base64(iv + cipher)）
     */
    private static String decryptYun(String body) {
        try {
            byte[] combined = Base64.decode(body, Base64.DEFAULT);
            byte[] iv = Arrays.copyOfRange(combined, 0, 16);
            byte[] data = Arrays.copyOfRange(combined, 16, combined.length);
            Cipher cipher = Cipher.getInstance("AES/CBC/PKCS5Padding");
            Charset utf8 = Charset.forName("UTF-8");
            cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec("PVGDwmcvfs1uV3d1".getBytes(utf8), "AES"), new IvParameterSpec(iv));
            return new String(cipher.doFinal(data), utf8);
        } catch (Throwable e) {
            return "";
        }
    }

    private static String between(String text, String start, String end) {
        if (StringUtils.isBlank(text)) return "";
        int from = text.indexOf(start);
        if (from < 0) return "";
        from += start.length();
        int to = text.indexOf(end, from);
        return to < 0 ? "" : text.substring(from, to).trim();
    }

    /**
     * 百度：errno 0 = 已登录，-6 / -7 / 2 等为登录态失效，其余不算失效
     */
    private static String judgeBaiDu(OkResult result) {
        if (result == null) return "无法确认（没有响应）";
        int code = result.getCode();
        if (code == 401 || code == 403) return "已失效（HTTP " + code + "）";
        JsonObject json = parse(result.getBody());
        if (json != null) {
            String errno = str(json, "errno");
            if ("0".equals(errno)) return "有效";
            if ("-6".equals(errno) || "-7".equals(errno) || "2".equals(errno)) return "已失效（errno=" + errno + "，登录态失效）";
            if (StringUtils.isNotBlank(errno)) return "无法确认（errno=" + errno + "）";
        }
        return code == 200 ? "无法确认（HTTP 200，未返回 errno）" : "无法确认（HTTP " + code + "）";
    }

    private static String judge(OkResult result, String codeKey) {
        if (result == null) return "无法确认（没有响应）";
        int code = result.getCode();
        if (code == 401 || code == 403) return "已失效（HTTP " + code + "）";
        JsonObject json = parse(result.getBody());
        if (json != null) {
            String value = str(json, codeKey);
            if (StringUtils.isNotBlank(value)) {
                if ("0".equals(value)) return "有效";
                String message = str(json, "message");
                if (StringUtils.isBlank(message)) message = str(json, "msg");
                return "已失效（" + codeKey + "=" + value + (StringUtils.isBlank(message) ? "" : "，" + message) + "）";
            }
        }
        if (code == 200) return "无法确认（HTTP 200，但没有返回 " + codeKey + "）";
        return "无法确认（HTTP " + code + "）";
    }

    private static Map<String, String> quarkHeaders() {
        Map<String, String> headers = new HashMap<>();
        headers.put("User-Agent", UA_QUARK);
        headers.put("Referer", "https://pan.quark.cn/");
        headers.put("Cookie", find(read(QUARK), "cookie"));
        return headers;
    }

    private static Map<String, String> ucHeaders() {
        Map<String, String> headers = new HashMap<>();
        headers.put("User-Agent", UA_UC);
        headers.put("Referer", "https://drive.uc.cn");
        headers.put("Cookie", find(read(UC), "cookie"));
        return headers;
    }

    private static Map<String, String> pan123Headers() {
        Map<String, String> headers = new HashMap<>();
        headers.put("User-Agent", UA_UC);
        headers.put("platform", "android");
        headers.put("Authorization", "Bearer " + find(read(PAN123), "cookie"));
        return headers;
    }

    private static Map<String, String> baiduHeaders() {
        Map<String, String> headers = new HashMap<>();
        headers.put("User-Agent", "netdisk;12.12.1;PC;PC-Windows;10.0.19045");
        headers.put("Referer", "https://pan.baidu.com/disk/main");
        headers.put("Cookie", find(read(BD), "cookie"));
        return headers;
    }

    private static Status checkQuark() {
        Status status = base(QUARK, "夸克", QUARK);
        String cookie = find(read(QUARK), "cookie");
        if (status.configured && StringUtils.isBlank(cookie)) {
            status.configured = false;
            status.note = "缓存里没有 cookie";
        } else if (status.configured && !cookie.contains("__pus") && !cookie.contains("__puus")) {
            status.note = "cookie 缺少 __pus 登录态";
        }
        return status;
    }

    private static Status checkUC() {
        Status status = base(UC, "UC", UC);
        String cookie = find(read(UC), "cookie");
        String token = find(read("uctoken"), "cookie", "token");
        if (StringUtils.isNotBlank(token)) {
            status.configured = true;
            if (status.updatedAt == 0) status.updatedAt = modified("uctoken");
            status.note = "扫码 Token 登录";
        } else if (status.configured && StringUtils.isBlank(cookie)) {
            status.configured = false;
            status.note = "缓存里没有 cookie";
        }
        return status;
    }

    private static Status checkTianYi() {
        Status status = base(TIANYI, "天翼", TIANYI);
        String raw = find(read(TIANYI), "cookie");
        if (StringUtils.isBlank(raw)) {
            if (status.configured) {
                status.configured = false;
                status.note = "缓存里没有账号";
            }
            return status;
        }
        JsonObject user = parse(raw);
        if (user == null) return status;
        String username = str(user, "username");
        String password = str(user, "password");
        status.account = mask(username);
        if (StringUtils.isAnyBlank(username, password)) {
            status.configured = false;
            status.note = "账号或密码为空";
        }
        return status;
    }

    private static Status checkYun() {
        Status status = base(YUN, "移动", YUN);
        String token = find(read(YUN), "cookie", "token");
        if (status.configured && StringUtils.isBlank(token)) {
            status.configured = false;
            status.note = "缓存里没有 Token";
        } else if (StringUtils.isNotBlank(token)) {
            status.account = mask(phone(token));
        }
        return status;
    }

    private static Status checkBaiDu() {
        Status status = base(BD, "百度", BD);
        String cookie = find(read(BD), "cookie");
        if (status.configured && StringUtils.isBlank(cookie)) {
            status.configured = false;
            status.note = "缓存里没有 cookie";
        } else if (status.configured && !cookie.contains("BDUSS")) {
            status.note = "cookie 缺少 BDUSS";
        }
        return status;
    }

    private static Status checkPan123() {
        Status status = base(PAN123, "123", PAN123);
        JsonObject cache = parse(read(PAN123));
        JsonObject user = cache == null ? null : object(cache, "user");
        if (user == null) {
            if (status.configured) {
                status.configured = false;
                status.note = "缓存结构异常";
            }
            return status;
        }
        String token = str(user, "cookie");
        String userName = str(user, "userName");
        long expire = number(user, "expire");
        status.account = mask(userName);
        status.expireAt = expire;
        status.expired = expire > 0 && System.currentTimeMillis() > expire;
        if (StringUtils.isBlank(token)) {
            status.configured = false;
            status.note = "缓存里没有 Token";
        } else if (expire <= 0) {
            status.note = "有效期未知";
        }
        return status;
    }

    private static Status base(String drive, String name, String file) {
        Status status = new Status(drive, name);
        try {
            File cache = cacheFile(file);
            status.configured = cache != null && cache.exists() && cache.length() > 0;
            status.updatedAt = status.configured ? cache.lastModified() : 0;
        } catch (Throwable e) {
            status.configured = false;
            status.note = "读取配置失败";
        }
        return status;
    }

    private static long modified(String file) {
        try {
            File cache = cacheFile(file);
            return cache == null || !cache.exists() ? 0 : cache.lastModified();
        } catch (Throwable e) {
            return 0;
        }
    }

    private static String read(String file) {
        try {
            return Path.read(cacheFile(file));
        } catch (Throwable e) {
            return "";
        }
    }

    /**
     * 缓存文件定位：默认 &lt;user.home&gt;/TV/.xxx，单元测试可用 -Dcatvod.tv.dir 重定向到临时目录
     */
    private static File cacheFile(String name) {
        String dir = System.getProperty("catvod.tv.dir");
        if (StringUtils.isBlank(dir)) return Path.tv(name);
        String file = name == null ? "" : name;
        if (!file.startsWith(".")) file = "." + file;
        return new File(dir, file);
    }

    private static JsonObject parse(String text) {
        if (StringUtils.isBlank(text)) return null;
        try {
            return Json.safeObject(text);
        } catch (Throwable e) {
            return null;
        }
    }

    private static JsonObject object(JsonObject json, String key) {
        try {
            if (json != null && json.has(key) && json.get(key).isJsonObject()) return json.getAsJsonObject(key);
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static String str(JsonObject json, String key) {
        try {
            if (json == null || !json.has(key)) return "";
            JsonElement element = json.get(key);
            return element == null || element.isJsonNull() || !element.isJsonPrimitive() ? "" : element.getAsString();
        } catch (Throwable e) {
            return "";
        }
    }

    private static long number(JsonObject json, String key) {
        try {
            if (json == null || !json.has(key) || json.get(key).isJsonNull()) return 0;
            return json.get(key).getAsLong();
        } catch (Throwable e) {
            return 0;
        }
    }

    /**
     * 在缓存 JSON 中递归查找第一个非空字段（各网盘缓存结构略有差异）
     */
    private static String find(String cache, String... keys) {
        JsonObject json = parse(cache);
        if (json == null) return "";
        for (String key : keys) {
            String value = deep(json, key);
            if (StringUtils.isNotBlank(value)) return value;
        }
        return "";
    }

    private static String deep(JsonObject json, String key) {
        if (json == null) return "";
        for (Map.Entry<String, JsonElement> entry : json.entrySet()) {
            JsonElement value = entry.getValue();
            if (value == null || value.isJsonNull()) continue;
            if (value.isJsonPrimitive()) {
                if (entry.getKey().equalsIgnoreCase(key) && StringUtils.isNotBlank(value.getAsString())) return value.getAsString();
            } else if (value.isJsonObject()) {
                String found = deep(value.getAsJsonObject(), key);
                if (StringUtils.isNotBlank(found)) return found;
            }
        }
        return "";
    }

    private static String phone(String token) {
        try {
            String decoded = Util.base64Decode(token);
            String[] split = StringUtils.split(decoded, ":");
            return split != null && split.length > 1 ? split[split.length - 1] : "";
        } catch (Throwable e) {
            return "";
        }
    }

    private static String mask(String value) {
        if (StringUtils.isBlank(value)) return "";
        if (value.length() <= 2) return value.charAt(0) + "**";
        if (value.length() <= 6) return value.charAt(0) + "***" + value.charAt(value.length() - 1);
        return value.substring(0, 3) + "****" + value.substring(value.length() - 2);
    }

    private static String format(long time) {
        return DateFormatUtils.format(new Date(time), "MM-dd HH:mm");
    }
}
