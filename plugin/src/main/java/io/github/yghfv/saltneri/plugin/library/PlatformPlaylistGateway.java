package io.github.yghfv.saltneri.plugin.library;

import io.github.yghfv.saltneri.plugin.auth.*;
import io.github.yghfv.saltneri.plugin.net.PinnedHttpsConnection;
import io.github.yghfv.saltneri.plugin.net.RequestScope;
import io.github.yghfv.saltneri.plugin.qqmusic.*;
import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URI;
import java.time.Clock;
import java.util.*;
import static io.github.yghfv.saltneri.plugin.library.Catalog.*;

/** QQ Music playlist reads/writes; ownership is rechecked before every write. */
public final class PlatformPlaylistGateway implements PlatformPlaylistController.Gateway {
    @FunctionalInterface public interface Opener { HttpURLConnection open(AccountPlatform platform, URI uri, byte[] body) throws IOException; }
    private final Opener opener;
    private final Clock clock;

    public PlatformPlaylistGateway() {
        this((p,u,b) -> b == null ? new PinnedHttpsConnection(u) : PinnedHttpsConnection.qqMusicPost(u,b), Clock.systemUTC());
    }
    public PlatformPlaylistGateway(Opener opener, Clock clock) { this.opener = opener; this.clock = clock; }

    private CatalogClient catalog(AccountCredentials account) {
        return new CatalogClient(account, clock, (u,b) -> opener.open(AccountPlatform.QQMUSIC,u,b), new QqMusicCatalog.Recommendations());
    }
    private QqMusicHttp qq() { return new QqMusicHttp((u,b) -> opener.open(AccountPlatform.QQMUSIC,u,b)); }

    public List<PlatformPlaylistController.Choice> choices(AccountCredentials account,RequestScope request) throws IOException {
        requireAccount(account,request);
        var data=qq().call("music.musicasset.PlaylistBaseRead","GetPlaylistByUin",Map.of("uin",account.userId()),account,request);
        var choices=new ArrayList<PlatformPlaylistController.Choice>();
        for(Object value:QqMusicHttp.array(data.get("v_playlist"))) {
            var row=QqMusicHttp.object(value);
            if(row.get("basic") instanceof Map<?,?>)row=QqMusicHttp.object(row.get("basic"));
            long dir=QqMusicHttp.number(row.getOrDefault("dirId",row.get("dirid")),0);
            if(dir<=0 || dir==202 || dir==203)continue;
            Object remote=row.getOrDefault("tid",row.getOrDefault("dissid",row.getOrDefault("id",0)));
            long publicId=QqMusicHttp.number(remote,0);
            if(dir!=201 && publicId<=0)continue;
            choices.add(new PlatformPlaylistController.Choice(dir==201?Long.toString(Long.MAX_VALUE):Long.toString(publicId),
                    Long.toString(dir),dir==201?"我喜欢的音乐":QqMusicHttp.text(row,"dirName","title","name","dissname")));
        }
        requireAccount(account,request);
        var unique=new LinkedHashMap<String,PlatformPlaylistController.Choice>();
        for(var choice:choices)if(!choice.title().isBlank())unique.putIfAbsent(choice.id(),choice);
        if(unique.size()>1000)throw new IOException("Too many playlists");
        return List.copyOf(unique.values());
    }

    public Set<String> members(AccountCredentials account,PlatformPlaylistController.Choice choice,RequestScope request) throws IOException {
        var query=new Query(AccountPlatform.QQMUSIC,View.FOLDER,Long.parseLong(choice.id()),1,0,"",false,Sort.DEFAULT);
        var contents=catalog(account).loadAll(query,request);
        var ids=new HashSet<String>();for(Item item:contents.items())ids.add(item.target());
        requireAccount(account,request);return Set.copyOf(ids);
    }

    public boolean subscribed(AccountCredentials account,Item item,RequestScope request) throws IOException {
        for(View view:List.of(View.MINE,View.SAVED))for(Item list:lists(account,view,request))
            if(list.kind()==item.kind() && list.target().equals(item.target()))return true;
        return false;
    }

    private List<Item> lists(AccountCredentials account,View view,RequestScope request) throws IOException {
        var client=catalog(account);var result=new ArrayList<Item>();
        for(int page=1;page<=500;page++) {
            Page data=client.load(new Query(AccountPlatform.QQMUSIC,view,0,page),request);result.addAll(data.items());
            if(result.size()>1000)throw new IOException("Too many playlists");
            if(!data.hasMore())return List.copyOf(result);
        }
        throw new IOException("Playlist list exceeds bound");
    }

    public void add(AccountCredentials account,Item song,PlatformPlaylistController.Choice choice,RequestScope request) throws IOException {
        requireAccount(account,request);
        if(!choices(account,request).contains(choice))throw new IOException("Playlist ownership changed");
        if(members(account,choice,request).contains(song.target()))return;
        var detail=new QqMusicClient(account,clock,(u,b)->opener.open(AccountPlatform.QQMUSIC,u,b))
                .song(QqMusicTarget.parse(song.target()),request);
        long id=QqMusicHttp.number(detail.raw().get("id"),0),type=QqMusicHttp.number(detail.raw().get("type"),0);
        if(id<=0)throw new IOException("QQ song catalog ID missing");
        var result=qq().call("music.musicasset.PlaylistDetailWrite","AddSonglist",Map.of("dirId",Long.parseLong(choice.writeId()),
                "tid",choice.id().equals(Long.toString(Long.MAX_VALUE))?0:Long.parseLong(choice.id()),"bFmtUtf8",true,"source","normal",
                "v_songInfo",List.of(Map.of("songId",id,"songType",type))),account,request);
        if(QqMusicHttp.number(result.get("retCode"),-1)!=0)throw new IOException("QQ playlist write rejected");
        requireAccount(account,request);
    }

    public void subscribe(AccountCredentials account,Item item,RequestScope request) throws IOException {
        requireAccount(account,request);
        if(item.kind()==Kind.TRACK)throw new IllegalArgumentException("Playlist required");
        if(subscribed(account,item,request))return;
        String uin=QqMusicHttp.cookie(account,"euin");
        if(uin.isBlank())throw new IOException("QQ encrypted user ID missing");
        long id=Long.parseLong(positive(item.target()));
        var result=qq().call("music.musicasset.PlaylistFavWrite","FavPlaylist",Map.of("uin",uin,"v_playlistId",List.of(id)),account,request);
        if(QqMusicHttp.number(result.get("result"),-1)!=0
                || QqMusicHttp.array(result.get("v_failedPlaylistId")).stream().anyMatch(v->String.valueOf(v).equals(Long.toString(id))))
            throw new IOException("QQ playlist subscription rejected");
    }

    static String normalize(AccountPlatform platform,String id) { return id; }
    private static String positive(Object value) throws IOException {
        String id=String.valueOf(value);if(!id.matches("[1-9][0-9]{0,18}"))throw new IOException("Playlist numeric ID missing");return id;
    }
    private static void requireAccount(AccountCredentials account,RequestScope request) throws IOException {
        request.check();if(account==null || account.platform()!=AccountPlatform.QQMUSIC || !account.isActive())throw new IOException("Playlist login required");
    }
}
