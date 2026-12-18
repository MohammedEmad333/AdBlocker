package com.example.adblocker;

import org.junit.Test;

import java.util.regex.Pattern;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class StatusReportTest {
    private static final Pattern IPV4 = Pattern.compile("\\b\\d{1,3}(\\.\\d{1,3}){3}\\b");
    private static final Pattern IPV6 = Pattern.compile("[0-9a-fA-F]{1,4}(:[0-9a-fA-F]{0,4}){2,}");

    private static StatusReport.Input sample() {
        StatusReport.Input in = new StatusReport.Input();
        in.appVersionName = "1.9.9";
        in.appVersionCode = 21;
        in.androidApi = 36;
        in.issue = DnsIssue.Kind.DOH_TLS;
        in.health = DnsHealthSummary.State.DEGRADED;
        in.dohEnabled = true;
        in.dohProvider = DohProvider.QUAD9;
        in.dohFailure = DohFailure.TLS;
        in.queries = 40; in.answered = 30; in.timeouts = 6; in.errors = 4;
        in.blocklistDomains = 120000;
        in.blocklistAgeDays = 3;
        in.lastRefresh = BlocklistRefreshStatus.Outcome.PARTIAL;
        return in;
    }

    @Test public void containsActionableState() {
        String report = StatusReport.build(sample());
        assertTrue(report.contains("App: 1.9.9 (21)"));
        assertTrue(report.contains("Android API: 36"));
        assertTrue(report.contains("Issue: doh tls"));
        assertTrue(report.contains("encrypted DNS (Quad9)"));
        assertTrue(report.contains("Last encrypted DNS failure: tls"));
        assertTrue(report.contains("queries 40, answers 30, timeouts 6, errors 4"));
        assertTrue(report.contains("Blocklist age: 3 day(s)"));
        assertTrue(report.contains("Last blocklist refresh: partial"));
    }

    @Test public void neverContainsAddressesOrHostnames() {
        String report = StatusReport.build(sample());
        assertFalse(IPV4.matcher(report).find());
        assertFalse(IPV6.matcher(report).find());
        assertFalse(report.contains("dns.quad9.net"));
        assertFalse(report.contains("https://"));
    }

    @Test public void unknownProviderFallsBackToBuiltInLabel() {
        StatusReport.Input in = sample();
        in.dohProvider = "evil.example.com";
        String report = StatusReport.build(in);
        assertFalse(report.contains("evil.example.com"));
        assertTrue(report.contains("encrypted DNS (Cloudflare)"));
    }

    @Test public void unsafeVersionNameIsReplaced() {
        StatusReport.Input in = sample();
        in.appVersionName = "1.9 192.168.1.1\nuser@example.com";
        String report = StatusReport.build(in);
        assertFalse(IPV4.matcher(report).find());
        assertFalse(report.contains("example.com"));
        assertTrue(report.contains("App: ? (21)"));
    }

    @Test public void plainDnsAndNeverDownloaded() {
        StatusReport.Input in = new StatusReport.Input();
        String report = StatusReport.build(in);
        assertTrue(report.contains("Transport: plain DNS"));
        assertTrue(report.contains("Blocklist age: never downloaded"));
        assertFalse(report.contains("encrypted DNS failure"));
        assertTrue(report.contains("Protection: off"));
        assertFalse(report.contains("DNS answers:"));
        assertTrue(report.contains("Last blocklist refresh: none recorded"));
    }

    /** Device QA: an offline session must not read as "Protection: healthy". */
    @Test public void runningStateAndAnswerHealthAreSeparate() {
        StatusReport.Input in = sample();
        in.issue = DnsIssue.Kind.OFFLINE;
        in.health = DnsHealthSummary.State.HEALTHY;
        String report = StatusReport.build(in);
        assertTrue(report.contains("Protection: on\n"));
        assertTrue(report.contains("DNS answers: healthy"));
        assertTrue(report.contains("Issue: offline"));
        assertFalse(report.contains("Protection: healthy"));
    }

    @Test public void pausedStaysOnTheProtectionLine() {
        StatusReport.Input in = sample();
        in.paused = true;
        assertTrue(StatusReport.build(in).contains("Protection: on, blocking paused"));
    }
}
