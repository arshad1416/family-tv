package app.familytv.addon.rdplus;

import java.security.SecureRandom;
import java.util.*;
import java.util.concurrent.*;


/** Owns bounded execution and non-secret session state; Android adapter owns caller authentication. */
final class ResolverEngine implements AutoCloseable {
    interface NativeIo { String list(String identity,String key,NativeGuard guard); String resolve(String identity,String selection,String key,NativeGuard guard); }
    interface Clock { long getAsLong(); }
    interface Trust { boolean valid(); }
    interface Guard { boolean verify() throws Exception; }
    interface Reply { void result(String json); void error(String code); }
    static final class Owner {
        final int uid; final Object token; final Trust trust; boolean active=true;
        final Map<String,Job> jobs=new HashMap<>();
        Owner(int uid,Object token,Trust trust){this.uid=uid;this.token=token;this.trust=trust;}
    }
    private static final class Request {
        final String profile,identity,session,selection; final long revision,generation;
        Request(String json,boolean resolve){
            Map<String,Object> map=Wire.object(json,Wire.REQUEST);
            if(resolve)Wire.fields(map,"profileId","revision","generation","identity","sessionId","selectionId");else Wire.fields(map,"profileId","revision","generation","identity");
            profile=Wire.text(map.get("profileId"),128,false);if(!Wire.id(profile))throw new Wire.Failure("InvalidResponse");
            revision=Wire.integer(map.get("revision"),0,9007199254740991L);generation=Wire.integer(map.get("generation"),0,9007199254740991L);
            Map<String,Object> identityMap=Wire.map(map.get("identity"));Wire.fields(identityMap,"title","imdb","season","episode");
            Map<String,Object> title=Wire.map(identityMap.get("title"));Wire.fields(title,"id","show","name","year","poster");
            Wire.integer(title.get("id"),1,9007199254740991L);if(!(title.get("show") instanceof Boolean))throw new Wire.Failure("InvalidResponse");
            Wire.text(title.get("name"),1024,false);Wire.integer(title.get("year"),0,9999);
            if(title.get("poster")!=null)Wire.text(title.get("poster"),4096,true);
            Object imdb=identityMap.get("imdb");if(!(imdb instanceof String)||!((String)imdb).matches("tt[0-9]{1,16}"))throw new Wire.Failure("IdentityUnverified");
            Wire.integer(identityMap.get("season"),0,10000);Wire.integer(identityMap.get("episode"),0,10000);
            identity=Wire.json(identityMap);if(!Wire.bounded(identity,Wire.REQUEST))throw new Wire.Failure("InvalidResponse");
            session=resolve?Wire.text(map.get("sessionId"),128,false):null;selection=resolve?Wire.text(map.get("selectionId"),128,false):null;
            if(resolve&&(!Wire.id(session)||!Wire.id(selection)))throw new Wire.Failure("InvalidResponse");
        }
        boolean same(Request other){return profile.equals(other.profile)&&revision==other.revision&&generation==other.generation&&identity.equals(other.identity);}
    }
    private static final class Session {
        final Owner owner;final Request request;final long expires;final Map<String,String> selections;
        Session(Owner owner,Request request,long expires,Map<String,String> selections){this.owner=owner;this.request=request;this.expires=expires;this.selections=selections;}
    }
    private static final class Job {
        final Owner owner;final String id;final Request request;final long deadline;final String selection;
        volatile Guard guard;volatile Reply reply;volatile Thread thread;volatile boolean denied;ScheduledFuture<?> timeout;
        Job(Owner owner,String id,Request req,long deadline,String selection,Guard guard,Reply reply){this.owner=owner;this.id=id;request=req;this.deadline=deadline;this.selection=selection;this.guard=guard;this.reply=reply;}
    }
    private final Object lock=new Object();
    private final Map<Object,Owner> clients=new HashMap<>();
    private final Map<String,Session> sessions=new HashMap<>();
    private final ThreadPoolExecutor workers=pool("rdplus-resolver"),guards=pool("rdplus-guard");
    private final ScheduledThreadPoolExecutor timer=new ScheduledThreadPoolExecutor(1,threadFactory("rdplus-deadline"));
    private final NativeIo nativeIo;private final Clock clock;private final long requestMillis,guardMillis;
    private final SecureRandom random=new SecureRandom();private boolean closed;
    ResolverEngine(NativeIo nativeIo,Clock clock,long requestMillis,long guardMillis){this.nativeIo=nativeIo;this.clock=clock;this.requestMillis=requestMillis;this.guardMillis=guardMillis;timer.setRemoveOnCancelPolicy(true);}
    private static ThreadFactory threadFactory(String name){return r->{Thread t=new Thread(r,name);t.setDaemon(true);return t;};}
    private static ThreadPoolExecutor pool(String name){return new ThreadPoolExecutor(2,2,0,TimeUnit.MILLISECONDS,new SynchronousQueue<>(),threadFactory(name),new ThreadPoolExecutor.AbortPolicy());}
    Owner register(int uid, Object token, Trust trust) {
        synchronized (lock) {
            if (closed || token == null || trust == null) throw new Wire.Failure("UntrustedPeer");
            Owner previous = clients.get(token);
            if (previous != null) {
                if (previous.uid != uid) throw new Wire.Failure("UntrustedPeer");
                return previous;
            }
            if (clients.size() >= 16) throw new Wire.Failure("Busy");
            Owner owner = new Owner(uid, token, trust);
            clients.put(token, owner);
            return owner;
        }
    }

