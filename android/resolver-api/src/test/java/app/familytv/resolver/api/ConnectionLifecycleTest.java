package app.familytv.resolver.api;

import java.util.ArrayList;
import java.util.List;

/** Exercises the same deferred disconnect-delivery gate used by ResolverClient. */
public final class ConnectionLifecycleTest {
    private static void check(boolean value) { if (!value) throw new AssertionError(); }
    public static void main(String[] args) {
        ConnectionLifecycle connection = new ConnectionLifecycle();
        List<String> events = new ArrayList<>();
        List<Runnable> main = new ArrayList<>();
        check(connection.ready()); events.add("ready");
        connection.terminate();
        main.add(() -> { if (connection.takeDisconnect()) events.add("disconnected"); });
        connection.terminate(); // Binder death plus ServiceConnection disconnection
        main.add(() -> { if (connection.takeDisconnect()) events.add("duplicate"); });
        main.forEach(Runnable::run);
        check(events.size() == 2 && events.get(0).equals("ready") && events.get(1).equals("disconnected"));
        check(!connection.ready());
        check(!connection.takeDisconnect());

        ConnectionLifecycle beforeReady = new ConnectionLifecycle();
        beforeReady.terminate();
        check(!beforeReady.takeDisconnect()); // connect failure remains ConnectCallback-only
        check(!beforeReady.ready()); // queued readiness cannot revive a dead client

        ConnectionLifecycle explicit = new ConnectionLifecycle();
        check(explicit.ready());
        explicit.dispose(); explicit.terminate();
        check(!explicit.takeDisconnect()); // cancel/close/session close are silent

        ConnectionLifecycle queued = new ConnectionLifecycle();
        check(queued.ready()); queued.terminate();
        queued.dispose();
        check(!queued.takeDisconnect()); // explicit close suppresses already-queued terminal event

        ConnectionLifecycle unused = new ConnectionLifecycle();
        unused.dispose();
        check(!unused.ready()); unused.terminate();
        check(!unused.takeDisconnect());
        System.out.println("ConnectionLifecycleTest: all checks passed");
    }
}
