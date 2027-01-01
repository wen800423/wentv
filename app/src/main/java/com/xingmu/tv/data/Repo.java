package com.xingmu.tv.data;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.Charset;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletionService;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorCompletionService;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Single source of truth for source selection, content loading and local user data.
 * All network work runs on background executors; callbacks are delivered on the main thread.
 */
public class Repo {

    public static final String DEFAULT_CONFIG_URL =
            "https://gh-proxy.com/https://raw.githubusercontent.com/noimank/tvbox/main/tvboxmuti.json";

    public interface Cb<T> {
        void ok(T data);

        void fail(String message);
    }

    public interface SearchListener {
        void onPartial(List<Models.SearchHit> hits, int done, int total);

        void onFinished(List<Models.SearchHit> hits, int total, int failed);
    }

    private static final String PREFS = "xingmu_prefs";
    private static final String KEY_CONFIG_URL = "config_url";
    private static final String KEY_LINE_URL = "sel_line_url";
    private static final String KEY_LINE_NAME = "sel_line_name";
    private static final String KEY_SITE_API = "sel_site_api";
    private static final String KEY_SITE_KEY = "sel_site_key";
    private static final String KEY_SITE_NAME = "sel_site_name";
    private static final String KEY_HISTORY = "search_history";
    private static final String KEY_HOT = "hot_keywords";
    private static final String KEY_FAVORITES = "favorites";
    private static final String KEY_RECENT = "recent";
    private static final Charset UTF8 = Charset.forName("UTF-8");
    private static final Pattern CJK = Pattern.compile("[\\u4e00-\\u9fa5]");
    private static final int MAX_SEARCH_SITES = 8;
    private static final int MAX_RECENT = 12;
    private static final int MAX_HISTORY = 8;

    private final Context app;
    private final SharedPreferences prefs;
    private final ExecutorService io = Executors.newFixedThreadPool(5);
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Object readyLock = new Object();
    private final Object configLock = new Object();
    private final ConcurrentHashMap<String, Models.Line> lineCache = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, List<Models.Category>> categoryCache = new ConcurrentHashMap<>();
    /** Site API -> timestamp until which the site is considered unhealthy (in memory only). */
    private final ConcurrentHashMap<String, Long> failedUntil = new ConcurrentHashMap<>();
    private static final long FAIL_COOLDOWN_MS = 8 * 60 * 1000L;
    private static final int MAX_HOME_CANDIDATES = 8;

    private volatile Models.ConfigInfo configInfo;
    private volatile Models.Line currentLine;
    private volatile Models.Site currentSite;
    private volatile Models.HomeData lastHome;

