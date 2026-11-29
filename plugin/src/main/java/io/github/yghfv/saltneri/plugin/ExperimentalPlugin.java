package io.github.yghfv.saltneri.plugin;

import com.xuncorp.spw.workshop.api.PluginContext;
import com.xuncorp.spw.workshop.api.PluginPermission;
import com.xuncorp.spw.workshop.api.SpwPlugin;
import com.xuncorp.spw.workshop.api.WorkshopApi;
import com.xuncorp.spw.workshop.api.config.ConfigHelper;
import com.xuncorp.spw.workshop.api.config.ConfigManager;
import io.github.yghfv.saltneri.plugin.auth.AccountPlatform;
import io.github.yghfv.saltneri.plugin.auth.AccountLoginController;
import io.github.yghfv.saltneri.plugin.auth.EncryptedAccountStore;
import io.github.yghfv.saltneri.plugin.ui.NativeDesk;
import io.github.yghfv.saltneri.plugin.ui.SaltNativeUi;
import io.github.yghfv.saltneri.plugin.host.Salt1193DiagnosticRuntime;
import io.github.yghfv.saltneri.plugin.host.Salt1193Probe;
import io.github.yghfv.saltneri.plugin.library.*;
import io.github.yghfv.saltneri.plugin.auth.AccountCredentials;
import io.github.yghfv.saltneri.plugin.transport.MediaLease;
import io.github.yghfv.saltneri.plugin.diagnostics.DiagnosticExport;
import io.github.yghfv.saltneri.plugin.diagnostics.DiagnosticExport.Flag;
import io.github.yghfv.saltneri.plugin.diagnostics.DiagnosticExport.Counter;
import java.io.IOException;
import java.util.function.Consumer;

/** Separate opt-in artifact. Native UI hooks do not start network requests or playback. */
public final class ExperimentalPlugin extends SpwPlugin {
    private static volatile ExperimentalPlugin active;
    private volatile Salt1193Probe.Result profile;
    private volatile String status = "Experimental plugin disabled.";
    private volatile Salt1193DiagnosticRuntime runtime;
    private volatile boolean stopped = true;
    private volatile Object generation;
    private io.github.yghfv.saltneri.plugin.host.DeferredPluginStartup startup;
    private volatile io.github.yghfv.saltneri.plugin.host.DeferredNativeActivation nativeActivation;
    private io.github.yghfv.saltneri.plugin.host.DeferredPluginStartup supportStartup;
    private boolean retiring;
    private volatile boolean supportReady;
    private volatile boolean startupReady;
    private volatile DiagnosticExport diagnosticExport;
    private ConfigManager configManager;
    private Consumer<ConfigHelper> configListener;
    private volatile AccountLoginController qqmusicLogin;
    private volatile OnlinePlaybackController online;
    private TrackDownloadController downloads;
    private volatile LibraryController library;
    private volatile SaltNativeUi nativeUi;
    private NativeDesk desk;
    private volatile io.github.yghfv.saltneri.plugin.host.SavedTrackStore savedTracks;
    private SavedPlaylistController savedPlaylists;
    private PlatformPlaylistController platformPlaylists;
    private java.util.concurrent.ScheduledExecutorService savedRestore;
    private io.github.yghfv.saltneri.plugin.host.SavedPlaybackRecovery savedRecovery;
    private io.github.yghfv.saltneri.plugin.host.SavedStartupPreparation startupPreparation;
    private io.github.yghfv.saltneri.plugin.host.WindowsMediaIdentity mediaIdentity;
    private volatile String mediaIdentityStatus="not registered";
    private volatile PlaybackSettings settings=PlaybackSettings.DEFAULT;
    private io.github.yghfv.saltneri.plugin.ui.NavigationPreferences navigationPreferences;
    private void applySettings(ConfigHelper config) {
        io.github.yghfv.saltneri.plugin.net.SourceProxySettings.configure(key->config.get(key,"direct"));
        PlaybackSettings previous=settings;
        settings=PlaybackSettings.parse(config.get("qqmusic.quality","standard"),config.get("cache.limitMiB","2048"),config.get("cover.mode","fit"));
        Salt1193DiagnosticRuntime current=runtime; if(current!=null) current.cacheLimit(settings.cacheBytes());
        LibraryController catalog=library; if(catalog!=null) catalog.pageLimit(CatalogPaging.parse(config.get("catalog.pageLimit","30")));
        SaltNativeUi ui=nativeUi; if(ui!=null) applySidebarSettings(ui,config);
        if(!previous.qualityKey().equals(settings.qualityKey()) && online!=null)
            online.invalidate("Playback preferences changed; prepare again explicitly.");
    }
    private void applySidebarSettings(SaltNativeUi ui,ConfigHelper config) {
        var hidden=new java.util.HashSet<String>();
        for(String button:io.github.yghfv.saltneri.plugin.ui.SidebarPolicy.BUTTONS)
            if(!config.get("ui.sidebar."+button,true))hidden.add(button);
        ui.sidebarSettings(config.get("ui.sidebarOptimization",false),config.get("ui.hiddenSidebar",false),config.get("ui.hideSidebarToggle",false),hidden);
        ui.configuration(configManager,navigationPreferences);
        ui.settingsChanged(this::applySettings);
    }

