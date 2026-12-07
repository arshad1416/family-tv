package app.familytv.addon.rdplus;

import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;

/** Executable JVM regression suite. Never loads Android or the native library. */
public final class CompanionChecks {
    static String request = "{\"profileId\":\"p1\",\"revision\":1,\"generation\":2,\"identity\":{\"title\":{\"id\":42,\"show\":false,\"name\":\"Film\",\"year\":2020,\"poster\":null},\"imdb\":\"tt1234567\",\"season\":0,\"episode\":0}}";
    static final String KEY = "ABCDEFGHIJKLMNOP";
    static String row(int quality) { return "{\"selection\":{\"source\":\"private-source\"},\"filename\":\"Film.mkv\",\"season\":0,\"episode\":0,\"resolution\":" + quality + ",\"video\":\"HEVC\",\"audio\":\"AAC\",\"seeders\":null}"; }
    static String nativeList = "{\"ok\":true,\"items\":[" + row(720) + "," + row(2160) + "]}";
    static void check(boolean value, String message) { if (!value) throw new AssertionError(message); }
    static final class Reply implements ResolverEngine.Reply {
        final CountDownLatch latch = new CountDownLatch(1);
        volatile String result, error;
        public void result(String json) { result = json; latch.countDown(); }
        public void error(String code) { error = code; latch.countDown(); }
        void await() throws Exception { check(latch.await(3, TimeUnit.SECONDS), "callback timed out"); }
    }
    static ResolverEngine.NativeIo io() { return new ResolverEngine.NativeIo() {
        public String list(String identity, String key, NativeGuard guard) { check(guard.verify(), "native guard"); return nativeList; }
        public String resolve(String identity, String selection, String key, NativeGuard guard) { check(selection.contains("private-source"), "selection kept privately"); check(guard.verify(), "resolve guard"); return "{\"ok\":true,\"url\":\"https://node.download.real-debrid.com/file\"}"; }
    }; }
    static ResolverEngine.Owner owner(ResolverEngine engine, int uid) { return engine.register(uid, new Object(), () -> true); }
    static Reply submit(ResolverEngine e, ResolverEngine.Owner owner, String id, String json, boolean resolve) {
        Reply reply = new Reply(); e.submit(owner, id, json, KEY, () -> true, reply, resolve); return reply;
    }
    static String resolveJson(String list, String original) {
        Map<String,Object> response = Wire.object(list, 131072);
        Map<String,Object> req = Wire.object(original, 16384);
        req.put("sessionId", response.get("sessionId"));
        req.put("selectionId", ((Map<?,?>)((List<?>)response.get("choices")).get(0)).get("id"));
        return Wire.json(req);
    }
    static void protocol() {
        check(Wire.id("a.b:c_-0") && !Wire.id("/a"), "bounded ASCII ids");
        check(Wire.key(KEY) && !Wire.key("short"), "transient key syntax");
        for (String bad : List.of("{\"x\":\"\\uD800\"}", "{\"x\":1,\"x\":2}", "{\"x\":01}", "[]", "{\"x\":\"\uD800\"}")) {
            try { Wire.object(bad,16384); throw new AssertionError("bad JSON accepted"); } catch (Wire.Failure expected) { }
        }
        Wire.object("{\"x\":\"\\uD83D\\uDE00\"}", 16384);
        check(Wire.error("credential-key") .equals("ProviderFailure"), "fixed errors only");
        check(Wire.pins("").isEmpty() && Wire.pins("a".repeat(64)+",bad").isEmpty(), "fail closed pin config");
        check(Wire.pins("A".repeat(64)).contains("a".repeat(64)), "pins normalize");
    }
    static void sessions() throws Exception {
        AtomicLong now = new AtomicLong();
        try (ResolverEngine e = new ResolverEngine(io(), now::get,150000,10000)) {
            ResolverEngine.Owner a = owner(e,10), b = owner(e,11);
            Reply list = accepted(e,a,"l",request,false); list.await(); check(list.error == null, "list succeeds");
            check(!list.result.contains("private-source") && !list.result.contains(KEY), "opaque sanitized result");
            List<?> choices = (List<?>)Wire.object(list.result,131072).get("choices");
            check(((Map<?,?>)choices.get(0)).get("resolution").equals(2160L), "descending quality");
            String selection = resolveJson(list.result,request);
            Reply cross = submit(e,b,"x",selection,true); cross.await(); check("ExpiredSelection".equals(cross.error), "cross owner denied");
            Reply stale = submit(e,a,"stale",selection.replace("\"revision\":1", "\"revision\":2"),true); stale.await(); check("SessionChanged".equals(stale.error),"revision change denied");
            Reply identity = submit(e,a,"identity",selection.replace("Film", "Other"),true); identity.await(); check("SessionChanged".equals(identity.error),"exact identity required");
            Reply generation = submit(e,a,"generation",selection.replace("\"generation\":2", "\"generation\":3"),true); generation.await(); check("SessionChanged".equals(generation.error),"generation change denied");
            Reply resolve = accepted(e,a,"r",selection,true); resolve.await(); check(resolve.result.contains("https://"),"resolve works");
            check(accepted(e,a,"l2",request,false).result!=null,"second session accepted");
            Reply full=submit(e,a,"l3",request,false); full.await(); check("Busy".equals(full.error),"2 per UID sessions");
            now.set(600001);
            Reply expired=submit(e,a,"expired",selection,true); expired.await(); check("ExpiredSelection".equals(expired.error),"monotonic TTL");
            ResolverEngine.Owner duplicateToken;
            Object token=new Object(); e.register(21,token,()->true);
            try { duplicateToken=e.register(22,token,()->true); throw new AssertionError("foreign client token accepted"); } catch (Wire.Failure expected) { check("UntrustedPeer".equals(expected.code),"foreign token error"); }
            e.dispose(a);
            Reply dead=submit(e,a,"dead",request,false); dead.await(); check("Cancelled".equals(dead.error),"death invalidates owner");
        }
    }
    static void cancellationAndWorkers() throws Exception {
        CountDownLatch entered = new CountDownLatch(2), release = new CountDownLatch(1);
        ResolverEngine.NativeIo blocked = new ResolverEngine.NativeIo() {
            public String list(String i,String k,NativeGuard g) { entered.countDown(); boolean done=false; while(!done) try { release.await(); done=true; } catch(InterruptedException ignored) { } return nativeList; }
            public String resolve(String i,String s,String k,NativeGuard g) { return null; }
        };
        try(ResolverEngine e=new ResolverEngine(blocked,()->TimeUnit.NANOSECONDS.toMillis(System.nanoTime()),150000,10000)) {
            ResolverEngine.Owner a=owner(e,1), b=owner(e,2), c=owner(e,3);
            Reply r1=submit(e,a,"one",request,false),r2=submit(e,b,"two",request,false);
            check(entered.await(2,TimeUnit.SECONDS),"both workers entered");
            e.dispose(a); e.dispose(b);
            Reply busy=submit(e,c,"third",request,false); busy.await(); check("Busy".equals(busy.error),"cancel retains worker until actual exit");
            release.countDown();
            long until=System.nanoTime()+TimeUnit.SECONDS.toNanos(2); Reply after=null;
            while(System.nanoTime()<until) { after=submit(e,c,"after",request,false); after.await(); if(after.result!=null) break; Thread.yield(); }
            check(after.result!=null,"worker released after actual exit");
            check(r1.result==null&&r1.error==null&&r2.result==null&&r2.error==null,"late callbacks suppressed after death/cancel");
        } finally { release.countDown(); }
    }
    static void guardsAndDeadline() throws Exception {
        AtomicInteger nativeCalls=new AtomicInteger();
        ResolverEngine.NativeIo nativeIo=new ResolverEngine.NativeIo(){ public String list(String i,String k,NativeGuard g){nativeCalls.incrementAndGet();return nativeList;} public String resolve(String i,String s,String k,NativeGuard g){return null;} };
        try(ResolverEngine e=new ResolverEngine(nativeIo,()->TimeUnit.NANOSECONDS.toMillis(System.nanoTime()),1000,30)) {
            ResolverEngine.Owner a=owner(e,1); Reply timed=new Reply();
            e.submit(a,"guard",request,KEY,()->{try{Thread.sleep(500);}catch(InterruptedException ignored){}return true;},timed,false);
            timed.await(); check("IdentityUnverified".equals(timed.error)&&nativeCalls.get()==0,"guard timeout blocks native entry");
        }
        CountDownLatch entered=new CountDownLatch(1), release=new CountDownLatch(1);
        ResolverEngine.NativeIo blocked=new ResolverEngine.NativeIo(){public String list(String i,String k,NativeGuard g){entered.countDown();try{release.await();}catch(InterruptedException ignored){}return nativeList;}public String resolve(String i,String s,String k,NativeGuard g){return null;}};
        AtomicLong clock=new AtomicLong();
        try(ResolverEngine e=new ResolverEngine(blocked,clock::get,40,20)) {
            ResolverEngine.Owner a=owner(e,1); Reply expired=submit(e,a,"deadline",request,false); check(entered.await(1,TimeUnit.SECONDS),"native entered"); clock.set(41); release.countDown(); expired.await(); check("Cancelled".equals(expired.error)&&expired.result==null,"deadline blocks late success");
        } finally{release.countDown();}
    }
    static Reply accepted(ResolverEngine e,ResolverEngine.Owner owner,String id,String json,boolean resolve) throws Exception {
        long until=System.nanoTime()+TimeUnit.SECONDS.toNanos(2);
        Reply reply;
        do { reply=submit(e,owner,id,json,resolve);reply.await();if(!"Busy".equals(reply.error))return reply;Thread.yield(); } while(System.nanoTime()<until);
        return reply;
    }
    static void adversarial() throws Exception {
        check(!Wire.bounded("é".repeat(8193),16384),"UTF8 bytes not just chars");
        check(!Wire.url("https://user@node.download.real-debrid.com/file")&&!Wire.url("https://node.download.real-debrid.com/file#x")&&!Wire.url("http://node.download.real-debrid.com/file"),"strict URL shape");
        for(String value:List.of("{\"x\":"+"[".repeat(32)+"0"+"]".repeat(32)+"}","{\"x\":1e999999999999999999}")) {
            try{Wire.object(value,16384);throw new AssertionError("invalid JSON accepted");}catch(Wire.Failure expected){}
        }
        try(ResolverEngine e=new ResolverEngine(io(),()->0,150000,10000)) {
            ResolverEngine.Owner a=owner(e,10), sameUid=owner(e,10);
            Reply list=accepted(e,a,"source",request,false);check(list.result!=null,"create session");
            Reply foreign=accepted(e,sameUid,"foreign",resolveJson(list.result,request),true);check("ExpiredSelection".equals(foreign.error),"same UID different client cannot steal selection");
            String wide=request.replace("\"id\":42","\"id\":3000000000");
            Reply largeId=accepted(e,a,"large-id",wide,false);check(largeId.result!=null,"positive safe Long title IDs supported");
        }
        try(ResolverEngine e=new ResolverEngine(io(),()->0,150000,10000)) {
            for(int uid=1;uid<=4;uid++) { ResolverEngine.Owner owner=owner(e,uid);for(int n=0;n<2;n++){Reply r=accepted(e,owner,"global"+n,request,false);check(r.result!=null,"fill global sessions");} }
            Reply full=submit(e,owner(e,5),"full",request,false);full.await();check("Busy".equals(full.error),"8 global sessions");
        }
        try(ResolverEngine e=new ResolverEngine(io(),()->0,150000,10000)) {
            List<ResolverEngine.Owner> owners=new ArrayList<>();for(int n=0;n<16;n++)owners.add(owner(e,n));
            try{owner(e,17);throw new AssertionError("client cap absent");}catch(Wire.Failure expected){check("Busy".equals(expected.code),"16 total clients");}
            e.dispose(owners.get(0));owner(e,18);
        }
        AtomicInteger nativeCalls=new AtomicInteger();
        ResolverEngine.NativeIo never=new ResolverEngine.NativeIo(){public String list(String i,String k,NativeGuard g){nativeCalls.incrementAndGet();return nativeList;}public String resolve(String i,String s,String k,NativeGuard g){throw new AssertionError();}};
        try(ResolverEngine e=new ResolverEngine(never,()->0,150000,10000)) {
            ResolverEngine.Owner revoked=e.register(1,new Object(),()->false);Reply denied=submit(e,revoked,"revoked",request,false);denied.await();check("IdentityUnverified".equals(denied.error)&&nativeCalls.get()==0,"current host trust is rechecked before native");
        }
        AtomicBoolean allowed=new AtomicBoolean(true);
        ResolverEngine.NativeIo revoke=new ResolverEngine.NativeIo(){public String list(String i,String k,NativeGuard g){allowed.set(false);return nativeList;}public String resolve(String i,String s,String k,NativeGuard g){return null;}};
        try(ResolverEngine e=new ResolverEngine(revoke,()->0,150000,10000)) {
            Reply denied=new Reply();e.submit(owner(e,1),"revoked-after",request,KEY,allowed::get,denied,false);denied.await();check("IdentityUnverified".equals(denied.error)&&denied.result==null,"post-I/O guard prevents session creation");
        }
        for(String raw:List.of("{\"ok\":false,\"code\":\"secret-api-key\"}","{\"ok\":true,\"items\":["+row(720).replace("\"seeders\":null","\"seeders\":\"secret\"")+"]}","{\"ok\":true,\"items\":["+String.join(",",Collections.nCopies(41,row(720)))+"]}")) {
            ResolverEngine.NativeIo bad=new ResolverEngine.NativeIo(){public String list(String i,String k,NativeGuard g){return raw;}public String resolve(String i,String s,String k,NativeGuard g){return null;}};
            try(ResolverEngine e=new ResolverEngine(bad,()->0,150000,10000)) {Reply failure=submit(e,owner(e,1),"bad",request,false);failure.await();check(failure.result==null&&Wire.ERRORS.contains(failure.error)&&!failure.error.contains("secret"),"native failures sanitized");}
        }
        ResolverEngine.NativeIo missing=new ResolverEngine.NativeIo(){public String list(String i,String k,NativeGuard g){throw new UnsatisfiedLinkError("secret-diagnostic");}public String resolve(String i,String s,String k,NativeGuard g){return null;}};
        try(ResolverEngine e=new ResolverEngine(missing,()->0,150000,10000)) {Reply error=submit(e,owner(e,1),"missing",request,false);error.await();check("NotConfigured".equals(error.error),"missing native returns fixed error");}
    }

