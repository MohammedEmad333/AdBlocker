package com.example.adblocker;

import org.junit.Test;
import static org.junit.Assert.*;

public class FilterRefreshQueueTest {
    @Test public void startsOneWorkerAndReleasesOwnershipWhenIdle() {
        FilterRefreshQueue q = new FilterRefreshQueue();
        long t = q.request(false); assertNotEquals(FilterRefreshQueue.NO_WORKER, t);
        assertEquals(FilterRefreshQueue.NO_WORKER, q.request(false));
        assertEquals(Boolean.FALSE, q.next(t)); // requests coalesced before worker ran
        assertNull(q.next(t));
        t = q.request(true); assertNotEquals(FilterRefreshQueue.NO_WORKER, t);
        assertEquals(Boolean.TRUE, q.next(t));
        assertNull(q.next(t));
    }

    @Test public void concurrentChangesCoalesceAndPreserveForcedRefresh() {
        FilterRefreshQueue q = new FilterRefreshQueue();
        long t = q.request(false); assertNotEquals(FilterRefreshQueue.NO_WORKER, t);
        assertEquals(Boolean.FALSE, q.next(t)); // background reload in progress
        assertEquals(FilterRefreshQueue.NO_WORKER, q.request(false));
        assertEquals(FilterRefreshQueue.NO_WORKER, q.request(true));
        assertEquals(FilterRefreshQueue.NO_WORKER, q.request(false));
        assertEquals(Boolean.TRUE, q.next(t));
        assertNull(q.next(t));
    }

    @Test public void newChangeAfterWorkerDrainsStartsNewWorker() {
        FilterRefreshQueue q = new FilterRefreshQueue();
        long t = q.request(false); assertNotEquals(FilterRefreshQueue.NO_WORKER, t);
        assertEquals(Boolean.FALSE, q.next(t));
        assertNull(q.next(t));
        t = q.request(false); assertNotEquals(FilterRefreshQueue.NO_WORKER, t);
        assertEquals(Boolean.FALSE, q.next(t));
        assertNull(q.next(t));
    }

    @Test public void resetAllowsRetryAfterSchedulerShutdown() {
        FilterRefreshQueue q = new FilterRefreshQueue();
        long t = q.request(true); assertNotEquals(FilterRefreshQueue.NO_WORKER, t);
        q.reset();
        t = q.request(false); assertNotEquals(FilterRefreshQueue.NO_WORKER, t);
        assertEquals(Boolean.FALSE, q.next(t));
        assertNull(q.next(t));
    }

    /** VPN stopped and restarted while the old worker was still downloading. */
    @Test public void staleWorkerFromStoppedSessionCannotRunBesideNewWorker() {
        FilterRefreshQueue q = new FilterRefreshQueue();
        long old = q.request(true);
        assertEquals(Boolean.TRUE, q.next(old));   // old session's download in flight
        q.reset();                                  // VPN stopped
        long fresh = q.request(false);              // VPN restarted, new refresh
        assertNotEquals(FilterRefreshQueue.NO_WORKER, fresh);
        assertNotEquals(old, fresh);
        assertFalse(q.isCurrent(old));              // old worker must not publish
        assertTrue(q.isCurrent(fresh));
        assertEquals(FilterRefreshQueue.NO_WORKER, q.request(true));
        assertNull(q.next(old));                    // old worker takes nothing...
        assertEquals(Boolean.TRUE, q.next(fresh));  // ...the forced request stays queued
        assertNull(q.next(fresh));
    }

    @Test public void staleWorkerExitingDoesNotReleaseNewSessionOwnership() {
        FilterRefreshQueue q = new FilterRefreshQueue();
        long old = q.request(false);
        q.reset();
        long fresh = q.request(false);
        assertNull(q.next(old));                    // old worker leaves its loop
        // The new worker still owns the queue, so no second worker may start.
        assertEquals(FilterRefreshQueue.NO_WORKER, q.request(false));
        assertEquals(Boolean.FALSE, q.next(fresh));
        assertNull(q.next(fresh));
    }
}
