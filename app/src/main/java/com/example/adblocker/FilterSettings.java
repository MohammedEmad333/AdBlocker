package com.example.adblocker;

import android.content.Context;
import android.content.SharedPreferences;

import java.io.IOException;

import java.util.Collections;
import java.util.HashSet;
import java.util.Map;
import java.util.LinkedHashMap;
import java.util.Set;

/** Settings stored only on-device. Always copy SharedPreferences string sets. */
public final class FilterSettings {
    public static final String STEVENBLACK = "stevenblack";
    public static final String ADAWAY = "adaway";

    private static final String PREFS = "filter_settings";
    private static final String ALLOW = "allow_domains";
    private static final String BLOCK = "block_domains";
    private static final String EXCLUDED = "excluded_packages";
    private static final String LAST_REFRESH = "last_successful_download";
    private static final String LAST_MANUAL_REFRESH = "last_manual_refresh_state";
    private static final String CUSTOM_BLOCKLIST = "custom_https_blocklist";
    private static final String CUSTOM_BLOCKLISTS = "custom_https_blocklists";
    private static final String USE_DOH = "use_doh_transport";
    private static final String DOH_PROVIDER = "doh_provider";
    private static final String DNS_HISTORY_ENABLED = "dns_history_enabled";
    private static final String AUTO_REFRESH_ENABLED = "auto_refresh_enabled";
    private static final String AUTO_REFRESH_FREQUENCY = "auto_refresh_frequency";
    private static final String AUTO_REFRESH_UNMETERED = "auto_refresh_unmetered";
    private static final String AUTO_REFRESH_LAST_RUN = "auto_refresh_last_run";
    private static final String AUTO_REFRESH_LAST_RESULT = "auto_refresh_last_result";
    /** Outcome of the most recent finished refresh, manual or scheduled. */
    private static final String LATEST_REFRESH_RESULT = "latest_refresh_result";

    public enum ManualRefreshState {
        NEVER, RUNNING, SUCCESS, PARTIAL, FAILED, NO_SOURCES, CANCELLED;

        public static ManualRefreshState parse(String value) {
            if (value == null) return NEVER;
            try {
                return valueOf(value);
            } catch (IllegalArgumentException e) {
                return NEVER;
            }
        }

        public static ManualRefreshState completed(BlocklistRefreshStatus.Outcome outcome) {
            if (outcome == null) return FAILED;
            switch (outcome) {
                case SUCCESS: return SUCCESS;
                case PARTIAL: return PARTIAL;
                case NO_SOURCES: return NO_SOURCES;
                case CANCELLED: return CANCELLED;
                default: return FAILED;
            }
        }
    }


    private final SharedPreferences prefs;

