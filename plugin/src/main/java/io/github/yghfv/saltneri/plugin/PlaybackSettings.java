package io.github.yghfv.saltneri.plugin;

import io.github.yghfv.saltneri.plugin.qqmusic.QqMusicClient;
import io.github.yghfv.saltneri.plugin.ui.CoverMode;
import java.util.Set;

/** Immutable QQ-only settings snapshot; callers capture it once per resolution. */
public record PlaybackSettings(QqMusicClient.Quality qqmusic, long cacheBytes, CoverMode coverMode) {
    public static final long MIB = 1024L * 1024;
    public static final PlaybackSettings DEFAULT = new PlaybackSettings(QqMusicClient.Quality.STANDARD, 2048 * MIB, CoverMode.FIT);

    public PlaybackSettings {
        if (qqmusic == null) qqmusic = QqMusicClient.Quality.STANDARD;
        if (coverMode == null) coverMode = CoverMode.FIT;
        if (cacheBytes < 0) cacheBytes = DEFAULT.cacheBytes();
    }

    public static PlaybackSettings parse(String qq, String cacheMiB, String cover) {
        long limit = DEFAULT.cacheBytes();
        if (cacheMiB != null && Set.of("0", "512", "1024", "2048", "4096", "8192").contains(cacheMiB)) {
            limit = Long.parseLong(cacheMiB) * MIB;
        }
        return new PlaybackSettings(QqMusicClient.Quality.fromKey(qq), limit, CoverMode.parse(cover));
    }

    public boolean autoSourceSwitch(io.github.yghfv.saltneri.plugin.auth.AccountPlatform platform) {
        return false;
    }

    public String qualityKey() {
        return "qq=" + qqmusic.key() + "/cover=" + coverMode.name() + "/cache=" + cacheBytes;
    }
}
