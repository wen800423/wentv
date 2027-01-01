package com.xingmu.tv.data;

import java.util.ArrayList;
import java.util.List;

/**
 * Plain data models shared by the config loader, MacCMS client, repository and UI.
 */
public final class Models {

    private Models() {
    }

    public static class Line {
        public String name;
        public String url;
        public List<Site> sites = new ArrayList<>();
        public int totalSites;
        public int unsupportedSites;
        public boolean loaded;

        public int supportedCount() {
            return sites == null ? 0 : sites.size();
        }
    }

    public static class Site {
        public String key;
        public String name;
        public String api;
        public String ext;
        public int type;
        public boolean searchable;

        public String host() {
            return Http.host(api);
        }
    }

    public static class Category {
        public String id;
        public String name;
        public String pid;

        public Category() {
        }

        public Category(String id, String name, String pid) {
            this.id = id;
            this.name = name;
            this.pid = pid;
        }
    }

    public static class Video {
        public String id;
        public String name;
        public String pic;
        public String remarks;
        public String typeName;
        public String year;
        public String area;
        public String lang;
        public String actor;
        public String director;
        public String content;
        public String score;
        public String time;
        public String playFrom;
        public String playUrl;

        // Origin of this item (filled for home/search/favorites so any screen can open detail).
        public String siteKey;
        public String siteName;
        public String siteApi;

        public boolean hasPic() {
            return pic != null && !pic.trim().isEmpty();
        }
    }

    public static class Episode {
        public String name;
        public String url;
        public boolean direct;

        public Episode() {
        }

        public Episode(String name, String url) {
            this.name = name;
            this.url = url;
        }
    }

    public static class PlayGroup {
        public String name;
        public List<Episode> episodes = new ArrayList<>();

        public int playableCount() {
            int count = 0;
            for (Episode e : episodes) {
                if (e.direct) count++;
            }
            return count;
        }
    }

    public static class HomeRow {
        public String title;
        public String categoryId;
        public List<Video> items = new ArrayList<>();
    }

    public static class HomeData {
        public Site site;
        public Video hero;
        public List<Video> latest = new ArrayList<>();
        public List<HomeRow> rows = new ArrayList<>();
        public List<Category> categories = new ArrayList<>();
        public String switchedFrom;
    }

    public static class PageData {
        public List<Video> items = new ArrayList<>();
        public int page;
        public int pageCount;
        public boolean hasMore;
    }

    public static class DetailData {
        public Video video;
        public List<PlayGroup> groups = new ArrayList<>();
    }

    public static class ConfigInfo {
        public String sourceUrl;
        public boolean multi;
        public List<Line> lines = new ArrayList<>();
    }

    public static class Selection {
        public ConfigInfo config;
        public Line line;
        public Site site;
    }

    public static class SearchHit {
        public Video video;
        public int siteOrder;
        /** Relevance score computed by SearchIntelligence (higher = better). */
        public int score;
    }

    public static class RecentItem {
        public String api;
        public String siteName;
        public String videoId;
        public String title;
        public String pic;
        public String remarks;
        public String year;
        public String typeName;
        public String groupName;
        public String episodeName;
        public int episodeIndex;
        public int totalEpisodes;
        public long positionMs;
        public long durationMs;
        public long updatedAt;
        public List<String> episodeNames = new ArrayList<>();
        public List<String> episodeUrls = new ArrayList<>();

        public int progressPercent() {
            if (durationMs <= 0) return 0;
            return (int) Math.max(0, Math.min(100, Math.round(positionMs * 100.0 / durationMs)));
        }
    }

    public static class FavoriteItem {
        public String api;
        public String siteKey;
        public String siteName;
        public String videoId;
        public String title;
        public String pic;
        public String remarks;
        public String year;
        public String typeName;
        public long addedAt;
    }
}
