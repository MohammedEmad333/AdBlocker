package com.example.adblocker;

/**
 * Collect network-change requests while a single DNS recovery worker probes.
 * Unlike a busy flag, the latest change is replayed after the current probe,
 * including a null preference meaning "re-evaluate all underlying networks".
 *
 * As in {@link FilterRefreshQueue}, reset() starts a new session so a probe
 * still running from a stopped VPN session cannot publish into, or run beside,
 * the worker of the next session.
 */
final class ResolverRefreshQueue<T> {
    static final long NO_WORKER = -1L;

    static final class Request<T> {
        final T preferred;
        private Request(T preferred) { this.preferred = preferred; }
    }

    private long session;
    private boolean workerActive;
    private boolean pending;
    private T preferred;

    /** Returns a worker ticket only to the caller responsible for starting the worker. */
    synchronized long request(T nextPreferred) {
        preferred = nextPreferred;
        pending = true;
        if (workerActive) return NO_WORKER;
        workerActive = true;
        return session;
    }

    /** Returns null when idle (atomically allowing a new worker) or for a stale ticket. */
    synchronized Request<T> next(long ticket) {
        if (ticket != session) return null;
        if (!pending) {
            workerActive = false;
            return null;
        }
        T nextPreferred = preferred;
        preferred = null;
        pending = false;
        return new Request<>(nextPreferred);
    }

    synchronized boolean hasPending() {
        return pending;
    }

    /** False once reset() has started a newer session than the ticket's. */
    synchronized boolean isCurrent(long ticket) {
        return ticket == session;
    }

    /** Only for shutdown or failure to launch the worker. */
    synchronized void reset() {
        session++;
        workerActive = false;
        pending = false;
        preferred = null;
    }
}
