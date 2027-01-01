package com.xingmu.tv.data;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import okhttp3.HttpUrl;

/**
 * MacCMS (苹果CMS) JSON API client: list / category / detail / search.
 * Only direct media URLs (m3u8, mp4, flv, ...) are exposed as playable;
 * share pages and parse-protected links are deliberately not scraped.
 */
public final class CmsClient {

    private static final Pattern DIRECT_MEDIA = Pattern.compile(
            "(?i)\\.(m3u8|mp4|flv|mkv|webm|ts|mov|m4v|mp3|m4a)(?:[?#].*)?$");
    private static final Pattern NUM_ENTITY = Pattern.compile("&#(\\d+);");
    private static final Pattern MULTI_BLANK = Pattern.compile("\\n{3,}");

    private CmsClient() {
    }

    public static class ListResponse {
        public final List<Models.Video> items = new ArrayList<>();
        public final List<Models.Category> categories = new ArrayList<>();
        public int page = 1;
        public int pageCount = 0;
        public boolean hasMore = false;
    }

    public static boolean isDirectPlayable(String url) {
        if (url == null) return false;
        String u = url.trim();
        if (!u.startsWith("http://") && !u.startsWith("https://")) return false;
        return DIRECT_MEDIA.matcher(u).find();
    }

    /** Builds a MacCMS request URL, replacing any ac/pg/wd/t/ids query params already present in the configured API. */
    public static String buildUrl(String api, String... kv) {
        if (api == null) return null;
        HttpUrl base = HttpUrl.parse(api.trim());
        if (base == null) return null;
        HttpUrl.Builder b = base.newBuilder();
        for (int i = 0; i + 1 < kv.length; i += 2) {
            String key = kv[i];
            String value = kv[i + 1];
            b.removeAllQueryParameters(key);
            if (value != null && !value.isEmpty()) b.addQueryParameter(key, value);
        }
        return b.build().toString();
    }

    private static String url(String api, String ac, Integer pg, String t, String wd, String ids) {
        List<String> kv = new ArrayList<>();
        kv.add("ac");
        kv.add(ac);
        if (pg != null) {
            kv.add("pg");
            kv.add(String.valueOf(pg));
        }
        if (t != null && !t.isEmpty()) {
            kv.add("t");
            kv.add(t);
        }
        if (wd != null && !wd.isEmpty()) {
            kv.add("wd");
            kv.add(wd);
        }
        if (ids != null && !ids.isEmpty()) {
            kv.add("ids");
            kv.add(ids);
        }
        return buildUrl(api, kv.toArray(new String[0]));
    }

    private static ListResponse request(Models.Site site, String ac, Integer pg, String t, String wd,
                                        String ids, int readTimeoutSec) throws IOException {
        String u = url(site.api, ac, pg, t, wd, ids);
        if (u == null) throw new IOException("片源接口地址无效");
        String raw = Http.get(u, readTimeoutSec);
        try {
            return parseList(raw, site, pg == null ? 1 : pg);
        } catch (JSONException e) {
            throw new IOException("片源返回的数据不是标准 JSON，可能已失效", e);
        }
    }

    public static ListResponse parseList(String raw, Models.Site site, int requestedPage) throws JSONException {
        JSONObject root = new JSONObject(ConfigParser.cleanJson(raw));
        JSONArray list = root.optJSONArray("list");
        if (list == null) {
            String msg = root.optString("msg", "");
            throw new JSONException(msg.isEmpty() ? "缺少 list 字段" : msg);
        }
        ListResponse out = new ListResponse();
        for (int i = 0; i < list.length(); i++) {
            JSONObject o = list.optJSONObject(i);
            if (o == null) continue;
            Models.Video v = parseVideo(o, site);
            if (v == null || ContentFilter.isVideoBlocked(v)) continue;
            out.items.add(v);
        }
        JSONArray classes = root.optJSONArray("class");
        if (classes != null) {
            for (int i = 0; i < classes.length(); i++) {
                JSONObject c = classes.optJSONObject(i);
                if (c == null) continue;
                String id = c.optString("type_id", "").trim();
                String name = c.optString("type_name", "").trim();
                String pid = c.optString("type_pid", "0").trim();
                if (id.isEmpty() || name.isEmpty()) continue;
                Models.Category cat = new Models.Category(id, name, pid.isEmpty() ? "0" : pid);
                if (!ContentFilter.isCategoryBlocked(cat)) out.categories.add(cat);
            }
        }
        out.page = root.optInt("page", requestedPage);
        out.pageCount = root.optInt("pagecount", 0);
        int limit = root.optInt("limit", 20);
        if (out.pageCount > 0) {
            out.hasMore = out.page < out.pageCount && !out.items.isEmpty();
        } else {
            out.hasMore = list.length() >= Math.max(1, limit) && !out.items.isEmpty();
        }
        return out;
    }

