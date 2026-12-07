package app.familytv.resolver.api;
import android.os.IBinder;
import app.familytv.resolver.api.IResolverGuard;
import app.familytv.resolver.api.IResolverCallback;
interface IResolverService {
    String negotiate(IBinder client) = 1;
    oneway void list(IBinder client, String requestId, String requestJson, String apiKey, IResolverGuard guard, IResolverCallback callback) = 2;
    oneway void resolve(IBinder client, String requestId, String requestJson, String apiKey, IResolverGuard guard, IResolverCallback callback) = 3;
    oneway void cancel(IBinder client, String requestId) = 4;
    oneway void close(IBinder client, String sessionId) = 5;
}
