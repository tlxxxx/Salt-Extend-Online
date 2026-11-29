package io.github.yghfv.saltneri.plugin.library;

import io.github.yghfv.saltneri.plugin.auth.AccountCredentials;
import io.github.yghfv.saltneri.plugin.auth.AccountPlatform;
import io.github.yghfv.saltneri.plugin.net.RequestScope;
import io.github.yghfv.saltneri.plugin.qqmusic.QqMusicClient;
import io.github.yghfv.saltneri.plugin.qqmusic.QqMusicClient.Quality;
import io.github.yghfv.saltneri.plugin.qqmusic.QqMusicTarget;
import io.github.yghfv.saltneri.plugin.transport.MediaDownload;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.function.Function;

/** Download tasks own their account and run independently of the current catalog page and queue. */
public final class TrackDownloadController implements AutoCloseable {
    private record Job(QqMusicTarget track, Quality quality, AccountCredentials account) { }

    private final Path directory;
    private final Function<AccountPlatform, AccountCredentials> accounts;
    private final BooleanSupplier permitted;
    private final BiConsumer<String, Boolean> notify;
    private final Set<Job> pending = ConcurrentHashMap.newKeySet();
    private final ThreadPoolExecutor worker = new ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(8), task -> {
                Thread thread = new Thread(task, "salt-qqmusic-download");
                thread.setDaemon(true);
                return thread;
            });
    private volatile boolean closed;

    public TrackDownloadController(Path directory, Function<AccountPlatform, AccountCredentials> accounts,
                                   BooleanSupplier permitted, BiConsumer<String, Boolean> notify) {
        this.directory = directory;
        this.accounts = accounts;
        this.permitted = permitted;
        this.notify = notify;
    }

    public void start(LibraryController.Selection selection, Quality quality) {
        if (selection.platform() != AccountPlatform.QQMUSIC || selection.item().kind() != Catalog.Kind.TRACK) {
            throw new IllegalArgumentException("Select a QQ Music track");
        }
        Job job = new Job(QqMusicTarget.parse(selection.item().target()), quality, selection.account());
        if (!active(job)) throw new CancellationException("Download account changed");
        if (!pending.add(job)) {
            notify.accept("此歌曲的所选音质已在下载队列中。", false);
            return;
        }
        try {
            worker.execute(() -> download(job));
        } catch (RejectedExecutionException busy) {
            pending.remove(job);
            if (!closed) notify.accept("下载队列已满，请稍后再试。", false);
        }
    }

    private boolean active(Job job) {
        return !closed && permitted.getAsBoolean() && accounts.apply(AccountPlatform.QQMUSIC) == job.account()
                && (job.account() == null || job.account().isActive());
    }

    private void download(Job job) {
        try {
            String scope = job.account() == null ? "anonymous:download:" + UUID.randomUUID() : job.account().accountScope();
            QqMusicClient.Resolved audio;
            try (var request = new RequestScope(() -> active(job))) {
                audio = new QqMusicClient(job.account()).resolveDownload(job.track(), job.quality(), scope, request);
            }
            try (var request = new RequestScope(() -> active(job), 300_000)) {
                request.check();
                notify.accept("正在下载「" + audio.metadata().title() + "」· " + job.quality().label(), true);
                Path file = MediaDownload.save(directory, audio.metadata().title(), audio.metadata().artist(),
                        job.track().mid(), audio.extension(), audio.lease(), request);
                if (active(job)) notify.accept("已保存到 Downloads\\Salt-Extend-Online\n" + file.getFileName(), true);
            } finally {
                audio.lease().release();
            }
        } catch (RequestScope.DeadlineExceeded timeout) {
            if (active(job)) notify.accept("下载超时，请重试。", false);
        } catch (CancellationException cancelled) {
            if (!closed && permitted.getAsBoolean()) notify.accept("账号状态已变更，下载已取消。", false);
        } catch (QqMusicClient.TrackUnavailable unavailable) {
            if (active(job)) notify.accept("当前账号或歌曲没有该音质的完整音轨可供下载。", false);
        } catch (IOException | RuntimeException failure) {
            if (active(job)) notify.accept("下载失败，请检查网络和下载目录后重试。", false);
        } finally {
            pending.remove(job);
        }
    }

    @Override public void close() {
        closed = true;
        worker.shutdownNow();
        pending.clear();
    }
}
