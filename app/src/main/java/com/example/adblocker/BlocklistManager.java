package com.example.adblocker; // change to match your app's package name

import android.content.Context;
import android.util.Log;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import java.util.function.BooleanSupplier;

/**
 * Downloads, caches and parses the blocklist.
 *
 * Call load() from a background thread only -- it may hit the network.
 */
public class BlocklistManager {

    private static final String TAG = "AdBlockList";

    // StevenBlack's unified hosts list: ~130k ad/tracking/malware domains.
    // Only curated HTTPS hosts sources; optional AdAway defaults off.
    private static final String STEVENBLACK_URL =
            "https://raw.githubusercontent.com/StevenBlack/hosts/master/hosts";
    private static final String ADAWAY_URL =
            "https://raw.githubusercontent.com/AdAway/adaway.github.io/master/hosts.txt";

    private static final String STEVENBLACK_CACHE = "blocklist.txt"; // migrate old installs in place
    private static final String ADAWAY_CACHE = "blocklist-adaway.txt";
    private static final long MAX_BLOCKLIST_BYTES = 16L * 1024 * 1024;

    // Hostnames that appear in hosts files but must never be blocked.
    private static final Set<String> IGNORED = new HashSet<>(Arrays.asList(
            "localhost", "localhost.localdomain", "local", "broadcasthost",
            "ip6-localhost", "ip6-loopback", "ip6-localnet", "ip6-mcastprefix",
            "ip6-allnodes", "ip6-allrouters", "ip6-allhosts"
    ));

    private final Context context;

    public BlocklistManager(Context context) {
        this.context = context.getApplicationContext();
    }

    /**
     * Freshness ladder:
     *   fresh cache      -> use it
     *   stale / no cache -> try to download a new copy
     *   download failed  -> use the stale cache if one exists
     *   nothing at all   -> tiny built-in list so blocking still works
     */
    public Set<String> load() {
        return load(false);
    }

    /** Refresh only expired sources unless forced. An offline cache is retained. */
    public Set<String> load(boolean force) {
        // Expired caches are downloaded here (for example when protection starts);
        // keep the result so diagnostics do not report that no refresh happened.
        BlocklistRefreshStatus status = new BlocklistRefreshStatus();
        Set<String> domains = loadInternal(force, false, status, null);
        new FilterSettings(context).recordLatestRefresh(status.outcome());
        return domains;
    }

    /** Force an update and report source results, including cached fallbacks. */
    public BlocklistRefreshStatus refreshWithStatus() {
        return refreshWithStatus(null);
    }

    /** Cancel-safe variant used only by Android's background scheduler. */
    public BlocklistRefreshStatus refreshWithStatus(BooleanSupplier stillAllowed) {
        BlocklistRefreshStatus status = new BlocklistRefreshStatus();
        loadInternal(true, false, status, stillAllowed);
        return status;
    }

    /** Startup-safe loading: use local cache only, never attempt HTTP. */
    public Set<String> loadCached() {
        return loadInternal(false, true, null, null);
    }

    private Set<String> loadInternal(boolean force, boolean cacheOnly,
                                     BlocklistRefreshStatus status,
                                     BooleanSupplier stillAllowed) {
        FilterSettings settings = new FilterSettings(context);
        Set<String> combined = new HashSet<>(200_000);
        boolean anyEnabled = false;
        if (stillAllowed != null && !BlocklistRefreshGuard.isActive(stillAllowed))
            return combined;

        if (settings.sourceEnabled(FilterSettings.STEVENBLACK)) {
            anyEnabled = true;
            combined.addAll(loadSource(STEVENBLACK_URL, STEVENBLACK_CACHE, force, cacheOnly,
                    false, settings, status, stillAllowed));
        }
        if (stillAllowed != null && !BlocklistRefreshGuard.isActive(stillAllowed))
            return combined;
        if (settings.sourceEnabled(FilterSettings.ADAWAY)) {
            anyEnabled = true;
            combined.addAll(loadSource(ADAWAY_URL, ADAWAY_CACHE, force, cacheOnly,
                    false, settings, status, stillAllowed));
        }

        for (java.util.Map.Entry<String, Boolean> subscription
                : settings.customBlocklistSources().entrySet()) {
            if (stillAllowed != null && !BlocklistRefreshGuard.isActive(stillAllowed))
                return combined;
            if (!Boolean.TRUE.equals(subscription.getValue())) continue;
            String custom = subscription.getKey();
            anyEnabled = true;
            combined.addAll(loadSource(custom, CustomBlocklistUrl.cacheName(custom),
                    force, cacheOnly, true, settings, status, stillAllowed));
        }

        // An explicit choice to disable all remote sources must not be overridden.
        if (!anyEnabled) return combined;
        if (!combined.isEmpty()) return combined;

        Log.w(TAG, "No remote lists available: using the small built-in safety list");
        return new HashSet<>(Arrays.asList(
                "doubleclick.net", "googlesyndication.com", "google-analytics.com"));
    }

