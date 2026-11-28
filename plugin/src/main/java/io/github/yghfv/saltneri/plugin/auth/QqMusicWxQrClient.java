package io.github.yghfv.saltneri.plugin.auth;

import io.github.yghfv.saltneri.plugin.net.RequestScope;
import io.github.yghfv.saltneri.plugin.qqmusic.QqMusicHttp;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.*;
import java.util.regex.*;

/** QQ Music WeChat Open Platform QR login (login_type=1 / tmeLoginType=1). */
public final class QqMusicWxQrClient implements QrAuthClient {
    private static final String APPID = "wx48db31d50e334801";
    private static final String REDIRECT = "https://y.qq.com/portal/wx_redirect.html?login_type=2&surl=https://y.qq.com/";
    private static final Pattern UUID = Pattern.compile("(?:^|[?&\"'])uuid=([A-Za-z0-9_-]{8,128})", Pattern.MULTILINE);
    private static final Pattern UUID_JSON = Pattern.compile("\"uuid\"\s*:\s*\"([A-Za-z0-9_-]{8,128})\"");
    private static final Pattern STATUS = Pattern.compile("window\\.wx_errcode=(\\d+);window\\.wx_code='([^']*)'");
    private final QqMusicHttp http;
    private final Clock clock;
    private volatile Session current;
    private volatile byte[] image;
    private volatile boolean closed;
    public QqMusicWxQrClient() { this(Clock.systemUTC(), new QqMusicHttp()); }
    public QqMusicWxQrClient(Clock clock, QqMusicHttp http) { this.clock=clock; this.http=http; }
    @Override public synchronized Session create(RequestScope request) throws IOException {
        check(); current=null; image=null;
        String page = "https://open.weixin.qq.com/connect/qrconnect?appid=" + APPID
                + "&redirect_uri=" + encode(REDIRECT) + "&response_type=code&scope=snsapi_login&state=STATE&href="
                + encode("https://y.qq.com/mediastyle/music_v17/src/css/popup_wechat.css#wechat_redirect");
        var html = http.exchange(URI.create(page), null, "", request, 262144);
        String body = new String(html.bytes(), StandardCharsets.UTF_8);
        Matcher matcher = UUID.matcher(body);
        String uuid = matcher.find() ? matcher.group(1) : "";
        if (uuid.isEmpty()) {
            matcher = UUID_JSON.matcher(body);
            if (matcher.find()) uuid = matcher.group(1);
        }
        if (uuid.isEmpty()) throw AuthFailure.of(AuthFailure.Stage.QQ_CREATE, AuthFailure.Reason.QR_IMAGE);
        var qr = http.exchange(URI.create("https://open.weixin.qq.com/connect/qrcode/" + uuid), null,
                "https://open.weixin.qq.com/connect/qrconnect", request, 524288);
        byte[] bytes = qr.bytes();
        if (qr.status() != 200 || bytes.length < 4) throw AuthFailure.of(AuthFailure.Stage.QQ_CREATE, AuthFailure.Reason.QR_IMAGE);
        boolean image = bytes[0] == (byte)0x89 && bytes[1] == 0x50 || bytes[0] == (byte)0xff && bytes[1] == (byte)0xd8;
        if (!image) throw AuthFailure.of(AuthFailure.Stage.QQ_CREATE, AuthFailure.Reason.QR_IMAGE);
        current = new Session(uuid, null, "", clock.instant().plusSeconds(180));
        this.image = bytes.clone();
        return current;
    }
    @Override public synchronized byte[] qrImage(Session session) {
        return !closed && session == current && image != null ? image.clone() : null;
    }
    @Override public Poll poll(Session session, RequestScope request) throws IOException {
        check();
        if (session == null || session != current) return new Poll(State.EXPIRED, null);
        if (!clock.instant().isBefore(session.expiresAt())) { clear(); return new Poll(State.EXPIRED, null); }
        QqMusicHttp.Response response;
        try {
            response = http.exchange(URI.create("https://lp.open.weixin.qq.com/connect/l/qrconnect?uuid=" + encode(session.key())
                    + "&_=" + clock.millis()), null, "https://open.weixin.qq.com/", request, 262144);
        } catch (java.net.SocketTimeoutException timeout) {
            request.check();
            return new Poll(State.WAITING_SCAN, null);
        } catch (IOException failure) {
            request.check();
            return new Poll(State.WAITING_SCAN, null);
        }
        String text = new String(response.bytes(), StandardCharsets.UTF_8);
        Matcher matcher = STATUS.matcher(text);
        if (!matcher.find()) return new Poll(State.WAITING_SCAN, null);
        int code = Integer.parseInt(matcher.group(1));
        return switch (code) {
            case 408 -> new Poll(State.WAITING_SCAN, null);
            case 404 -> new Poll(State.WAITING_CONFIRMATION, null);
            case 402, 403 -> { clear(); yield new Poll(State.EXPIRED, null); }
            case 405 -> {
                AccountCredentials credentials = login(matcher.group(2), request);
                clear();
                yield new Poll(State.CONFIRMED, credentials);
            }
            default -> new Poll(State.WAITING_SCAN, null);
        };
    }
    private AccountCredentials login(String code, RequestScope request) throws IOException {
        if (code == null || !code.matches("[A-Za-z0-9_-]{1,512}")) throw AuthFailure.of(AuthFailure.Stage.QQ_EXCHANGE, AuthFailure.Reason.CREDENTIAL);
        Map<String,Object> data;
        try {
            data = http.call("music.login.LoginServer", "Login",
                    Map.of("code", code, "strAppid", APPID), null, Map.of("tmeLoginType", 1), request);
        } catch (QqMusicHttp.Rejected rejected) {
            throw AuthFailure.code(AuthFailure.Stage.QQ_EXCHANGE, AuthFailure.Reason.API, rejected.code());
        } catch (IOException failure) {
            throw AuthFailure.wrap(AuthFailure.Stage.QQ_EXCHANGE, AuthFailure.Reason.RESPONSE, failure);
        }
        String id = QqMusicLoginResponse.identity(data.get("musicid"));
        if (id.isEmpty()) id = QqMusicLoginResponse.identity(data.get("str_musicid"));
        String key = data.get("musickey") instanceof String value && value.matches("[\\x21-\\x7e]{1,4096}") ? value : "";
        if (id.isEmpty() || key.isEmpty()) throw AuthFailure.of(AuthFailure.Stage.QQ_EXCHANGE, AuthFailure.Reason.CREDENTIAL);
        long duration = 0;
        try { if (data.get("keyExpiresIn") instanceof Number value) duration = value.longValue(); } catch(RuntimeException ignored) { }
        Instant expiry = clock.instant().plusSeconds(duration > 0 && duration < 2592000 ? duration : 2592000);
        var values = new LinkedHashMap<String,String>();
        values.put("uin", id); values.put("qqmusic_uin", id); values.put("wxuin", id);
        values.put("qqmusic_key", key); values.put("qm_keyst", key); values.put("musickey", key);
        values.put("login_type", "2"); values.put("tmeLoginType", "1");
        if (data.get("encryptUin") instanceof String euin && !euin.isEmpty()) values.put("euin", euin);
        var entries = new ArrayList<ScopedCookies.Entry>();
        for (var entry : values.entrySet()) entries.add(new ScopedCookies.Entry(entry.getKey(), entry.getValue(), "y.qq.com", "/", false, true, expiry));
        String name = text(data, "nick", "nickname", "name");
        String avatar = text(data, "logo", "headurl", "avatarUrl", "headpic");
        var unverified = new AccountCredentials(AccountPlatform.QQMUSIC, id, entries, clock,
                AccountCredentials.Profile.from(AccountPlatform.QQMUSIC, name, avatar));
        try { return verify(unverified, request); } finally { unverified.retire(); }
    }
    @Override public AccountCredentials verify(AccountCredentials saved, RequestScope request) throws IOException {
        try (var qq = new QqMusicQrClient(clock, http)) { return qq.verify(saved, request); }
    }
    @Override public AccountCredentials verifyCookies(List<ScopedCookies.Entry> entries, Clock clock, RequestScope request) throws IOException {
        try (var qq = new QqMusicQrClient(clock, http)) { return qq.verifyCookies(entries, clock, request); }
    }
    @Override public void close() { closed = true; clear(); }
    private void check() throws AuthFailure { if (closed) throw AuthFailure.of(AuthFailure.Stage.QQ_CREATE, AuthFailure.Reason.CANCELLED); }
    private synchronized void clear() { current = null; image = null; }
    private static String encode(String value) { return java.net.URLEncoder.encode(value, StandardCharsets.UTF_8); }
    private static String text(Map<String,Object> data, String... names) {
        for (String name : names) if (data.get(name) instanceof String value && !value.isBlank()) return value;
        return "";
    }
    private static String text(Object value) { return value instanceof String text ? text : ""; }
}
