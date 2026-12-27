package com.github.catvod.spider;

import android.content.Context;
import android.util.Base64;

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

import org.apache.commons.lang3.StringUtils;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.select.Elements;

import java.net.URLEncoder;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 看片狂人 https://kpkuang.fun/
 * 站点为 MacCMS 模板，列表/详情均为服务端渲染 HTML；
 * 播放页 ?embed=1 返回 al-playback-config JSON（hls 线路带 m3u8，解析线路带 frameUrl）；
 * 搜索走站点自带的 kpdata/esearch 接口（base64 JSON）。
 */
public class Kpkuang extends Spider {

    private static final String SITE = "https://kpkuang.fun/";
    private static final String KP_DATA = "https://kpdata.flixfiend.top";

    @Override
    public void init(Context context, String extend) throws Exception {
        super.init(context);
    }

    private Map<String, String> header() {
        Map<String, String> header = new HashMap<>();
        header.put("User-Agent", Util.CHROME);
        header.put("Referer", SITE);
        header.put("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8");
        header.put("Accept-Language", "zh-CN,zh;q=0.9");
        return header;
    }

    private String absUrl(String url) {
        if (StringUtils.isBlank(url)) return "";
        if (url.startsWith("http")) return url;
        if (url.startsWith("//")) return "https:" + url;
        return SITE + (url.startsWith("/") ? url.substring(1) : url);
    }

    @Override
    public String homeContent(boolean filter) throws Exception {
        List<Class> classes = new ArrayList<>();
        classes.add(new Class("1", "电影"));
        classes.add(new Class("2", "连续剧"));
        classes.add(new Class("3", "综艺"));
        classes.add(new Class("4", "动漫"));
        classes.add(new Class("37", "短剧"));
        List<Vod> list = new ArrayList<>();
        try {
            Document doc = Jsoup.parse(OkHttp.string(SITE, header()));
            list = parseCards(doc);
        } catch (Throwable e) {
            SpiderDebug.log("Kpkuang homeContent 失败：" + e);
        }
        return Result.string(classes, list);
    }

    private String cardVid(Element e) {
        try {
            Element a = e.selectFirst("a.al-card-title");
            if (a == null) a = e.selectFirst("a[href*=/voddetail/]");
            if (a == null) return "";
            String href = a.attr("href");
            if (!href.contains("/voddetail/")) return "";
            return href.replaceAll(".*/voddetail/", "").replaceAll("\\.html.*", "");
        } catch (Throwable ex) {
            return "";
        }
    }

    private Vod parseCard(Element e) {
        try {
            Element a = e.selectFirst("a.al-card-title");
            if (a == null) a = e.selectFirst("a[href*=/voddetail/]");
            if (a == null) return null;
            String href = a.attr("href");
            if (!href.contains("/voddetail/")) return null;
            String vid = href.replaceAll(".*/voddetail/", "").replaceAll("\\.html.*", "");
            String name = a.attr("title");
            if (StringUtils.isBlank(name)) {
                Element p = a.selectFirst("p");
                name = p != null ? p.text() : a.text();
            }
            String pic = "";
            Element img = e.selectFirst("img.al-poster");
            if (img == null) img = e.selectFirst("img");
            if (img != null) {
                pic = absUrl(img.attr("src"));
                if (StringUtils.isBlank(pic) || pic.contains("poster-placeholder")) pic = absUrl(img.attr("data-src"));
            }
            String remark = "";
            Element r = e.selectFirst(".al-remarks");
            if (r != null) remark = r.text().trim();
            return new Vod(vid, name, pic, remark);
        } catch (Throwable ex) {
            return null;
        }
    }

    @Override
    public String categoryContent(String tid, String pg, boolean filter, HashMap<String, String> extend) throws Exception {
        int page = 1;
        try {
            page = Integer.parseInt(pg);
        } catch (Throwable ignored) {
        }
        List<Vod> list = new ArrayList<>();
        int pageCount = 1;
        try {
            // 优先尝试站点分类列表页（若当前网络可通过 Cloudflare 校验，支持真实分页）
            String listUrl = SITE + "vodshow/" + tid + ".html" + (page > 1 ? "?page=" + page : "");
            Document doc = Jsoup.parse(OkHttp.string(listUrl, header()));
            list = parseCards(doc);
            if (!list.isEmpty()) {
                int limit = 20;
                Element next = doc.selectFirst("a[href*='page=" + (page + 1) + "']");
                pageCount = next != null || list.size() >= limit ? page + 1 : page;
                return Result.get().vod(list).page(page, pageCount, list.size(), list.size()).string();
            }
            // 回退：/vodshow 被 Cloudflare 拦截时，使用可访问的 /vodtype/{tid}/ 聚合列表
            if (page == 1) {
                Document typeDoc = Jsoup.parse(OkHttp.string(SITE + "vodtype/" + tid + "/", header()));
                list = parseCards(typeDoc);
                return Result.get().vod(list).page(1, 1, list.size(), list.size()).string();
            }
        } catch (Throwable e) {
            SpiderDebug.log("Kpkuang categoryContent 失败：" + e);
        }
        return Result.get().vod(list).page(page, pageCount, list.size(), list.size()).string();
    }

