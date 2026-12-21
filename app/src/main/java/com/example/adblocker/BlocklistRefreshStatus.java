package com.example.adblocker;

/** Per-attempt results for list downloads (manual, scheduled or at VPN start). */
public final class BlocklistRefreshStatus {
    /**
     * CANCELLED: a download was stopped on purpose (protection stopped, job stopped)
     * before any source failed. It is not a failure and keeps the cached lists.
     */
    public enum Outcome { NO_SOURCES, SUCCESS, PARTIAL, FAILED, CANCELLED }

    private int successful;
    private int failed;
    private int cancelled;

    void recordSuccess() { successful++; }
    void recordFailure() { failed++; }
    void recordCancelled() { cancelled++; }

    public int successfulSources() { return successful; }
    public int failedSources() { return failed; }

    public Outcome outcome() {
        if (failed > 0) return successful == 0 ? Outcome.FAILED : Outcome.PARTIAL;
        if (cancelled > 0) return successful == 0 ? Outcome.CANCELLED : Outcome.PARTIAL;
        return successful == 0 ? Outcome.NO_SOURCES : Outcome.SUCCESS;
    }
}
