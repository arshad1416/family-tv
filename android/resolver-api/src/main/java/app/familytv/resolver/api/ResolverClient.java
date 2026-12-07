package app.familytv.resolver.api;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.content.pm.Signature;
import android.os.Binder;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.RemoteException;

import org.json.JSONArray;
import org.json.JSONObject;
import org.json.JSONTokener;

import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * Protocol 1 client. All application completion callbacks run on the main thread;
 * RequestGuard runs on at most two background workers and must be interruptible.
 * A client is single-use: create a new instance after disconnect/failure/close.
 * Pins are 64 hexadecimal SHA-256 digits of current signing certificates. Rotation
 * history and multiple current signers are deliberately not accepted by this policy.
 */
public final class ResolverClient implements AutoCloseable {
    public interface ConnectCallback { void onReady(); void onFailure(String code); }
    public interface DisconnectListener { void onDisconnected(String code); }
    public interface RequestGuard { boolean verify(String requestId); }
    public interface Callback { void success(String requestId, String json); void failure(String requestId, String code); }

    private static final long TIMEOUT_SECONDS = 10;
    private final Object lock = new Object();
    private final Context context;
    private final ComponentName component;
    private final Set<String> pins;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final IBinder client = new Binder();
    // No pending IPC queue: API keys never wait behind other requests.
    private final ThreadPoolExecutor ipc = pool("resolver-ipc");
    private final GuardExecutor guards = new GuardExecutor();
    private final ScheduledThreadPoolExecutor timer = new ScheduledThreadPoolExecutor(1, r -> daemon(r, "resolver-timeout"));
    private final RequestOwnership ownership = new RequestOwnership();
    private final ConnectionLifecycle lifecycle = new ConnectionLifecycle();
    private final Map<String, Request> requests = new HashMap<>();
    private ServiceConnection connection;
    private IBinder remoteBinder;
    private IBinder.DeathRecipient death;
    private IResolverService service;
    private ConnectCallback connecting;
    private DisconnectListener disconnectListener;
    private int providerUid = -1;
    private long epoch;
    private boolean started;
    private boolean bound;
    private boolean closed;
    private boolean disposed;

    public ResolverClient(Context context, String providerPackage, String serviceClass, Set<String> pins) {
        if (context == null) throw new IllegalArgumentException("context");
        this.context = context.getApplicationContext();
        String pkg = providerPackage == null ? "" : providerPackage;
        String cls = serviceClass == null ? "" : serviceClass;
        if (cls.startsWith(".")) cls = pkg + cls;
        component = new ComponentName(pkg, cls);
        this.pins = ResolverPolicy.pins(pins);
        timer.setRemoveOnCancelPolicy(true);
    }

    private static Thread daemon(Runnable r, String name) { Thread t = new Thread(r, name); t.setDaemon(true); return t; }
    private static ThreadPoolExecutor pool(String name) {
        return new ThreadPoolExecutor(0, 2, 30, TimeUnit.SECONDS, new SynchronousQueue<>(), r -> daemon(r, name), new ThreadPoolExecutor.AbortPolicy());
    }

    /** Register before connect; null clears the listener before this client is started. */
    public void setDisconnectListener(DisconnectListener listener) {
        synchronized (lock) {
            if (started || closed) throw new IllegalStateException("client already started");
            disconnectListener = listener;
        }
    }

    /** Cached Binder liveness only; this never performs a blocking ping/transaction. */
    public boolean isConnected() {
        synchronized (lock) {
            return !closed && service != null && remoteBinder != null && remoteBinder.isBinderAlive();
        }
    }

