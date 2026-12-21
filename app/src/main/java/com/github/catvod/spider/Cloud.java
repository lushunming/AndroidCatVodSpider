package com.github.catvod.spider;

import android.content.Context;
import com.github.catvod.api.Pan123Api;
import com.github.catvod.crawler.Spider;
import com.github.catvod.crawler.SpiderDebug;
import com.github.catvod.net.OkHttp;
import com.github.catvod.utils.Json;
import com.github.catvod.utils.Path;
import com.github.catvod.utils.Util;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.tuple.ImmutablePair;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Element;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.*;

import static com.github.catvod.api.TianyiApi.URL_CONTAIN;
import static com.github.catvod.utils.Util.patternQuark;
import static com.github.catvod.utils.Util.patternUC;

/**
 * @author ColaMint & Adam & FongMi
 */
public class Cloud extends Spider {
    private Quark quark = null;
    /*   private Ali ali = null;*/
    private UC uc = null;
    private TianYi tianYi = null;
    private YiDongYun yiDongYun = null;
    private BaiDuPan baiDuPan = null;
    private Pan123 pan123 = null;
    private static final Map<String, ImmutablePair<List<String>, List<String>>> resultMap = new HashMap<>();
    private boolean isQuarkInit = false;
    private boolean isAliInit = false;
    private boolean isUCInit = false;
    private boolean isUCTokenInit = false;
    private boolean isTianYiInit = false;
    private boolean isYiDongYunInit = false;
    private boolean isBaiDuPanInit = false;
    private boolean isPan123Init = false;

    /**
     * 各网盘初始化做失败隔离：任一网盘（或本地配置读取）初始化失败时，
     * 只记录日志并跳过该网盘，不向上抛出异常，避免影响宿主类（如 Wogg）的初始化。
     */
    @Override
    public void init(Context context, String extend) throws Exception {
        initCloud(context, extend);
    }

    /**
     * 子类初始化的统一入口：子类应使用本方法替代直接调用 super.init(context, extend)，
     * 保证网盘初始化出现任何异常都不会中断子类自身的初始化。
     */
    protected void initCloud(Context context, String extend) {
        try {
            initProviders(context, extend);
        } catch (Exception e) {
            SpiderDebug.log("Cloud 网盘初始化失败，已跳过：" + e);
        }
    }

    /**
     * 从 extend.site 列表中探测可用站点，返回第一个包含关键字的站点；探测失败返回 null，调用方保留默认站点。
     */
    protected String pickSite(String extend, String keyword) {
        try {
            JsonObject ext = Json.safeObject(extend);
            if (!ext.has("site") || !ext.get("site").isJsonArray()) return null;
            for (JsonElement element : ext.getAsJsonArray("site")) {
                try {
                    String site = element.getAsString();
                    if (OkHttp.string(site).contains(keyword)) return site;
                } catch (Exception e) {
                    SpiderDebug.log("站点探测失败：" + element + "，" + e);
                }
            }
        } catch (Exception e) {
            SpiderDebug.log("解析站点列表失败：" + e);
        }
        return null;
    }

    /**
     * 解析 extend.site 指向的跳转页，返回选中元素中第一个包含关键字的链接；失败返回 null。
     */
    protected String resolveSiteLink(String extend, String selector, String keyword) {
        try {
            JsonObject ext = Json.safeObject(extend);
            if (!ext.has("site")) return null;
            String html = OkHttp.string(ext.get("site").getAsString());
            for (Element element : Jsoup.parse(html).select(selector)) {
                if (element.text().contains(keyword)) return element.attr("href");
            }
        } catch (Exception e) {
            SpiderDebug.log("站点跳转解析失败：" + e);
        }
        return null;
    }