    public ExperimentalPlugin(PluginContext context) { super(context); }

    @Override public synchronized void start() {
        if (!stopped) return;
        if(retiring)throw new IllegalStateException("Previous plugin generation still retiring");
        io.github.yghfv.saltneri.plugin.ui.NativeWindowCallbackRetention.capture();
        stopped = false;
        diagnosticExport = new DiagnosticExport(ExperimentalPlugin.class.getClassLoader());
        active = this;
        Object started = new Object(); generation = started;
        startupReady = false;
        supportReady = false;
        status = "Checking native UI capabilities; no network or queue changes.";
        // Bounded bytecode registrations must precede the host's disk-queue restore.
        // It performs no persistence, network access, native audio work or AWT wait.
        ensureStartupPreparation();
        startup = new io.github.yghfv.saltneri.plugin.host.DeferredPluginStartup(this, () -> {
            if (generation != started || stopped) return;
            initialize(started);
            requestNativeActivation(started);
        }, failure -> status = "Plugin initialization failed (" + failure.getClass().getSimpleName() + "); restart Salt to retry.");
    }
    private void ensureStartupPreparation() {
        if(startupPreparation!=null || !"1.19.3".equals(getPluginContext().getSpwVersion()) || !granted())return;
        try {
            Object owner=generation;
            startupPreparation=new io.github.yghfv.saltneri.plugin.host.SavedStartupPreparation(
                    io.github.yghfv.saltneri.plugin.host.SavedStartupPreparation.defaultDirectory(),
                    io.github.yghfv.saltneri.plugin.host.SavedStartupPreparation.nativeHost(WorkshopApi.class.getClassLoader()),
                    io.github.yghfv.saltneri.plugin.host.Salt1193EngineLink.hooks(WorkshopApi.hookRegistrar()),
                    ()->generation==owner && granted());
        } catch(ReflectiveOperationException | RuntimeException | LinkageError unsupported) {
            status="Saved startup selection binding unavailable ("+unsupported.getClass().getSimpleName()+")";
        }
    }
    private void requestNativeActivation(Object started) {
        nativeActivation=new io.github.yghfv.saltneri.plugin.host.DeferredNativeActivation(this,
                ()->generation==started && !stopped,this::granted,
                ()->nativeUi!=null && nativeUi.available(),this::ensureNativeUi,snapshot->{
                    if(snapshot.phase()==io.github.yghfv.saltneri.plugin.host.DeferredNativeActivation.Phase.INSTALLING) {
                        status="正在后台安装模组界面，请稍候。";
                    } else if(snapshot.phase()==io.github.yghfv.saltneri.plugin.host.DeferredNativeActivation.Phase.WAITING_PERMISSION) {
                        status="请在模组管理中授予 CLASS_TRANSFORM 权限，再重新启用模组。";
                        if(snapshot.attempts()==30)toast(status,WorkshopApi.Ui.ToastType.Warning);
                        if(nativeActivation!=null && nativeActivation.finished())startupReady=true;
                    } else if(snapshot.phase()==io.github.yghfv.saltneri.plugin.host.DeferredNativeActivation.Phase.READY) {
                        startupReady=true;
                        if(supportStartup==null) supportStartup=new io.github.yghfv.saltneri.plugin.host.DeferredPluginStartup(
                                this,()->{},()->initializeSupport(started),
                                failure->{supportReady=true;status="后台播放准备失败（"+failure.getClass().getSimpleName()+"），请导出诊断日志。";});
                    } else if(snapshot.phase()==io.github.yghfv.saltneri.plugin.host.DeferredNativeActivation.Phase.FAILED) {
                        startupReady=true;
                        status="模组界面安装失败（"+snapshot.failure().name()+"），请导出诊断日志。";
                        toast(status,WorkshopApi.Ui.ToastType.Error);
                    }
                });
    }
    /** The startup worker holds the lifecycle monitor, so stop drains it before PF4J closes our loader. */
    private void initialize(Object started) {
        configManager = WorkshopApi.manager().createConfigManager();
        ConfigHelper initialConfig = configManager.getConfig();
        navigationPreferences=new io.github.yghfv.saltneri.plugin.ui.NavigationPreferences(initialConfig);
        applySettings(initialConfig);
        EncryptedAccountStore accounts = new EncryptedAccountStore(configManager.getConfig().getConfigPath().getParent());
        qqmusicLogin = new AccountLoginController(AccountPlatform.QQMUSIC, this::granted, accounts, () -> accountChanged(AccountPlatform.QQMUSIC));
        online = new OnlinePlaybackController(this::credentials, this::granted, this::adapterArmed, new OnlinePlaybackController.Player() {
            public void play(OnlinePlaybackController.Audio audio, java.util.function.BooleanSupplier active) throws Exception {
                submit(audio, active, OnlinePlaybackController.QueueAction.PLAY);
            }
            public void insert(OnlinePlaybackController.Audio audio, java.util.function.BooleanSupplier active, OnlinePlaybackController.QueueAction action) throws Exception {
                submit(audio, active, action);
            }
            private void submit(OnlinePlaybackController.Audio audio, java.util.function.BooleanSupplier activeAccount, OnlinePlaybackController.QueueAction action) throws Exception {
            Salt1193DiagnosticRuntime current = runtime;
            if (current == null || current.isClosed()) throw new IllegalStateException("Arm the adapter first");
            current.submitOnline(audio,activeAccount,action);
            String notice=audio.selectedQualityNotice();
            if(!notice.isEmpty() && activeAccount.getAsBoolean()) javax.swing.SwingUtilities.invokeLater(()->{
                if(activeAccount.getAsBoolean()) toast(notice,WorkshopApi.Ui.ToastType.Warning);
            });
            }
        },()->settings);
        OnlinePlaybackController startedOnline = online;
        library = new LibraryController(this::credentials, this::granted, startedOnline::prepare,
                () -> startedOnline.invalidate("\u5217\u8868\u5df2\u5207\u6362\uff0c\u8bf7\u9009\u62e9\u66f2\u76ee\u51c6\u5907\u97f3\u8f68\uff08\u672a\u64ad\u653e\uff09"));
        library.pageLimit(CatalogPaging.parse(initialConfig.get("catalog.pageLimit","30")));
        desk = new NativeDesk(library, online, platform -> login(platform).snapshot(), (platform, operation) -> {
            try { nativeAction(platform, operation); }
            catch (RuntimeException failure) { throw failure; }
            catch (Exception failure) { throw new IllegalStateException("Native action failed", failure); }
        }, () -> generation == started && granted());
        desk.cookieLogin((platform,cookie)->{
            synchronized(ExperimentalPlugin.this) {
                if(generation!=started || !granted())throw new java.util.concurrent.CancellationException();
                if(nativeUi!=null)nativeUi.cancelPendingLogin(platform);
                login(platform).startCookieLogin(cookie,true);
            }
        });
        desk.errorToast(text -> toast(text,WorkshopApi.Ui.ToastType.Error));
        var downloadDirectory=java.nio.file.Path.of(System.getProperty("user.home"),"Downloads","Salt-Extend-Online");
        downloads=new TrackDownloadController(downloadDirectory,this::credentials,()->generation==started && granted(),
                (message,success)->javax.swing.SwingUtilities.invokeLater(()->{
                    if(generation==started && granted())
                        toast(message,success?WorkshopApi.Ui.ToastType.Success:WorkshopApi.Ui.ToastType.Error);
                }));
        desk.downloads(downloads);
        platformPlaylists=new PlatformPlaylistController(new PlatformPlaylistGateway(),this::credentials,
                ()->generation==started && granted(),library::currentRow,library::playlistsChanged,
                text->toast(text,text.startsWith("已")?WorkshopApi.Ui.ToastType.Success:WorkshopApi.Ui.ToastType.Error));
        desk.platformPlaylists(platformPlaylists);
        desk.coverMode(()->settings.coverMode());
        desk.platformHome(navigationPreferences::platformHome);
        desk.preferences(new io.github.yghfv.saltneri.plugin.ui.CatalogPreferences(configManager.getConfig("catalog-ui.json")));
        desk.playlistPlayer(list -> startedOnline.playPlaylist(list, () -> {
            try { arm(); } catch(Exception failure) { throw new IllegalStateException("Adapter unavailable"); }
        }, (playlist,valid) -> {
            Salt1193DiagnosticRuntime current=runtime;
            if(current==null) throw new IllegalStateException("Adapter unavailable");
            current.playPlaylist(playlist,valid);
        }));
        configListener = config -> {
            applySettings(config);
            boolean remember = true;
            if (qqmusicLogin != null) qqmusicLogin.setRememberEnabled(remember);
        };
        configManager.addConfigChangeListener(configListener);
    }
    /** Slow persistence, playback bindings and shell registration cannot delay sidebar activation. */
    private void initializeSupport(Object started) {
        if(generation!=started || !granted())return;
        profile = Salt1193Probe.inspect(WorkshopApi.class.getClassLoader(),
                getPluginContext().getSpwVersion(), getPluginContext().getSpwChannel().name());
        try {
            var store=new io.github.yghfv.saltneri.plugin.host.SavedTrackStore(configManager.getConfig().getConfigPath().getParent().resolve("saved-online-tracks"));
            synchronized(this) {
                if(generation!=started || !granted()){store.close();return;}
                savedTracks=store;
            }
            var gateway=new io.github.yghfv.saltneri.plugin.host.SaltPlaylistGateway(WorkshopApi.class.getClassLoader());
            savedPlaylists=new SavedPlaylistController(new SavedPlaylistController.Gateway() {
                public java.util.List<io.github.yghfv.saltneri.plugin.host.SaltPlaylistGateway.Choice> choices() throws Exception {return gateway.choices();}
                public void add(OnlinePlaybackController.Target target,Catalog.Item row,io.github.yghfv.saltneri.plugin.host.SaltPlaylistGateway.Choice choice,java.util.function.BooleanSupplier valid) throws Exception {
                    if(!valid.getAsBoolean()) throw new java.util.concurrent.CancellationException();
                    io.github.yghfv.saltneri.plugin.host.SavedTrackStore store;
                    synchronized(ExperimentalPlugin.this) {
                        if(generation!=started || !granted()) throw new java.util.concurrent.CancellationException();
                        store=savedTracks;
                    }
                    var entry=store.save(target,row);
                    synchronized(ExperimentalPlugin.this) {
                        if(generation!=started || !granted() || savedTracks!=store)throw new java.util.concurrent.CancellationException();
                        arm();
                    }
                    gateway.add(entry,choice,valid);
                }
            },()->generation==started && granted());
            desk.savedPlaylists(savedPlaylists);
        } catch(Exception failure) { status="Native saved playlists unavailable ("+failure.getClass().getSimpleName()+")"; }
        if(generation!=started || !granted())return;
        try { activateNativeFeatures(started); }
        catch(Exception | LinkageError failure) {status="Native playback support unavailable ("+failure.getClass().getSimpleName()+")";}
        if(generation!=started || !granted())return;
        supportReady=true;
        if(savedTracks!=null && !savedTracks.entries().isEmpty()) {
            synchronized(this) {
                if(generation!=started || !granted())return;
            savedRestore=java.util.concurrent.Executors.newSingleThreadScheduledExecutor(r->{Thread t=new Thread(r,"salt-online-playlist-restore");t.setDaemon(true);return t;});
            var attempts=new java.util.concurrent.atomic.AtomicInteger();
            savedRestore.scheduleWithFixedDelay(()->{
                synchronized(ExperimentalPlugin.this) {
                    if(generation!=started || stopped) return;
                    try { arm(); savedRestore.shutdown(); }
                    catch(Exception | LinkageError failure) {
                        if(attempts.incrementAndGet()>=60) {status="Saved playlist playback adapter unavailable; reopen the plugin page and retry.";savedRestore.shutdown();}
                    }
                }
            },0,1,java.util.concurrent.TimeUnit.SECONDS);
            }
        }
    }
    private void activateNativeFeatures(Object started) throws Exception {
        if(generation!=started || !granted())throw new SecurityException("Native activation no longer permitted");
        if(savedRecovery==null && savedTracks!=null && profile.matched()) try {
            savedRecovery=new io.github.yghfv.saltneri.plugin.host.SavedPlaybackRecovery(
                    io.github.yghfv.saltneri.plugin.host.SavedPlaybackRecovery.nativeHost(WorkshopApi.class.getClassLoader(),profile),
                    io.github.yghfv.saltneri.plugin.host.Salt1193EngineLink.hooks(WorkshopApi.hookRegistrar()),
                    ()->generation==started && granted(),savedTracks::owns,()->{
                        if(!adapterArmed()) try {arm();} catch(Exception failure) {throw new IllegalStateException("Playback adapter unavailable");}
                    });
        } catch(ReflectiveOperationException | RuntimeException failure) {status="Saved playback recovery unavailable";}
        if(generation!=started || !granted())return;
        supportReady=true;
        if(mediaIdentity==null) {
            try {
                mediaIdentity=io.github.yghfv.saltneri.plugin.host.WindowsMediaIdentity.install();
                mediaIdentityStatus=mediaIdentity==null?"not Windows":"Salt Player for Windows (Start Menu registered; restart for shell refresh)";
            }
            catch(RuntimeException | LinkageError failure) { mediaIdentityStatus="registration failed: "+failure.getClass().getSimpleName(); }
        }
    }

