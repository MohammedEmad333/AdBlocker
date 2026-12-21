package com.example.adblocker;

import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import androidx.core.os.LocaleListCompat;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Spinner;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.text.DateFormat;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/** Simple settings UI with no third-party dependencies. */
public final class SettingsActivity extends AppCompatActivity {
    private FilterSettings settings;
    private final ActivityResultLauncher<String> exportRules =
            registerForActivityResult(new ActivityResultContracts.CreateDocument("text/plain"),
                    uri -> {
                        if (uri == null) return;
                        try (OutputStream out = getContentResolver().openOutputStream(uri)) {
                            if (out == null) throw new IOException("Unable to write file");
                            out.write(RuleBackupCodec.exportRules(
                                    settings.allowedDomains(), settings.blockedDomains()));
                            toast(getString(R.string.settings_rules_exported));
                        } catch (IOException e) {
                            android.util.Log.w("AdBlockBackup", "Export failed", e);
                            toast(getString(R.string.settings_rules_export_failed));
                        }
                    });
    private final ActivityResultLauncher<String[]> importRules =
            registerForActivityResult(new ActivityResultContracts.OpenDocument(),
                    uri -> {
                        if (uri == null) return;
                        try (InputStream in = getContentResolver().openInputStream(uri)) {
                            RuleBackupCodec.Rules parsed = RuleBackupCodec.importRules(in);
                            new AlertDialog.Builder(this)
                                    .setMessage(getString(R.string.settings_rules_import_confirm,
                                            count(R.plurals.count_domains, parsed.allowed.size()),
                                            count(R.plurals.count_domains, parsed.blocked.size())))
                                    .setNegativeButton(R.string.settings_rules_cancel, null)
                                    .setNeutralButton(R.string.settings_rules_merge,
                                            (dialog, which) -> previewRuleMerge(parsed))
                                    .setPositiveButton(R.string.settings_rules_replace,
                                            (dialog, which) -> applyImportedRules(parsed))
                                    .show();
                        } catch (IOException | SecurityException e) {
                            android.util.Log.w("AdBlockBackup", "Import rejected", e);
                            toast(getString(R.string.settings_rules_invalid));
                        }
                    });
    private final ActivityResultLauncher<String> exportProfile =
            registerForActivityResult(new ActivityResultContracts.CreateDocument("text/plain"),
                    uri -> {
                        if (uri == null) return;
                        try (OutputStream out = getContentResolver().openOutputStream(uri)) {
                            if (out == null) throw new IOException("Unable to write backup");
                            out.write(ProfileBackupCodec.exportProfile(settings.profileSnapshot()));
                            toast(getString(R.string.settings_profile_exported));
                        } catch (IOException | SecurityException e) {
                            android.util.Log.w("AdBlockBackup", "Profile export failed", e);
                            toast(getString(R.string.settings_profile_export_failed));
                        }
                    });

    private final ActivityResultLauncher<String[]> importProfile =
            registerForActivityResult(new ActivityResultContracts.OpenDocument(),
                    uri -> {
                        if (uri == null) return;
                        try (InputStream in = getContentResolver().openInputStream(uri)) {
                            ProfileBackupCodec.Profile parsed = ProfileBackupCodec.importProfile(in);
                            new AlertDialog.Builder(this)
                                    .setTitle(R.string.settings_profile_import_title)
                                    .setMessage(getString(R.string.settings_profile_import_confirm,
                                            count(R.plurals.count_domain_rules,
                                                    parsed.allowed.size() + parsed.blocked.size()),
                                            count(R.plurals.count_excluded_apps,
                                                    parsed.excludedPackages.size()),
                                            count(R.plurals.count_custom_sources,
                                                    parsed.customSources.size())))
                                    .setNegativeButton(R.string.settings_rules_cancel, null)
                                    .setPositiveButton(R.string.settings_profile_restore,
                                            (dialog, which) -> restoreProfile(parsed))
                                    .show();
                        } catch (IOException | SecurityException e) {
                            android.util.Log.w("AdBlockBackup", "Profile import rejected", e);
                            toast(getString(R.string.settings_profile_invalid));
                        }
                    });

