package com.example.adblocker;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

/**
 * Local session diagnostics. No external probe or traffic history export.
 * A running VPN is not proof that third-party encrypted DNS is filtered.
 */
public final class DiagnosticsActivity extends AppCompatActivity {
    private final Handler ui = new Handler(Looper.getMainLooper());
    private TextView state, issue, advice, transport, counters, downloads, warning;
    private final Runnable ticker = new Runnable() {
        @Override public void run() {
            render();
            ui.postDelayed(this, 1500);
        }
    };

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(getColor(R.color.ink));
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int margin = dp(20);
        root.setPadding(margin, margin, margin, margin);
        scroll.addView(root);
        setContentView(scroll);
        SystemBarInsets.apply(scroll);

        Button back = new Button(this);
        back.setText(R.string.diagnostics_back);
        back.setOnClickListener(v -> finish());
        root.addView(back);
        A11y.heading(addText(root, getString(R.string.diagnostics_title), 24));
        state = addText(root, "", 18);
        issue = addText(root, "", 17);
        issue.setAccessibilityLiveRegion(android.view.View.ACCESSIBILITY_LIVE_REGION_POLITE);
        advice = addText(root, "", 14);
        transport = addText(root, "", 15);
        counters = addText(root, "", 14);
        downloads = addText(root, "", 14);
        warning = addText(root, getString(R.string.diagnostics_disclaimer), 13);
        Button refresh = new Button(this);
        refresh.setText(R.string.diagnostics_refresh);
        refresh.setOnClickListener(v -> render());
        root.addView(refresh);

        Button copy = new Button(this);
        copy.setText(R.string.diagnostics_copy_report);
        copy.setOnClickListener(v -> copyReport());
        root.addView(copy);
        addText(root, getString(R.string.diagnostics_report_note), 13);

        Button clear = new Button(this);
        clear.setText(R.string.diagnostics_clear);
        clear.setOnClickListener(v -> {
            AdBlockVpnService.clearDiagnostics();
            render();
            Toast.makeText(this, R.string.diagnostics_cleared, Toast.LENGTH_SHORT).show();
        });
        root.addView(clear);
        render();
    }

    private TextView addText(LinearLayout root, String value, int sp) {
        TextView label = new TextView(this);
        label.setText(value);
        label.setTextColor(getColor(R.color.text));
        label.setTextSize(sp);
        label.setPadding(0, dp(10), 0, dp(10));
        root.addView(label);
        return label;
    }

    private void render() {
        DnsHealthSummary.State health = DnsHealthSummary.assess(
                AdBlockVpnService.isRunning, AdBlockVpnService.isStarting,
                AdBlockVpnService.answered.get(), AdBlockVpnService.timeouts.get(),
                AdBlockVpnService.errors.get());
        int resource;
        switch (health) {
            case STARTING: resource = R.string.diagnostics_starting; break;
            case IDLE: resource = R.string.diagnostics_idle; break;
            case HEALTHY: resource = R.string.diagnostics_healthy; break;
            case DEGRADED: resource = R.string.diagnostics_degraded; break;
            default: resource = R.string.diagnostics_stopped;
        }
        state.setText(getString(R.string.diagnostics_state, getString(resource)));
        DnsIssue.Kind kind = currentIssue();
        issue.setText(getString(R.string.diagnostics_issue, getString(DnsIssueText.title(kind))));
        issue.setTextColor(getColor(kind == DnsIssue.Kind.NONE ? R.color.text : R.color.amber));
        advice.setText(DnsIssueText.advice(kind));
        transport.setText(getString(R.string.diagnostics_upstream,
                AdBlockVpnService.upstreamInfo));
        counters.setText(getString(R.string.diagnostics_counters,
                AdBlockVpnService.queriesSeen.get(),
                AdBlockVpnService.answered.get(),
                AdBlockVpnService.timeouts.get(),
                AdBlockVpnService.errors.get()));
        downloads.setText(getString(R.string.diagnostics_domains,
                AdBlockVpnService.downloadedDomainCount()));
    }

    private DnsIssue.Kind currentIssue() {
        return DnsIssue.classify(AdBlockVpnService.issueSnapshot(
                new FilterSettings(this).latestRefreshOutcome()));
    }

    /** Copies only on an explicit tap; the text holds no domains, IPs or history. */
    private void copyReport() {
        FilterSettings settings = new FilterSettings(this);
        StatusReport.Input in = new StatusReport.Input();
        try {
            PackageInfo info = getPackageManager().getPackageInfo(getPackageName(), 0);
            in.appVersionName = info.versionName;
            in.appVersionCode = Build.VERSION.SDK_INT >= 28
                    ? info.getLongVersionCode() : info.versionCode;
        } catch (PackageManager.NameNotFoundException ignored) {}
        in.androidApi = Build.VERSION.SDK_INT;
        in.issue = currentIssue();
        in.health = DnsHealthSummary.assess(
                AdBlockVpnService.isRunning, AdBlockVpnService.isStarting,
                AdBlockVpnService.answered.get(), AdBlockVpnService.timeouts.get(),
                AdBlockVpnService.errors.get());
        in.dohEnabled = settings.dohEnabled();
        in.dohProvider = settings.dohProvider();
        in.dohFailure = AdBlockVpnService.lastDohFailure;
        in.paused = AdBlockVpnService.protectionPauseRemainingMs() > 0;
        in.queries = AdBlockVpnService.queriesSeen.get();
        in.answered = AdBlockVpnService.answered.get();
        in.timeouts = AdBlockVpnService.timeouts.get();
        in.errors = AdBlockVpnService.errors.get();
        in.blocklistDomains = AdBlockVpnService.downloadedDomainCount();
        long downloaded = settings.lastDownloadedAt();
        in.blocklistAgeDays = downloaded <= 0 ? -1
                : Math.max(0, (System.currentTimeMillis() - downloaded) / 86_400_000L);
        in.lastRefresh = settings.latestRefreshOutcomeOrNull();
        ClipboardManager clipboard = getSystemService(ClipboardManager.class);
        if (clipboard == null) return;
        clipboard.setPrimaryClip(ClipData.newPlainText(
                getString(R.string.diagnostics_copy_report), StatusReport.build(in)));
        Toast.makeText(this, R.string.diagnostics_report_copied, Toast.LENGTH_SHORT).show();
    }

    private int dp(int value) {
        return (int) (getResources().getDisplayMetrics().density * value + .5f);
    }

    @Override protected void onResume() {
        super.onResume();
        ui.removeCallbacks(ticker);
        ui.postDelayed(ticker, 1500);
    }
    @Override protected void onPause() {
        ui.removeCallbacks(ticker);
        super.onPause();
    }
}
