package app.familytv.resolver.api;

/** Access is serialized by ResolverClient's lock; main delivery claims an event once. */
final class ConnectionLifecycle {
    private boolean ready;
    private boolean terminal;
    private boolean disposed;
    private boolean disconnectPending;
    boolean ready() {
        if (terminal || disposed || ready) return false;
        ready = true;
        return true;
    }
    void terminate() {
        if (terminal) return;
        terminal = true;
        disconnectPending = ready && !disposed;
    }
    void dispose() { disposed = true; disconnectPending = false; }
    boolean takeDisconnect() {
        if (disposed || !disconnectPending) return false;
        disconnectPending = false;
        return true;
    }
}
