package com.example.adblocker;

/**
 * Picks the single most actionable explanation for the current protection state.
 * Inputs are flags and enums only, so the result can never reveal a hostname or IP.
 */
final class DnsIssue {
    enum Kind {
        /** Nothing to explain. */
        NONE,
        /** Protection stopped (or is running) with no non-VPN network available. */
        OFFLINE,
        /** Encrypted DNS is on but its TLS connection failed. */
        DOH_TLS,
        /** Encrypted DNS is on but the provider could not be reached or answered badly. */
        DOH_UNAVAILABLE,
        /** Plain DNS is on but no resolver answered. */
        RESOLVER_UNAVAILABLE,
        /** The user paused blocking; DNS still flows through the VPN. */
        PAUSED,
        /** Running, but many recent lookups failed or timed out. */
        DEGRADED,
        /** The last blocklist download failed for at least one source. */
        SOURCE_FAILED
    }

    /** Why the most recent VPN session failed to start or lost its resolver. */
    enum Cause { NONE, NO_NETWORK, DOH_FAILED, NO_RESOLVER }

    static final class Snapshot {
        boolean running;
        boolean starting;
        boolean paused;
        boolean dohEnabled;
        boolean networkAvailable;
        boolean dohHealthy;
        boolean resolverAvailable;
        Cause cause = Cause.NONE;
        DohFailure dohFailure;
        DnsHealthSummary.State health = DnsHealthSummary.State.STOPPED;
        BlocklistRefreshStatus.Outcome lastRefresh = BlocklistRefreshStatus.Outcome.NO_SOURCES;
    }

    private DnsIssue() {}

    static Kind classify(Snapshot s) {
        if (s.starting && !s.running) return Kind.NONE;
        if (!s.running) return fromCause(s.cause, s.dohFailure);
        // Connectivity problems come first: pausing or source age does not matter
        // if no DNS answers can be delivered at all.
        if (!s.networkAvailable) return Kind.OFFLINE;
        if (s.dohEnabled && !s.dohHealthy) return dohKind(s.dohFailure);
        if (!s.dohEnabled && !s.resolverAvailable) return Kind.RESOLVER_UNAVAILABLE;
        if (s.paused) return Kind.PAUSED;
        if (s.health == DnsHealthSummary.State.DEGRADED) return Kind.DEGRADED;
        if (s.lastRefresh == BlocklistRefreshStatus.Outcome.FAILED
                || s.lastRefresh == BlocklistRefreshStatus.Outcome.PARTIAL)
            return Kind.SOURCE_FAILED;
        return Kind.NONE;
    }

    private static Kind fromCause(Cause cause, DohFailure failure) {
        switch (cause == null ? Cause.NONE : cause) {
            case NO_NETWORK: return Kind.OFFLINE;
            case DOH_FAILED: return dohKind(failure);
            case NO_RESOLVER: return Kind.RESOLVER_UNAVAILABLE;
            default: return Kind.NONE;
        }
    }

    private static Kind dohKind(DohFailure failure) {
        return failure == DohFailure.TLS ? Kind.DOH_TLS : Kind.DOH_UNAVAILABLE;
    }
}