    private List<Vod> parseCards(Document doc) {
        Map<String, Vod> map = new LinkedHashMap<>();
        for (Element e : doc.select("article.anime-blog.al-card")) {
            String vid = cardVid(e);
            if (StringUtils.isBlank(vid) || map.containsKey(vid)) continue;
            Vod vod = parseCard(e);
            if (vod != null) map.put(vid, vod);
        }
        return new ArrayList<>(map.values());
    }

    @Override
    public String detailContent(List<String> ids) throws Exception {
        Vod vod = new Vod();
        String id = ids.get(0);
        try {
            String vid = id.replaceAll(".*/voddetail/", "").replaceAll("\\.html.*", "");
            String url = id.startsWith("http") ? id : SITE + "voddetail/" + vid + ".html";
            Document doc = Jsoup.parse(OkHttp.string(url, header()));

            vod.setVodId(vid);
            Element title = doc.selectFirst("#al-video-title");
            vod.setVodName(title != null ? title.text().trim() : "");

            Element poster = doc.selectFirst(".al-detail-poster img");
            vod.setVodPic(poster != null ? absUrl(poster.attr("src")) : "");

            Element plot = doc.selectFirst(".al-hero-plot");
            vod.setVodContent(plot != null ? plot.text().trim() : "");

            Elements factDivs = doc.select(".al-detail-facts > div");
            if (factDivs.size() > 0) {
                Elements spans = factDivs.get(0).select("span");
                if (spans.size() > 0) vod.setVodYear(spans.get(0).text().trim());
                if (spans.size() > 1) vod.setVodArea(spans.get(1).text().trim());
                if (spans.size() > 2) vod.setTypeName(spans.get(2).text().trim());
            }
            if (factDivs.size() > 1) {
                Elements spans = factDivs.get(1).select("span");
                if (!spans.isEmpty()) vod.setVodRemarks(spans.get(spans.size() - 1).text().trim());
            }

            vod.setVodActor(parseCast(doc, "主演", "section.al-cast-actors"));
            vod.setVodDirector(parseCast(doc, "导演", null));

            // 播放线路与剧集
            List<String> froms = new ArrayList<>();
            List<String> urls = new ArrayList<>();
            for (Element line : doc.select(".al-episode-line")) {
                Elements eps = line.select("a.al-episode");
                if (eps.isEmpty()) continue;
                String label = line.attr("data-label");
                if (StringUtils.isBlank(label)) {
                    Element h3 = line.selectFirst("h3");
                    label = h3 != null ? h3.text().trim() : line.attr("data-line-key");
                }
                if (StringUtils.isBlank(label)) label = "线路" + (froms.size() + 1);
                List<String> items = new ArrayList<>();
                for (Element ep : eps) {
                    String href = ep.attr("href");
                    if (StringUtils.isBlank(href)) continue;
                    Element span = ep.selectFirst("span");
                    String epName = span != null ? span.text().trim() : ep.text().trim();
                    if (StringUtils.isBlank(epName)) epName = "正片";
                    items.add(epName + "$" + href);
                }
                if (!items.isEmpty()) {
                    froms.add(label);
                    urls.add(StringUtils.join(items, "#"));
                }
            }
            vod.setVodPlayFrom(StringUtils.join(froms, "$$$"));
            vod.setVodPlayUrl(StringUtils.join(urls, "$$$"));
        } catch (Throwable e) {
            SpiderDebug.log("Kpkuang detailContent 失败：" + e);
        }
        return Result.string(vod);
    }

    private String parseCast(Document doc, String title, String selector) {
        try {
            List<String> names = new ArrayList<>();
            List<Element> sections = new ArrayList<>();
            if (selector != null) {
                sections.addAll(doc.select(selector));
            } else {
                sections.addAll(doc.select("section.al-cast-crew"));
            }
            for (Element section : sections) {
                Element h3 = section.selectFirst("h3");
                if (h3 != null && selector == null && !h3.text().contains(title)) continue;
                for (Element name : section.select(".al-cast-name")) {
                    String v = name.attr("title");
                    if (StringUtils.isBlank(v)) v = name.text();
                    v = v.trim();
                    int sp = v.indexOf(' ');
                    if (sp > 0) v = v.substring(0, sp);
                    if (StringUtils.isNotBlank(v) && !names.contains(v)) names.add(v);
                }
            }
            return StringUtils.join(names, ",");
        } catch (Throwable e) {
            return "";
        }
    }

