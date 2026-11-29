package io.github.yghfv.saltneri.plugin.transport;

import io.github.yghfv.saltneri.plugin.net.MediaRangeProbe;
import io.github.yghfv.saltneri.plugin.net.PinnedHttpsConnection;
import io.github.yghfv.saltneri.plugin.net.RequestScope;
import java.io.EOFException;
import java.io.IOException;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.Set;
import java.util.concurrent.CancellationException;

/** Copies verified media to a user-owned file. Each upstream segment is checked before writing. */
public final class MediaDownload {
    private static final Set<String> FORMATS = Set.of("mp3", "ogg", "flac", "mp4");
    private static final Set<Integer> REDIRECTS = Set.of(301, 302, 303, 307, 308);

    private MediaDownload() { }

    public static Path save(Path directory, String title, String artist, String trackId, String extension, MediaLease lease,
                            RequestScope request) throws IOException {
        return save(directory, title, artist, trackId, extension, lease, request, Clock.systemUTC(), PinnedHttpsConnection::new);
    }

    static Path save(Path directory, String title, String artist, String trackId, String extension, MediaLease lease,
                     RequestScope request, Clock clock, MediaRangeProbe.Opener opener) throws IOException {
        if (!trackId.matches("[A-Za-z0-9]{14}")) throw new IllegalArgumentException("Invalid track identifier");
        if (!FORMATS.contains(extension)) throw new IOException("Unknown audio format");
        String description = artist.isBlank() ? title : artist + " - " + title;
        String safeName = description.replaceAll("[\\p{Cntrl}<>:\"/\\\\|?*]", "_").strip();
        int count = Math.min(70, safeName.codePointCount(0, safeName.length()));
        String basename = safeName.substring(0, safeName.offsetByCodePoints(0, count)) + " [" + trackId + "]";

        check(lease, request, clock);
        Files.createDirectories(directory);
        Path root = directory.toRealPath();
        Path temporary = Files.createTempFile(root, ".salt-", ".part");
        try {
            byte[] buffer = new byte[64 * 1024];
            try (OutputStream output = Files.newOutputStream(temporary)) {
                for (long offset = 0; offset < lease.length(); ) {
                    var range = new ByteRange(offset, Math.min(offset + ByteRange.MAX_REQUEST_BYTES, lease.length()) - 1);
                    copy(range, lease, request, clock, opener, buffer, output);
                    offset = range.last() + 1;
                }
            }
            for (int number = 1; number <= 1000; number++) {
                check(lease, request, clock);
                String suffix = number == 1 ? "" : " (" + number + ")";
                try {
                    return Files.move(temporary, root.resolve(basename + suffix + "." + extension));
                } catch (FileAlreadyExistsException existing) { /* Keep previous downloads. */ }
            }
            throw new IOException("Download filename limit reached");
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    private static void copy(ByteRange range, MediaLease lease, RequestScope request, Clock clock,
                             MediaRangeProbe.Opener opener, byte[] buffer, OutputStream output) throws IOException {
        URI address = lease.uri();
        for (int hop = 0; hop <= 3; hop++) {
            check(lease, request, clock);
            HttpURLConnection connection = opener.open(address);
            request.attach(connection);
            try {
                connection.setInstanceFollowRedirects(false);
                connection.setConnectTimeout(8000);
                connection.setReadTimeout(8000);
                connection.setUseCaches(false);
                connection.setRequestMethod("GET");
                lease.headers().forEach(connection::setRequestProperty);
                connection.setRequestProperty("Accept-Encoding", "identity");
                connection.setRequestProperty("Range", range.requestHeader());
                int status = connection.getResponseCode();
                check(lease, request, clock);
                if (REDIRECTS.contains(status)) {
                    String location = connection.getHeaderField("Location");
                    if (location == null) throw new IOException("Missing media redirect target");
                    try {
                        URI next = address.resolve(location);
                        MediaLease.requireRedirect(lease.platform(), address, next);
                        address = next;
                    } catch (IllegalArgumentException rejected) {
                        throw new IOException("Media redirect rejected");
                    }
                    continue;
                }
                String encoding = connection.getHeaderField("Content-Encoding");
                if (status != 206 || !range.contentHeader(lease.length()).equals(connection.getHeaderField("Content-Range"))
                        || connection.getContentLengthLong() != range.length()
                        || (encoding != null && !encoding.equalsIgnoreCase("identity"))) {
                    throw new IOException("Unexpected download range response");
                }
                try (var input = connection.getInputStream()) {
                    long remaining = range.length();
                    while (remaining > 0) {
                        check(lease, request, clock);
                        int read = input.read(buffer, 0, (int)Math.min(remaining, buffer.length));
                        if (read < 0) throw new EOFException("Truncated download");
                        output.write(buffer, 0, read);
                        remaining -= read;
                    }
                }
                return;
            } finally {
                request.release(connection);
            }
        }
        throw new IOException("Media redirect limit reached");
    }

    private static void check(MediaLease lease, RequestScope request, Clock clock) throws IOException {
        request.check();
        if (!lease.isActive()) throw new CancellationException("Download account retired");
        if (!clock.instant().isBefore(lease.expiresAt())) throw new IOException("Download authorization expired");
    }
}
