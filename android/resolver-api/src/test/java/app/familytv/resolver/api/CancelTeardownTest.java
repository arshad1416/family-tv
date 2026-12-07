package app.familytv.resolver.api;

import java.util.Collections;
import java.util.List;
import java.util.concurrent.AbstractExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;

public final class CancelTeardownTest {
    public static void main(String[] args) {
        Worker worker = new Worker();
        boolean[] state = new boolean[2];
        CancelTeardown.run(worker, () -> state[0] = true, () -> state[1] = true);
        if (!state[1] || !worker.isShutdown()) throw new AssertionError("local teardown did not happen");
        worker.accepted.run();
        if (!state[0]) throw new AssertionError("accepted remote cancellation dropped");
        state[1] = false;
        CancelTeardown.run(worker, () -> { throw new AssertionError(); }, () -> state[1] = true);
        if (!state[1]) throw new AssertionError("rejected command prevented local teardown");
        System.out.println("CancelTeardownTest: all checks passed");
    }
    private static final class Worker extends AbstractExecutorService {
        boolean shutdown; Runnable accepted;
        @Override public void execute(Runnable work) { if (shutdown) throw new RejectedExecutionException(); accepted = work; }
        @Override public void shutdown() { shutdown = true; }
        @Override public List<Runnable> shutdownNow() { throw new AssertionError("remote command interrupted"); }
        @Override public boolean isShutdown() { return shutdown; }
        @Override public boolean isTerminated() { return shutdown; }
        @Override public boolean awaitTermination(long time, TimeUnit unit) { return shutdown; }
    }
}
