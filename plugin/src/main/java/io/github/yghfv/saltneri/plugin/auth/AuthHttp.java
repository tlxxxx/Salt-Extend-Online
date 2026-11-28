package io.github.yghfv.saltneri.plugin.auth;

import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URI;
import java.util.Locale;

/** Shared browser-context validation for QQ login. No platform-specific login exchange remains. */
public final class AuthHttp {
    static final String DEFAULT_USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/132.0.0.0 Safari/537.36";
    @FunctionalInterface public interface Opener { HttpURLConnection open(URI uri, byte[] form) throws IOException; }
    private AuthHttp() { }
    static boolean validUserAgent(String value) {
        return value != null && value.startsWith("Mozilla/5.0 ") && value.length() <= 512
                && value.chars().allMatch(c -> c >= 32 && c <= 126);
    }
}
