package com.example.adblocker;

/** Maps each {@link DnsIssue.Kind} to its localized title and advice. */
final class DnsIssueText {
    private DnsIssueText() {}

    static int title(DnsIssue.Kind kind) {
        switch (kind) {
            case OFFLINE: return R.string.issue_offline;
            case DOH_TLS: return R.string.issue_doh_tls;
            case DOH_UNAVAILABLE: return R.string.issue_doh_unavailable;
            case RESOLVER_UNAVAILABLE: return R.string.issue_resolver;
            case PAUSED: return R.string.issue_paused;
            case DEGRADED: return R.string.issue_degraded;
            case SOURCE_FAILED: return R.string.issue_source_failed;
            default: return R.string.issue_none;
        }
    }

    static int advice(DnsIssue.Kind kind) {
        switch (kind) {
            case OFFLINE: return R.string.issue_offline_advice;
            case DOH_TLS: return R.string.issue_doh_tls_advice;
            case DOH_UNAVAILABLE: return R.string.issue_doh_unavailable_advice;
            case RESOLVER_UNAVAILABLE: return R.string.issue_resolver_advice;
            case PAUSED: return R.string.issue_paused_advice;
            case DEGRADED: return R.string.issue_degraded_advice;
            case SOURCE_FAILED: return R.string.issue_source_failed_advice;
            default: return R.string.issue_none_advice;
        }
    }

    /** Problems that stop DNS answers entirely and belong on the main screen. */
    static boolean blocksDns(DnsIssue.Kind kind) {
        return kind == DnsIssue.Kind.OFFLINE || kind == DnsIssue.Kind.DOH_TLS
                || kind == DnsIssue.Kind.DOH_UNAVAILABLE
                || kind == DnsIssue.Kind.RESOLVER_UNAVAILABLE;
    }
}