    // These state helpers are called only while lock is held.
    private boolean ownerLive(Owner owner) {
        return !closed && owner != null && owner.active && clients.get(owner.token) == owner;
    }
    private boolean live(Job job) {
        return ownerLive(job.owner) && job.owner.jobs.get(job.id) == job;
    }
    private void prune() {
        long now = clock.getAsLong();
        for (Iterator<Session> it = sessions.values().iterator(); it.hasNext();) {
            Session session = it.next();
            if (session.expires <= now || !ownerLive(session.owner)) it.remove();
        }
    }
    private int uidSessions(int uid) {
        int total = 0;
        for (Session session : sessions.values()) if (session.owner.uid == uid) total++;
        return total;
    }

    void submit(Owner owner, String id, String json, String key, Guard guard, Reply reply, boolean resolve) {
        if (reply == null) return;
        final Request request;
        try {
            if (!Wire.id(id)) throw new Wire.Failure("InvalidResponse");
            if (!Wire.key(key)) throw new Wire.Failure("NotConfigured");
            if (guard == null) throw new Wire.Failure("IdentityUnverified");
            request = new Request(json, resolve);
        } catch (Wire.Failure failure) {
            safeError(reply, failure.code);
            return;
        }

        String rejection = null;
        synchronized (lock) {
            if (!ownerLive(owner)) {
                rejection = "Cancelled";
            } else {
                prune();
                String selection = null;
                if (owner.jobs.containsKey(id) || owner.jobs.size() >= 2) {
                    rejection = "Busy";
                } else if (resolve) {
                    Session session = sessions.get(request.session);
                    if (session == null || session.owner != owner || !session.selections.containsKey(request.selection)) {
                        rejection = "ExpiredSelection";
                    } else if (!session.request.same(request)) {
                        rejection = "SessionChanged";
                    } else {
                        selection = session.selections.get(request.selection);
                    }
                } else if (sessions.size() >= 8 || uidSessions(owner.uid) >= 2) {
                    rejection = "Busy";
                }

                if (rejection == null) {
                    Job job = new Job(owner, id, request, clock.getAsLong() + requestMillis, selection, guard, reply);
                    owner.jobs.put(id, job);
                    try {
                        // Zero queue: only the active runnable captures the transient key.
                        workers.execute(() -> run(job, key, resolve));
                        job.timeout = timer.schedule(() -> expire(job), requestMillis, TimeUnit.MILLISECONDS);
                    } catch (RejectedExecutionException rejected) {
                        remove(job);
                        rejection = "Busy";
                    }
                }
            }
        }
        // Every external call is outside the engine monitor, including rejection callbacks.
        if (rejection != null) safeError(reply, rejection);
    }