    private boolean granted() {
        return !stopped && WorkshopApi.manager().isPermissionGranted(PluginPermission.CLASS_TRANSFORM);
    }
    private void accountChanged(AccountPlatform platform) {
        OnlinePlaybackController player = online; if (player != null) player.accountChanged(platform);
        LibraryController browser = library; if (browser != null) browser.accountChanged(platform);
        Salt1193DiagnosticRuntime currentRuntime = runtime;
        if (currentRuntime != null) currentRuntime.revokePlatform(MediaLease.Platform.valueOf(platform.name()));
        AccountCredentials account = credentials(platform);
        int vip = account == null ? 0 : account.profile().vipType();
        if (vip > 0 && configManager != null) {
            try {
                ConfigHelper config = configManager.getConfig();
                if ("standard".equals(config.get("qqmusic.quality", "standard"))) {
                    String quality = vip >= 2 ? "master" : "lossless";
                    config.set("qqmusic.quality", quality);
                    if (config.save()) {
                        applySettings(config);
                        status = "已识别 QQ 音乐会员，自动切换至" + (vip >= 2 ? "臻品母带" : "无损") + "音质。";
                        toast(status, WorkshopApi.Ui.ToastType.Success);
                    }
                }
            } catch (RuntimeException ignored) { }
        }
    }
    private AccountLoginController login(AccountPlatform platform) {
        if (platform != AccountPlatform.QQMUSIC) throw new IllegalArgumentException("Only QQ Music is supported");
        return qqmusicLogin;
    }
    private AccountCredentials credentials(AccountPlatform platform) { AccountLoginController controller = login(platform); return controller == null ? null : controller.credentials(); }
    private boolean adapterArmed() { Salt1193DiagnosticRuntime current = runtime; return current != null && !current.isClosed(); }
    private synchronized void ensureNativeUi() throws Exception {
        if (stopped || !granted()) throw new SecurityException("Experimental permission required");
        ensureStartupPreparation();
        if (nativeUi == null || !nativeUi.available()) {
            if(javax.swing.SwingUtilities.isEventDispatchThread()) {
                startupReady=false;
                if(nativeActivation!=null)nativeActivation.close();
                requestNativeActivation(generation);
                throw new IllegalStateException("Native UI repair scheduled in background");
            }
            if (nativeUi != null) nativeUi.close();
            Object owner = generation;
            nativeUi = new SaltNativeUi(WorkshopApi.class.getClassLoader(), WorkshopApi.hookRegistrar(), desk,
                    () -> generation == owner && granted());
            applySidebarSettings(nativeUi,configManager.getConfig());
        }
        status = "Salt native UI installed; playback support prepares in background.";
        boolean remember = true;
        qqmusicLogin.restoreOnStartup(remember);
    }
    private synchronized void openListeningDesk() throws Exception {
        ensureNativeUi(); nativeUi.open(AccountPlatform.QQMUSIC);
        status = "\u5df2\u8bf7\u6c42\u8fdb\u5165 QQ \u97f3\u4e50\uff1b\u9875\u9762\u51fa\u73b0\u540e\u9009\u62e9\u680f\u76ee\u3002\u4e0d\u6253\u5f00\u6d4f\u89c8\u5668\u3002";
    }
    private synchronized void reinstallNativeUi() throws Exception {
        ensureNativeUi();
        nativeUi.repairSidebar();
    }
    public static void openSidebarSettings() {
        openSettings(io.github.yghfv.saltneri.plugin.ui.SettingsCatalog.Page.SIDEBAR);
    }
    public static void openQualitySettings() {openSettings(io.github.yghfv.saltneri.plugin.ui.SettingsCatalog.Page.QUALITY);}
    public static void openProxySettings() {openSettings(io.github.yghfv.saltneri.plugin.ui.SettingsCatalog.Page.PROXY);}
    public static void openHomeSettings() {openSettings(io.github.yghfv.saltneri.plugin.ui.SettingsCatalog.Page.HOME);}
    private static void openSettings(io.github.yghfv.saltneri.plugin.ui.SettingsCatalog.Page page) {
        ExperimentalPlugin plugin=active;
        if(plugin==null)return;
        if(!plugin.startupReady) {toast(plugin.status,WorkshopApi.Ui.ToastType.Warning);return;}
        try {plugin.ensureNativeUi();plugin.nativeUi.openConfiguration(page);}
        catch(Exception failure) {toast("Sidebar settings unavailable",WorkshopApi.Ui.ToastType.Error);}
    }
    private synchronized void startLogin(AccountPlatform platform) throws Exception {
        ensureNativeUi(); nativeUi.requestLogin(platform);
        status = platform.label()
                + "\uff1a\u5df2\u8bf7\u6c42\u626b\u7801\u9875\uff1b\u9875\u9762\u51fa\u73b0\u540e\u624d\u7533\u8bf7\u4e8c\u7ef4\u7801\u3002";
    }
    private synchronized void nativeAction(AccountPlatform platform, NativeDesk.Action operation) throws Exception {
        if (stopped || !granted()) throw new SecurityException("Experimental permission required");
        switch (operation) {
            case LOGIN -> login(platform).start(true);
            case WX_LOGIN -> login(platform).startWechat(true);
            case WEB_LOGIN -> login(platform).startWebLogin(true);
            case AUTO_COOKIE -> login(platform).startAutoCookie(true);
            case RESTORE -> restoreLogin(platform);
            case LOGOUT -> logout(platform);
            case CANCEL_LOGIN -> login(platform).cancelLogin();
            case SWITCH_ACCOUNT -> { logout(platform); login(platform).start(true); }
            case ARM -> arm();
            case STOP -> disarm();
        }
    }
    private synchronized void restoreLogin(AccountPlatform platform) {
        if (stopped || !granted()) throw new SecurityException("Experimental permission required");
        login(platform).restoreSaved(); status = platform + " explicit secure restore/account check running in background.";
    }
    private synchronized void logout(AccountPlatform platform) {
        if (stopped) throw new IllegalStateException("Plugin disabled");
        if (nativeUi != null) nativeUi.cancelPendingLogin(platform);
        login(platform).logout(); status = platform + " plugin account cleared. Check status for saved-file deletion result.";
    }
    private synchronized void cancelPendingLogins() {
        if (nativeUi != null) nativeUi.cancelPendingLogin(null);
        if (qqmusicLogin != null) qqmusicLogin.cancelLogin();
        status = "Pending QR logins cancelled; verified memory accounts, if any, remain. Use explicit logout to remove them.";
    }