    @Override
    public String searchContent(String key, boolean quick) throws Exception {
        return searchContent(key, quick, "1");
    }

    @Override
    public String searchContent(String key, boolean quick, String pg) throws Exception {
        List<Vod> list = new ArrayList<>();
        try {
            String url = KP_DATA + "/esearch/index?kw=" + URLEncoder.encode(key, "UTF-8")
                    + "&callback=cb&ts=" + System.currentTimeMillis();
            String raw = OkHttp.string(url, header());
            if (StringUtils.isNotBlank(raw)) {
                int l = raw.indexOf('(');
                int r = raw.lastIndexOf(')');
                if (l >= 0 && r > l) {
                    JsonObject obj = Json.safeObject(raw.substring(l + 1, r));
                    JsonElement jsEl = obj.get("js");
                    if (jsEl != null && !jsEl.isJsonNull()) {
                        String base64 = jsEl.getAsString();
                        String json = new String(Base64.decode(base64, Base64.DEFAULT), Charset.forName("UTF-8"));
                        JsonElement arrEl = Json.parse(json);
                        if (arrEl != null && arrEl.isJsonArray()) {
                            JsonArray arr = arrEl.getAsJsonArray();
                            for (JsonElement el : arr) {
                                if (!el.isJsonObject()) continue;
                                JsonObject item = el.getAsJsonObject();
                                String id = optString(item, "id");
                                if (StringUtils.isBlank(id)) continue;
                                JsonObject data = item.has("data") && item.get("data").isJsonObject()
                                        ? item.getAsJsonObject("data") : new JsonObject();
                                String name = optString(data, "vod_name");
                                String pic = optString(data, "vod_pic");
                                if (StringUtils.isBlank(pic)) pic = optString(data, "vod_douban_cover");
                                if (StringUtils.isBlank(pic)) pic = optString(data, "vod_imdb_poster");
                                String remark = optString(data, "vod_update");
                                if (StringUtils.isBlank(remark)) remark = optString(data, "vod_remarks");
                                if (StringUtils.isBlank(remark)) remark = optString(data, "vod_year");
                                list.add(new Vod(id, name, absUrl(pic), remark));
                            }
                        }
                    }
                }
            }
        } catch (Throwable e) {
            SpiderDebug.log("Kpkuang searchContent 失败：" + e);
        }
        return Result.string(list);
    }

    private String optString(JsonObject obj, String key) {
        try {
            if (obj == null || !obj.has(key)) return "";
            JsonElement el = obj.get(key);
            if (el == null || el.isJsonNull() || !el.isJsonPrimitive()) return "";
            return el.getAsString();
        } catch (Throwable e) {
            return "";
        }
    }

    @Override
    public String playerContent(String flag, String id, List<String> vipFlags) throws Exception {
        try {
            String path = id.startsWith("http") ? id : (id.startsWith("/") ? SITE + id.substring(1) : SITE + id);
            String embed = path + (path.contains("?") ? "&embed=1" : "?embed=1");
            String html = OkHttp.string(embed, header());
            Document doc = Jsoup.parse(html);
            Element script = doc.selectFirst("script#al-playback-config");
            if (script != null) {
                JsonObject cfg = Json.safeObject(script.html());
                String url = optString(cfg, "url");
                String frame = optString(cfg, "frameUrl");
                if (StringUtils.isNotBlank(url)) {
                    return Result.get().url(url).header(header()).string();
                }
                if (StringUtils.isNotBlank(frame)) {
                    // 第三方解析页（如 jx.lxyy.club/index.php?url=...），交给客户端解析/播放
                    return Result.get().parse().jx().url(frame).string();
                }
            }
            // 兜底：部分线路没有内联配置，尝试播放页 iframe
            Element iframe = doc.selectFirst("iframe.al-player-iframe");
            if (iframe != null && StringUtils.isNotBlank(iframe.attr("src"))) {
                return Result.get().parse().jx().url(absUrl(iframe.attr("src"))).string();
            }
            return Result.error("未找到播放地址");
        } catch (Throwable e) {
            SpiderDebug.log("Kpkuang playerContent 失败：" + e);
            return Result.error("播放失败：" + e.getMessage());
        }
    }
}
