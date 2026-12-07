package app.familytv.addon.rdplus;

import android.app.Service;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.os.Binder;
import android.os.Build;
import android.os.IBinder;
import android.os.RemoteException;
import android.os.SystemClock;
import app.familytv.resolver.api.IResolverCallback;
import app.familytv.resolver.api.IResolverGuard;
import app.familytv.resolver.api.IResolverService;
import java.security.MessageDigest;
import java.util.*;

/**
 * Explicit-bind-only resolver, bound only by this app's own RD+ layer (not exported). It still authenticates every
 * transaction: the caller must be this package alone, with its sole current signer. No UI, listener, pairing,
 * player, or credential persistence.
 */
public final class RdPlusService extends Service {
    private static final String HANDSHAKE = "{\"protocol\":1,\"providerId\":\"rdplus\",\"list\":true,\"resolve\":true,\"cancel\":true}";
    private final Object clientsLock = new Object();
    private final Map<IBinder,Client> clients = new HashMap<>();
    private Set<String> pins;
    private ResolverEngine engine;

    private final class Client implements IBinder.DeathRecipient {
        final int uid;
        final IBinder token;
        final ResolverEngine.Owner owner;
        Client(int uid, IBinder token) {
            this.uid = uid;
            this.token = token;
            owner = engine.register(uid, token, () -> trusted(uid));
        }
        @Override public void binderDied() { release(this); }
    }

    @Override public void onCreate() {
        super.onCreate();
        pins = OwnSigner.pins(this);
        engine = new ResolverEngine(new ResolverEngine.NativeIo() {
            public String list(String identity, String key, NativeGuard guard) {
                return NativeResolver.list(identity, key, guard);
            }
            public String resolve(String identity, String selection, String key, NativeGuard guard) {
                return NativeResolver.resolve(identity, selection, key, guard);
            }
        }, SystemClock::elapsedRealtime, 150000, 10000);
    }

    /** Always called outside engine/clients monitors; rechecks the sole current signer. */
    private boolean trusted(int uid) {
        if (uid < 0 || pins == null || pins.isEmpty()) return false;
        try {
            PackageManager pm = getPackageManager();
            String[] packages = pm.getPackagesForUid(uid);
            if (packages == null || packages.length != 1 || !getPackageName().equals(packages[0])) return false;
            @SuppressWarnings("deprecation")
            PackageInfo info = pm.getPackageInfo(getPackageName(), Build.VERSION.SDK_INT >= 28
                ? PackageManager.GET_SIGNING_CERTIFICATES : PackageManager.GET_SIGNATURES);
            if (info.applicationInfo == null || info.applicationInfo.uid != uid || info.sharedUserId != null) return false;
            Signature[] current;
            if (Build.VERSION.SDK_INT >= 28) {
                if (info.signingInfo == null || info.signingInfo.hasMultipleSigners()) return false;
                current = info.signingInfo.getApkContentsSigners();
            } else {
                @SuppressWarnings("deprecation") Signature[] legacy = info.signatures;
                current = legacy;
            }
            if (current == null || current.length != 1) return false;
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(current[0].toByteArray());
            StringBuilder pin = new StringBuilder(64);
            for (byte b : hash) pin.append(String.format(Locale.ROOT, "%02x", b & 255));
            return pins.contains(pin.toString());
        } catch (PackageManager.NameNotFoundException | RuntimeException | java.security.NoSuchAlgorithmException ignored) {
            return false;
        }
    }

    private void authorize(int uid) {
        if (!trusted(uid)) throw new SecurityException("UntrustedPeer");
    }

    private Client client(int uid, IBinder token, boolean create) {
        if (token == null) throw new SecurityException("UntrustedPeer");
        synchronized (clientsLock) {
            Client client = clients.get(token);
            if (client != null) {
                if (client.uid != uid) throw new SecurityException("UntrustedPeer");
                return client;
            }
            if (!create) throw new SecurityException("UntrustedPeer");
            if (clients.size() >= 16) throw new SecurityException("Busy");
            try {
                client = new Client(uid, token);
                clients.put(token, client);
                token.linkToDeath(client, 0);
                if (!token.isBinderAlive() || clients.get(token) != client) {
                    release(client);
                    throw new SecurityException("UntrustedPeer");
                }
                return client;
            } catch (RemoteException | RuntimeException failure) {
                Client dead = clients.remove(token);
                if (dead != null) engine.dispose(dead.owner);
                throw new SecurityException("UntrustedPeer");
            }
        }
    }

    private void release(Client client) {
        synchronized (clientsLock) {
            if (clients.get(client.token) != client) return;
            clients.remove(client.token);
            engine.dispose(client.owner);
            try { client.token.unlinkToDeath(client, 0); }
            catch (RuntimeException ignored) { }
        }
    }

    private void request(int uid, IBinder token, String requestId, String json, String key,
                         IResolverGuard guard, IResolverCallback callback, boolean resolve) {
        authorize(uid);
        Client client = client(uid, token, false);
        if (callback == null || callback.asBinder() == null) return;
        ResolverEngine.Guard verification = guard == null || guard.asBinder() == null
            ? null : () -> guard.verify(requestId);
        engine.submit(client.owner, requestId, json, key, verification, new ResolverEngine.Reply() {
            public void result(String result) {
                try { callback.onResult(requestId, result); }
                catch (RemoteException | RuntimeException ignored) { }
            }
            public void error(String code) {
                try { callback.onError(requestId, Wire.error(code)); }
                catch (RemoteException | RuntimeException ignored) { }
            }
        }, resolve);
    }

    private final IResolverService.Stub binder = new IResolverService.Stub() {
        @Override public String negotiate(IBinder token) {
            int uid = Binder.getCallingUid();
            authorize(uid);
            client(uid, token, true);
            return HANDSHAKE;
        }
        @Override public void list(IBinder token, String id, String json, String key,
                                   IResolverGuard guard, IResolverCallback callback) {
            int uid = Binder.getCallingUid();
            request(uid, token, id, json, key, guard, callback, false);
        }
        @Override public void resolve(IBinder token, String id, String json, String key,
                                      IResolverGuard guard, IResolverCallback callback) {
            int uid = Binder.getCallingUid();
            request(uid, token, id, json, key, guard, callback, true);
        }
        @Override public void cancel(IBinder token, String id) {
            int uid = Binder.getCallingUid();
            authorize(uid);
            Client client = client(uid, token, false);
            if (Wire.id(id)) release(client);
        }
        @Override public void close(IBinder token, String id) {
            int uid = Binder.getCallingUid();
            authorize(uid);
            Client client = client(uid, token, false);
            if (Wire.id(id)) release(client);
        }
    };

    @Override public IBinder onBind(Intent intent) {
        return intent != null && new ComponentName(this, RdPlusService.class).equals(intent.getComponent()) ? binder : null;
    }
    @Override public boolean onUnbind(Intent intent) { return false; }
    @Override public void onDestroy() {
        synchronized (clientsLock) {
            for (Client client : new ArrayList<>(clients.values())) release(client);
            engine.close();
        }
        super.onDestroy();
    }
}
