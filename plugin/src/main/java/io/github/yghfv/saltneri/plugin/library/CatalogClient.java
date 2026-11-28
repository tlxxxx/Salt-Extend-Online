package io.github.yghfv.saltneri.plugin.library;

/* QQ Music-only catalog facade. The former multi-platform implementation and its
 * Bilibili/NetEase/Kugou/Apple branches are intentionally removed. */

import io.github.yghfv.saltneri.plugin.auth.AccountCredentials;
import io.github.yghfv.saltneri.plugin.auth.AccountPlatform;
import io.github.yghfv.saltneri.plugin.net.RequestScope;
import io.github.yghfv.saltneri.plugin.qqmusic.QqMusicHttp;
import java.io.IOException;
import java.net.URI;
import java.time.Clock;
import java.util.List;

public final class CatalogClient {
    private final QqMusicCatalog qq;

    public CatalogClient(AccountCredentials account) {
        this(account, Clock.systemUTC(), QqMusicHttp::openPinned);
    }

    public CatalogClient(AccountCredentials account, Clock clock, QqMusicHttp.Opener opener) {
        this(account, clock, opener, new QqMusicCatalog.Recommendations());
    }

    CatalogClient(AccountCredentials account, Clock clock, QqMusicHttp.Opener opener,
                  QqMusicCatalog.Recommendations recommendations) {
        if (account != null && account.platform() != AccountPlatform.QQMUSIC) {
            throw new IllegalArgumentException("Only QQ Music accounts are supported");
        }
        this.qq = new QqMusicCatalog(account, clock, opener, recommendations);
    }

    public Catalog.Page load(Catalog.Query query, RequestScope request) throws IOException {
        if (query.platform() != AccountPlatform.QQMUSIC) throw new IOException("Only QQ Music is supported");
        return qq.load(query, request);
    }

    public record CollectionContents(String title, List<Catalog.Item> items, long totalCount) { }

    public CollectionContents loadAll(Catalog.Query query, RequestScope request) throws IOException {
        if (query.platform() != AccountPlatform.QQMUSIC) throw new IOException("Only QQ Music is supported");
        return qq.loadAll(query, request);
    }

    /** Legacy platform cover hooks remain as no-ops so the single-platform UI stays simple. */
    public URI neteaseCover(Catalog.Item item, RequestScope request) throws IOException { return null; }

    public URI collectionCover(Catalog.Query query, RequestScope request) throws IOException { return null; }
}
