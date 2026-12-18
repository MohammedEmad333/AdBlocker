package com.example.adblocker;

/**
 * Coalesces filter reload requests while a single background worker runs.
 * A forced refresh is never downgraded by later ordinary settings updates.
 *
 * The caller starts a worker only when request() returns a ticket other than
 * {@link #NO_WORKER}. That worker drains next(ticket) until it returns null,
 * which atomically releases ownership.
 *
 * reset() starts a new session: a worker still running from the previous VPN
 * session holds a stale ticket, gets null from next() and must not publish its
 * result, so it can never run alongside the new session's worker.
 */
final class FilterRefreshQueue {
    static final long NO_WORKER = -1L;

    private long session;
    private boolean workerActive;
    private boolean pending;
    private boolean pendingForce;

    /** Returns the worker ticket, or {@link #NO_WORKER} if a worker already runs. */
    synchronized long request(boolean force) {
        pending = true;
        pendingForce |= force;
        if (workerActive) return NO_WORKER;
        workerActive = true;
        return session;
    }

    /** Null means there is no further work (or the ticket is stale). */
    synchronized Boolean next(long ticket) {
        if (ticket != session) return null;
        if (!pending) {
            workerActive = false;
            return null;
        }
        boolean force = pendingForce;
        pending = false;
        pendingForce = false;
        return force;
    }

    /** False once reset() has started a newer session than the ticket's. */
    synchronized boolean isCurrent(long ticket) {
        return ticket == session;
    }

    /** Reset only when a worker cannot start or the VPN is stopping. */
    synchronized void reset() {
        session++;
        workerActive = false;
        pending = false;
        pendingForce = false;
    }
}
