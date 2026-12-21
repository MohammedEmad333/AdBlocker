package com.example.adblocker;

import org.junit.Test;
import static org.junit.Assert.*;

public class BlocklistRefreshStatusTest {
    @Test public void noEnabledSourcesIsNotSuccess() {
        BlocklistRefreshStatus s = new BlocklistRefreshStatus();
        assertEquals(BlocklistRefreshStatus.Outcome.NO_SOURCES, s.outcome());
        assertEquals(0, s.successfulSources());
        assertEquals(0, s.failedSources());
    }

    @Test public void allSourcesUpdated() {
        BlocklistRefreshStatus s = new BlocklistRefreshStatus();
        s.recordSuccess();
        s.recordSuccess();
        assertEquals(BlocklistRefreshStatus.Outcome.SUCCESS, s.outcome());
        assertEquals(2, s.successfulSources());
    }

    @Test public void cachedFallbackIsNotSuccessfulDownload() {
        BlocklistRefreshStatus s = new BlocklistRefreshStatus();
        s.recordFailure();
        assertEquals(BlocklistRefreshStatus.Outcome.FAILED, s.outcome());
        assertEquals(1, s.failedSources());
    }

    @Test public void partialFailureReportedSeparately() {
        BlocklistRefreshStatus s = new BlocklistRefreshStatus();
        s.recordSuccess();
        s.recordFailure();
        assertEquals(BlocklistRefreshStatus.Outcome.PARTIAL, s.outcome());
        assertEquals(1, s.successfulSources());
        assertEquals(1, s.failedSources());
    }

    /** Device QA: stopping protection mid-download was reported as a failed update. */
    @Test public void cancelledDownloadIsNotAFailure() {
        BlocklistRefreshStatus s = new BlocklistRefreshStatus();
        s.recordCancelled();
        s.recordCancelled();
        assertEquals(BlocklistRefreshStatus.Outcome.CANCELLED, s.outcome());
        assertEquals(0, s.failedSources());
    }

    @Test public void cancelAfterSomeSourcesUpdatedIsPartial() {
        BlocklistRefreshStatus s = new BlocklistRefreshStatus();
        s.recordSuccess();
        s.recordCancelled();
        assertEquals(BlocklistRefreshStatus.Outcome.PARTIAL, s.outcome());
    }

    @Test public void realFailureWinsOverCancel() {
        BlocklistRefreshStatus s = new BlocklistRefreshStatus();
        s.recordFailure();
        s.recordCancelled();
        assertEquals(BlocklistRefreshStatus.Outcome.FAILED, s.outcome());
    }
}
