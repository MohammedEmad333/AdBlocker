package com.example.adblocker;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class DnsIssueTest {
    private static DnsIssue.Snapshot runningHealthy(boolean doh) {
        DnsIssue.Snapshot s = new DnsIssue.Snapshot();
        s.running = true;
        s.dohEnabled = doh;
        s.networkAvailable = true;
        s.dohHealthy = true;
        s.resolverAvailable = true;
        s.health = DnsHealthSummary.State.HEALTHY;
        s.lastRefresh = BlocklistRefreshStatus.Outcome.SUCCESS;
        return s;
    }

    @Test public void healthySessionHasNoIssue() {
        assertEquals(DnsIssue.Kind.NONE, DnsIssue.classify(runningHealthy(false)));
        assertEquals(DnsIssue.Kind.NONE, DnsIssue.classify(runningHealthy(true)));
    }

    @Test public void startingIsNeverAnIssue() {
        DnsIssue.Snapshot s = new DnsIssue.Snapshot();
        s.starting = true;
        s.cause = DnsIssue.Cause.DOH_FAILED;
        assertEquals(DnsIssue.Kind.NONE, DnsIssue.classify(s));
    }

    @Test public void stoppedSessionExplainsItsStartFailure() {
        DnsIssue.Snapshot s = new DnsIssue.Snapshot();
        assertEquals(DnsIssue.Kind.NONE, DnsIssue.classify(s));
        s.cause = DnsIssue.Cause.NO_NETWORK;
        assertEquals(DnsIssue.Kind.OFFLINE, DnsIssue.classify(s));
        s.cause = DnsIssue.Cause.NO_RESOLVER;
        assertEquals(DnsIssue.Kind.RESOLVER_UNAVAILABLE, DnsIssue.classify(s));
        s.cause = DnsIssue.Cause.DOH_FAILED;
        s.dohFailure = DohFailure.TLS;
        assertEquals(DnsIssue.Kind.DOH_TLS, DnsIssue.classify(s));
        s.dohFailure = DohFailure.UNREACHABLE;
        assertEquals(DnsIssue.Kind.DOH_UNAVAILABLE, DnsIssue.classify(s));
        s.dohFailure = null;
        assertEquals(DnsIssue.Kind.DOH_UNAVAILABLE, DnsIssue.classify(s));
    }

    @Test public void offlineOutranksEverythingWhileRunning() {
        DnsIssue.Snapshot s = runningHealthy(true);
        s.networkAvailable = false;
        s.dohHealthy = false;
        s.paused = true;
        s.health = DnsHealthSummary.State.DEGRADED;
        s.lastRefresh = BlocklistRefreshStatus.Outcome.FAILED;
        assertEquals(DnsIssue.Kind.OFFLINE, DnsIssue.classify(s));
    }

    @Test public void unhealthyDohDistinguishesTls() {
        DnsIssue.Snapshot s = runningHealthy(true);
        s.dohHealthy = false;
        s.dohFailure = DohFailure.TLS;
        assertEquals(DnsIssue.Kind.DOH_TLS, DnsIssue.classify(s));
        s.dohFailure = DohFailure.TIMEOUT;
        assertEquals(DnsIssue.Kind.DOH_UNAVAILABLE, DnsIssue.classify(s));
    }

    @Test public void plainDnsWithoutResolver() {
        DnsIssue.Snapshot s = runningHealthy(false);
        s.resolverAvailable = false;
        assertEquals(DnsIssue.Kind.RESOLVER_UNAVAILABLE, DnsIssue.classify(s));
    }

    @Test public void pauseOutranksDegradedAndSourceFailure() {
        DnsIssue.Snapshot s = runningHealthy(false);
        s.paused = true;
        s.health = DnsHealthSummary.State.DEGRADED;
        s.lastRefresh = BlocklistRefreshStatus.Outcome.FAILED;
        assertEquals(DnsIssue.Kind.PAUSED, DnsIssue.classify(s));
        s.paused = false;
        assertEquals(DnsIssue.Kind.DEGRADED, DnsIssue.classify(s));
        s.health = DnsHealthSummary.State.HEALTHY;
        assertEquals(DnsIssue.Kind.SOURCE_FAILED, DnsIssue.classify(s));
        s.lastRefresh = BlocklistRefreshStatus.Outcome.PARTIAL;
        assertEquals(DnsIssue.Kind.SOURCE_FAILED, DnsIssue.classify(s));
        s.lastRefresh = BlocklistRefreshStatus.Outcome.NO_SOURCES;
        assertEquals(DnsIssue.Kind.NONE, DnsIssue.classify(s));
    }

    @Test public void everyKindHasDistinctLocalizedText() {
        java.util.Set<Integer> titles = new java.util.HashSet<>();
        java.util.Set<Integer> advice = new java.util.HashSet<>();
        for (DnsIssue.Kind kind : DnsIssue.Kind.values()) {
            titles.add(DnsIssueText.title(kind));
            advice.add(DnsIssueText.advice(kind));
        }
        assertEquals(DnsIssue.Kind.values().length, titles.size());
        assertEquals(DnsIssue.Kind.values().length, advice.size());
    }

    @Test public void cancelledRefreshIsNotReportedAsFailedUpdate() {
        DnsIssue.Snapshot s = runningHealthy(false);
        s.lastRefresh = BlocklistRefreshStatus.Outcome.CANCELLED;
        assertEquals(DnsIssue.Kind.NONE, DnsIssue.classify(s));
    }
}
