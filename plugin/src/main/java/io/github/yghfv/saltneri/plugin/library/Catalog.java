package io.github.yghfv.saltneri.plugin.library;

import io.github.yghfv.saltneri.plugin.auth.AccountPlatform;
import java.time.Instant;
import java.util.List;

/** QQ Music-only catalog model. IDs are logical targets, never media URLs. */
public final class Catalog {
    private static final java.time.format.DateTimeFormatter DATE = java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd")
            .withZone(java.time.ZoneId.of("Asia/Shanghai"));
    private Catalog() { }

    public enum View { DISCOVER, DAILY, PERSONAL_RADIO, MINE, SAVED, FOLDER, SEARCH }
    public enum Kind { FOLDER, COLLECTION, TRACK }
    public enum Sort { DEFAULT, REVERSE, TITLE, ARTIST, DURATION }

    public record Query(AccountPlatform platform, View view, long folder, int page, long owner, String keyword, boolean reverse, Sort order) {
        public Query(AccountPlatform platform, View view, long folder, int page, long owner, String keyword, boolean reverse) { this(platform, view, folder, page, owner, keyword, reverse, Sort.DEFAULT); }
        public Query(AccountPlatform platform, View view, long folder, int page, long owner, String keyword) { this(platform, view, folder, page, owner, keyword, false); }
        public Query(AccountPlatform platform, View view, long folder, int page) { this(platform, view, folder, page, 0, ""); }
        public Query(AccountPlatform platform, View view, long folder, int page, long owner) { this(platform, view, folder, page, owner, ""); }
        public Query {
            keyword = keyword == null ? "" : keyword.strip();
            if (platform != AccountPlatform.QQMUSIC || view == null || page < 1 || page > 500
                    || (view == View.DAILY || view == View.PERSONAL_RADIO) && platform != AccountPlatform.QQMUSIC
                    || (view == View.FOLDER ? folder <= 0 : folder != 0)
                    || owner != 0
                    || reverse && view != View.FOLDER
                    || order == null || order != Sort.DEFAULT && view != View.FOLDER
                    || (view == View.SEARCH ? keyword.isEmpty() || keyword.length() > 100
                        || keyword.chars().anyMatch(c -> Character.isISOControl(c)) : !keyword.isEmpty()))
                throw new IllegalArgumentException("Invalid catalog query");
        }
        @Override public String toString() { return "CatalogQuery[" + platform + ", " + view + ", page=" + page + ", search redacted]"; }
    }

    public static String duration(long millis) {
        if (millis <= 0) return "--:--";
        long seconds = millis / 1000;
        return seconds >= 3600 ? String.format(java.util.Locale.ROOT, "%d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60)
                : String.format(java.util.Locale.ROOT, "%02d:%02d", seconds / 60, seconds % 60);
    }
    public static String plays(long count) {
        if (count < 0) return "--";
        if (count >= 100000000) return String.format(java.util.Locale.ROOT, "%.1f\u4ebf", count / 100000000.0);
        if (count >= 10000) return String.format(java.util.Locale.ROOT, "%.1f\u4e07", count / 10000.0);
        return Long.toString(count);
    }
    public static String updated(long seconds) {
        if (seconds <= 0 || seconds > 253402214400L) return "--";
        return DATE.format(Instant.ofEpochSecond(seconds));
    }

    /** No URL/cookie in the UI model. target is a logical ID, not a media address. */
    public record Item(Kind kind, String target, String title, String subtitle, long count, boolean enabled,
                       java.net.URI cover, long owner, long playCount, long updatedAt) {
        public Item { playCount = Math.max(-1, playCount); }
        public Item(Kind kind, String target, String title, String subtitle, long count, boolean enabled, java.net.URI cover, long owner, long playCount) {
            this(kind, target, title, subtitle, count, enabled, cover, owner, playCount, 0);
        }
        public Item(Kind kind, String target, String title, String subtitle, long count, boolean enabled, java.net.URI cover, long owner) {
            this(kind, target, title, subtitle, count, enabled, cover, owner, -1);
        }
        public Item(Kind kind, String target, String title, String subtitle, long count, boolean enabled, java.net.URI cover) {
            this(kind, target, title, subtitle, count, enabled, cover, 0);
        }
        public Item(Kind kind, String target, String title, String subtitle, long count, boolean enabled) {
            this(kind, target, title, subtitle, count, enabled, null);
        }
        @Override public String toString() { return "CatalogItem[" + kind + ", image source redacted]"; }
    }

    public record Page(String title, List<Item> items, boolean hasMore, Instant expiresAt, int totalPages, long totalCount) {
        public Page(String title, List<Item> items, boolean hasMore, Instant expiresAt) { this(title, items, hasMore, expiresAt, 0); }
        public Page(String title, List<Item> items, boolean hasMore, Instant expiresAt, int totalPages) { this(title, items, hasMore, expiresAt, totalPages, -1); }
        public Page {
            items = List.copyOf(items);
            if (items.size() > 20 || totalPages < 0 || totalPages > 500) throw new IllegalArgumentException("Catalog page too large");
        }
    }
}