    static void callbacksReleaseLock() throws Exception {
        try(ResolverEngine e=new ResolverEngine(io(),()->0,150000,10000)) {
            ResolverEngine.Owner owner=owner(e,1);CountDownLatch callback=new CountDownLatch(1);AtomicBoolean disposed=new AtomicBoolean();
            ResolverEngine.Reply reply=new ResolverEngine.Reply(){
                public void result(String json){Thread teardown=new Thread(()->{e.dispose(owner);disposed.set(true);});teardown.start();try{teardown.join(500);}catch(InterruptedException ignored){}callback.countDown();}
                public void error(String error){callback.countDown();}
            };
            e.submit(owner,"callback-lock",request,KEY,()->true,reply,false);
            check(callback.await(2,TimeUnit.SECONDS),"callback returned");check(disposed.get(),"external callback must not retain engine lock");
        }
    }

    static void guardDenialIsTerminal() throws Exception {
        AtomicInteger calls=new AtomicInteger();
        ResolverEngine.NativeIo ignoresDeniedCallback=new ResolverEngine.NativeIo(){
            public String list(String i,String key,NativeGuard guard){check(!guard.verify(),"second guard deliberately denies");return nativeList;}
            public String resolve(String i,String selection,String key,NativeGuard guard){return null;}
        };
        try(ResolverEngine e=new ResolverEngine(ignoresDeniedCallback,()->0,150000,10000)) {
            Reply reply=new Reply();e.submit(owner(e,1),"denial-terminal",request,KEY,()->calls.incrementAndGet()!=2,reply,false);reply.await();
            check("IdentityUnverified".equals(reply.error)&&reply.result==null,"one guard denial permanently prevents later success");
        }
    }

