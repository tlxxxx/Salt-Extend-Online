package io.github.yghfv.saltneri.plugin.transport;

import io.github.yghfv.saltneri.plugin.net.MediaRangeProbe;
import io.github.yghfv.saltneri.plugin.net.RequestScope;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicBoolean;

public final class MediaDownloadContractTest {
    private static final URI CDN = URI.create("https://dl.stream.qqmusic.qq.com/fixture?vkey=fixture");
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-11-09T00:00:00Z"), ZoneOffset.UTC);
    private static final byte[] DATA = new byte[(int)ByteRange.MAX_REQUEST_BYTES + 17];

    public static void main(String[] args) throws IOException {
        for (int index = 0; index < DATA.length; index++) DATA[index] = (byte)(index % 251);
        Path directory = Files.createTempDirectory("salt-download-test-");
        try {
            List<String> ranges = new ArrayList<>();
            MediaRangeProbe.Opener cdn = uri -> new Response(uri, ranges, false, false, null);
            Path first = save(directory, lease(), cdn);
            Path second = save(directory, lease(), cdn);
            check(first.getParent().equals(directory.toRealPath()) && first.getFileName().toString().contains("_fixture_"));
            check(first.getFileName().toString().endsWith(".ogg") && second.getFileName().toString().endsWith(" (2).ogg"));
            check(!first.equals(second) && Arrays.equals(Files.readAllBytes(first), DATA) && Arrays.equals(Files.readAllBytes(second), DATA));
            check(ranges.equals(List.of("bytes=0-4194303", "bytes=4194304-4194320", "bytes=0-4194303", "bytes=4194304-4194320")));
            for (MediaRangeProbe.Opener broken : List.<MediaRangeProbe.Opener>of(
                    uri -> new Response(uri, ranges, true, false, null),
                    uri -> new Response(uri, ranges, false, true, null),
                    uri -> new Response(uri, ranges, false, false, "https://other.qqmusic.qq.com/fixture.ogg"))) {
                try {
                    save(directory, lease(), broken);
                    throw new AssertionError("Invalid download was published");
                } catch (IOException expected) {
                    try (var files = Files.list(directory)) { check(files.count() == 2); }
                }
            }
            AtomicBoolean active = new AtomicBoolean(true);
            try {
                save(directory, lease().bindTo("retire-fixture", active::get), uri -> {
                    active.set(false);
                    return new Response(uri, ranges, false, false, null);
                });
                throw new AssertionError("Retired account download was published");
            } catch (CancellationException expected) {
                try (var files = Files.list(directory)) { check(files.count() == 2); }
            }
            System.out.println("PASS: exact bytes across ranges, file format and naming, duplicate retention, rejected responses and cancelled download cleanup");
        } finally {
            try (var paths = Files.walk(directory)) {
                for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(path);
            }
        }
    }

    private static MediaLease lease() {
        return new MediaLease(MediaLease.Platform.QQMUSIC, CDN, Map.of("Referer", "https://y.qq.com/"),
                "download-fixture", CLOCK.instant().plusSeconds(600), DATA.length);
    }

    private static Path save(Path directory, MediaLease lease, MediaRangeProbe.Opener opener) throws IOException {
        try (var request = new RequestScope(() -> true)) {
            return MediaDownload.save(directory, "../<fixture>", "Artist", "00123456789abc", "ogg", lease, request, CLOCK, opener);
        }
    }

    private static void check(boolean passed) {
        if (!passed) throw new AssertionError("Download contract failed");
    }

    private static final class Response extends HttpURLConnection {
        private final List<String> ranges;
        private final boolean truncated, wrongLength;
        private final String redirect;
        private ByteRange range;

        Response(URI uri, List<String> ranges, boolean truncated, boolean wrongLength, String redirect) throws IOException {
            super(uri.toURL());
            this.ranges = ranges;
            this.truncated = truncated;
            this.wrongLength = wrongLength;
            this.redirect = redirect;
        }

        @Override public int getResponseCode() {
            String header = getRequestProperty("Range");
            range = ByteRange.parse(header, DATA.length);
            ranges.add(header);
            return redirect == null ? 206 : 302;
        }
        @Override public String getHeaderField(String name) {
            return switch (name) {
                case "Content-Range" -> range.contentHeader(DATA.length);
                case "Location" -> redirect;
                default -> null;
            };
        }
        @Override public long getContentLengthLong() { return range.length() - (wrongLength ? 1 : 0); }
        @Override public InputStream getInputStream() {
            return new ByteArrayInputStream(DATA, (int)range.first(), (int)range.length() - (truncated ? 1 : 0));
        }
        @Override public void disconnect() { }
        @Override public boolean usingProxy() { return false; }
        @Override public void connect() { }
    }
}
