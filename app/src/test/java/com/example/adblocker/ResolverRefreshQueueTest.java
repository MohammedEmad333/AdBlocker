package com.example.adblocker;

import org.junit.Test;
import static org.junit.Assert.*;

public class ResolverRefreshQueueTest {
    @Test public void startsOneWorkerForOverlappingNetworkEvents() {
        ResolverRefreshQueue<String> q = new ResolverRefreshQueue<>();
        long t = q.request("wifi"); assertNotEquals(ResolverRefreshQueue.NO_WORKER, t);
        assertEquals(ResolverRefreshQueue.NO_WORKER, q.request("mobile"));
        assertEquals("mobile", q.next(t).preferred);
        assertFalse(q.hasPending());
        assertNull(q.next(t));
        t = q.request("wifi"); assertNotEquals(ResolverRefreshQueue.NO_WORKER, t);
        assertEquals("wifi", q.next(t).preferred);
        assertNull(q.next(t));
    }

    @Test public void replaysNetworkChangeAfterSlowProbe() {
        ResolverRefreshQueue<String> q = new ResolverRefreshQueue<>();
        long t = q.request("wifi"); assertNotEquals(ResolverRefreshQueue.NO_WORKER, t);
        assertEquals("wifi", q.next(t).preferred);
        assertEquals(ResolverRefreshQueue.NO_WORKER, q.request("mobile"));
        assertTrue(q.hasPending());
        assertEquals("mobile", q.next(t).preferred);
        assertNull(q.next(t));
    }

    @Test public void latestNetworkWinsAcrossMultipleEvents() {
        ResolverRefreshQueue<String> q = new ResolverRefreshQueue<>();
        long t = q.request("wifi"); assertNotEquals(ResolverRefreshQueue.NO_WORKER, t);
        assertEquals("wifi", q.next(t).preferred);
        assertEquals(ResolverRefreshQueue.NO_WORKER, q.request("mobile"));
        assertEquals(ResolverRefreshQueue.NO_WORKER, q.request("wifi-2"));
        assertEquals("wifi-2", q.next(t).preferred);
        assertNull(q.next(t));
    }

    @Test public void nullRequestTriggersFreshNetworkSelection() {
        ResolverRefreshQueue<String> q = new ResolverRefreshQueue<>();
        long t = q.request("wifi"); assertNotEquals(ResolverRefreshQueue.NO_WORKER, t);
        assertEquals("wifi", q.next(t).preferred);
        assertEquals(ResolverRefreshQueue.NO_WORKER, q.request(null));
        assertTrue(q.hasPending());
        assertNull(q.next(t).preferred);
        assertNull(q.next(t));
    }

    @Test public void newNetworkOverridesPreviousNullRecheck() {
        ResolverRefreshQueue<String> q = new ResolverRefreshQueue<>();
        long t = q.request(null); assertNotEquals(ResolverRefreshQueue.NO_WORKER, t);
        assertEquals(ResolverRefreshQueue.NO_WORKER, q.request("mobile"));
        assertEquals("mobile", q.next(t).preferred);
        assertNull(q.next(t));
    }

    @Test public void resetAllowsNewSessionToStartWorker() {
        ResolverRefreshQueue<String> q = new ResolverRefreshQueue<>();
        long t = q.request("wifi"); assertNotEquals(ResolverRefreshQueue.NO_WORKER, t);
        q.reset();
        assertFalse(q.hasPending());
        t = q.request("mobile"); assertNotEquals(ResolverRefreshQueue.NO_WORKER, t);
        assertEquals("mobile", q.next(t).preferred);
        assertNull(q.next(t));
    }

    /** VPN stopped and restarted while a DNS probe from the old session was running. */
    @Test public void staleProbeCannotPublishIntoOrRunBesideNewSession() {
        ResolverRefreshQueue<String> q = new ResolverRefreshQueue<>();
        long old = q.request("wifi");
        assertEquals("wifi", q.next(old).preferred);  // slow probe in flight
        q.reset();                                     // VPN stopped
        long fresh = q.request("mobile");              // VPN restarted
        assertNotEquals(ResolverRefreshQueue.NO_WORKER, fresh);
        assertFalse(q.isCurrent(old));
        assertNull(q.next(old));                       // old worker cannot take new work
        assertEquals(ResolverRefreshQueue.NO_WORKER, q.request("wifi-2"));
        assertEquals("wifi-2", q.next(fresh).preferred);
        assertNull(q.next(fresh));
    }
}