    public void connect(ConnectCallback callback) {
        if (callback == null) throw new IllegalArgumentException("callback");
        synchronized (lock) {
            if (closed || started) { postFailure(() -> callback.onFailure("SessionChanged")); return; }
            started = true;
            connecting = callback;
        }
        try {
            ipc.execute(() -> {
                String error = verifyPeer(component);
                if (error != null) { terminate(error); return; }
                main.post(this::bind);
            });
            timer.schedule(() -> terminateIfConnecting("ProviderFailure"), TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (RejectedExecutionException e) { terminate("Busy"); }
    }

    private void bind() {
        synchronized (lock) {
            if (closed) return;
            connection = new ServiceConnection() {
                @Override public void onServiceConnected(ComponentName name, IBinder binder) { connected(name, binder); }
                @Override public void onServiceDisconnected(ComponentName name) { terminate("SessionChanged"); }
                @Override public void onBindingDied(ComponentName name) { terminate("SessionChanged"); }
                @Override public void onNullBinding(ComponentName name) { terminate("ProviderFailure"); }
            };
            try {
                bound = context.bindService(new Intent().setComponent(component), connection, Context.BIND_AUTO_CREATE);
                if (!bound) terminate("NotInstalled");
            } catch (SecurityException e) { terminate("UntrustedPeer"); }
            catch (RuntimeException e) { terminate("ProviderFailure"); }
        }
    }

    private void connected(ComponentName name, IBinder binder) {
        try {
            ipc.execute(() -> {
                String error = verifyPeer(name);
                if (error != null || binder == null) { terminate(error == null ? "UntrustedPeer" : error); return; }
                final long generation;
                try {
                    synchronized (lock) {
                        if (closed || service != null || remoteBinder != null) return;
                        generation = epoch;
                        remoteBinder = binder;
                        death = () -> terminate("SessionChanged");
                        binder.linkToDeath(death, 0);
                    }
                    IResolverService candidate = IResolverService.Stub.asInterface(binder);
                    String response = candidate.negotiate(client);
                    if (!validHandshake(response)) { terminate("IncompatibleVersion"); return; }
                    main.post(() -> {
                        synchronized (lock) {
                            if (closed || generation != epoch || connecting == null || !lifecycle.ready()) return;
                            service = candidate;
                            ConnectCallback callback = connecting;
                            connecting = null;
                            callback.onReady();
                        }
                    });
                } catch (RemoteException | RuntimeException e) { terminate("ProviderFailure"); }
            });
        } catch (RejectedExecutionException e) { terminate("Busy"); }
    }

    private boolean validHandshake(String json) {
        if (!ResolverPolicy.boundedJson(json, ResolverPolicy.REQUEST_BYTES)) return false;
        try {
            JSONObject value = parseObject(json);
            return ResolverPolicy.protocol(value.opt("protocol"), value.opt("providerId"), value.opt("list"), value.opt("resolve"), value.opt("cancel"));
        } catch (Exception e) { return false; }
    }

    @SuppressWarnings("deprecation")
    private String verifyPeer(ComponentName name) {
        if (!component.equals(name) || pins.isEmpty()) return "UntrustedPeer";
        try {
            PackageManager pm = context.getPackageManager();
            ServiceInfo info = pm.getServiceInfo(name, 0);
            if (!info.enabled || !info.exported || !info.applicationInfo.enabled || !component.getPackageName().equals(info.packageName)) return "UntrustedPeer";
            PackageInfo pkg = pm.getPackageInfo(component.getPackageName(), Build.VERSION.SDK_INT >= 28 ? PackageManager.GET_SIGNING_CERTIFICATES : PackageManager.GET_SIGNATURES);
            if (pkg.sharedUserId != null) return "UntrustedPeer";
            Signature[] signatures;
            if (Build.VERSION.SDK_INT >= 28) {
                if (pkg.signingInfo == null || pkg.signingInfo.hasMultipleSigners()) return "UntrustedPeer";
                signatures = pkg.signingInfo.getApkContentsSigners();
            } else signatures = pkg.signatures;
            if (signatures == null || signatures.length != 1) return "UntrustedPeer";
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(signatures[0].toByteArray());
            StringBuilder hex = new StringBuilder(64);
            for (byte b : hash) hex.append(String.format(java.util.Locale.ROOT, "%02x", b & 255));
            if (!ResolverPolicy.trustedSigner(pins, new String[]{hex.toString()})) return "UntrustedPeer";
            int uid = info.applicationInfo.uid;
            String[] packages = pm.getPackagesForUid(uid);
            if (!ResolverPolicy.exclusiveUid(pkg.sharedUserId, component.getPackageName(), packages)) return "UntrustedPeer";
            synchronized (lock) {
                if (providerUid != -1 && providerUid != uid) return "UntrustedPeer";
                providerUid = uid;
            }
            return null;
        } catch (PackageManager.NameNotFoundException e) { return "NotInstalled"; }
        catch (Exception e) { return "UntrustedPeer"; }
    }

    public void list(String id, String json, String key, RequestGuard guard, Callback callback) { request(false, id, json, key, guard, callback); }
    public void resolve(String id, String json, String key, RequestGuard guard, Callback callback) { request(true, id, json, key, guard, callback); }

    private void request(boolean resolve, String id, String json, String key, RequestGuard guard, Callback callback) {
        if (callback == null) throw new IllegalArgumentException("callback");
        String error = !ResolverPolicy.validId(id) || !validObject(json, ResolverPolicy.REQUEST_BYTES) ? "InvalidResponse"
            : !ResolverPolicy.validKey(key) ? "NotConfigured" : guard == null ? "IdentityUnverified" : null;
        final Request request;
        synchronized (lock) {
            if (error == null && (closed || service == null)) error = "SessionChanged";
            if (error != null) { final String code = error; postFailure(() -> callback.failure(id, code)); return; }
            request = new Request(id, guard, callback, epoch, service, resolve);
            if (!ownership.add(id, request)) { postFailure(() -> callback.failure(id, "Busy")); return; }
            requests.put(id, request);
        }
        try {
            ipc.execute(() -> {
                if (!active(request)) return;
                try {
                    if (resolve) request.peer.resolve(client, id, json, key, request.guardBinder, request.callbackBinder);
                    else request.peer.list(client, id, json, key, request.guardBinder, request.callbackBinder);
                } catch (RemoteException | RuntimeException e) { deliver(request, null, "ProviderFailure"); }
            });
        } catch (RejectedExecutionException e) { deliver(request, null, "Busy"); }
    }

    private static boolean validObject(String value, int limit) {
        if (!ResolverPolicy.boundedJson(value, limit)) return false;
        try { parseObject(value); return true; } catch (Exception e) { return false; }
    }

    private static boolean validResponse(boolean resolve, String json) {
        if (!ResolverPolicy.boundedJson(json, ResolverPolicy.RESULT_BYTES)) return false;
        try {
            JSONObject value = parseObject(json);
            if (resolve) return ResponsePolicy.resolve(value.opt("url"));
            JSONArray choices = value.optJSONArray("choices");
            if (choices == null || choices.length() > 40) return false;
            ArrayList<Object> rows = new ArrayList<>();
            for (int i = 0; i < choices.length(); i++) {
                JSONObject row = choices.optJSONObject(i);
                if (row == null) return false;
                Map<String, Object> fields = new HashMap<>();
                for (String name : new String[]{"id", "filename", "season", "episode", "resolution", "video", "audio", "seeders"}) {
                    if (row.has(name)) fields.put(name, row.isNull(name) ? null : row.opt(name));
                }
                rows.add(fields);
            }
            return ResponsePolicy.list(value.opt("sessionId"), rows);
        } catch (Exception e) { return false; }
    }

    private static JSONObject parseObject(String value) throws Exception {
        JSONTokener parser = new JSONTokener(value);
        Object parsed = parser.nextValue();
        if (!(parsed instanceof JSONObject) || parser.nextClean() != 0) throw new IllegalArgumentException("json");
        return (JSONObject) parsed;
    }

    private void postFailure(Runnable callback) {
        main.post(() -> { synchronized (lock) { if (!disposed) callback.run(); } });
    }

    private boolean active(Request request) { synchronized (lock) { return !closed && request.epoch == epoch && ownership.owns(request.id, request); } }
    private boolean authenticated(Request request, String id) {
        synchronized (lock) { return ResolverPolicy.trustedUid(Binder.getCallingUid(), providerUid) && request.id.equals(id) && active(request); }
    }

    private final class Request {
        final String id;
        final RequestGuard guard;
        final Callback callback;
        final long epoch;
        final IResolverService peer;
        final boolean resolve;
        Future<?> verification;
        boolean verifying;
        boolean replied;
        Request(String id, RequestGuard guard, Callback callback, long epoch, IResolverService peer, boolean resolve) {
            this.id = id; this.guard = guard; this.callback = callback; this.epoch = epoch; this.peer = peer; this.resolve = resolve;
        }
        final IResolverGuard guardBinder = new IResolverGuard.Stub() {
            @Override public boolean verify(String requestId) {
                if (!authenticated(Request.this, requestId)) return false;
                final Future<Boolean> work;
                synchronized (lock) {
                    if (!active(Request.this) || verifying || replied) return false;
                    verifying = true;
                    try {
                        work = guards.submit(() -> active(Request.this) && guard.verify(id) && active(Request.this));
                        verification = work;
                    } catch (RejectedExecutionException e) { verifying = false; return false; }
                }
                try { return GuardExecutor.await(work, TIMEOUT_SECONDS, TimeUnit.SECONDS) && active(Request.this); }
                finally { synchronized (lock) { verifying = false; verification = null; } }
            }
        };
        final IResolverCallback callbackBinder = new IResolverCallback.Stub() {
            @Override public void onResult(String requestId, String responseJson) {
                if (!authenticated(Request.this, requestId)) return;
                if (!validResponse(resolve, responseJson)) { deliver(Request.this, null, "InvalidResponse"); return; }
                deliver(Request.this, responseJson, null);
            }
            @Override public void onError(String requestId, String code) {
                if (authenticated(Request.this, requestId)) deliver(Request.this, null, ResolverPolicy.remoteError(code));
            }
        };
    }

    private void deliver(Request request, String json, String error) {
        synchronized (lock) {
            if (!active(request) || request.replied) return;
            request.replied = true; // a malicious peer cannot flood the main queue
        }
        main.post(() -> {
            synchronized (lock) {
                if (!active(request)) return;
                remove(request.id);
                if (error == null) request.callback.success(request.id, json);
                else request.callback.failure(request.id, error);
            }
        });
    }

    private void remove(String id) {
        ownership.remove(id);
        Request old = requests.remove(id);
        if (old != null && old.verification != null) old.verification.cancel(true);
    }

    /** Cancels the request and tears down this single-use client, suppressing pending callbacks. */
    public void cancel(String id) { cancelAndClose(id, false); }

    /** Closes the remote session and tears down this single-use client. */
    public void closeSession(String id) { cancelAndClose(id, true); }

    private void cancelAndClose(String id, boolean session) {
        if (!ResolverPolicy.validId(id)) return;
        synchronized (lock) {
            disposed = true;
            lifecycle.dispose();
            connecting = null;
            invalidate();
            final IResolverService peer = closed ? null : service;
            Runnable command = peer == null ? null : () -> {
                try { if (session) peer.close(client, id); else peer.cancel(client, id); }
                catch (RemoteException | RuntimeException ignored) { }
            };
            // Schedule before graceful worker shutdown. Teardown never interrupts an accepted close.
            CancelTeardown.run(ipc, command, () -> terminate("Cancelled", true));
        }
    }

    private void invalidate() {
        for (Request r : requests.values()) if (r.verification != null) r.verification.cancel(true);
        requests.clear(); ownership.clear(); epoch++;
    }

    private void terminateIfConnecting(String code) { synchronized (lock) { if (connecting != null) terminate(code); } }
    private void terminate(String code) { terminate(code, false); }
    private void terminate(String code, boolean gracefulIpc) {
        final ConnectCallback callback;
        synchronized (lock) {
            if (closed) return;
            closed = true;
            lifecycle.terminate();
            callback = connecting; connecting = null;
            invalidate(); service = null;
            if (remoteBinder != null && death != null) {
                try { remoteBinder.unlinkToDeath(death, 0); } catch (RuntimeException ignored) { }
            }
            remoteBinder = null;
        }
        if (!gracefulIpc) ipc.shutdownNow();
        guards.close(); timer.shutdownNow();
        main.post(() -> {
            synchronized (lock) {
                if (bound && connection != null) {
                    try { context.unbindService(connection); } catch (RuntimeException ignored) { }
                    bound = false;
                }
                if (lifecycle.takeDisconnect() && disconnectListener != null) {
                    disconnectListener.onDisconnected(ResolverPolicy.remoteError(code));
                }
            }
            if (callback != null) postFailure(() -> callback.onFailure(code));
        });
    }

    /** Releases binding and workers, suppressing pending application callbacks. */
    @Override public void close() {
        synchronized (lock) {
            disposed = true;
            lifecycle.dispose();
            connecting = null;
            invalidate();
        }
        terminate("Cancelled");
    }
}