    private boolean verify(Job job) {
        synchronized (lock) {
            if (job.denied || !live(job) || clock.getAsLong() >= job.deadline) return deny(job);
        }
        // Package/certificate checks and synchronous remote guard I/O never hold lock.
        try {
            if (!job.owner.trust.valid()) return deny(job);
        } catch (RuntimeException ignored) {
            return deny(job);
        }
        Guard guard = job.guard;
        if (guard == null) return deny(job);
FutureTask<Boolean> task = new FutureTask<>(() -> {
            synchronized (lock) {
                if (job.denied || !live(job) || clock.getAsLong() >= job.deadline) return false;
            }
            return guard.verify();
        });
        try {
long guardDeadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(guardMillis);
            // Future completion precedes executor worker exit. A timed direct handoff waits for
            // the actual idle worker without retaining any operation in an executor queue.
            try {
                guards.execute(task);
            } catch (RejectedExecutionException busy) {
                long remaining = guardDeadline - System.nanoTime();
                if (guards.isShutdown() || remaining <= 0 ||
                    !guards.getQueue().offer(task, remaining, TimeUnit.NANOSECONDS)) return deny(job);
            }
            long remaining = guardDeadline - System.nanoTime();
            if (remaining <= 0) return deny(job);
            boolean valid = Boolean.TRUE.equals(task.get(remaining, TimeUnit.NANOSECONDS));
            synchronized (lock) {
                if (valid && !job.denied && live(job) && clock.getAsLong() < job.deadline) return true;
                return deny(job);
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return deny(job);
        } catch (ExecutionException | TimeoutException | RejectedExecutionException failure) {
            return deny(job);
        } finally {
            // A guard ignoring interruption continues to occupy its one bounded executor worker.
            task.cancel(true);
        }
    }

    private boolean deny(Job job) {
        job.denied = true;
        return false;
    }

    private String denial(Job job) {
        synchronized (lock) {
            return clock.getAsLong() >= job.deadline ? "Cancelled" : "IdentityUnverified";
        }
    }

    private void run(Job job, String key, boolean resolve) {
        job.thread = Thread.currentThread();
        try {
            if (!verify(job)) {
                finish(job, null, denial(job));
                return;
            }
            // JNI is synchronous and holds this actual resolver worker until it returns.
            String raw = resolve
                ? nativeIo.resolve(job.request.identity, job.selection, key, () -> verify(job))
                : nativeIo.list(job.request.identity, key, () -> verify(job));
            if (!verify(job)) {
                finish(job, null, denial(job));
                return;
            }
            if (raw == null) throw new Wire.Failure("ProviderFailure");
            Map<String,Object> response = Wire.object(raw, Wire.RESULT);
            if (!Boolean.TRUE.equals(response.get("ok"))) {
                if (!Boolean.FALSE.equals(response.get("ok"))) throw new Wire.Failure("InvalidResponse");
                Object code = response.get("code");
                throw new Wire.Failure(code instanceof String ? (String)code : "ProviderFailure");
            }
            if (resolve) {
                if (!Wire.url(response.get("url"))) throw new Wire.Failure("InvalidResponse");
                if (!verify(job)) {
                    finish(job, null, denial(job));
                    return;
                }
                finish(job, Wire.json(Wire.obj("url", response.get("url"))), null);
            } else {
                listResult(job, response);
            }
        } catch (Wire.Failure failure) {
            finish(job, null, failure.code);
        } catch (UnsatisfiedLinkError | ExceptionInInitializerError | NoClassDefFoundError unavailable) {
            finish(job, null, "NotConfigured");
        } catch (VirtualMachineError | ThreadDeath fatal) {
            throw fatal;
        } catch (Throwable failure) {
            finish(job, null, "ProviderFailure");
        } finally {
            // No key is stored in Job, timer, selection, request, completed state, or a queue.
            key = null;
            job.thread = null;
            synchronized (lock) {
                if (live(job)) remove(job);
            }
            Thread.interrupted();
        }
    }

    private void listResult(Job job, Map<String,Object> response) {
        List<Object> items = Wire.array(response.get("items"));
        if (items.size() > 40) throw new Wire.Failure("InvalidResponse");
        List<Map<String,Object>> rows = new ArrayList<>();
        Map<String,String> privateSelections = new HashMap<>();
        for (Object item : items) {
            Map<String,Object> source = Wire.map(item);
            String selection = Wire.json(Wire.map(source.get("selection")));
            if (!Wire.bounded(selection, Wire.SELECTION)) throw new Wire.Failure("InvalidResponse");
            Map<String,Object> row = new TreeMap<>();
            String id;
            do { id = opaque(); } while (privateSelections.containsKey(id));
            row.put("id", id);
            row.put("filename", Wire.text(source.get("filename"), 1024, false));
            row.put("season", Wire.integer(source.get("season"), 0, 10000));
            row.put("episode", Wire.integer(source.get("episode"), 0, 10000));
            row.put("resolution", Wire.integer(source.get("resolution"), 0, 8640));
            row.put("video", Wire.text(source.get("video"), 128, true));
            row.put("audio", Wire.text(source.get("audio"), 128, true));
            if (!source.containsKey("seeders")) throw new Wire.Failure("InvalidResponse");
            Object seeders = source.get("seeders");
            if (seeders != null) Wire.integer(seeders, 0, Integer.MAX_VALUE);
            row.put("seeders", seeders);
            rows.add(row);
            privateSelections.put(id, selection);
        }
        Collections.sort(rows, (a, b) -> Long.compare((Long)b.get("resolution"), (Long)a.get("resolution")));
        if (!verify(job)) {
            finish(job, null, denial(job));
            return;
        }
        String result = null;
        String failure = null;
        synchronized (lock) {
            if (!live(job)) return;
            prune();
            if (sessions.size() >= 8 || uidSessions(job.owner.uid) >= 2) {
                failure = "Busy";
            } else if (clock.getAsLong() >= job.deadline) {
                failure = "Cancelled";
            } else {
                String id;
                do { id = opaque(); } while (sessions.containsKey(id));
                result = Wire.json(Wire.obj("sessionId", id, "choices", rows));
                if (!Wire.bounded(result, Wire.RESULT)) throw new Wire.Failure("InvalidResponse");
                sessions.put(id, new Session(job.owner, job.request, clock.getAsLong() + 600000, privateSelections));
            }
        }
        finish(job, result, failure);
    }

    private String opaque(){byte[] bytes=new byte[24];random.nextBytes(bytes);StringBuilder out=new StringBuilder(48);for(byte b:bytes)out.append(String.format(Locale.ROOT,"%02x",b&255));return out.toString();}
    private void expire(Job job) {
        Thread thread;
        Reply reply;
        synchronized (lock) {
            if (!live(job)) return;
            thread = job.thread;
            reply = job.reply;
            remove(job);
            // The worker cannot complete finally's lock block until this interrupt is delivered.
            if (thread != null) thread.interrupt();
        }
        if (reply != null) safeError(reply, "Cancelled");
    }

    /** Caller holds lock. Retires logical ownership; does not free the actual resolver worker. */
    private void remove(Job job) {
        if (job.owner.jobs.get(job.id) == job) job.owner.jobs.remove(job.id);
        if (job.timeout != null) job.timeout.cancel(false);
        job.reply = null;
        job.guard = null;
    }

    private void finish(Job job, String result, String error) {
        Reply reply;
        synchronized (lock) {
            if (!live(job)) return;
            reply = job.reply;
            // Commit one delivery under lock. Cancel/death before this point suppresses it.
            // Already committed Binder deliveries cannot be recalled; SDK also invalidates its token.
            remove(job);
        }
        if (reply == null) return;
        try {
            if (error == null) reply.result(result);
            else reply.error(Wire.error(error));
        } catch (RuntimeException ignored) {
            // Exception text never crosses the public protocol.
        }
    }

    private static void safeError(Reply reply, String code) {
        try { reply.error(Wire.error(code)); }
        catch (RuntimeException ignored) { }
    }

    /** SDK cancel/close is terminal for this client. Death and shutdown use the same path. */
    void dispose(Owner owner) {
        synchronized (lock) {
            if (!ownerLive(owner)) return;
            owner.active = false;
            clients.remove(owner.token);
            for (Job job : new ArrayList<>(owner.jobs.values())) {
                Thread thread = job.thread;
                remove(job);
                if (thread != null) thread.interrupt();
            }
            for (Iterator<Session> it = sessions.values().iterator(); it.hasNext();) {
                if (it.next().owner == owner) it.remove();
            }
        }
    }

    void cancel(Owner owner, String id) { if (Wire.id(id)) dispose(owner); }
    void closeSession(Owner owner, String id) { if (Wire.id(id)) dispose(owner); }

    @Override public void close() {
        synchronized (lock) {
            for (Owner owner : new ArrayList<>(clients.values())) dispose(owner);
            closed = true;
            sessions.clear();
        }
        timer.shutdownNow();
        workers.shutdownNow();
        guards.shutdownNow();
    }
}