    private Set<String> loadSource(String sourceUrl, String fileName, boolean force,
                                   boolean cacheOnly, boolean custom, FilterSettings settings,
                                   BlocklistRefreshStatus status,
                                   BooleanSupplier stillAllowed) {
        if (stillAllowed != null && !BlocklistRefreshGuard.isActive(stillAllowed))
            return new HashSet<>();
        File cache = new File(context.getFilesDir(), fileName);
        boolean fresh = cache.exists()
                && BlocklistSourcePolicy.cacheFresh(cache.length(),
                        cache.lastModified(), System.currentTimeMillis(), custom);
        if (!cacheOnly && (force || !fresh)) {
            try {
                download(sourceUrl, cache, BlocklistSourcePolicy.minimumDomains(custom),
                        BlocklistSourcePolicy.minimumBytes(custom), stillAllowed);
                settings.markDownloaded();
                if (status != null) status.recordSuccess();
            } catch (IOException e) {
                // Stopping protection or the job interrupts the download: not a failure.
                boolean cancelled = e instanceof java.io.InterruptedIOException
                        || !BlocklistRefreshGuard.isActive(stillAllowed);
                if (status != null) {
                    if (cancelled) status.recordCancelled(); else status.recordFailure();
                }
                Log.w(TAG, (cancelled ? "Cancelled update of " : "Failed to update ")
                        + fileName + ": " + e.getMessage());
            }
        }

        // A cancelled job must not waste CPU parsing cached lists.
        if (stillAllowed != null && !BlocklistRefreshGuard.isActive(stillAllowed))
            return new HashSet<>();
        if (cache.exists() && BlocklistSourcePolicy.cacheUsable(cache.length(), custom)) {
            try (InputStream in = new FileInputStream(cache)) {
                Set<String> parsed = parse(in);
                if (!parsed.isEmpty()) {
                    if (custom) settings.setCustomSourceDomainCount(sourceUrl, parsed.size());
                    Log.i(TAG, "Loaded " + parsed.size() + " domains from " + fileName);
                    return parsed;
                }
            } catch (IOException e) {
                Log.w(TAG, "Cache read failed for " + fileName + ": " + e.getMessage());
            }
        }
        return new HashSet<>();
    }

    private void download(String sourceUrl, File cache, int minDomains,
                          long minBytes, BooleanSupplier stillAllowed) throws IOException {
        BlocklistRefreshGuard.requireActive(stillAllowed);
        // Log only the local cache key, never an optional third-party URL.
        Log.i(TAG, "Updating source cache " + cache.getName());
        // A unique staging file prevents parallel manual/background refreshes
        // from clobbering each other's partial downloads.
        File tmp = BlocklistCacheFiles.newStagingFile(cache);
        try {
            // The HTTPS transport validates DNS addresses at connect time.
            SecureBlocklistTransport.download(
                    sourceUrl, tmp, MAX_BLOCKLIST_BYTES, stillAllowed);
            if (tmp.length() < minBytes) throw new IOException("Blocklist download too small");
            try (InputStream check = new FileInputStream(tmp)) {
                if (parse(check, stillAllowed).size() < minDomains) {
                    throw new IOException("Blocklist download did not contain enough domains");
                }
            }
            // The old cache is untouched until all checks pass.
            BlocklistCacheFiles.commit(tmp, cache, stillAllowed);
            Log.i(TAG, "Blocklist saved (" + cache.length() / 1024 + " KB)");
        } finally {
            if (tmp.exists() && !tmp.delete())
                Log.w(TAG, "Could not delete temporary blocklist");
        }
    }

    /**
     * Handles both formats:
     *   hosts:  "0.0.0.0 ads.example.com"   (StevenBlack style)
     *   plain:  "ads.example.com"           (OISD style, one domain per line)
     */
    private Set<String> parse(InputStream in) throws IOException {
        return parse(in, null);
    }

    private Set<String> parse(InputStream in, BooleanSupplier stillAllowed)
            throws IOException {
        Set<String> domains = new HashSet<>(200_000); // avoid rehashing mid-load
        BufferedReader reader = new BufferedReader(
                new InputStreamReader(in, StandardCharsets.UTF_8), 1 << 16);

        String line;
        int linesRead = 0;
        while ((line = reader.readLine()) != null) {
            if ((++linesRead & 1023) == 0)
                BlocklistRefreshGuard.requireActive(stillAllowed);
            int hash = line.indexOf('#');
            if (hash != -1) {
                line = line.substring(0, hash); // strip comments, inline ones too
            }
            line = line.trim();
            if (line.isEmpty()) {
                continue;
            }

            String[] tokens = line.split("\\s+");
            // More than one token -> hosts format, skip the IP column.
            int first = tokens.length > 1 ? 1 : 0;

            for (int i = first; i < tokens.length; i++) {
                String d = DomainRules.normalize(tokens[i]);
                if (d == null || IGNORED.contains(d) || looksLikeIp(d)) continue;
                domains.add(d);
            }
        }
        return domains;
    }

    /** True for tokens made only of digits, dots and colons (bare IPs). */
    private static boolean looksLikeIp(String s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if ((c < '0' || c > '9') && c != '.' && c != ':') {
                return false; // contains letters -> a real domain name
            }
        }
        return true;
    }
}