    private void restoreProfile(ProfileBackupCodec.Profile profile) {
        try {
            settings.replaceProfile(profile);
            // Preserve the user's imported privacy preference immediately.
            AdBlockVpnService.HISTORY.setRecordingEnabled(profile.dnsHistoryEnabled);
            boolean scheduled = BlocklistAutoRefresh.sync(this, true);
            if (!scheduled && profile.autoRefreshEnabled) {
                // Do not claim opt-in background updates are active when scheduling failed.
                settings.setAutoRefreshEnabled(false);
                BlocklistAutoRefresh.sync(this, true);
                toast(getString(R.string.settings_auto_refresh_schedule_failed));
            }
            sendRefresh(false); // sources/rules reload; DNS/DoH/exclusions need a VPN restart
            toast(getString(R.string.settings_profile_restored_restart));
            recreate();
        } catch (IOException | IllegalArgumentException error) {
            android.util.Log.w("AdBlockBackup", "Profile save rejected", error);
            toast(getString(R.string.settings_profile_invalid));
        }
    }

    private void previewRuleMerge(RuleBackupCodec.Rules parsed) {
        final RuleMergePlanner.Plan preview;
        try {
            preview = RuleMergePlanner.merge(
                    settings.allowedDomains(), settings.blockedDomains(), parsed);
        } catch (IllegalArgumentException invalid) {
            toast(getString(R.string.settings_rules_merge_limit));
            return;
        }
        new AlertDialog.Builder(this)
                .setMessage(getString(R.string.settings_rules_merge_preview,
                        preview.addedAllowed, preview.addedBlocked, preview.conflicts))
                .setNegativeButton(R.string.settings_rules_cancel, null)
                .setPositiveButton(R.string.settings_rules_merge,
                        (dialog, which) -> {
                            // Recompute against live settings to avoid overwriting edits
                            // made while the confirmation dialog was open.
                            try {
                                RuleMergePlanner.Plan current = RuleMergePlanner.merge(
                                        settings.allowedDomains(), settings.blockedDomains(), parsed);
                                applyImportedRules(current.result);
                            } catch (IllegalArgumentException invalid) {
                                toast(getString(R.string.settings_rules_merge_limit));
                            }
                        })
                .show();
    }

    private void applyImportedRules(RuleBackupCodec.Rules rules) {
        settings.replaceDomains(rules);
        toast(getString(R.string.settings_rules_imported));
        sendRefresh(false);
        recreate();
    }

