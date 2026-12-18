package com.example.adblocker;

import java.util.Locale;

/**
 * A plain-text support report the user can choose to copy. It is built only from
 * enums, counts and version numbers: no domain names, IP addresses, resolver
 * addresses, error messages, DNS history, rules or backup data are accepted.
 */
final class StatusReport {
    static final class Input {
        String appVersionName = "?";
        long appVersionCode;
        int androidApi;
        DnsIssue.Kind issue = DnsIssue.Kind.NONE;
        DnsHealthSummary.State health = DnsHealthSummary.State.STOPPED;
        boolean dohEnabled;
        /** A {@link DohProvider} id; only the fixed built-in label is ever printed. */
        String dohProvider;
        DohFailure dohFailure;
        boolean paused;
        int queries, answered, timeouts, errors;
        int blocklistDomains;
        /** Whole days since the last successful blocklist download, or -1 if never. */
        long blocklistAgeDays = -1;
        /** Null when no refresh result has been recorded yet. */
        BlocklistRefreshStatus.Outcome lastRefresh;
    }

    private StatusReport() {}

    static String build(Input in) {
        StringBuilder out = new StringBuilder(512);
        line(out, "AdBlocker status report");
        line(out, "App: " + safeVersion(in.appVersionName) + " (" + in.appVersionCode + ")");
        line(out, "Android API: " + in.androidApi);
        line(out, "Protection: " + protection(in.health) + (in.paused ? ", blocking paused" : ""));
        if (in.health != DnsHealthSummary.State.STOPPED
                && in.health != DnsHealthSummary.State.STARTING)
            line(out, "DNS answers: " + name(in.health));
        line(out, "Issue: " + name(in.issue));
        line(out, "Transport: " + (in.dohEnabled
                ? "encrypted DNS (" + DohProvider.label(in.dohProvider) + ")" : "plain DNS"));
        if (in.dohEnabled && in.dohFailure != null)
            line(out, "Last encrypted DNS failure: " + name(in.dohFailure));
        line(out, String.format(Locale.ROOT,
                "Session: queries %d, answers %d, timeouts %d, errors %d",
                Math.max(0, in.queries), Math.max(0, in.answered),
                Math.max(0, in.timeouts), Math.max(0, in.errors)));
        line(out, "Blocklist domains: " + Math.max(0, in.blocklistDomains));
        line(out, "Blocklist age: " + (in.blocklistAgeDays < 0
                ? "never downloaded" : in.blocklistAgeDays + " day(s)"));
        line(out, "Last blocklist refresh: " + (in.lastRefresh == null
                ? "none recorded" : name(in.lastRefresh)));
        out.append("Not included: domains, IP addresses, DNS history, rules, backups.");
        return out.toString();
    }

    /** Whether the VPN runs; DNS answer health is reported on its own line. */
    private static String protection(DnsHealthSummary.State health) {
        if (health == null) return "unknown";
        switch (health) {
            case STOPPED: return "off";
            case STARTING: return "starting";
            default: return "on";
        }
    }

    private static void line(StringBuilder out, String text) {
        out.append(text).append('\n');
    }

    private static String name(Enum<?> value) {
        return value == null ? "unknown" : value.name().toLowerCase(Locale.ROOT).replace('_', ' ');
    }

    /** Version names are ours, but keep the report to a safe character set regardless. */
    private static String safeVersion(String version) {
        if (version == null || !version.matches("[0-9A-Za-z.+-]{1,32}")) return "?";
        return version;
    }
}