    static void downloadAuthority() {
        for (String host : List.of("download.real-debrid.com", "node.download.real-debrid.com", "NODE.DOWNLOAD.REAL-DEBRID.COM")) {
            for (String port : List.of("", ":443")) {
                check(Wire.url("https://"+host+port+"/d/token/file.mkv"), "reviewed RD download authority allowed");
            }
            for (String port : List.of(":", ":abc", ":99999", ":65536", ":-443", ":+443", ":0443", ":%34%34%33", ":443:443", ":80")) {
                check(!Wire.url("https://"+host+port+"/d/token/file.mkv"), "malformed/nonliteral port denied: " + port);
            }
        }
        for (String value : List.of("https://evil.example/file", "https://download.example/file", "https://download.real-debrid.com.evil.example/file", "https://evildownload.real-debrid.com/file", "https://download.real-debrid.com./file", "https://user@download.real-debrid.com/file", "https://download.real-debrid.com/file#fragment", "http://download.real-debrid.com/file", "HTTPS://download.real-debrid.com/file")) {
            check(!Wire.url(value), "unreviewed download authority denied");
        }
    }

    public static void main(String[] args) throws Exception { protocol(); downloadAuthority(); guardDenialIsTerminal(); callbacksReleaseLock(); adversarial(); sessions(); cancellationAndWorkers(); guardsAndDeadline(); System.out.println("CompanionChecks PASS: protocol, ownership, session limits/TTL, stale scope, guard timeout, cancellation, deadline, worker lifetime"); }
}
