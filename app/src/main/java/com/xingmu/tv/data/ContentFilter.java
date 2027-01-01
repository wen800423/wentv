package com.xingmu.tv.data;

/** Keeps the TV experience family-friendly by hiding adult categories and labels. */
public final class ContentFilter {

    private static final String[] BLOCKED = {
            "伦理", "福利", "情色", "色情", "成人", "写真", "三级", "理论片", "午夜",
            "杏吧", "探花", "约炮", "裸聊", "裸舞", "18禁", "里番", "毛片", "av女优", "禁播"
    };

    private ContentFilter() {
    }

    public static boolean isBlocked(String text) {
        if (text == null || text.isEmpty()) return false;
        String lower = text.toLowerCase();
        for (String word : BLOCKED) {
            if (lower.contains(word)) return true;
        }
        return false;
    }

    public static boolean isCategoryBlocked(Models.Category category) {
        return category == null || isBlocked(category.name);
    }

    public static boolean isVideoBlocked(Models.Video video) {
        return video == null || isBlocked(video.typeName);
    }

    /** Categories not useful for a movie library (news, trailers, sports, commentary). */
    public static boolean isUtilityCategory(String name) {
        if (name == null) return false;
        return name.contains("解说") || name.contains("预告") || name.contains("体育")
                || name.contains("资讯") || name.contains("新闻") || name.contains("教育")
                || name.contains("教程") || name.contains("网站") || name.contains("推荐");
    }
}
