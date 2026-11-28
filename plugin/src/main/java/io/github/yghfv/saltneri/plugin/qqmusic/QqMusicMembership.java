package io.github.yghfv.saltneri.plugin.qqmusic;

import io.github.yghfv.saltneri.plugin.auth.AccountCredentials;
import io.github.yghfv.saltneri.plugin.net.RequestScope;
import java.io.IOException;
import java.util.List;
import java.util.Map;

/** QMQ-style live entitlement probe: 320K => green, master => premium. */
public final class QqMusicMembership {
    private static final String MID = "0039MnYb0qxYhV";
    private QqMusicMembership() { }
    public static int detect(AccountCredentials account, QqMusicHttp http, RequestScope request) {
        if (account == null) return 0;
        try {
            String media = new QqMusicClient(account, java.time.Clock.systemUTC(), (uri, body) -> http.openPinned(uri, body))
                    .song(QqMusicTarget.parse(MID), request).mediaMid();
            if (media.isBlank()) return 0;
            if (!available(account, http, request, "M800" + media + ".mp3")) return 0;
            return available(account, http, request, "AI00" + media + ".flac") ? 2 : 1;
        } catch (IOException | RuntimeException failure) {
            return 0;
        }
    }
    private static boolean available(AccountCredentials account, QqMusicHttp http, RequestScope request, String filename) throws IOException {
        String guid = Long.toString(1_000_000_000L + new java.security.SecureRandom().nextInt(1_000_000_000));
        Map<String,Object> parameters = new java.util.LinkedHashMap<>();
        parameters.put("filename", List.of(filename)); parameters.put("guid", guid);
        parameters.put("songmid", List.of(MID)); parameters.put("songtype", List.of(0));
        parameters.put("uin", account.userId()); parameters.put("loginflag", 1); parameters.put("platform", "20");
        parameters.put("ctx", 0); parameters.put("downloadfrom", 0); parameters.put("referer", "y.qq.com"); parameters.put("scene", 0);
        var data = http.call("vkey.GetVkeyServer", "CgiGetVkey", parameters, account, Map.of(), request);
        var rows = QqMusicHttp.array(data.get("midurlinfo"));
        if (rows.isEmpty()) return false;
        var row = QqMusicHttp.object(rows.getFirst());
        return !QqMusicHttp.text(row, "purl").isEmpty();
    }
}