    private synchronized void arm() throws IOException, ReflectiveOperationException {
        if (stopped) throw new IllegalStateException("Plugin disabled");
        if(!supportReady)throw new IllegalStateException("Playback support still preparing");
        if (profile == null || !profile.matched()) throw new IllegalStateException("Required playback capabilities unavailable");
        if (!granted()) throw new SecurityException("CLASS_TRANSFORM not granted");
        if (runtime == null || runtime.isClosed()) {
            runtime = Salt1193DiagnosticRuntime.open(WorkshopApi.class.getClassLoader(), profile,
                    WorkshopApi.hookRegistrar(), this::granted);
            runtime.settings(()->settings); runtime.accounts(this::credentials); runtime.cacheLimit(settings.cacheBytes());
            runtime.errorToast(text->toast(text,WorkshopApi.Ui.ToastType.Error));
        }
        if(savedTracks!=null) runtime.savedTracks(savedTracks,new io.github.yghfv.saltneri.plugin.host.SavedTrackSession.Resolver() {
            public Object revision(AccountPlatform platform) {return java.util.Arrays.asList(credentials(platform),settings.qualityKey());}
            public OnlinePlaybackController.Audio resolve(io.github.yghfv.saltneri.plugin.host.SavedTrackStore.Entry entry,io.github.yghfv.saltneri.plugin.net.RequestScope request) throws Exception {
                AccountCredentials account=credentials(entry.target().platform());
                return OnlinePlaybackController.resolveAudio(account,entry.target(),account==null?"anonymous:saved:"+java.util.UUID.randomUUID():account.accountScope(),request,settings,entry.quality());
            }
            public io.github.yghfv.saltneri.plugin.host.OnlineLyrics.Source lyrics(io.github.yghfv.saltneri.plugin.host.SavedTrackStore.Entry entry) {
                return request->new io.github.yghfv.saltneri.plugin.qqmusic.QqMusicClient(credentials(AccountPlatform.QQMUSIC))
                        .lyrics(io.github.yghfv.saltneri.plugin.qqmusic.QqMusicTarget.parse(entry.target().id()),request);
            }
        });
        status = "QQ Music adapter armed. No audio enqueued; lyrics load only for owned playing items.";
    }

