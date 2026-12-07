package app.familytv.resolver.api;

import java.util.concurrent.Future;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.Callable;

/** Zero queued guards, at most two running guards, and a caller-visible deadline. */
final class GuardExecutor implements AutoCloseable {
    private final ThreadPoolExecutor workers = new ThreadPoolExecutor(0, 2, 30, TimeUnit.SECONDS,
        new SynchronousQueue<>(), r -> {
            Thread t = new Thread(r, "resolver-guard"); t.setDaemon(true); return t;
        }, new ThreadPoolExecutor.AbortPolicy());
    Future<Boolean> submit(Callable<Boolean> guard) { return workers.submit(guard); }
    static boolean await(Future<Boolean> work, long timeout, TimeUnit unit) {
        try { return work.get(timeout, unit); }
        catch (InterruptedException e) { Thread.currentThread().interrupt(); work.cancel(true); return false; }
        catch (Exception e) { work.cancel(true); return false; }
    }
    @Override public void close() { workers.shutdownNow(); }
}
