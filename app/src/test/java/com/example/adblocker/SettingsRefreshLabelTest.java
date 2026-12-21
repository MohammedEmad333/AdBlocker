package com.example.adblocker;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

/** The Settings status line follows the newest result from any refresh path. */
public class SettingsRefreshLabelTest {
    @Test public void everyOutcomeHasItsOwnLabel() {
        assertEquals(R.string.settings_refresh_finished,
                SettingsActivity.refreshOutcomeLabel(BlocklistRefreshStatus.Outcome.SUCCESS));
        assertEquals(R.string.settings_refresh_partial,
                SettingsActivity.refreshOutcomeLabel(BlocklistRefreshStatus.Outcome.PARTIAL));
        assertEquals(R.string.settings_refresh_failed,
                SettingsActivity.refreshOutcomeLabel(BlocklistRefreshStatus.Outcome.FAILED));
        assertEquals(R.string.settings_refresh_disabled,
                SettingsActivity.refreshOutcomeLabel(BlocklistRefreshStatus.Outcome.NO_SOURCES));
        assertEquals(R.string.settings_refresh_cancelled,
                SettingsActivity.refreshOutcomeLabel(BlocklistRefreshStatus.Outcome.CANCELLED));
        assertEquals(0, SettingsActivity.refreshOutcomeLabel(null));
    }
}
