package app.familytv.resolver.api;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;

/** Tests the same bounded execution/deadline primitive used by Binder guards. */
public final class GuardExecutorTest {
    public static void main(String[] args) throws Exception {
        GuardExecutor executor = new GuardExecutor();
        CountDownLatch started = new CountDownLatch(2);
        CountDownLatch release = new CountDownLatch(1);
        try {
            Future<Boolean> first = executor.submit(() -> block(started, release));
            Future<Boolean> second = executor.submit(() -> block(started, release));
            if (!started.await(1, TimeUnit.SECONDS)) throw new AssertionError("workers did not start");
            try { executor.submit(() -> true); throw new AssertionError("guard pool was unbounded"); }
            catch (RejectedExecutionException expected) { }
            long before = System.nanoTime();
            if (GuardExecutor.await(first, 25, TimeUnit.MILLISECONDS)) throw new AssertionError("timed out guard accepted");
            if (!first.isCancelled()) throw new AssertionError("guard was not interrupted");
            if (TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - before) > 1000) throw new AssertionError("deadline not bounded");
            release.countDown();
            if (!GuardExecutor.await(second, 1, TimeUnit.SECONDS)) throw new AssertionError("successful guard rejected");
        } finally { release.countDown(); executor.close(); }
        try { executor.submit(() -> true); throw new AssertionError("closed pool accepted work"); }
        catch (RejectedExecutionException expected) { }
        System.out.println("GuardExecutorTest: all checks passed");
    }
    private static boolean block(CountDownLatch started, CountDownLatch release) {
        started.countDown();
        try { release.await(); return true; } catch (InterruptedException e) { Thread.currentThread().interrupt(); return false; }
    }
}