    private synchronized void play() throws ReflectiveOperationException {
        if (stopped || runtime == null || runtime.isClosed()) throw new IllegalStateException("Arm the adapter first");
        runtime.playTone();
        status = "2-second local test tone submitted to Salt. This changes playback; audible success must be checked manually.";
    }

    private synchronized void disarm() {
        try {
            if (online != null) online.invalidate("Experimental playback stopped; prepare again explicitly.");
            if (runtime != null) runtime.close();
        }
        finally { runtime = null; status = "Adapter stopped; host queue left unchanged. Cached audio may briefly drain."; }
    }

    @Override public void stop() {
        io.github.yghfv.saltneri.plugin.ui.NativeWindowCallbackRetention.capture();
        io.github.yghfv.saltneri.plugin.host.DeferredPluginStartup initial, support;
        io.github.yghfv.saltneri.plugin.host.DeferredNativeActivation activation;
        synchronized(this) {
            if(retiring || stopped)return;
            retiring=true;
            stopped=true;generation=null;startupReady=false;supportReady=false;
            initial=startup;startup=null;
            support=supportStartup;supportStartup=null;
            activation=nativeActivation;nativeActivation=null;
        }
        try {
            if(initial!=null)initial.close();
            if(activation!=null)activation.close();
            // Support can need this monitor to discard a result. Never retain it while draining.
            if(support!=null)support.close();
        } finally {
            synchronized(this) {
                try { cleanup(); }
                finally {retiring=false;}
            }
        }
    }
    private void cleanup() {
        if(downloads!=null) {downloads.close();downloads=null;}
        DiagnosticExport exporter=diagnosticExport;
        diagnosticExport=null;
        if(exporter!=null) exporter.close();
        io.github.yghfv.saltneri.plugin.net.SourceProxySettings.reset();
        if(savedRecovery!=null) {savedRecovery.close();savedRecovery=null;}
        if(startupPreparation!=null) {startupPreparation.close();startupPreparation=null;}
        if(savedRestore!=null) {savedRestore.shutdownNow();savedRestore=null;}
        if(savedPlaylists!=null) {savedPlaylists.close();savedPlaylists=null;}
        if(platformPlaylists!=null) {platformPlaylists.close();platformPlaylists=null;}
        if(mediaIdentity!=null) { mediaIdentity.close(); mediaIdentity=null; }
        try { disarm(); }
        finally {
            try {
                if (nativeUi != null) { nativeUi.close(); nativeUi = null; }
                desk = null;
                if (library != null) { library.close(); library = null; }
                if (online != null) { online.close(); online = null; }
                if (savedTracks != null) {savedTracks.close();savedTracks=null;}
                if (qqmusicLogin != null) { qqmusicLogin.close(); qqmusicLogin = null; }
                if (configManager != null && configListener != null) configManager.removeConfigChangeListener(configListener);
            } finally {
                configManager = null; configListener = null;
                if (active == this) active = null;
                profile = null; status = "Experimental plugin disabled.";
            }
        }
    }

