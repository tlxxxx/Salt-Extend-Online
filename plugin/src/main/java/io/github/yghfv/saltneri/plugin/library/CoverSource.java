package io.github.yghfv.saltneri.plugin.library;

import io.github.yghfv.saltneri.plugin.auth.AccountPlatform;
import java.net.URI;
import java.util.Set;

/** QQ Music public image hosts only. Audio URLs and credential-bearing queries are excluded. */
public final class CoverSource {
    private CoverSource() { }
    public static URI thumbnail(URI source,int edge) {
        if(edge<1 || edge>1024) throw new IllegalArgumentException("Invalid thumbnail edge");
        return original(source);
    }
    public static URI playback(URI source) { return original(source); }
    public static URI original(URI source) {
        return source == null ? null : parse(AccountPlatform.QQMUSIC, source.toString());
    }
    /** The same QQ album identity on its static CDN, not an arbitrary redirect or signed URL. */
    public static URI playbackFallback(URI source) {
        URI original=original(source);
        if(original==null || !original.getHost().equals("y.qq.com")
                || !original.getPath().matches("/music/photo_new/T(002|062)R[0-9]{2,4}x[0-9]{2,4}M000[A-Za-z0-9]{14}\\.jpg")) return null;
        return URI.create("https://y.gtimg.cn"+original.getPath());
    }
    public static URI parse(AccountPlatform platform, String value) {
        if (platform != AccountPlatform.QQMUSIC || value == null || value.isEmpty() || value.length() > 2048) return null;
        try {
            value = value.trim();
            URI uri = URI.create(value.startsWith("//") ? "https:" + value : value);
            if (uri.getScheme() == null || uri.getHost() == null || !Set.of("https", "http").contains(uri.getScheme())
                    || uri.getRawUserInfo() != null || uri.getRawFragment() != null
                    || uri.getRawQuery() != null && !qqQuery(uri)
                    || uri.getPort() != -1 || uri.getRawPath() == null || uri.getRawPath().isEmpty()
                    || !uri.getRawPath().matches("/[A-Za-z0-9/_.@%=-]+")) return null;
            boolean allowed = Set.of("y.qq.com","qpic.y.qq.com","music-file.y.qq.com","y.gtimg.cn","p.qpic.cn","q.qlogo.cn","thirdqq.qlogo.cn")
                    .contains(uri.getHost());
            String path = uri.getRawPath();
            String query=uri.getHost().equals("q.qlogo.cn") && uri.getRawQuery()!=null ? "?"+uri.getRawQuery() : "";
            return allowed ? URI.create("https://" + uri.getHost() + path + query) : null;
        } catch (IllegalArgumentException error) { return null; }
    }
    private static boolean qqQuery(URI uri) {
        String query=uri.getRawQuery(),host=uri.getHost(),path=uri.getRawPath();
        if(host.equals("music-file.y.qq.com") && path.startsWith("/songlist/"))
            return query.matches("imageView2/[0-5]/w/[0-9]{1,4}/h/[0-9]{1,4}");
        if(Set.of("qpic.y.qq.com","p.qpic.cn").contains(host))
            return query.matches("(n=[01]|max_age=[0-9]{1,10})(&(n=[01]|max_age=[0-9]{1,10}))?");
        if(host.equals("y.gtimg.cn") && path.startsWith("/music/photo_new/"))
            return query.matches("max_age=[0-9]{1,10}");
        return host.equals("q.qlogo.cn") && path.equals("/headimg_dl")
                && query.matches("dst_uin=[1-9][0-9]{0,18}&spec=(40|64|100|140|640)(&img_type=jpg)?");
    }
}