    private void initProviders(Context context, String extend) {
        try {
            getConfigFileState();
        } catch (Exception e) {
            SpiderDebug.log("Cloud 读取本地配置状态失败：" + e);
        }
        JsonObject ext = StringUtils.isAllBlank(extend) ? new JsonObject() : Json.safeObject(extend);
        if (isQuarkInit) {
            try {
                Quark instance = new Quark();
                instance.init(context, ext.has("cookie") ? ext.get("cookie").getAsString() : "");
                quark = instance;
            } catch (Exception e) {
                quark = null;
                logInitError("quark", e);
            }
        }
        /* if (isAliInit) {
            ali = new Ali();
            ali.init(ext.has("token") ? ext.get("token").getAsString() : "");
        }*/
        if (isUCInit && isUCTokenInit) {
            try {
                UC instance = new UC();
                instance.init(context, ext.has("uccookie") ? ext.get("uccookie").getAsString() : "");
                uc = instance;
            } catch (Exception e) {
                uc = null;
                logInitError("uc", e);
            }
        }
        if (isTianYiInit) {
            try {
                TianYi instance = new TianYi();
                instance.init(context, ext.has("tianyicookie") ? ext.get("tianyicookie").getAsString() : "");
                tianYi = instance;
            } catch (Exception e) {
                tianYi = null;
                logInitError("tianyi", e);
            }
        }
        if (isYiDongYunInit) {
            try {
                YiDongYun instance = new YiDongYun();
                instance.init(context, "");
                yiDongYun = instance;
            } catch (Exception e) {
                yiDongYun = null;
                logInitError("yidongyun", e);
            }
        }
        if (isBaiDuPanInit) {
            try {
                BaiDuPan instance = new BaiDuPan();
                instance.init(context, "");
                baiDuPan = instance;
            } catch (Exception e) {
                baiDuPan = null;
                logInitError("baidupan", e);
            }
        }
        if (isPan123Init) {
            try {
                Pan123 instance = new Pan123();
                instance.init(context, "");
                pan123 = instance;
            } catch (Exception e) {
                pan123 = null;
                logInitError("pan123", e);
            }
        }


    }

    //网盘初始化失败仅记录日志，不中断其它网盘及宿主类的初始化
    private void logInitError(String name, Exception e) {
        SpiderDebug.log("Cloud " + name + " 初始化失败，已跳过：" + e);
    }

    //获取配置文件状态
    private void getConfigFileState() {


        File[] files = Path.tv().listFiles(file -> file.getName().startsWith("."));
        if (files != null) {
            for (File file : files) {
                if (file.getName().equals(".quark")) {
                    isQuarkInit = true;
                }
                if (file.getName().equals(".ali")) {
                    isAliInit = true;
                }
                if (file.getName().equals(".uc")) {
                    isUCInit = true;
                }
                if (file.getName().equals(".uctoken")) {
                    isUCTokenInit = true;
                }
                if (file.getName().equals(".tianyi")) {
                    isTianYiInit = true;
                }
                if (file.getName().equals(".yun139")) {
                    isYiDongYunInit = true;
                }
                if (file.getName().equals(".bd")) {
                    isBaiDuPanInit = true;
                }
                if (file.getName().equals(".pan123")) {
                    isPan123Init = true;
                }
            }
        }
    }

    @Override
    public String detailContent(List<String> shareUrl) throws Exception {
        SpiderDebug.log("cloud detailContent shareUrl：" + Json.toJson(shareUrl));

       /* if (shareUrl.get(0).matches(Util.patternAli)) {
            return ali.detailContent(shareUrl);
        } else */
        if (shareUrl.get(0).matches(patternQuark) && quark != null) {
            return quark.detailContent(shareUrl);
        } else if (shareUrl.get(0).matches(patternUC) && uc != null) {
            return uc.detailContent(shareUrl);
        } else if (shareUrl.get(0).contains(URL_CONTAIN) && tianYi != null) {
            return tianYi.detailContent(shareUrl);
        } else if (shareUrl.get(0).contains(YiDongYun.URL_START) && yiDongYun != null) {
            return yiDongYun.detailContent(shareUrl);
        } else if (shareUrl.get(0).contains(BaiDuPan.URL_START) && baiDuPan != null) {
            return baiDuPan.detailContent(shareUrl);
        } else if (shareUrl.get(0).matches(Pan123Api.regex) && pan123 != null) {
            SpiderDebug.log("Pan123Api shareUrl：" + Json.toJson(shareUrl));
            return pan123.detailContent(shareUrl);
        }
        return null;
    }

    @Override
    public String playerContent(String flag, String id, List<String> vipFlags) throws Exception {
        SpiderDebug.log("cloud playerContent flag：" + flag + " id：" + id);

        if (flag.contains("quark") && quark != null) {
            return quark.playerContent(flag, id, vipFlags);
        } else if (flag.contains("uc") && uc != null) {
            return uc.playerContent(flag, id, vipFlags);
        } else if (flag.contains("天意") && tianYi != null) {
            return tianYi.playerContent(flag, id, vipFlags);
        } else if (flag.contains("移动") && yiDongYun != null) {
            return yiDongYun.playerContent(flag, id, vipFlags);
        }/* else {
            return ali.playerContent(flag, id, vipFlags);
        }*/ else if (flag.contains("BD") && baiDuPan != null) {
            return baiDuPan.playerContent(flag, id, vipFlags);
        } else if (flag.contains("pan123") && pan123 != null) {
            return pan123.playerContent(flag, id, vipFlags);
        }/*else {
            return ali.playerContent(flag, id, vipFlags);
        }*/
        return null;
    }

