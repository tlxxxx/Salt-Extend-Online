package io.github.yghfv.saltneri.plugin.library;

import java.net.URI;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Accepts a raw QQ Music playlist ID or an official playlist/share URL. */
public final class QqPlaylistTarget {
    private static final Pattern PATH = Pattern.compile("/(?:n/ryqq/playlist|share/playlist|n2/m/share/details/taoge)/([0-9]{1,19})");
    private static final Pattern QUERY = Pattern.compile("(?:^|&)(?:id|disstid|playlistId)=([0-9]{1,19})(?:&|$)");
    private QqPlaylistTarget() { }
    public static long parse(String input) {
        String value = input == null ? "" : input.strip();
        if (value.isEmpty() || value.length() > 2048) throw new IllegalArgumentException("请输入 QQ 音乐歌单链接或 ID");
        if (value.matches("[1-9][0-9]{0,18}")) return id(value);
        try {
            URI uri = URI.create(value);
            if (!"https".equalsIgnoreCase(uri.getScheme()) && !"http".equalsIgnoreCase(uri.getScheme()))
                throw new IllegalArgumentException("只支持 QQ 音乐歌单链接");
            String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(java.util.Locale.ROOT);
            if (!host.equals("y.qq.com") && !host.endsWith(".y.qq.com") && !host.equals("i.y.qq.com"))
                throw new IllegalArgumentException("不是 QQ 音乐链接");
            Matcher path = PATH.matcher(uri.getPath() == null ? "" : uri.getPath());
            if (path.find()) return id(path.group(1));
            Matcher query = QUERY.matcher(uri.getRawQuery() == null ? "" : uri.getRawQuery());
            if (query.find()) return id(query.group(1));
        } catch (IllegalArgumentException invalid) {
            throw invalid;
        }
        throw new IllegalArgumentException("无法从链接中识别歌单 ID");
    }
    private static long id(String text) {
        long value = Long.parseLong(text);
        if (value <= 0 || value > 999999999999999999L) throw new IllegalArgumentException("歌单 ID 无效");
        return value;
    }
}