    public FilterSettings(Context context) {
        prefs = context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public String customBlocklistUrl() {
        String saved = prefs.getString(CUSTOM_BLOCKLIST, "");
        String checked = CustomBlocklistUrl.normalize(saved);
        return checked == null ? "" : checked;
    }

    public boolean setCustomBlocklistUrl(String input) {
        if (input == null || input.trim().isEmpty()) {
            prefs.edit().remove(CUSTOM_BLOCKLIST).apply();
            return true;
        }
        String normalized = CustomBlocklistUrl.normalize(input);
        if (normalized == null) return false;
        prefs.edit().putString(CUSTOM_BLOCKLIST, normalized).apply();
        return true;
    }

    /** Decode multiple sources while transparently reading the legacy single URL. */
    public Map<String, Boolean> customBlocklistSources() {
        return CustomSourceCatalog.decode(
                prefs.getStringSet(CUSTOM_BLOCKLISTS, Collections.emptySet()),
                prefs.getString(CUSTOM_BLOCKLIST, ""));
    }

    private void saveCustomSources(Map<String, Boolean> sources) {
        prefs.edit().putStringSet(CUSTOM_BLOCKLISTS, CustomSourceCatalog.encode(sources))
                .remove(CUSTOM_BLOCKLIST).apply();
    }

    public boolean addCustomSource(String input) {
        try {
            saveCustomSources(CustomSourceCatalog.add(customBlocklistSources(), input));
            return true;
        } catch (IllegalArgumentException invalid) {
            return false;
        }
    }

    public boolean setCustomSourceEnabled(String url, boolean enabled) {
        try {
            saveCustomSources(CustomSourceCatalog.withEnabled(
                    customBlocklistSources(), url, enabled));
            return true;
        } catch (IllegalArgumentException invalid) {
            return false;
        }
    }

    public void removeCustomSource(String url) {
        Map<String, Boolean> updated = new LinkedHashMap<>(customBlocklistSources());
        if (updated.remove(url) != null) saveCustomSources(updated);
    }

    public int customSourceDomainCount(String url) {
        return prefs.getInt("custom_count_" + CustomBlocklistUrl.cacheName(url), 0);
    }

    public void setCustomSourceDomainCount(String url, int count) {
        prefs.edit().putInt("custom_count_" + CustomBlocklistUrl.cacheName(url),
                Math.max(0, count)).apply();
    }

    /** Export a validated immutable snapshot without DNS activity or cache files. */
    public ProfileBackupCodec.Profile profileSnapshot() throws IOException {
        return ProfileBackupCodec.create(allowedDomains(), blockedDomains(),
                excludedPackages(), customBlocklistSources(),
                sourceEnabled(STEVENBLACK), sourceEnabled(ADAWAY),
                dohEnabled(), dohProvider(), dnsHistoryEnabled(),
                autoRefreshEnabled(), autoRefreshFrequency(), autoRefreshUnmeteredOnly());
    }

    /** Apply all profile settings in one disk transaction after full validation. */
    public void replaceProfile(ProfileBackupCodec.Profile source) throws IOException {
        if (source == null) throw new IOException("Missing profile");
        ProfileBackupCodec.Profile checked = ProfileBackupCodec.importProfile(
                new java.io.ByteArrayInputStream(ProfileBackupCodec.exportProfile(source)));
        // The cached lists still match when the import enables the same sources,
        // so keep their download time and result instead of reporting "never".
        boolean sameSources = enabledSources(sourceEnabled(STEVENBLACK), sourceEnabled(ADAWAY),
                customBlocklistSources()).equals(enabledSources(checked.stevenBlack,
                checked.adAway, checked.customSources));
        SharedPreferences.Editor editor = prefs.edit()
                .putStringSet(ALLOW, new HashSet<>(checked.allowed))
                .putStringSet(BLOCK, new HashSet<>(checked.blocked))
                .putStringSet(EXCLUDED, new HashSet<>(checked.excludedPackages))
                .putStringSet(CUSTOM_BLOCKLISTS,
                        CustomSourceCatalog.encode(checked.customSources))
                .remove(CUSTOM_BLOCKLIST)
                .putBoolean(STEVENBLACK, checked.stevenBlack)
                .putBoolean(ADAWAY, checked.adAway)
                .putBoolean(USE_DOH, checked.dohEnabled)
                .putString(DOH_PROVIDER, checked.dohProvider)
                .putBoolean(DNS_HISTORY_ENABLED, checked.dnsHistoryEnabled)
                .putBoolean(AUTO_REFRESH_ENABLED, checked.autoRefreshEnabled)
                .putString(AUTO_REFRESH_FREQUENCY, checked.autoRefreshFrequency)
                .putBoolean(AUTO_REFRESH_UNMETERED, checked.autoRefreshUnmeteredOnly)
                .remove(AUTO_REFRESH_LAST_RUN)
                .remove(AUTO_REFRESH_LAST_RESULT)
                .putString(LAST_MANUAL_REFRESH, ManualRefreshState.NEVER.name());
        if (!sameSources) editor.remove(LAST_REFRESH).remove(LATEST_REFRESH_RESULT);
        if (!editor.commit()) throw new IOException("Unable to save imported profile");
    }

    /** The blocklist sources that are switched on, as one comparable set. */
    static Set<String> enabledSources(boolean stevenBlack, boolean adAway,
                                      Map<String, Boolean> customSources) {
        Set<String> enabled = new HashSet<>();
        if (stevenBlack) enabled.add("builtin:" + STEVENBLACK);
        if (adAway) enabled.add("builtin:" + ADAWAY);
        if (customSources != null) {
            for (Map.Entry<String, Boolean> source : customSources.entrySet()) {
                if (Boolean.TRUE.equals(source.getValue())) enabled.add(source.getKey());
            }
        }
        return enabled;
    }

    public Set<String> allowedDomains() {
        return copy(ALLOW);
    }

    public Set<String> blockedDomains() {
        return copy(BLOCK);
    }

    public Set<String> excludedPackages() {
        return copy(EXCLUDED);
    }

    private Set<String> copy(String key) {
        return new HashSet<>(prefs.getStringSet(key, Collections.emptySet()));
    }

    /** Background updates are off until the user explicitly opts in. */
    public boolean autoRefreshEnabled() {
        return prefs.getBoolean(AUTO_REFRESH_ENABLED, false);
    }

    public void setAutoRefreshEnabled(boolean enabled) {
        prefs.edit().putBoolean(AUTO_REFRESH_ENABLED, enabled).apply();
    }

    public String autoRefreshFrequency() {
        return AutoRefreshPolicy.normalize(
                prefs.getString(AUTO_REFRESH_FREQUENCY, AutoRefreshPolicy.DAILY));
    }

    public void setAutoRefreshFrequency(String frequency) {
        prefs.edit().putString(AUTO_REFRESH_FREQUENCY,
                AutoRefreshPolicy.normalize(frequency)).apply();
    }

    /** Unmetered means Wi-Fi or another unmetered network, not strictly Wi-Fi. */
    public boolean autoRefreshUnmeteredOnly() {
        return prefs.getBoolean(AUTO_REFRESH_UNMETERED, true);
    }

    public void setAutoRefreshUnmeteredOnly(boolean enabled) {
        prefs.edit().putBoolean(AUTO_REFRESH_UNMETERED, enabled).apply();
    }

    public long autoRefreshLastRun() {
        return prefs.getLong(AUTO_REFRESH_LAST_RUN, 0L);
    }

    public BlocklistRefreshStatus.Outcome autoRefreshLastOutcome() {
        String saved = prefs.getString(AUTO_REFRESH_LAST_RESULT, "");
        try {
            return BlocklistRefreshStatus.Outcome.valueOf(saved);
        } catch (IllegalArgumentException invalid) {
            return null;
        }
    }

    public void recordAutoRefresh(BlocklistRefreshStatus.Outcome outcome) {
        String saved = (outcome == null ? BlocklistRefreshStatus.Outcome.FAILED : outcome).name();
        prefs.edit().putLong(AUTO_REFRESH_LAST_RUN, System.currentTimeMillis())
                .putString(AUTO_REFRESH_LAST_RESULT, saved)
                .putString(LATEST_REFRESH_RESULT, saved)
                .apply();
    }

    public boolean dnsHistoryEnabled() {
        return prefs.getBoolean(DNS_HISTORY_ENABLED, true);
    }

    public void setDnsHistoryEnabled(boolean enabled) {
        prefs.edit().putBoolean(DNS_HISTORY_ENABLED, enabled).apply();
    }

    public String dohProvider() {
        return DohProvider.normalize(prefs.getString(DOH_PROVIDER, DohProvider.CLOUDFLARE));
    }

    public void setDohProvider(String provider) {
        prefs.edit().putString(DOH_PROVIDER, DohProvider.normalize(provider)).apply();
    }

    public boolean dohEnabled() {
        return prefs.getBoolean(USE_DOH, false);
    }

    public void setDohEnabled(boolean enabled) {
        prefs.edit().putBoolean(USE_DOH, enabled).apply();
    }

    public boolean sourceEnabled(String id) {
        if (STEVENBLACK.equals(id)) return prefs.getBoolean(id, true);
        if (ADAWAY.equals(id)) return prefs.getBoolean(id, false);
        return false;
    }

    public void setSourceEnabled(String id, boolean enabled) {
        if (!STEVENBLACK.equals(id) && !ADAWAY.equals(id))
            throw new IllegalArgumentException("Unknown source");
        prefs.edit().putBoolean(id, enabled).apply();
    }

    /**
     * Allow rules outrank all block rules. Adding the opposite kind of rule
     * also removes the prior rule, avoiding a contradictory custom entry.
     */
    public boolean addDomain(boolean allow, String input) {
        String value = DomainRules.normalize(input);
        if (value == null) return false;
        String current = allow ? ALLOW : BLOCK;
        String opposite = allow ? BLOCK : ALLOW;
        Set<String> updated = copy(current);
        Set<String> other = copy(opposite);
        updated.add(value);
        other.remove(value);
        prefs.edit().putStringSet(current, updated).putStringSet(opposite, other).apply();
        return true;
    }

    /**
     * Replace both domain rule sets in one preferences transaction after
     * validating the entire imported backup. App exclusions remain intact.
     */
    public void replaceDomains(RuleBackupCodec.Rules imported) {
        if (imported == null) throw new IllegalArgumentException("Missing rules");
        prefs.edit()
                .putStringSet(ALLOW, new HashSet<>(imported.allowed))
                .putStringSet(BLOCK, new HashSet<>(imported.blocked))
                .apply();
    }

    public void removeDomain(boolean allow, String domain) {
        String normalized = DomainRules.normalize(domain);
        if (normalized == null) return;
        String key = allow ? ALLOW : BLOCK;
        Set<String> updated = copy(key);
        if (updated.remove(normalized)) prefs.edit().putStringSet(key, updated).apply();
    }

    public void setExcluded(String packageName, boolean excluded) {
        if (packageName == null || packageName.length() == 0) return;
        Set<String> packages = copy(EXCLUDED);
        if (excluded) packages.add(packageName);
        else packages.remove(packageName);
        prefs.edit().putStringSet(EXCLUDED, packages).apply();
    }

    public ManualRefreshState manualRefreshState() {
        return ManualRefreshState.parse(prefs.getString(LAST_MANUAL_REFRESH,
                ManualRefreshState.NEVER.name()));
    }

    public void setManualRefreshState(ManualRefreshState state) {
        SharedPreferences.Editor editor = prefs.edit().putString(LAST_MANUAL_REFRESH, state.name());
        BlocklistRefreshStatus.Outcome outcome = finishedOutcome(state);
        if (outcome != null) editor.putString(LATEST_REFRESH_RESULT, outcome.name());
        editor.apply();
    }

    static BlocklistRefreshStatus.Outcome finishedOutcome(ManualRefreshState state) {
        switch (state) {
            case SUCCESS: return BlocklistRefreshStatus.Outcome.SUCCESS;
            case PARTIAL: return BlocklistRefreshStatus.Outcome.PARTIAL;
            case FAILED: return BlocklistRefreshStatus.Outcome.FAILED;
            case NO_SOURCES: return BlocklistRefreshStatus.Outcome.NO_SOURCES;
            case CANCELLED: return BlocklistRefreshStatus.Outcome.CANCELLED;
            default: return null;
        }
    }

    /** The newest finished refresh result, or NO_SOURCES when nothing has run yet. */
    public BlocklistRefreshStatus.Outcome latestRefreshOutcome() {
        BlocklistRefreshStatus.Outcome outcome = latestRefreshOutcomeOrNull();
        return outcome == null ? BlocklistRefreshStatus.Outcome.NO_SOURCES : outcome;
    }

    /** The newest finished refresh result, or null when none has been recorded. */
    public BlocklistRefreshStatus.Outcome latestRefreshOutcomeOrNull() {
        try {
            return BlocklistRefreshStatus.Outcome.valueOf(
                    prefs.getString(LATEST_REFRESH_RESULT, ""));
        } catch (IllegalArgumentException none) {
            return null;
        }
    }

    /** Records a download attempt made outside the manual and scheduled refresh paths. */
    public void recordLatestRefresh(BlocklistRefreshStatus.Outcome outcome) {
        if (outcome == null || outcome == BlocklistRefreshStatus.Outcome.NO_SOURCES) return;
        prefs.edit().putString(LATEST_REFRESH_RESULT, outcome.name()).apply();
    }

    /** A manual download still marked running when protection stopped was cancelled. */
    public void failPendingManualRefresh() {
        if (manualRefreshState() == ManualRefreshState.RUNNING) {
            setManualRefreshState(ManualRefreshState.CANCELLED);
        }
    }

    public void markDownloaded() {
        prefs.edit().putLong(LAST_REFRESH, System.currentTimeMillis()).apply();
    }

    public long lastDownloadedAt() {
        return prefs.getLong(LAST_REFRESH, 0);
    }
}