    protected String detailContentVodPlayFrom(List<String> shareLinks) {
        ImmutablePair<List<String>, List<String>> pairs = resultMap.get(Util.MD5(Json.toJson(shareLinks)));
        if (pairs != null && pairs.left != null && !pairs.left.isEmpty()) {
            return StringUtils.join(pairs.right, "$$$");
        }

        getPlayFromAndUrl(shareLinks);
        pairs = resultMap.get(Util.MD5(Json.toJson(shareLinks)));
        if (pairs != null && pairs.left != null && !pairs.left.isEmpty()) {
            return StringUtils.join(pairs.right, "$$$");
        }
        return "";
    }

    protected String detailContentVodPlayUrl(List<String> shareLinks) throws ExecutionException, InterruptedException {

        ImmutablePair<List<String>, List<String>> pairs = resultMap.get(Util.MD5(Json.toJson(shareLinks)));
        if (pairs != null && pairs.left != null && !pairs.left.isEmpty()) {
            return StringUtils.join(pairs.left, "$$$");
        }

        getPlayFromAndUrl(shareLinks);
        pairs = resultMap.get(Util.MD5(Json.toJson(shareLinks)));
        if (pairs != null && pairs.left != null && !pairs.left.isEmpty()) {
            return StringUtils.join(pairs.left, "$$$");
        }
        return "";
    }


    //同時获取from 和url ，放入缓存，只要一个函数执行就行，避免重复执行
    private void getPlayFromAndUrl(List<String> shareLinks) {
        ExecutorService service = Executors.newFixedThreadPool(4);
        try {  //首先清空缓存，避免太多缓存
            resultMap.clear();
            List<String> urls = new ArrayList<>();
            List<String> froms = new ArrayList<>();
            Map<String, String> map = new ConcurrentHashMap<>(shareLinks.size());


            CountDownLatch latch = new CountDownLatch(shareLinks.size());
            int i = 0;
            for (String shareLink : shareLinks) {

                int finalI = ++i;
                service.submit(() -> {

                    String url = "";
                    String from = "";
                    if (shareLink.matches(Util.patternUC) && uc != null) {
                        url = uc.detailContentVodPlayUrl(List.of(shareLink));
                        from = uc.detailContentVodPlayFrom(List.of(shareLink), finalI);
                    } else if (shareLink.matches(Util.patternQuark) && quark != null) {
                        url = quark.detailContentVodPlayUrl(List.of(shareLink));
                        from = quark.detailContentVodPlayFrom(List.of(shareLink), finalI);
                    }/* else if (shareLink.matches(Util.patternAli)) {
                urls.add(ali.detailContentVodPlayUrl(List.of(shareLink)));
            } */ else if (shareLink.contains(URL_CONTAIN) && tianYi != null) {
                        url = tianYi.detailContentVodPlayUrl(List.of(shareLink));
                        from = tianYi.detailContentVodPlayFrom(List.of(shareLink), finalI);
                    } else if (shareLink.contains(YiDongYun.URL_START) && yiDongYun != null) {
                        url = yiDongYun.detailContentVodPlayUrl(List.of(shareLink));
                        from = yiDongYun.detailContentVodPlayFrom(List.of(shareLink), finalI);
                    } else if (shareLink.contains(BaiDuPan.URL_START) && baiDuPan != null) {
                        url = baiDuPan.detailContentVodPlayUrl(List.of(shareLink));
                        from = baiDuPan.detailContentVodPlayFrom(List.of(shareLink), finalI);
                    } else if (shareLink.matches(Pan123Api.regex) && pan123 != null) {
                        url = pan123.detailContentVodPlayUrl(List.of(shareLink));
                        from = pan123.detailContentVodPlayFrom(List.of(shareLink), finalI);
                    }
                    //只有连接不为空才放入进去
                    if (StringUtils.isNoneBlank(url)) {

                        map.put(url, from);
                    }
                    latch.countDown();

                });


            }

            latch.await();
            for (Map.Entry<String, String> entry : map.entrySet()) {
                String k = entry.getKey();
                String v = entry.getValue();
                urls.add(k);
                froms.add(v);
            }


            resultMap.put(Util.MD5(Json.toJson(shareLinks)), new ImmutablePair<>(urls, froms));

            SpiderDebug.log("---urls：" + Json.toJson(urls));
            SpiderDebug.log("---froms：" + Json.toJson(froms));
        } catch (Exception e) {
            SpiderDebug.log("获取异步结果出错：" + e);
        } finally {
            service.shutdown();
        }


    }
}
