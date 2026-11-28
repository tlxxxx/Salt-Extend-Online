package io.github.yghfv.saltneri.plugin.auth;

import io.github.yghfv.saltneri.plugin.net.*;
import java.io.IOException;
import java.net.URI;
import java.util.*;
import java.util.concurrent.TimeUnit;

/** Official QQ Music page login over a private Edge pipe; no browser profile is reused. */
final class WindowsEdgeWebLogin {
    private WindowsEdgeWebLogin() { }
    static AccountCredentials login(AccountPlatform platform,RequestScope request,WebLoginCapture.Verifier verifier) throws IOException {
        if(platform!=AccountPlatform.QQMUSIC)throw failure(AuthFailure.Reason.IDENTITY);
        try(var browser=WindowsEdgeProcess.open(request,false,"https://y.qq.com/");var capture=new WebLoginCapture()) {
            long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(250);
            String agent=BoundedJson.string(browser.call("Browser.getVersion",Map.of()).get("userAgent"));
            if(!AuthHttp.validUserAgent(agent))throw failure(AuthFailure.Reason.RESPONSE);
            while(System.nanoTime()<deadline) {
                request.check();
                if(!browser.alive()) throw failure(AuthFailure.Reason.CANCELLED);
                List<Map<String,Object>> pages=pages(browser);
                Map<String,Object> page=pages.stream().filter(p->official(platform,p.get("url"))).findFirst().orElse(null);
                if(pages.isEmpty()) throw failure(AuthFailure.Reason.CANCELLED);
                if(page!=null) {
                    List<Object> cookies=filterCookies(BoundedJson.array(browser.call("Storage.getCookies",Map.of()).get("cookies")));
                    if(cookies.size()>64) throw failure(AuthFailure.Reason.COOKIE);
                    var verified=capture.observe(cookies,agent,ready(cookies),verifier,request);
                    if(verified!=null) {
                        if(verified.platform()!=platform) {verified.retire();throw failure(AuthFailure.Reason.IDENTITY);}
                        return verified;
                    }
                } else capture.observe(List.of(),agent,false,verifier,request);
                WindowsEdgeProcess.pause(1000);
            }
            if(capture.rejected()!=null)throw capture.rejected();
            throw failure(AuthFailure.Reason.TIMEOUT);
        }
    }
    static List<Map<String,Object>> pages(WindowsEdgeProcess browser) throws IOException {
        var result=new ArrayList<Map<String,Object>>();
        for(Object row:BoundedJson.array(browser.call("Target.getTargets",Map.of()).get("targetInfos"))) {
            var page=BoundedJson.object(row);if("page".equals(page.get("type"))) result.add(page);
        }
        return result;
    }
    static boolean official(AccountPlatform platform,Object value) {
        if(platform!=AccountPlatform.QQMUSIC || !(value instanceof String text)) return false;
        try {var url=URI.create(text);
            return "https".equals(url.getScheme()) && url.getUserInfo()==null && url.getPort()==-1
                    && Set.of("y.qq.com","music.qq.com").contains(url.getHost());
        } catch(IllegalArgumentException error) {return false;}
    }
    static List<Object> filterCookies(List<Object> rows) throws IOException {
        if(rows.size()>4096) throw failure(AuthFailure.Reason.COOKIE);
        var result=new ArrayList<Object>();
        for(Object row:rows) {
            var cookie=BoundedJson.object(row);
            String domain=BoundedJson.string(cookie.get("domain")).replaceFirst("^\\.","").toLowerCase(Locale.ROOT);
            if(QqMusicWebCookies.NAMES.contains(cookie.get("name"))
                    && (Set.of("qq.com","music.qq.com","y.qq.com").contains(domain) || domain.endsWith(".y.qq.com")))
                result.add(cookie);
        }
        result.sort(Comparator.comparing(row->{
            var cookie=(Map<?,?>)row;
            return String.valueOf(cookie.get("name"))+"\n"+cookie.get("domain")+"\n"+cookie.get("path");
        }));
        return result;
    }
    static boolean ready(List<Object> cookies) throws IOException {
        boolean key=false,identity=false;String apiType=null,webType=null;
        for(Object row:cookies) {
            var cookie=BoundedJson.object(row);Object name=cookie.get("name");
            String value=BoundedJson.string(cookie.get("value"));
            if(Set.of("qqmusic_key","qm_keyst","musickey").contains(name) && !value.isEmpty()) key=true;
            if(Set.of("qqmusic_uin","uin","wxuin").contains(name) && value.matches("^(o0*)?[1-9][0-9]{0,18}$")) identity=true;
            if("tmeLoginType".equals(name))apiType=value;
            if("login_type".equals(name))webType=value;
        }
        String translated="1".equals(webType)?"2":"2".equals(webType)?"1":null;
        return key && identity && (apiType==null?translated!=null:
                Set.of("1","2").contains(apiType) && (webType==null || apiType.equals(translated)));
    }
    private static AuthFailure failure(AuthFailure.Reason reason) {return AuthFailure.of(AuthFailure.Stage.QQ_WEB,reason);}
}
