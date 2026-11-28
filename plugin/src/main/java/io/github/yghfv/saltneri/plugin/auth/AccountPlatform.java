package io.github.yghfv.saltneri.plugin.auth;

/** 仅保留 QQ 音乐；插件登录、账户、目录与播放均围绕单一平台。 */
public enum AccountPlatform {
    QQMUSIC("y.qq.com", "qqmusic_key");
    private final String domain, loginCookie;
    AccountPlatform(String domain, String loginCookie) { this.domain = domain; this.loginCookie = loginCookie; }
    public String domain() { return domain; }
    public String loginCookie() { return loginCookie; }
    public String label() { return "QQ \u97f3\u4e50"; }
    public String configPrefix() { return "qqmusic"; }
    public java.net.URI accountUri() { return java.net.URI.create("https://" + domain + "/"); }
    public boolean allows(String host) {
        if (host == null) return false;
        String lower = host.toLowerCase(java.util.Locale.ROOT);
        return lower.equals(domain) || lower.endsWith("." + domain);
    }
}
