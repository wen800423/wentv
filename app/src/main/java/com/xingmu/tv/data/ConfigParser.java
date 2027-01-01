package com.xingmu.tv.data;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import okhttp3.HttpUrl;

/**
 * Parses TVBox-style subscription configs. Only native MacCMS (type 0/1) sites with HTTP APIs are kept;
 * Spider/JAR/JS driven sites (csp_*, type 3) need a dedicated engine and are listed as unsupported.
 */
public final class ConfigParser {

    private ConfigParser() {
    }

    public static class SiteParseResult {
        public final List<Models.Site> sites = new ArrayList<>();
        public int total;
        public int unsupported;
    }

    public static String cleanJson(String raw) {
        if (raw == null) return "";
        String s = raw;
        if (s.length() > 0 && s.charAt(0) == '\uFEFF') s = s.substring(1);
        int start = s.indexOf('{');
        int end = s.lastIndexOf('}');
        if (start > 0 || (end >= 0 && end < s.length() - 1)) {
            if (start >= 0 && end > start) s = s.substring(start, end + 1);
        }
        return s;
    }

    public static Models.ConfigInfo parseConfig(String sourceUrl, String raw) throws JSONException {
        JSONObject root = new JSONObject(cleanJson(raw));
        Models.ConfigInfo info = new Models.ConfigInfo();
        info.sourceUrl = sourceUrl;

        JSONArray urls = root.optJSONArray("urls");
        JSONArray sites = root.optJSONArray("sites");
        if (urls != null && urls.length() > 0) {
            info.multi = true;
            Set<String> seenUrls = new HashSet<>();
            for (int i = 0; i < urls.length(); i++) {
                JSONObject o = urls.optJSONObject(i);
                String u;
                String n;
                if (o != null) {
                    u = o.optString("url", "").trim();
                    n = o.optString("name", "");
                } else {
                    u = urls.optString(i, "").trim();
                    n = "";
                }
                if (u.isEmpty()) continue;
                u = Http.resolve(sourceUrl, u);
                if (!seenUrls.add(u)) continue;
                Models.Line line = new Models.Line();
                line.url = u;
                String cleaned = cleanName(n);
                line.name = cleaned.isEmpty() ? ("线路 " + (info.lines.size() + 1)) : cleaned;
                info.lines.add(line);
            }
            if (info.lines.isEmpty()) {
                throw new JSONException("订阅配置里没有有效线路");
            }
        } else if (sites != null) {
            info.multi = false;
            Models.Line line = new Models.Line();
            line.name = "默认线路";
            line.url = sourceUrl;
            SiteParseResult result = parseSites(sites, sourceUrl);
            line.sites = result.sites;
            line.totalSites = result.total;
            line.unsupportedSites = result.unsupported;
            line.loaded = true;
            info.lines.add(line);
        } else {
            throw new JSONException("订阅配置既没有 urls 也没有 sites");
        }
        return info;
    }

    public static SiteParseResult parseSites(JSONArray sites, String baseUrl) {
        SiteParseResult result = new SiteParseResult();
        if (sites == null) return result;
        result.total = sites.length();
        Set<String> seenApis = new HashSet<>();
        for (int i = 0; i < sites.length(); i++) {
            JSONObject o = sites.optJSONObject(i);
            if (o == null) continue;
            String rawName = o.optString("name", o.optString("key", ""));
            String key = o.optString("key", rawName);
            int type = o.optInt("type", -1);
            String api = o.optString("api", "").trim();
            if (ContentFilter.isBlocked(rawName) || ContentFilter.isBlocked(key)) {
                continue;
            }
            boolean nativeType = (type == 1 || type == 0);
            boolean httpApi = api.startsWith("http://") || api.startsWith("https://");
            if (!nativeType || !httpApi || api.contains("csp_")) {
                result.unsupported++;
                continue;
            }
            String dedupe = dedupeKey(api);
            if (!seenApis.add(dedupe)) continue;

            Models.Site site = new Models.Site();
            site.key = key;
            String cleaned = cleanName(rawName);
            site.name = cleaned.isEmpty() ? cleanName(key) : cleaned;
            if (site.name.isEmpty()) site.name = "未命名片源";
            if (ContentFilter.isBlocked(site.name)) continue;
            site.api = api;
            site.ext = o.optString("ext", "");
            site.type = type;
            site.searchable = o.optInt("searchable", 1) != 0;
            result.sites.add(site);
        }
        return result;
    }

    private static String dedupeKey(String api) {
        HttpUrl url = HttpUrl.parse(api);
        if (url != null) {
            return (url.scheme() + "://" + url.host() + url.encodedPath()).toLowerCase(Locale.ROOT);
        }
        int q = api.indexOf('?');
        return (q >= 0 ? api.substring(0, q) : api).toLowerCase(Locale.ROOT);
    }

    /** Removes leading emoji/symbols and emoji embedded in third-party site names (they are tofu on Android 4.4). */
    public static String cleanName(String raw) {
        if (raw == null) return "";
        StringBuilder sb = new StringBuilder();
        boolean started = false;
        boolean lastSpace = false;
        int i = 0;
        while (i < raw.length()) {
            int cp = raw.codePointAt(i);
            i += Character.charCount(cp);
            if (cp == 0xFE0F || cp == 0x200D || cp == 0x20E3 || cp == 0xFEFF) continue;
            boolean symbol = (cp >= 0x1F000 && cp <= 0x1FAFF) || (cp >= 0x2600 && cp <= 0x27BF)
                    || (cp >= 0x2B00 && cp <= 0x2BFF) || cp == 0x2764 || cp == 0x2665 || cp == 0x2666
                    || cp == 0x2660 || cp == 0x2663;
            if (symbol) continue;
            if (!started) {
                if (!Character.isLetterOrDigit(cp)) continue;
                started = true;
            }
            if (Character.isWhitespace(cp) || cp == 0x00A0) {
                if (!lastSpace && sb.length() > 0) {
                    sb.append(' ');
                    lastSpace = true;
                }
            } else if (!Character.isISOControl(cp)) {
                sb.appendCodePoint(cp);
                lastSpace = false;
            }
        }
        String out = sb.toString().trim();
        return out;
    }
}