    @FunctionalInterface private interface Action { void run(ExperimentalPlugin plugin) throws Exception; }
    private static void action(Action action) { action(action, false); }
    private static void action(Action action, boolean includeResolution) {
        ExperimentalPlugin plugin = active;
        if (plugin == null) { toast("Experimental plugin disabled.", WorkshopApi.Ui.ToastType.Warning); return; }
        // An early settings click must never wait on reflection, disk IO or hook installation.
        if (!plugin.startupReady) { toast(plugin.status, WorkshopApi.Ui.ToastType.Warning); return; }
        try {
            action.run(plugin);
            String detail = plugin.status;
            OnlinePlaybackController online = plugin.online;
            if (includeResolution && online != null) detail += "\n" + online.snapshot().get("status");
            if (includeResolution && plugin.qqmusicLogin != null) detail += "\nQQ Music: " + plugin.qqmusicLogin.snapshot().status();
            toast(detail, WorkshopApi.Ui.ToastType.Warning);
        }
        catch (SecurityException denied) { toast("CLASS_TRANSFORM permission is required. The action was stopped.", WorkshopApi.Ui.ToastType.Error); }
        catch (Exception | LinkageError failure) {
            // Exceptions may contain host paths or future platform data; show only a safe category.
            toast("Experimental action failed: " + failure.getClass().getSimpleName() + ". Check host profile and permissions.",
                    WorkshopApi.Ui.ToastType.Error);
        }
    }
    private static void toast(String text, WorkshopApi.Ui.ToastType type) { WorkshopApi.ui().toast(text, type); }
    public static void showStatus() { action(plugin -> {
        Salt1193DiagnosticRuntime runtime = plugin.runtime;
        if (runtime != null && runtime.isClosed()) plugin.status = "Adapter closed, possibly due to permission revocation.";
        SaltNativeUi ui = plugin.nativeUi;
        plugin.status = (ui == null ? "Native UI: not installed" : ui.diagnostics())
                + "\nQQMusic=" + (plugin.qqmusicLogin == null ? "OFF" : plugin.qqmusicLogin.snapshot().phase().name())
                + ", adapter=" + plugin.adapterArmed()
                + "\nWindows media app: " + plugin.mediaIdentityStatus;
    }); }
    /** Available even while startup is pending; collecting diagnostics must never wait on initialization. */
    public static void exportLogs() {
        ExperimentalPlugin plugin = active;
        DiagnosticExport exporter=plugin==null?null:plugin.diagnosticExport;
        if (exporter == null) { toast("模组尚未启用，无法导出诊断日志。", WorkshopApi.Ui.ToastType.Warning); return; }
        try {
            String appData = System.getenv("APPDATA");
            java.nio.file.Path source = appData == null ? java.nio.file.Path.of(System.getProperty("user.home"), "AppData", "Roaming", "Salt Player for Windows", "logs.txt")
                    : java.nio.file.Path.of(appData, "Salt Player for Windows", "logs.txt");
            java.nio.file.Path directory = java.nio.file.Path.of(System.getProperty("user.home"), "Downloads", "Salt-Extend-Diagnostics");
            if (!exporter.start(source, directory, plugin::exportState,
                    filename -> toast("诊断日志已导出到用户目录下的 Downloads\\Salt-Extend-Diagnostics\\" + filename, WorkshopApi.Ui.ToastType.Success),
                    () -> toast("诊断日志导出失败，请检查下载目录的写入权限后重试。", WorkshopApi.Ui.ToastType.Error))) {
                toast("诊断日志正在导出，请稍候。", WorkshopApi.Ui.ToastType.Warning);
            } else toast("正在后台导出脱敏诊断日志…", WorkshopApi.Ui.ToastType.Warning);
        } catch (RuntimeException failure) { toast("无法创建诊断导出任务，请检查下载目录。", WorkshopApi.Ui.ToastType.Error); }
    }
    private DiagnosticExport.State exportState() {
        var flags = new java.util.EnumMap<Flag,Boolean>(Flag.class);
        var counters = new java.util.EnumMap<Counter,Long>(Counter.class);
        var phases = new java.util.EnumMap<AccountPlatform,AccountLoginController.Phase>(AccountPlatform.class);
        flags.put(Flag.STARTUP_READY,startupReady);
        flags.put(Flag.PLAYBACK_SUPPORT_READY,supportReady);
        flags.put(Flag.STOPPED,stopped);
        Salt1193Probe.Result hostProfile=profile;
        flags.put(Flag.HOST_MATCHED,hostProfile!=null && hostProfile.matched());
        flags.put(Flag.CLASS_TRANSFORM_GRANTED,granted());
        flags.put(Flag.ADAPTER_PRESENT,runtime!=null);
        SaltNativeUi ui=nativeUi;
        flags.put(Flag.UI_PRESENT,ui!=null);
        if(ui!=null) {
            var s=ui.exportState();
            flags.put(Flag.UI_BOUND,s.bound());
            flags.put(Flag.LOGIN_PENDING,s.loginPending());
            counters.put(Counter.UI_DISPATCHED,(long)s.dispatched());
            counters.put(Counter.UI_SELECTED,(long)s.selected());
            counters.put(Counter.UI_RENDERED,(long)s.rendered());
        }
        PlaybackSettings currentSettings=settings;
        counters.put(Counter.CACHE_MIB,currentSettings.cacheBytes()/PlaybackSettings.MIB);
        for(AccountPlatform platform:AccountPlatform.values()) {
            AccountLoginController account=qqmusicLogin;
            if(account!=null) phases.put(platform,account.diagnosticPhase());
        }
        var activation=nativeActivation;
        return new DiagnosticExport.State(getPluginContext().getPluginVersion(),getPluginContext().getSpwVersion(),flags,counters,phases,
                activation==null?null:activation.snapshot());
    }
    public static void openLibrary() { action(ExperimentalPlugin::openListeningDesk); }
    public static void installNativeUi() { action(ExperimentalPlugin::reinstallNativeUi); }
    public static void playPrepared() { action(plugin -> {
        plugin.online.play((String)plugin.online.snapshot().get("token")); plugin.status = (String)plugin.online.snapshot().get("status");
    }); }
    public static void loginQqMusic() { action(plugin -> plugin.startLogin(AccountPlatform.QQMUSIC)); }
    public static void restoreQqMusic() { action(plugin -> plugin.restoreLogin(AccountPlatform.QQMUSIC)); }
    public static void logoutQqMusic() { action(plugin -> plugin.logout(AccountPlatform.QQMUSIC)); }
    public static void cancelLogins() { action(ExperimentalPlugin::cancelPendingLogins); }
    public static void armAdapter() { action(ExperimentalPlugin::arm); }
    public static void playTestTone() { action(ExperimentalPlugin::play); }
    public static void stopAdapter() { action(ExperimentalPlugin::disarm); }
    public static void clearCache() { action(plugin -> {
        Salt1193DiagnosticRuntime current=plugin.runtime;
        if(current!=null) current.clearCache();
        plugin.status="已提交后台清理本插件音频缓存，不清空播放队列或登录。";
    }); }
}
