package app.familytv.rdplus

/** Controller ownership and liveness boundary, independent of Android callback scheduling. */
internal class ResolverBoundary<C : Any> {
    private var generation = 0L
    private var owner: C? = null
    @Synchronized fun get() = generation
    @Synchronized fun incrementAndGet(): Long { owner = null; return ++generation }
    @Synchronized fun attach(client: C, expected: Long): Boolean {
        if (expected != generation || owner != null) return false
        owner = client
        return true
    }
    fun accepts(client: C, expected: Long, live: (C) -> Boolean): Boolean {
        // SDK liveness takes the SDK's own monitor. Its callbacks may already hold
        // that monitor when entering this boundary, so never call it under ours.
        if (!synchronized(this) { expected == generation && owner === client }) return false
        if (!live(client)) return false
        // Disconnect/cancel may have run while liveness was queried outside the lock.
        return synchronized(this) { expected == generation && owner === client }
    }
    @Synchronized fun disconnect(client: C, expected: Long): Boolean {
        if (expected != generation || owner !== client) return false
        owner = null
        generation++
        return true
    }
    @Synchronized fun detach(client: C) { if (owner === client) owner = null }
}