    public Repo(Context context) {
        this.app = context.getApplicationContext();
        this.prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        if (!prefs.contains(KEY_CONFIG_URL)) {
            prefs.edit().putString(KEY_CONFIG_URL, DEFAULT_CONFIG_URL).apply();
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Callback helpers
    // ---------------------------------------------------------------------------------------------

    private <T> void postOk(final Cb<T> cb, final T data) {
        if (cb == null) return;
        main.post(new Runnable() {
            @Override
            public void run() {
                try {
                    cb.ok(data);
                } catch (Exception ignored) {
                }
            }
        });
    }

    private <T> void postFail(final Cb<T> cb, final String message) {
        if (cb == null) return;
        main.post(new Runnable() {
            @Override
            public void run() {
                try {
                    cb.fail(message);
                } catch (Exception ignored) {
                }
            }
        });
    }

    public static String friendlyMessage(Throwable t) {
        if (t == null) return "加载失败，请稍后重试";
        String m = t.getMessage();
        if (m != null && !m.trim().isEmpty() && CJK.matcher(m).find()) {
            return m.length() > 90 ? m.substring(0, 90) + "…" : m;
        }
        return "加载失败，请检查网络或稍后重试";
    }

    // ---------------------------------------------------------------------------------------------
    // Accessors
    // ---------------------------------------------------------------------------------------------

    public Models.ConfigInfo getConfigInfo() {
        return configInfo;
    }

    public Models.Line getCurrentLine() {
        return currentLine;
    }

    public Models.Site getCurrentSite() {
        return currentSite;
    }

    public Models.HomeData getLastHome() {
        return lastHome;
    }

    public String getConfigUrl() {
        String u = prefs.getString(KEY_CONFIG_URL, DEFAULT_CONFIG_URL);
        return u == null || u.trim().isEmpty() ? DEFAULT_CONFIG_URL : u.trim();
    }

    // ---------------------------------------------------------------------------------------------
    // Config + selection
    // ---------------------------------------------------------------------------------------------

    public void ensureReady(final boolean reloadConfig, final Cb<Models.Selection> cb) {
        io.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    Models.Selection sel;
                    synchronized (readyLock) {
                        sel = ensureReadyBlocking(reloadConfig);
                    }
                    postOk(cb, sel);
                } catch (Exception e) {
                    postFail(cb, friendlyMessage(e));
                }
            }
        });
    }

    private Models.Selection ensureReadyBlocking(boolean reloadConfig) throws IOException {
        Models.ConfigInfo cfg = loadConfigBlocking(reloadConfig);
        String savedLineUrl = prefs.getString(KEY_LINE_URL, null);
        String savedSiteApi = prefs.getString(KEY_SITE_API, null);

        if (savedLineUrl != null && savedSiteApi != null) {
            Models.Line raw = findLine(cfg, savedLineUrl);
            if (raw != null) {
                try {
                    Models.Line loaded = loadLineBlocking(raw, false);
                    Models.Site site = findSiteByApi(loaded, savedSiteApi);
                    if (site != null) {
                        setSelection(cfg, loaded, site);
                        return selection(cfg, loaded, site);
                    }
                } catch (Exception ignored) {
                }
            }
        }

        for (Models.Line raw : cfg.lines) {
            try {
                Models.Line loaded = loadLineBlocking(raw, reloadConfig);
                Models.Site site = pickBestSite(loaded);
                if (site != null) {
                    setSelection(cfg, loaded, site);
                    return selection(cfg, loaded, site);
                }
            } catch (Exception ignored) {
            }
        }
        throw new IOException("没有探测到可用片源，请检查网络后重试，或在“线路”页切换其他线路");
    }

    private Models.Selection selection(Models.ConfigInfo cfg, Models.Line line, Models.Site site) {
        Models.Selection s = new Models.Selection();
        s.config = cfg;
        s.line = line;
        s.site = site;
        return s;
    }

    private Models.Site pickBestSite(Models.Line line) {
        if (line == null || line.sites == null) return null;
        for (Models.Site s : line.sites) {
            if (s.searchable) return s;
        }
        return line.sites.isEmpty() ? null : line.sites.get(0);
    }

    private Models.Line findLine(Models.ConfigInfo cfg, String url) {
        if (cfg == null || url == null) return null;
        for (Models.Line l : cfg.lines) {
            if (url.equals(l.url)) return l;
        }
        return null;
    }

    private Models.Site findSiteByApi(Models.Line line, String api) {
        if (line == null || line.sites == null || api == null) return null;
        for (Models.Site s : line.sites) {
            if (api.equals(s.api)) return s;
        }
        return null;
    }

    private void setSelection(Models.ConfigInfo cfg, Models.Line line, Models.Site site) {
        this.configInfo = cfg;
        this.currentLine = line;
        this.currentSite = site;
        prefs.edit()
                .putString(KEY_LINE_URL, line.url)
                .putString(KEY_LINE_NAME, line.name)
                .putString(KEY_SITE_API, site.api)
                .putString(KEY_SITE_KEY, site.key == null ? "" : site.key)
                .putString(KEY_SITE_NAME, site.name)
                .apply();
    }

    /** Switch to a site from the already loaded line. */
    public void selectSite(Models.Line line, Models.Site site) {
        if (line == null || site == null) return;
        Models.ConfigInfo cfg = configInfo;
        if (cfg == null) {
            cfg = new Models.ConfigInfo();
            cfg.sourceUrl = getConfigUrl();
            cfg.lines = new ArrayList<>();
            cfg.multi = true;
        }
        setSelection(cfg, line, site);
        lastHome = null;
    }

    private Models.ConfigInfo loadConfigBlocking(boolean force) throws IOException {
        final String selectedUrl = getConfigUrl();
        Models.ConfigInfo cachedInfo = configInfo;
        if (!force && cachedInfo != null && selectedUrl.equals(cachedInfo.sourceUrl)) {
            return cachedInfo;
        }
        synchronized (configLock) {
            cachedInfo = configInfo;
            if (!force && cachedInfo != null && selectedUrl.equals(cachedInfo.sourceUrl)) {
                return cachedInfo;
            }
            List<String> candidates = configCandidates(selectedUrl);
            String raw = null;
            String used = null;
            Exception last = null;
            for (String c : candidates) {
                try {
                    raw = Http.get(c, 14);
                    used = c;
                    break;
                } catch (Exception e) {
                    last = e;
                }
            }
            boolean fromCache = false;
            if (raw == null) {
                raw = readCache("config_" + sha1(selectedUrl));
                fromCache = raw != null;
            }
            if (raw == null) {
                throw new IOException(last != null && last.getMessage() != null
                        ? "订阅地址无法访问：" + friendlyMessage(last)
                        : "订阅地址无法访问，请检查网络");
            }
            Models.ConfigInfo parsed;
            try {
                parsed = ConfigParser.parseConfig(used != null ? used : selectedUrl, raw);
            } catch (JSONException e) {
                throw new IOException("订阅地址返回的不是有效的 TVBox 配置", e);
            }
            parsed.sourceUrl = selectedUrl;
            if (!parsed.multi && !parsed.lines.isEmpty()) {
                Models.Line only = parsed.lines.get(0);
                only.url = selectedUrl;
                lineCache.put(only.url, only);
            }
            if (!fromCache && used != null) writeCache("config_" + sha1(selectedUrl), raw);
            configInfo = parsed;
            return parsed;
        }
    }

    private List<String> configCandidates(String url) {
        List<String> out = new ArrayList<>();
        out.add(url);
        String direct = url;
        if (direct.startsWith("https://gh-proxy.com/https://raw.githubusercontent.com/")) {
            direct = direct.substring("https://gh-proxy.com/".length());
            if (!out.contains(direct)) out.add(direct);
        } else if (direct.startsWith("https://raw.githubusercontent.com/")) {
            String proxied = "https://gh-proxy.com/" + direct;
            if (!out.contains(proxied)) out.add(proxied);
        }
        return out;
    }

    /** Loads the sites of a line (network first, disk cache as fallback). */
    public void loadLineForPreview(final Models.Line line, final Cb<Models.Line> cb) {
        io.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    Models.Line loaded;
                    synchronized (readyLock) {
                        loaded = loadLineBlocking(line, false);
                    }
                    postOk(cb, loaded);
                } catch (Exception e) {
                    postFail(cb, friendlyMessage(e));
                }
            }
        });
    }

    private Models.Line loadLineBlocking(Models.Line raw, boolean force) throws IOException {
        if (raw == null) throw new IOException("线路不存在");
        if (raw.loaded && raw.sites != null) {
            lineCache.put(raw.url, raw);
            return raw;
        }
        if (!force) {
            Models.Line mem = lineCache.get(raw.url);
            if (mem != null && mem.loaded) {
                copyLineInto(raw, mem);
                return raw;
            }
        }
        String cacheKey = "line_" + sha1(raw.url);
        if (!force) {
            String cached = readCache(cacheKey);
            if (cached != null) {
                try {
                    Models.Line parsed = parseLineJson(raw, cached);
                    if (parsed.supportedCount() > 0) {
                        lineCache.put(raw.url, parsed);
                        copyLineInto(raw, parsed);
                        return raw;
                    }
                } catch (Exception ignored) {
                }
            }
        }
        String rawJson = null;
        Exception last = null;
        try {
            rawJson = Http.get(raw.url, 14);
        } catch (Exception e) {
            last = e;
        }
        if (rawJson == null) {
            String cached = readCache(cacheKey);
            if (cached != null) {
                try {
                    Models.Line parsed = parseLineJson(raw, cached);
                    lineCache.put(raw.url, parsed);
                    copyLineInto(raw, parsed);
                    return raw;
                } catch (Exception ignored) {
                }
            }
            throw new IOException("线路配置加载失败：" + friendlyMessage(last));
        }
        Models.Line parsed;
        try {
            parsed = parseLineJson(raw, rawJson);
        } catch (JSONException e) {
            throw new IOException("线路配置格式异常，无法解析片源列表", e);
        }
        writeCache(cacheKey, rawJson);
        lineCache.put(raw.url, parsed);
        copyLineInto(raw, parsed);
        return raw;
    }

    private Models.Line parseLineJson(Models.Line raw, String json) throws JSONException {
        JSONObject root = new JSONObject(ConfigParser.cleanJson(json));
        JSONArray sites = root.optJSONArray("sites");
        if (sites == null) throw new JSONException("缺少 sites 字段");
        ConfigParser.SiteParseResult result = ConfigParser.parseSites(sites, raw.url);
        Models.Line line = new Models.Line();
        line.name = raw.name;
        line.url = raw.url;
        line.sites = result.sites;
        line.totalSites = result.total;
        line.unsupportedSites = result.unsupported;
        line.loaded = true;
        return line;
    }

    private void copyLineInto(Models.Line target, Models.Line source) {
        if (target == source) return;
        target.sites = source.sites;
        target.totalSites = source.totalSites;
        target.unsupportedSites = source.unsupportedSites;
        target.loaded = true;
    }

    // ---------------------------------------------------------------------------------------------
    // Home / library / detail / search
    // ---------------------------------------------------------------------------------------------

    public void loadHome(final Cb<Models.HomeData> cb) {
        io.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    Models.HomeData data = loadHomeBlocking();
                    postOk(cb, data);
                } catch (Exception e) {
                    postFail(cb, friendlyMessage(e));
                }
            }
        });
    }

    private Models.HomeData loadHomeBlocking() throws IOException {
        Models.Site site = currentSite;
        Models.Line line = currentLine;
        Models.ConfigInfo cfg = configInfo;
        if (site == null || line == null || cfg == null) {
            throw new IOException("尚未选择片源，请先到“线路”页选择");
        }
        List<Models.Site> candidates = buildCandidateSites(site, line, MAX_HOME_CANDIDATES);
        Models.HomeData data = null;
        Models.Site chosen = null;
        Exception firstError = null;
        for (Models.Site s : candidates) {
            try {
                data = CmsClient.fetchHome(s, s == site ? null : site.name);
                chosen = s;
                break;
            } catch (Exception e) {
                if (s.api != null) failedUntil.put(s.api, System.currentTimeMillis() + FAIL_COOLDOWN_MS);
                if (firstError == null) firstError = e;
            }
        }
        if (data == null || chosen == null) {
            throw new IOException(firstError != null ? friendlyMessage(firstError) : "片源暂时不可用");
        }
        if (chosen.api != null) failedUntil.remove(chosen.api);
        if (chosen != site) {
            final Models.Line targetLine = line;
            final Models.Site targetSite = chosen;
            setSelection(cfg, targetLine, targetSite);
        }
        lastHome = data;
        List<Models.Category> cats = new ArrayList<>(data.categories);
        categoryCache.put(chosen.api, cats);
        saveHotKeywords(data);
        return data;
    }

    /**
     * Current site first, then other sites of the line. Healthy sites come before recently failed ones,
     * so pressing "retry" moves on to the next source instead of hitting the same dead API again.
     */
    private List<Models.Site> buildCandidateSites(Models.Site current, Models.Line line, int limit) {
        List<Models.Site> pool = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        if (current != null && current.api != null) {
            pool.add(current);
            seen.add(current.api);
        }
        if (line != null && line.sites != null) {
            for (Models.Site s : line.sites) {
                if (s.api == null || !seen.add(s.api)) continue;
                pool.add(s);
            }
        }
        long now = System.currentTimeMillis();
        List<Models.Site> healthy = new ArrayList<>();
        List<Models.Site> unhealthy = new ArrayList<>();
        for (Models.Site s : pool) {
            Long until = failedUntil.get(s.api);
            if (until != null && until > now) unhealthy.add(s);
            else healthy.add(s);
        }
        List<Models.Site> out = new ArrayList<>(healthy);
        for (Models.Site s : unhealthy) {
            if (out.size() >= limit) break;
            out.add(s);
        }
        if (out.size() > limit) out = new ArrayList<>(out.subList(0, limit));
        return out;
    }

    public void loadCategories(final Cb<List<Models.Category>> cb) {
        io.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    Models.Site site = currentSite;
                    if (site == null) throw new IOException("尚未选择片源");
                    Models.HomeData home = lastHome;
                    if (home != null && home.site != null && site.api.equals(home.site.api) && !home.categories.isEmpty()) {
                        postOk(cb, new ArrayList<>(home.categories));
                        return;
                    }
                    List<Models.Category> cached = categoryCache.get(site.api);
                    if (cached == null) {
                        cached = CmsClient.fetchCategories(site);
                        if (!cached.isEmpty()) categoryCache.put(site.api, new ArrayList<>(cached));
                    }
                    postOk(cb, new ArrayList<>(cached));
                } catch (Exception e) {
                    postFail(cb, friendlyMessage(e));
                }
            }
        });
    }

    public void loadLibrary(final String typeId, final int page, final Cb<Models.PageData> cb) {
        io.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    Models.Site site = currentSite;
                    if (site == null) throw new IOException("尚未选择片源");
                    Models.PageData data = CmsClient.fetchLibrary(site, typeId, page);
                    postOk(cb, data);
                } catch (Exception e) {
                    postFail(cb, friendlyMessage(e));
                }
            }
        });
    }

    public void loadDetail(final String api, final String siteKey, final String siteName, final String vodId,
                           final Cb<Models.DetailData> cb) {
        io.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    Models.Site site = new Models.Site();
                    site.api = api;
                    site.key = siteKey;
                    site.name = siteName;
                    Models.DetailData data = CmsClient.fetchDetail(site, vodId);
                    postOk(cb, data);
                } catch (Exception e) {
                    postFail(cb, friendlyMessage(e));
                }
            }
        });
    }

    private static class SearchBatch {
        int order;
        String siteApi;
        boolean failed;
        List<Models.Video> items = new ArrayList<>();
    }

    private static final int SEARCH_PER_SITE_LIMIT = 12;

    public void search(final String keyword, final SearchListener listener) {
        if (listener == null) return;
        // Expand the query once: English <-> Chinese aliases, initials, typo fixes and fuzzy variants.
        final List<SearchIntelligence.Term> terms = SearchIntelligence.buildTerms(keyword);
        io.execute(new Runnable() {
            @Override
            public void run() {
                Models.Line line = currentLine;
                Models.Site cur = currentSite;
                final List<Models.Site> all = new ArrayList<>();
                if (cur != null && cur.searchable) all.add(cur);
                if (line != null && line.sites != null) {
                    for (Models.Site s : line.sites) {
                        if (!s.searchable) continue;
                        if (cur != null && s.api != null && s.api.equals(cur.api)) continue;
                        all.add(s);
                    }
                }
                // Prefer sites that have not failed recently; only fall back to them when nothing else is left.
                final List<Models.Site> sites = new ArrayList<>();
                long now = System.currentTimeMillis();
                for (Models.Site s : all) {
                    if (sites.size() >= MAX_SEARCH_SITES) break;
                    Long until = s.api == null ? null : failedUntil.get(s.api);
                    if (until == null || until <= now) sites.add(s);
                }
                if (sites.isEmpty()) {
                    for (Models.Site s : all) {
                        if (sites.size() >= MAX_SEARCH_SITES) break;
                        sites.add(s);
                    }
                }
                final int total = sites.size();
                if (total == 0) {
                    postSearchFinished(listener, new ArrayList<Models.SearchHit>(), 0, 0);
                    return;
                }
                final List<Models.SearchHit> collected = Collections.synchronizedList(new ArrayList<Models.SearchHit>());
                ExecutorService pool = Executors.newFixedThreadPool(Math.min(6, total));
                CompletionService<SearchBatch> ecs = new ExecutorCompletionService<>(pool);
                for (int i = 0; i < total; i++) {
                    final int order = i;
                    final Models.Site site = sites.get(i);
                    ecs.submit(new java.util.concurrent.Callable<SearchBatch>() {
                        @Override
                        public SearchBatch call() {
                            SearchBatch b = new SearchBatch();
                            b.order = order;
                            b.siteApi = site.api;
                            LinkedHashMap<String, Models.Video> byId = new LinkedHashMap<>();
                            boolean anyResponse = false;
                            for (SearchIntelligence.Term term : terms) {
                                if (byId.size() >= SEARCH_PER_SITE_LIMIT) break;
                                if (term.minResults > 0 && byId.size() >= term.minResults) continue;
                                try {
                                    List<Models.Video> found = CmsClient.searchOne(site, term.text);
                                    anyResponse = true;
                                    if (found != null) {
                                        for (Models.Video v : found) {
                                            if (v == null) continue;
                                            String key = (v.id != null && !v.id.isEmpty())
                                                    ? v.id : (v.name + "|" + (v.siteApi == null ? "" : v.siteApi));
                                            if (!byId.containsKey(key)) {
                                                byId.put(key, v);
                                                if (byId.size() >= SEARCH_PER_SITE_LIMIT) break;
                                            }
                                        }
                                    }
                                } catch (Exception e) {
                                    // First request failing means the source is down; later failures just stop enrichment.
                                    if (!anyResponse) b.failed = true;
                                    break;
                                }
                            }
                            b.items = new ArrayList<>(byId.values());
                            return b;
                        }
                    });
                }
                long deadline = System.currentTimeMillis() + 15000L;
                int done = 0;
                int okSources = 0;
                try {
                    while (done < total) {
                        long remaining = deadline - System.currentTimeMillis();
                        if (remaining <= 0) break;
                        Future<SearchBatch> f = ecs.poll(remaining, TimeUnit.MILLISECONDS);
                        if (f == null) break;
                        SearchBatch b;
                        try {
                            b = f.get();
                        } catch (Exception e) {
                            done++;
                            continue;
                        }
                        done++;
                        if (!b.failed) {
                            okSources++;
                            if (b.items != null && !b.items.isEmpty()) {
                                synchronized (collected) {
                                    for (Models.Video v : b.items) {
                                        Models.SearchHit h = new Models.SearchHit();
                                        h.video = v;
                                        h.siteOrder = b.order;
                                        h.score = SearchIntelligence.scoreTitle(v.name, terms, keyword);
                                        collected.add(h);
                                    }
                                }
                            }
                            postSearchPartial(listener, sortedSnapshot(collected), done, total);
                        }
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } finally {
                    pool.shutdownNow();
                }
                int failed = Math.max(0, total - okSources);
                postSearchFinished(listener, sortedSnapshot(collected), total, failed);
            }
        });
    }

    private List<Models.SearchHit> sortedSnapshot(List<Models.SearchHit> collected) {
        List<Models.SearchHit> copy;
        synchronized (collected) {
            copy = new ArrayList<>(collected);
        }
        Collections.sort(copy, new Comparator<Models.SearchHit>() {
            @Override
            public int compare(Models.SearchHit a, Models.SearchHit b) {
                int c = Integer.compare(b.score, a.score);
                if (c != 0) return c;
                c = Integer.compare(a.siteOrder, b.siteOrder);
                if (c != 0) return c;
                String na = a.video == null || a.video.name == null ? "" : a.video.name;
                String nb = b.video == null || b.video.name == null ? "" : b.video.name;
                return na.compareTo(nb);
            }
        });
        return copy;
    }

    private void postSearchPartial(final SearchListener listener, final List<Models.SearchHit> hits,
                                   final int done, final int total) {
        main.post(new Runnable() {
            @Override
            public void run() {
                try {
                    listener.onPartial(hits, done, total);
                } catch (Exception ignored) {
                }
            }
        });
    }

    private void postSearchFinished(final SearchListener listener, final List<Models.SearchHit> hits,
                                    final int total, final int failed) {
        main.post(new Runnable() {
            @Override
            public void run() {
                try {
                    listener.onFinished(hits, total, failed);
                } catch (Exception ignored) {
                }
            }
        });
    }

    // ---------------------------------------------------------------------------------------------
    // Disk cache
    // ---------------------------------------------------------------------------------------------

    private String readCache(String name) {
        File file = new File(app.getCacheDir(), "xingmu_" + name + ".json");
        if (!file.exists()) return null;
        FileInputStream in = null;
        try {
            in = new FileInputStream(file);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            return new String(out.toByteArray(), UTF8);
        } catch (Exception e) {
            return null;
        } finally {
            if (in != null) {
                try {
                    in.close();
                } catch (IOException ignored) {
                }
            }
        }
    }

    private void writeCache(String name, String value) {
        if (value == null) return;
        File file = new File(app.getCacheDir(), "xingmu_" + name + ".json");
        FileOutputStream out = null;
        try {
            out = new FileOutputStream(file);
            out.write(value.getBytes(UTF8));
            out.flush();
        } catch (Exception ignored) {
        } finally {
            if (out != null) {
                try {
                    out.close();
                } catch (IOException ignored) {
                }
            }
        }
    }

    private static String sha1(String s) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-1");
            byte[] d = md.digest(s.getBytes(UTF8));
            StringBuilder sb = new StringBuilder();
            for (byte b : d) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (Exception e) {
            return Integer.toHexString(s.hashCode());
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Search history / hot keywords
    // ---------------------------------------------------------------------------------------------

    public List<String> getSearchHistory() {
        return readStringArray(KEY_HISTORY);
    }

    public void addSearchHistory(String keyword) {
        String k = keyword == null ? "" : keyword.trim();
        if (k.isEmpty()) return;
        List<String> list = readStringArray(KEY_HISTORY);
        list.remove(k);
        list.add(0, k);
        while (list.size() > MAX_HISTORY) list.remove(list.size() - 1);
        writeStringArray(KEY_HISTORY, list);
    }

    public void clearSearchHistory() {
        prefs.edit().remove(KEY_HISTORY).apply();
    }

    private void saveHotKeywords(Models.HomeData data) {
        Set<String> set = new LinkedHashSet<>();
        if (data.latest != null) {
            for (Models.Video v : data.latest) {
                if (v.name != null && !v.name.isEmpty()) set.add(v.name);
                if (set.size() >= 8) break;
            }
        }
        if (set.size() < 8 && data.rows != null) {
            for (Models.HomeRow row : data.rows) {
                for (Models.Video v : row.items) {
                    if (v.name != null && !v.name.isEmpty()) set.add(v.name);
                    if (set.size() >= 8) break;
                }
                if (set.size() >= 8) break;
            }
        }
        writeStringArray(KEY_HOT, new ArrayList<>(set));
    }

    public List<String> getHotKeywords() {
        List<String> list = readStringArray(KEY_HOT);
        Models.HomeData home = lastHome;
        if (home != null && home.latest != null && !home.latest.isEmpty()) {
            Set<String> set = new LinkedHashSet<>();
            for (Models.Video v : home.latest) {
                if (v.name != null && !v.name.isEmpty()) set.add(v.name);
                if (set.size() >= 8) break;
            }
            if (!set.isEmpty()) return new ArrayList<>(set);
        }
        return list;
    }

    private List<String> readStringArray(String key) {
        List<String> out = new ArrayList<>();
        String raw = prefs.getString(key, null);
        if (raw == null) return out;
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                String s = arr.optString(i, "");
                if (!s.isEmpty()) out.add(s);
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    private void writeStringArray(String key, List<String> list) {
        JSONArray arr = new JSONArray();
        for (String s : list) arr.put(s);
        prefs.edit().putString(key, arr.toString()).apply();
    }

    // ---------------------------------------------------------------------------------------------
    // Favorites
    // ---------------------------------------------------------------------------------------------

    public List<Models.FavoriteItem> getFavorites() {
        List<Models.FavoriteItem> out = new ArrayList<>();
        String raw = prefs.getString(KEY_FAVORITES, null);
        if (raw == null) return out;
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                Models.FavoriteItem f = new Models.FavoriteItem();
                f.api = o.optString("api");
                f.siteKey = o.optString("siteKey");
                f.siteName = o.optString("siteName");
                f.videoId = o.optString("videoId");
                f.title = o.optString("title");
                f.pic = o.optString("pic");
                f.remarks = o.optString("remarks");
                f.year = o.optString("year");
                f.typeName = o.optString("typeName");
                f.addedAt = o.optLong("addedAt");
                if (!f.videoId.isEmpty() && !f.title.isEmpty()) out.add(f);
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    public boolean isFavorite(String api, String videoId) {
        for (Models.FavoriteItem f : getFavorites()) {
            if (eq(f.api, api) && eq(f.videoId, videoId)) return true;
        }
        return false;
    }

    /** @return true when the item is now a favorite, false when it was removed. */
    public boolean toggleFavorite(Models.FavoriteItem item) {
        if (item == null) return false;
        List<Models.FavoriteItem> list = getFavorites();
        boolean removed = false;
        for (int i = list.size() - 1; i >= 0; i--) {
            Models.FavoriteItem f = list.get(i);
            if (eq(f.api, item.api) && eq(f.videoId, item.videoId)) {
                list.remove(i);
                removed = true;
            }
        }
        if (!removed) {
            item.addedAt = System.currentTimeMillis();
            list.add(0, item);
        }
        JSONArray arr = new JSONArray();
        for (Models.FavoriteItem f : list) {
            JSONObject o = new JSONObject();
            try {
                o.put("api", nz(f.api));
                o.put("siteKey", nz(f.siteKey));
                o.put("siteName", nz(f.siteName));
                o.put("videoId", nz(f.videoId));
                o.put("title", nz(f.title));
                o.put("pic", nz(f.pic));
                o.put("remarks", nz(f.remarks));
                o.put("year", nz(f.year));
                o.put("typeName", nz(f.typeName));
                o.put("addedAt", f.addedAt);
            } catch (JSONException ignored) {
            }
            arr.put(o);
        }
        prefs.edit().putString(KEY_FAVORITES, arr.toString()).apply();
        return !removed;
    }

    public void clearFavorites() {
        prefs.edit().remove(KEY_FAVORITES).apply();
    }

    // ---------------------------------------------------------------------------------------------
    // Recent watch
    // ---------------------------------------------------------------------------------------------

    public List<Models.RecentItem> getRecent() {
        List<Models.RecentItem> out = new ArrayList<>();
        String raw = prefs.getString(KEY_RECENT, null);
        if (raw == null) return out;
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                Models.RecentItem r = new Models.RecentItem();
                r.api = o.optString("api");
                r.siteName = o.optString("siteName");
                r.videoId = o.optString("videoId");
                r.title = o.optString("title");
                r.pic = o.optString("pic");
                r.remarks = o.optString("remarks");
                r.year = o.optString("year");
                r.typeName = o.optString("typeName");
                r.groupName = o.optString("groupName");
                r.episodeName = o.optString("episodeName");
                r.episodeIndex = o.optInt("episodeIndex");
                r.totalEpisodes = o.optInt("totalEpisodes");
                r.positionMs = o.optLong("positionMs");
                r.durationMs = o.optLong("durationMs");
                r.updatedAt = o.optLong("updatedAt");
                JSONArray names = o.optJSONArray("episodeNames");
                JSONArray urls = o.optJSONArray("episodeUrls");
                if (names != null) for (int j = 0; j < names.length(); j++) r.episodeNames.add(names.optString(j, ""));
                if (urls != null) for (int j = 0; j < urls.length(); j++) r.episodeUrls.add(urls.optString(j, ""));
                if (!r.title.isEmpty() && !r.episodeUrls.isEmpty()) out.add(r);
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    public Models.RecentItem findRecent(String api, String videoId, String groupName) {
        for (Models.RecentItem r : getRecent()) {
            if (eq(r.api, api) && eq(r.videoId, videoId) && eq(r.groupName, groupName)) return r;
        }
        return null;
    }

    public void saveRecent(Models.RecentItem item) {
        if (item == null || item.episodeUrls == null || item.episodeUrls.isEmpty()) return;
        item.updatedAt = System.currentTimeMillis();
        List<Models.RecentItem> list = getRecent();
        for (int i = list.size() - 1; i >= 0; i--) {
            Models.RecentItem r = list.get(i);
            if (eq(r.api, item.api) && eq(r.videoId, item.videoId) && eq(r.groupName, item.groupName)) {
                list.remove(i);
            }
        }
        list.add(0, item);
        while (list.size() > MAX_RECENT) list.remove(list.size() - 1);
        JSONArray arr = new JSONArray();
        for (Models.RecentItem r : list) {
            JSONObject o = new JSONObject();
            try {
                o.put("api", nz(r.api));
                o.put("siteName", nz(r.siteName));
                o.put("videoId", nz(r.videoId));
                o.put("title", nz(r.title));
                o.put("pic", nz(r.pic));
                o.put("remarks", nz(r.remarks));
                o.put("year", nz(r.year));
                o.put("typeName", nz(r.typeName));
                o.put("groupName", nz(r.groupName));
                o.put("episodeName", nz(r.episodeName));
                o.put("episodeIndex", r.episodeIndex);
                o.put("totalEpisodes", r.totalEpisodes);
                o.put("positionMs", r.positionMs);
                o.put("durationMs", r.durationMs);
                o.put("updatedAt", r.updatedAt);
                JSONArray names = new JSONArray();
                for (String s : r.episodeNames) names.put(nz(s));
                JSONArray urls = new JSONArray();
                for (String s : r.episodeUrls) urls.put(nz(s));
                o.put("episodeNames", names);
                o.put("episodeUrls", urls);
            } catch (JSONException ignored) {
            }
            arr.put(o);
        }
        prefs.edit().putString(KEY_RECENT, arr.toString()).apply();
    }

    public void clearRecent() {
        prefs.edit().remove(KEY_RECENT).apply();
    }

    private static String nz(String s) {
        return s == null ? "" : s;
    }

    private static boolean eq(String a, String b) {
        return a == null ? b == null : a.equals(b);
    }
}