    private LinearLayout root;
    private TextView updateStatus;
    private CheckBox stevenBlackCheck, adAwayCheck;
    private TextView presetStatus;
    private final Handler refreshHandler = new Handler(Looper.getMainLooper());
    private final Runnable refreshTicker = new Runnable() {
        @Override public void run() {
            if (updateStatus != null) refreshTime();
            refreshHandler.postDelayed(this, 1500);
        }
    };

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        settings = new FilterSettings(this);
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(getColor(R.color.ink));
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(22), dp(24), dp(22), dp(32));
        scroll.addView(root);
        setContentView(scroll);
        SystemBarInsets.apply(scroll);

        Button back = button(getString(R.string.settings_back));
        back.setOnClickListener(v -> finish());
        root.addView(back);
        A11y.heading(label(getString(R.string.settings_title), 26, R.color.text));
        label(getString(R.string.settings_description), 13, R.color.muted);
        languageSelector();

        section(getString(R.string.settings_privacy_title));
        CheckBox captureHistory = new CheckBox(this);
        captureHistory.setText(R.string.settings_privacy_history);
        captureHistory.setTextColor(getColor(R.color.text));
        captureHistory.setChecked(settings.dnsHistoryEnabled());
        captureHistory.setOnCheckedChangeListener((button, checked) -> {
            settings.setDnsHistoryEnabled(checked);
            AdBlockVpnService.HISTORY.setRecordingEnabled(checked);
        });
        root.addView(captureHistory);
        label(getString(R.string.settings_privacy_history_hint), 12, R.color.muted);

        section(getString(R.string.settings_dns_transport_title));
        CheckBox encrypted = new CheckBox(this);
        encrypted.setText(R.string.settings_doh_enable);
        encrypted.setTextColor(getColor(R.color.text));
        encrypted.setChecked(settings.dohEnabled());
        encrypted.setOnCheckedChangeListener((button, checked) -> {
            settings.setDohEnabled(checked);
            if (AdBlockVpnService.isRunning || AdBlockVpnService.isStarting)
                toast(getString(R.string.settings_doh_restart));
        });
        root.addView(encrypted);
        label(getString(R.string.settings_doh_explain), 12, R.color.muted);
        TextView dohProviderLabel = label(
                getString(R.string.settings_doh_provider_label), 14, R.color.text);
        Spinner dohProviderSpinner = new Spinner(this);
        A11y.label(dohProviderLabel, dohProviderSpinner);
        String[] providerIds = {
                DohProvider.CLOUDFLARE, DohProvider.GOOGLE, DohProvider.QUAD9
        };
        String[] providerNames = {
                DohProvider.label(providerIds[0]),
                DohProvider.label(providerIds[1]),
                DohProvider.label(providerIds[2])
        };
        ArrayAdapter<String> dohAdapter = new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_item, providerNames);
        dohAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        dohProviderSpinner.setAdapter(dohAdapter);
        String selectedProvider = settings.dohProvider();
        for (int i = 0; i < providerIds.length; i++) {
            if (providerIds[i].equals(selectedProvider)) dohProviderSpinner.setSelection(i);
        }
        dohProviderSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View view,
                                                 int position, long id) {
                String provider = providerIds[position];
                if (!provider.equals(settings.dohProvider())) {
                    settings.setDohProvider(provider);
                    if (AdBlockVpnService.isRunning || AdBlockVpnService.isStarting)
                        toast(getString(R.string.settings_doh_restart));
                }
            }
            @Override public void onNothingSelected(AdapterView<?> parent) {}
        });
        root.addView(dohProviderSpinner);

        section(getString(R.string.settings_sources));
        stevenBlackCheck = sourceToggle(getString(R.string.source_stevenblack),
                FilterSettings.STEVENBLACK);
        adAwayCheck = sourceToggle(getString(R.string.source_adaway),
                FilterSettings.ADAWAY);
        section(getString(R.string.settings_preset_title));
        presetStatus = label("", 12, R.color.muted);
        updatePresetStatus();
        Button balanced = button(getString(R.string.settings_preset_balanced));
        balanced.setOnClickListener(v -> applyPreset(ProtectionPresets.Mode.BALANCED));
        root.addView(balanced);
        Button strong = button(getString(R.string.settings_preset_strong));
        strong.setOnClickListener(v -> applyPreset(ProtectionPresets.Mode.STRONG));
        root.addView(strong);
        label(getString(R.string.settings_preset_custom_explain), 12, R.color.muted);
        updateStatus = label("", 12, R.color.muted);
        refreshTime();
        Button refresh = button(getString(R.string.settings_refresh));
        refresh.setOnClickListener(v -> {
            refresh.setEnabled(false);
            if (AdBlockVpnService.isRunning) {
                settings.setManualRefreshState(FilterSettings.ManualRefreshState.RUNNING);
                sendRefresh(true);
                refreshTime();
                toast(getString(R.string.settings_refresh_requested));
                refresh.setEnabled(true);
            } else {
                settings.setManualRefreshState(FilterSettings.ManualRefreshState.RUNNING);
                refreshTime();
                toast(getString(R.string.settings_downloading));
                new Thread(() -> {
                    BlocklistRefreshStatus.Outcome outcome;
                    try {
                        outcome = new BlocklistManager(getApplicationContext())
                                .refreshWithStatus().outcome();
                    } catch (RuntimeException e) {
                        android.util.Log.w("AdBlockList", "Manual list refresh failed", e);
                        outcome = BlocklistRefreshStatus.Outcome.FAILED;
                    }
                    final BlocklistRefreshStatus.Outcome result = outcome;
                    runOnUiThread(() -> {
                        refresh.setEnabled(true);
                        settings.setManualRefreshState(
                                FilterSettings.ManualRefreshState.completed(result));
                        refreshTime();
                        int message;
                        switch (result) {
                            case SUCCESS:
                                message = R.string.settings_refresh_finished;
                                break;
                            case PARTIAL:
                                message = R.string.settings_refresh_partial;
                                break;
                            case NO_SOURCES:
                                message = R.string.settings_refresh_disabled;
                                break;
                            case CANCELLED:
                                message = R.string.settings_refresh_cancelled;
                                break;
                            default:
                                message = R.string.settings_refresh_failed;
                        }
                        toast(getString(message));
                    });
                }, "ManualFilterDownload").start();
            }
        });
        root.addView(refresh);
        label(getString(R.string.settings_https_hint), 12, R.color.muted);
        autoRefreshSettings();
        TextView customHeading = section(getString(R.string.settings_custom_source_title));
        label(getString(R.string.settings_custom_source_caution), 12, R.color.muted);
        EditText customSource = new EditText(this);
        A11y.label(customHeading, customSource);
        customSource.setHint(R.string.settings_custom_source_hint);
        customSource.setTextColor(getColor(R.color.text));
        customSource.setHintTextColor(getColor(R.color.muted));
        customSource.setSingleLine(true);
        customSource.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        root.addView(customSource);
        LinearLayout customSources = new LinearLayout(this);
        customSources.setOrientation(LinearLayout.VERTICAL);
        root.addView(customSources);
        Button addSource = button(getString(R.string.settings_custom_source_save));
        addSource.setOnClickListener(v -> {
            if (!settings.addCustomSource(customSource.getText().toString())) {
                customSource.setError(getString(R.string.settings_custom_source_limit));
                return;
            }
            customSource.setText("");
            renderCustomSources(customSources);
            sendRefresh(false);
            toast(getString(R.string.settings_custom_source_added));
        });
        root.addView(addSource);
        renderCustomSources(customSources);

        section(getString(R.string.settings_backup_title));
        label(getString(R.string.settings_rules_explain), 12, R.color.muted);
        Button export = button(getString(R.string.settings_rules_export));
        export.setOnClickListener(v -> exportRules.launch("adblocker-rules.txt"));
        root.addView(export);
        Button importButton = button(getString(R.string.settings_rules_import));
        importButton.setOnClickListener(v -> importRules.launch(
                new String[]{"text/plain", "application/octet-stream"}));
        root.addView(importButton);

        section(getString(R.string.settings_profile_title));
        label(getString(R.string.settings_profile_hint), 12, R.color.muted);
        Button fullExport = button(getString(R.string.settings_profile_export));
        fullExport.setOnClickListener(v ->
                exportProfile.launch("adblocker-settings-profile.txt"));
        root.addView(fullExport);
        Button fullImport = button(getString(R.string.settings_profile_import));
        fullImport.setOnClickListener(v -> importProfile.launch(
                new String[]{"text/plain", "application/octet-stream"}));
        root.addView(fullImport);

        domainEditor(getString(R.string.settings_allowed_domains), true);
        domainEditor(getString(R.string.settings_blocked_domains), false);
        installedApps();
    }

    @Override protected void onResume() {
        super.onResume();
        if (!AdBlockVpnService.isRunning) settings.failPendingManualRefresh();
        refreshHandler.removeCallbacks(refreshTicker);
        if (updateStatus != null) refreshTime();
        refreshHandler.postDelayed(refreshTicker, 1500);
    }

    @Override protected void onPause() {
        refreshHandler.removeCallbacks(refreshTicker);
        super.onPause();
    }

    private void autoRefreshSettings() {
        section(getString(R.string.settings_auto_refresh_title));
        CheckBox auto = new CheckBox(this);
        auto.setText(R.string.settings_auto_refresh_enable);
        auto.setTextColor(getColor(R.color.text));
        auto.setChecked(settings.autoRefreshEnabled());
        auto.setOnCheckedChangeListener((button, enabled) -> {
            settings.setAutoRefreshEnabled(enabled);
            if (!BlocklistAutoRefresh.sync(this, true) && enabled) {
                settings.setAutoRefreshEnabled(false);
                auto.setChecked(false);
                toast(getString(R.string.settings_auto_refresh_schedule_failed));
            }
        });
        root.addView(auto);
        TextView frequencyLabel = label(
                getString(R.string.settings_auto_refresh_frequency), 14, R.color.text);

        Spinner frequency = new Spinner(this);
        A11y.label(frequencyLabel, frequency);
        String[] frequencyIds = {AutoRefreshPolicy.DAILY, AutoRefreshPolicy.WEEKLY};
        String[] names = {getString(R.string.settings_auto_refresh_daily),
                getString(R.string.settings_auto_refresh_weekly)};
        ArrayAdapter<String> adapter = new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_item, names);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        frequency.setAdapter(adapter);
        frequency.setSelection(AutoRefreshPolicy.WEEKLY.equals(
                settings.autoRefreshFrequency()) ? 1 : 0);
        frequency.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View view,
                    int position, long id) {
                String selected = frequencyIds[position];
                if (!selected.equals(settings.autoRefreshFrequency())) {
                    settings.setAutoRefreshFrequency(selected);
                    if (settings.autoRefreshEnabled()) BlocklistAutoRefresh.sync(
                            SettingsActivity.this, true);
                }
            }
            @Override public void onNothingSelected(AdapterView<?> parent) {}
        });
        root.addView(frequency);

        CheckBox unmetered = new CheckBox(this);
        unmetered.setText(R.string.settings_auto_refresh_unmetered);
        unmetered.setTextColor(getColor(R.color.text));
        unmetered.setChecked(settings.autoRefreshUnmeteredOnly());
        unmetered.setOnCheckedChangeListener((button, enabled) -> {
            settings.setAutoRefreshUnmeteredOnly(enabled);
            if (settings.autoRefreshEnabled())
                BlocklistAutoRefresh.sync(this, true);
        });
        root.addView(unmetered);
        label(getString(R.string.settings_auto_refresh_hint), 12, R.color.muted);
    }

    private void renderCustomSources(LinearLayout area) {
        area.removeAllViews();
        for (Map.Entry<String, Boolean> entry : settings.customBlocklistSources().entrySet()) {
            String url = entry.getKey();
            CheckBox enabled = new CheckBox(this);
            enabled.setText(getString(R.string.settings_custom_source_toggle) + ": " + url);
            enabled.setTextColor(getColor(R.color.text));
            enabled.setChecked(Boolean.TRUE.equals(entry.getValue()));
            enabled.setOnCheckedChangeListener((button, checked) -> {
                if (settings.setCustomSourceEnabled(url, checked)) {
                    sendRefresh(false);
                }
            });
            area.addView(enabled);

            java.io.File cache = new java.io.File(getFilesDir(),
                    CustomBlocklistUrl.cacheName(url));
            String last = cache.exists() ? DateFormat.getDateTimeInstance(
                    DateFormat.MEDIUM, DateFormat.SHORT)
                    .format(new java.util.Date(cache.lastModified()))
                    : getString(R.string.settings_custom_source_never);
            labelIn(area, getString(R.string.settings_custom_source_last, last), 12);
            labelIn(area, count(R.plurals.settings_custom_source_count,
                    settings.customSourceDomainCount(url)), 12);

            Button remove = button(getString(R.string.settings_custom_source_remove_item));
            remove.setOnClickListener(v -> {
                settings.removeCustomSource(url);
                // This cache is private and uniquely named by the source hash.
                deleteFile(CustomBlocklistUrl.cacheName(url));
                renderCustomSources(area);
                sendRefresh(false);
            });
            area.addView(remove);
        }
    }

    private void labelIn(LinearLayout area, String value, int size) {
        TextView text = new TextView(this);
        text.setText(value);
        text.setTextColor(getColor(R.color.muted));
        text.setTextSize(size);
        area.addView(text);
    }

    private void refreshTime() {
        long timestamp = settings.lastDownloadedAt();
        String downloaded = timestamp <= 0 ? getString(R.string.settings_no_update)
                : getString(R.string.settings_update_time,
                    DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
                        .format(new java.util.Date(timestamp)));
        // Show the newest result from any refresh (manual, scheduled or at start),
        // so a later successful update replaces an older manual failure.
        int outcomeLabel = settings.manualRefreshState()
                == FilterSettings.ManualRefreshState.RUNNING
                ? R.string.settings_downloading
                : refreshOutcomeLabel(settings.latestRefreshOutcomeOrNull());
        updateStatus.setText(outcomeLabel == 0 ? downloaded
                : downloaded + "\n" + getString(outcomeLabel));
    }

    /** A count with the noun form the language needs (Arabic has six). */
    private String count(int pluralsId, int n) {
        return getResources().getQuantityString(pluralsId, n, n);
    }

    static int refreshOutcomeLabel(BlocklistRefreshStatus.Outcome outcome) {
        if (outcome == null) return 0;
        switch (outcome) {
            case SUCCESS: return R.string.settings_refresh_finished;
            case PARTIAL: return R.string.settings_refresh_partial;
            case FAILED: return R.string.settings_refresh_failed;
            case NO_SOURCES: return R.string.settings_refresh_disabled;
            case CANCELLED: return R.string.settings_refresh_cancelled;
            default: return 0;
        }
    }

    private CheckBox sourceToggle(String title, String id) {
        CheckBox check = new CheckBox(this);
        check.setText(title);
        check.setTextColor(getColor(R.color.text));
        check.setChecked(settings.sourceEnabled(id));
        check.setOnCheckedChangeListener((button, enabled) -> {
            settings.setSourceEnabled(id, enabled);
            updatePresetStatus();
            sendRefresh(false);
        });
        root.addView(check);
        return check;
    }

    private void applyPreset(ProtectionPresets.Mode mode) {
        settings.setSourceEnabled(FilterSettings.STEVENBLACK,
                ProtectionPresets.sourceEnabled(mode, FilterSettings.STEVENBLACK));
        settings.setSourceEnabled(FilterSettings.ADAWAY,
                ProtectionPresets.sourceEnabled(mode, FilterSettings.ADAWAY));
        stevenBlackCheck.setChecked(settings.sourceEnabled(FilterSettings.STEVENBLACK));
        adAwayCheck.setChecked(settings.sourceEnabled(FilterSettings.ADAWAY));
        updatePresetStatus();
        sendRefresh(false);
    }

    private void updatePresetStatus() {
        if (presetStatus == null) return;
        ProtectionPresets.Mode mode = ProtectionPresets.current(
                settings.sourceEnabled(FilterSettings.STEVENBLACK),
                settings.sourceEnabled(FilterSettings.ADAWAY));
        int name;
        switch (mode) {
            case STRONG: name = R.string.settings_preset_strong_label; break;
            case BALANCED: name = R.string.settings_preset_balanced_label; break;
            default: name = R.string.settings_preset_custom_label;
        }
        presetStatus.setText(getString(R.string.settings_preset_current, getString(name)));
    }

    private void domainEditor(String heading, boolean allow) {
        TextView title = section(heading);
        LinearLayout area = new LinearLayout(this);
        area.setOrientation(LinearLayout.VERTICAL);
        root.addView(area);

        EditText input = new EditText(this);
        input.setHint("example.com");
        A11y.label(title, input);
        input.setHintTextColor(getColor(R.color.muted));
        input.setTextColor(getColor(R.color.text));
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        area.addView(input);

        Button add = button(getString(R.string.settings_add_domain));
        area.addView(add);
        LinearLayout entries = new LinearLayout(this);
        entries.setOrientation(LinearLayout.VERTICAL);
        area.addView(entries);
        Runnable redraw = () -> showDomains(entries, allow);
        add.setOnClickListener(v -> {
            if (!settings.addDomain(allow, input.getText().toString())) {
                input.setError(getString(R.string.settings_domain_error));
                return;
            }
            input.setText("");
            redraw.run();
            sendRefresh(false);
        });
        redraw.run();
    }

    private void showDomains(LinearLayout entries, boolean allow) {
        entries.removeAllViews();
        List<String> domains = new ArrayList<>(allow
                ? settings.allowedDomains() : settings.blockedDomains());
        Collections.sort(domains);
        if (domains.isEmpty()) {
            TextView empty = small(getString(R.string.settings_no_domains));
            entries.addView(empty);
            return;
        }
        for (String domain : domains) {
            Button remove = button(getString(R.string.settings_remove_domain, domain));
            remove.setAllCaps(false);
            remove.setOnClickListener(v -> {
                settings.removeDomain(allow, domain);
                showDomains(entries, allow);
                sendRefresh(false);
            });
            entries.addView(remove);
        }
    }

    private void installedApps() {
        section(getString(R.string.settings_apps));
        label(getString(R.string.settings_apps_explain), 12, R.color.muted);
        Map<String, String> installed = new TreeMap<>();
        PackageManager pm = getPackageManager();
        Intent launcher = new Intent(Intent.ACTION_MAIN);
        launcher.addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> activities = pm.queryIntentActivities(launcher, 0);
        for (ResolveInfo info : activities) {
            if (info.activityInfo == null) continue;
            String pkg = info.activityInfo.packageName;
            if (pkg == null || pkg.equals(getPackageName())) continue;
            CharSequence name = info.loadLabel(pm);
            installed.put(pkg, name == null ? pkg : name.toString());
        }
        if (installed.isEmpty()) {
            label(getString(R.string.settings_no_apps), 12, R.color.muted);
            return;
        }

        EditText searchApps = new EditText(this);
        searchApps.setHint(R.string.settings_apps_search);
        searchApps.setTextColor(getColor(R.color.text));
        searchApps.setHintTextColor(getColor(R.color.muted));
        searchApps.setSingleLine(true);
        root.addView(searchApps);
        TextView empty = small(getString(R.string.settings_apps_no_matches));
        root.addView(empty);

        Set<String> excluded = settings.excludedPackages();
        Map<CheckBox, String[]> apps = new java.util.LinkedHashMap<>();
        for (Map.Entry<String, String> entry : installed.entrySet()) {
            String pkg = entry.getKey();
            CheckBox checkbox = new CheckBox(this);
            checkbox.setText(entry.getValue() + " (" + pkg + ")");
            checkbox.setTextColor(getColor(R.color.text));
            checkbox.setTextSize(12);
            checkbox.setChecked(excluded.contains(pkg));
            checkbox.setOnCheckedChangeListener((b, selected) -> {
                settings.setExcluded(pkg, selected);
                toast(getString(R.string.settings_restart_needed));
            });
            apps.put(checkbox, new String[]{entry.getValue(), pkg});
            root.addView(checkbox);
        }
        Runnable applyFilter = () -> {
            int matched = 0;
            String needle = searchApps.getText().toString();
            for (Map.Entry<CheckBox, String[]> entry : apps.entrySet()) {
                String[] app = entry.getValue();
                boolean visible = AppExclusionSearch.matches(app[0], app[1], needle);
                entry.getKey().setVisibility(visible ? View.VISIBLE : View.GONE);
                if (visible) matched++;
            }
            empty.setVisibility(matched == 0 ? View.VISIBLE : View.GONE);
        };
        searchApps.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                applyFilter.run();
            }
            @Override public void afterTextChanged(Editable e) {}
        });
        applyFilter.run();
    }

    private void sendRefresh(boolean force) {
        if (!AdBlockVpnService.isRunning) return;
        Intent intent = new Intent(this, AdBlockVpnService.class)
                .setAction(force ? AdBlockVpnService.ACTION_REFRESH_FORCE
                        : AdBlockVpnService.ACTION_REFRESH);
        startService(intent);
    }

    /** Language selection uses AndroidX AppCompat app locales on Android 8+. */
    private void languageSelector() {
        TextView title = section(getString(R.string.settings_language));
        Spinner spinner = new Spinner(this);
        A11y.label(title, spinner);
        String[] names = {
                getString(R.string.language_system),
                getString(R.string.language_arabic),
                getString(R.string.language_english)
        };
        ArrayAdapter<String> adapter = new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_item, names);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinner.setAdapter(adapter);
        String current = AppCompatDelegate.getApplicationLocales().toLanguageTags();
        final int initial = current.startsWith("ar") ? 1 : current.startsWith("en") ? 2 : 0;
        spinner.setSelection(initial);
        spinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, android.view.View view,
                                                 int position, long id) {
                String tags = position == 1 ? "ar" : position == 2 ? "en" : "";
                if (tags.equals(AppCompatDelegate.getApplicationLocales().toLanguageTags()))
                    return;
                AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(tags));
            }
            @Override public void onNothingSelected(AdapterView<?> parent) {}
        });
        root.addView(spinner);
    }

    private TextView section(String heading) {
        TextView label = label(heading, 18, R.color.amber);
        LinearLayout.LayoutParams params = (LinearLayout.LayoutParams) label.getLayoutParams();
        params.topMargin = dp(26);
        label.setLayoutParams(params);
        A11y.heading(label);
        return label;
    }

    private TextView label(String value, int size, int color) {
        TextView text = new TextView(this);
        text.setText(value);
        text.setTextSize(size);
        text.setTextColor(getColor(color));
        text.setPadding(0, dp(4), 0, dp(7));
        root.addView(text);
        return text;
    }

    private TextView small(String value) {
        TextView text = new TextView(this);
        text.setText(value);
        text.setTextColor(getColor(R.color.muted));
        text.setTextSize(12);
        return text;
    }

    private Button button(String title) {
        Button b = new Button(this);
        b.setText(title);
        b.setAllCaps(false);
        return b;
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }

    private void toast(String message) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
    }
}
