package app.familytv.rdplus

/** Real controller boundary policy; fake liveness models callback ordering, never Android Binder. */
object ResolverBoundaryCheck {
    private class Peer(var alive: Boolean = true)
    @JvmStatic fun main(args: Array<String>) {
        val boundary = ResolverBoundary<Peer>()
        val first = Peer()
        val initial = boundary.get()
        check(boundary.attach(first, initial))
        check(boundary.accepts(first, initial) { it.alive }) { "current live owner must be accepted" }
        // Binder dies before the main-thread disconnect listener is delivered.
        first.alive = false
        check(!boundary.accepts(first, initial) { it.alive })
        var plays = 0
        if (boundary.accepts(first, initial) { it.alive }) plays++
        check(plays == 0)
        check(boundary.disconnect(first, initial))
        check(boundary.get() != initial)
        check(!boundary.disconnect(first, initial))
        // A result coroutine that started while live cannot consume after revalidation suspended.
        first.alive = true
        check(!boundary.accepts(first, initial) { it.alive })
        val second = Peer()
        val recovered = boundary.get()
        check(boundary.attach(second, recovered))
        check(boundary.accepts(second, recovered) { it.alive })
        check(!boundary.disconnect(first, initial))
        check(boundary.accepts(second, recovered) { it.alive })
        boundary.incrementAndGet() // explicit cancel/disposal also detaches ownership
        check(!boundary.accepts(second, recovered) { it.alive })
        val thirdEpoch = boundary.get()
        check(!boundary.attach(first, initial))
        check(boundary.attach(first, thirdEpoch))
        check(!boundary.accepts(first, initial) { it.alive })
        check(boundary.accepts(first, thirdEpoch) { it.alive })
        boundary.detach(first)
        check(!boundary.accepts(first, thirdEpoch) { it.alive })
        // No boundary monitor may be held while calling SDK liveness: SDK callbacks can
        // already hold their own lock when they invalidate the host's boundary.
        val lockBoundary = ResolverBoundary<Peer>()
        val lockedPeer = Peer()
        val lockedEpoch = lockBoundary.get()
        check(lockBoundary.attach(lockedPeer, lockedEpoch))
        val liveEntered = java.util.concurrent.CountDownLatch(1)
        val invalidated = java.util.concurrent.CountDownLatch(1)
        val failure = java.util.concurrent.atomic.AtomicReference<Throwable?>()
        val accepted = java.util.concurrent.atomic.AtomicBoolean(true)
        val guardThread = Thread {
            try {
                accepted.set(lockBoundary.accepts(lockedPeer, lockedEpoch) {
                    liveEntered.countDown()
                    check(invalidated.await(1500, java.util.concurrent.TimeUnit.MILLISECONDS)) { "ownership invalidation blocked by liveness monitor" }
                    true
                })
            } catch (problem: Throwable) { failure.set(problem) }
        }.apply { isDaemon = true }
        val callbackThread = Thread {
            try {
                check(liveEntered.await(1500, java.util.concurrent.TimeUnit.MILLISECONDS))
                check(lockBoundary.disconnect(lockedPeer, lockedEpoch))
                invalidated.countDown()
            } catch (problem: Throwable) { failure.set(problem) }
        }.apply { isDaemon = true }
        guardThread.start(); callbackThread.start()
        guardThread.join(4000); callbackThread.join(4000)
        check(!guardThread.isAlive && !callbackThread.isAlive) { "boundary threads did not finish" }
        check(failure.get() == null) { failure.get()?.message ?: "boundary thread failed" }
        check(!accepted.get()) { "ownership changed during external liveness must reject the result" }
        println("RD+ resolver boundary ordering checks passed")

    }
}
