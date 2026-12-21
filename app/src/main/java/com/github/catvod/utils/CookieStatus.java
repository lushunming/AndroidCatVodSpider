package com.github.catvod.utils;

import com.github.catvod.api.Pan123Handler;
import com.github.catvod.api.QuarkApi;
import com.github.catvod.api.TianYiHandler;
import com.github.catvod.api.UCApi;
import com.github.catvod.api.YunTokenHandler;
import com.github.catvod.api.BaiDuYunHandler;
import com.github.catvod.crawler.SpiderDebug;
import com.github.catvod.net.OkHttp;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.apache.commons.lang3.StringUtils;

import java.io.File;
import java.util.HashMap;
import java.util.Map;

/**
 * 各网盘 Cookie / Token 状态检查（只读探测，不会触发扫码/登录流程）
 * 返回值：有效 / 无效 / 未配置 / 网络异常 / 有效（未校验）
 */
public class CookieStatus {

    public static final String VALID = "有效";
    public static final String INVALID = "无效";
    public static final String NONE = "未配置";
    public static final String ERROR = "网络异常";
    public static final String UNCERTAIN = "有效（未校验）";

    public static String check(String key) {
        try {
            if ("uc".equals(key)) return checkUc();
            if ("quark".equals(key)) return checkQuark();
            if ("tianyi".equals(key)) return checkTianYi();
            if ("yidong".equals(key)) return checkYiDong();
            if ("baidu".equals(key)) return checkBaiDu();
            if ("pan123".equals(key)) return checkPan123();
        } catch (Throwable e) {
            SpiderDebug.log("CookieStatus " + key + " 检查异常：" + e);
            return ERROR;
        }
        return NONE;
    }

    private static String readText(File file) {
        try {
            return file != null && file.exists() ? Path.read(file) : "";
        } catch (Throwable e) {
            return "";
        }
    }

    /** 带 Cookie 请求一个账号信息接口，field 对应成功时的返回码字段（值为 0 表示有效） */
    private static String probe(String url, String cookie, String field) {
        try {
            Map<String, String> header = new HashMap<>();
            header.put("Cookie", cookie);
            header.put("User-Agent", Util.CHROME);
            JsonObject json = Json.safeObject(OkHttp.string(url, header));
            JsonElement code = json.get(field);
            if (code != null && code.isJsonPrimitive() && code.getAsInt() == 0) return VALID;
            return INVALID;
        } catch (Throwable e) {
            SpiderDebug.log("CookieStatus probe 异常：" + url + "，" + e);
            return ERROR;
        }
    }

    private static String checkQuark() {
        String cookie = "";
        try {
            cookie = com.github.catvod.bean.quark.Cache.objectFrom(readText(QuarkApi.get().getCache())).getUser().getCookie();
        } catch (Throwable ignored) {
        }
        if (StringUtils.isBlank(cookie)) return NONE;
        return probe("https://drive-pc.quark.cn/1/clouddrive/member?pr=ucpro&fr=pc", cookie, "code");
    }

    private static String checkUc() {
        String cookie = "";
        try {
            cookie = com.github.catvod.bean.uc.Cache.objectFrom(readText(UCApi.get().getCache())).getUser().getCookie();
        } catch (Throwable ignored) {
        }
        if (StringUtils.isBlank(cookie)) return NONE;
        return probe("https://drive.uc.cn/1/clouddrive/member?pr=ucpro&fr=pc", cookie, "code");
    }

    private static String checkTianYi() {
        String cookie = "";
        try {
            cookie = com.github.catvod.bean.tianyi.Cache.objectFrom(readText(TianYiHandler.get().getCache())).getUser().getCookie();
        } catch (Throwable ignored) {
        }
        if (StringUtils.isBlank(cookie)) return NONE;
        return probe("https://cloud.189.cn/api/portal/v2/getUserBriefInfo.action", cookie, "res_code");
    }

    private static String checkBaiDu() {
        String cookie = "";
        try {
            cookie = com.github.catvod.bean.BD.Cache.objectFrom(readText(BaiDuYunHandler.get().getCache())).getUser().getCookie();
        } catch (Throwable ignored) {
        }
        if (StringUtils.isBlank(cookie)) return NONE;
        return probe("https://pan.baidu.com/api/gettemplatevariable?clienttype=0&app_id=250528&web=1&fields=%5B%22bdstoken%22%2C%22uk%22%5D", cookie, "errno");
    }

    private static String checkPan123() {
        try {
            com.github.catvod.bean.pan123.User user = com.github.catvod.bean.pan123.Cache.objectFrom(readText(Pan123Handler.INSTANCE.getCache())).getUser();
            if (StringUtils.isBlank(user.getCookie())) return NONE;
            if (user.getExpire() > 0 && user.getExpire() < System.currentTimeMillis()) return INVALID;
            return VALID;
        } catch (Throwable e) {
            return NONE;
        }
    }

    private static String checkYiDong() {
        String token = "";
        try {
            token = YunTokenHandler.get().getToken();
        } catch (Throwable ignored) {
        }
        if (StringUtils.isBlank(token)) return NONE;
        try {
            String decoded = Util.base64Decode(token);
            String[] parts = StringUtils.split(decoded, "|");
            if (parts != null) {
                for (String part : parts) {
                    if (part.matches("\\d{13}")) {
                        long expire = Long.parseLong(part);
                        return expire > System.currentTimeMillis() ? VALID : INVALID;
                    }
                }
            }
            return decoded.contains(":") ? UNCERTAIN : INVALID;
        } catch (Throwable e) {
            return INVALID;
        }
    }
}