    public static Models.Video parseVideo(JSONObject o, Models.Site site) {
        if (o == null) return null;
        String name = o.optString("vod_name", "").trim();
        if (name.isEmpty()) return null;
        Models.Video v = new Models.Video();
        v.id = o.optString("vod_id", "").trim();
        v.name = name;
        v.pic = Http.normalizeImage(o.optString("vod_pic", ""), site == null ? null : site.api);
        v.remarks = o.optString("vod_remarks", "").trim();
        v.typeName = o.optString("type_name", "").trim();
        v.year = o.optString("vod_year", "").trim();
        v.area = o.optString("vod_area", "").trim();
        v.lang = o.optString("vod_lang", "").trim();
        v.actor = cleanHtml(o.optString("vod_actor", ""));
        v.director = cleanHtml(o.optString("vod_director", ""));
        String content = cleanHtml(o.optString("vod_content", ""));
        if (content.length() > 1200) content = content.substring(0, 1200) + "…";
        v.content = content;
        v.score = o.optString("vod_score", "").trim();
        v.time = o.optString("vod_time", "").trim();
        v.playFrom = o.optString("vod_play_from", "");
        v.playUrl = o.optString("vod_play_url", "");
        if (site != null) {
            v.siteKey = site.key;
            v.siteName = site.name;
            v.siteApi = site.api;
        }
        return v;
    }

