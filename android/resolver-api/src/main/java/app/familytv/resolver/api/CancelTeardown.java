package app.familytv.resolver.api;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;

/** Preserve an accepted best-effort remote close while always tearing down locally. */
final class CancelTeardown {
    static void run(ExecutorService worker, Runnable command, Runnable teardown) {
        try { if (command != null) worker.execute(command); }
        catch (RejectedExecutionException ignored) { }
        finally { worker.shutdown(); teardown.run(); }
    }
    private CancelTeardown() {}
}