    public static String cleanHtml(String html) {
        if (html == null) return "";
        String s = html;
        s = s.replaceAll("(?is)<script[^>]*>.*?</script>", "");
        s = s.replaceAll("(?is)<style[^>]*>.*?</style>", "");
        s = s.replaceAll("(?i)<br\\s*/?>", "\n");
        s = s.replaceAll("(?i)</p\\s*>", "\n");
        s = s.replaceAll("(?s)<[^>]+>", "");
        s = s.replace("&nbsp;", " ").replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
                .replace("&quot;", "\"").replace("&#39;", "'").replace("&apos;", "'")
                .replace("&ldquo;", "“").replace("&rdquo;", "”").replace("&hellip;", "…")
                .replace("&mdash;", "—").replace("&ndash;", "–").replace("&middot;", "·");
        Matcher m = NUM_ENTITY.matcher(s);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            try {
                int cp = Integer.parseInt(m.group(1));
                m.appendReplacement(sb, Matcher.quoteReplacement(new String(Character.toChars(cp))));
            } catch (Exception e) {
                m.appendReplacement(sb, "");
            }
        }
        m.appendTail(sb);
        s = sb.toString().replace('\u00A0', ' ');
        s = MULTI_BLANK.matcher(s).replaceAll("\n\n");
        return s.trim();
    }

    /** Fetches detail and picks only play groups that contain at least one direct media URL. */
    public static Models.DetailData fetchDetail(Models.Site site, String vodId) throws IOException {
        ListResponse response = request(site, "detail", null, null, null, vodId, 14);
        if (response.items.isEmpty()) throw new IOException("没有找到这部影片的详情");
        Models.Video v = response.items.get(0);
        Models.DetailData data = new Models.DetailData();
        data.video = v;
        data.groups = parsePlayGroups(v);
        return data;
    }

    public static List<Models.PlayGroup> parsePlayGroups(Models.Video v) {
        List<Models.PlayGroup> groups = new ArrayList<>();
        if (v == null || v.playUrl == null || v.playUrl.trim().isEmpty()) return groups;
        String[] rawGroups = v.playUrl.split("\\$\\$\\$", -1);
        String[] froms = v.playFrom == null ? new String[0] : v.playFrom.split("\\$\\$\\$", -1);
        for (int gi = 0; gi < rawGroups.length; gi++) {
            String raw = rawGroups[gi];
            if (raw == null || raw.trim().isEmpty()) continue;
            Models.PlayGroup group = new Models.PlayGroup();
            String from = gi < froms.length ? froms[gi] : "";
            String groupName = ConfigParser.cleanName(from == null ? "" : from.replace('_', ' '));
            group.name = groupName.isEmpty() ? ("线路 " + (gi + 1)) : groupName;
            String[] entries = raw.split("#");
            int counter = 0;
            for (String entry : entries) {
                String item = entry == null ? "" : entry.trim();
                if (item.isEmpty()) continue;
                String epName;
                String epUrl;
                int idx = item.indexOf('$');
                if (idx > 0 && idx < item.length() - 1) {
                    epName = item.substring(0, idx).trim();
                    epUrl = item.substring(idx + 1).trim();
                } else if (item.startsWith("http://") || item.startsWith("https://")) {
                    epName = "正片";
                    epUrl = item;
                } else {
                    continue;
                }
                counter++;
                if (epName.isEmpty()) epName = "第" + counter + "集";
                if (!epUrl.startsWith("http://") && !epUrl.startsWith("https://")) continue;
                Models.Episode ep = new Models.Episode(epName, epUrl);
                ep.direct = isDirectPlayable(epUrl);
                group.episodes.add(ep);
            }
            if (group.playableCount() > 0) groups.add(group);
        }
        Collections.sort(groups, new Comparator<Models.PlayGroup>() {
            @Override
            public int compare(Models.PlayGroup a, Models.PlayGroup b) {
                return Integer.compare(b.playableCount(), a.playableCount());
            }
        });
        return groups;
    }

    // ---------------------------------------------------------------------------------------------
    // Home / library / search
    // ---------------------------------------------------------------------------------------------

    public static Models.HomeData fetchHome(Models.Site site, String switchedFrom) throws IOException {
        ListResponse first = request(site, "list", 1, null, null, null, 12);
        if (first.items.isEmpty()) {
            throw new IOException("该片源暂时没有返回内容");
        }

        Models.HomeData data = new Models.HomeData();
        data.site = site;
        data.switchedFrom = switchedFrom;
        data.latest = new ArrayList<>(first.items);
        if (data.latest.size() > 16) data.latest = new ArrayList<>(data.latest.subList(0, 16));
        data.categories = libraryCategories(first.categories);

        List<Models.Category> picks = homeCategories(first.categories);
        List<Models.HomeRow> fetchedRows = fetchCategoryRows(site, picks);

        Models.HomeRow latestRow = new Models.HomeRow();
        latestRow.title = "最新上线";
        latestRow.categoryId = null;
        int latestLimit = Math.min(14, data.latest.size());
        latestRow.items = new ArrayList<>(data.latest.subList(0, latestLimit));
        if (!latestRow.items.isEmpty()) data.rows.add(latestRow);
        for (Models.HomeRow row : fetchedRows) {
            if (row != null && !row.items.isEmpty()) data.rows.add(row);
        }

        Models.Video hero = null;
        for (Models.Video v : data.latest) {
            if (v.hasPic()) {
                hero = v;
                break;
            }
        }
        if (hero == null) hero = data.latest.get(0);
        data.hero = hero;

        // One lightweight detail request to enrich the hero synopsis; failure is non-fatal.
        if (hero.content == null || hero.content.isEmpty()) {
            try {
                String briefUrl = url(site.api, "detail", null, null, null, hero.id);
                if (briefUrl != null) {
                    ListResponse brief = parseList(Http.get(briefUrl, 5), site, 1);
                    if (!brief.items.isEmpty()) {
                        Models.Video full = brief.items.get(0);
                        if (full.content != null && !full.content.isEmpty()) hero.content = full.content;
                        if (hero.actor.isEmpty()) hero.actor = full.actor;
                        if (hero.director.isEmpty()) hero.director = full.director;
                        if (hero.pic.isEmpty()) hero.pic = full.pic;
                    }
                }
            } catch (Exception ignored) {
            }
        }
        return data;
    }

    public static List<Models.Category> libraryCategories(List<Models.Category> all) {
        List<Models.Category> out = new ArrayList<>();
        if (all == null) return out;
        for (Models.Category c : all) {
            if (ContentFilter.isCategoryBlocked(c)) continue;
            if (ContentFilter.isUtilityCategory(c.name)) continue;
            boolean top = c.pid == null || c.pid.isEmpty() || "0".equals(c.pid);
            if (top) out.add(c);
        }
        if (out.isEmpty()) {
            for (Models.Category c : all) {
                if (!ContentFilter.isCategoryBlocked(c) && !ContentFilter.isUtilityCategory(c.name)) out.add(c);
            }
        }
        return out;
    }

    private static List<Models.Category> homeCategories(List<Models.Category> all) {
        List<Models.Category> top = libraryCategories(all);
        List<Models.Category> picks = new ArrayList<>();
        Set<String> used = new HashSet<>();
        String[] preferred = {"电影", "连续剧", "电视剧", "综艺", "动漫", "短剧"};
        for (String key : preferred) {
            if (picks.size() >= 4) break;
            for (Models.Category c : top) {
                if (used.contains(c.id)) continue;
                if (c.name.contains(key)) {
                    picks.add(c);
                    used.add(c.id);
                    break;
                }
            }
        }
        for (Models.Category c : top) {
            if (picks.size() >= 4) break;
            if (!used.contains(c.id)) {
                picks.add(c);
                used.add(c.id);
            }
        }
        return picks;
    }

    private static List<Models.HomeRow> fetchCategoryRows(final Models.Site site, List<Models.Category> picks) {
        List<Models.HomeRow> rows = new ArrayList<>();
        if (picks.isEmpty()) return rows;
        ExecutorService pool = Executors.newFixedThreadPool(Math.min(4, picks.size()));
        List<Future<Models.HomeRow>> futures = new ArrayList<>();
        try {
            for (final Models.Category c : picks) {
                futures.add(pool.submit(new Callable<Models.HomeRow>() {
                    @Override
                    public Models.HomeRow call() throws Exception {
                        ListResponse r = request(site, "videolist", 1, c.id, null, null, 10);
                        if (r.items.isEmpty()) return null;
                        Models.HomeRow row = new Models.HomeRow();
                        row.title = c.name;
                        row.categoryId = c.id;
                        row.items = new ArrayList<>(r.items.subList(0, Math.min(14, r.items.size())));
                        return row;
                    }
                }));
            }
            for (Future<Models.HomeRow> f : futures) {
                try {
                    Models.HomeRow row = f.get(14, TimeUnit.SECONDS);
                    if (row != null) rows.add(row);
                } catch (Exception ignored) {
                }
            }
        } finally {
            pool.shutdownNow();
        }
        return rows;
    }

    public static Models.PageData fetchLibrary(Models.Site site, String typeId, int page) throws IOException {
        ListResponse r = request(site, "videolist", page, typeId, null, null, 12);
        Models.PageData data = new Models.PageData();
        data.items = r.items;
        data.page = r.page;
        data.pageCount = r.pageCount;
        data.hasMore = r.hasMore;
        return data;
    }

    public static List<Models.Video> searchOne(Models.Site site, String keyword) throws IOException {
        ListResponse r = request(site, "videolist", 1, null, keyword, null, 10);
        if (r.items.size() > 24) return new ArrayList<>(r.items.subList(0, 24));
        return r.items;
    }

    public static List<Models.Category> fetchCategories(Models.Site site) throws IOException {
        ListResponse r = request(site, "list", 1, null, null, null, 10);
        return libraryCategories(r.categories);
    }
}
