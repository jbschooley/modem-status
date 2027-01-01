package tech.bitzero.modemstatus;

import android.Manifest;
import android.app.Activity;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.Switch;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import tech.bitzero.modemstatus.providers.Providers;

public final class MainActivity extends Activity {
    private static final int REQ_NOTIF = 1;
    private static final int REQ_LOC = 2;

    private int pad;
    private List<Profile> profiles;
    private int selectedIdx = 0;
    private boolean bindingUi = false;

    private TextView envBanner, providerSummary, triggerHint, previewText;
    private Spinner profileSpinner, triggerSpinner, providerSpinner;
    private EditText profileNameInput, triggerValueInput, pollInput;
    private Switch profileEnabledSwitch;
    private LinearLayout triggerValueRow, fieldsBox;
    private ImageView iconPreview;
    private final Map<String, View> fieldViews = new HashMap<>();

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTIF);
        }

        pad = Math.round(14 * getResources().getDisplayMetrics().density);
        profiles = Prefs.profiles(this);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, pad, pad, pad);

        root.addView(heading("Modem Status"));

        envBanner = new TextView(this);
        envBanner.setTextSize(13);
        envBanner.setPadding(pad / 2, pad / 3, pad / 2, pad / 3);
        envBanner.setBackgroundColor(Color.argb(28, 128, 128, 128));
        envBanner.setOnClickListener(v -> refreshEnvBanner());
        root.addView(envBanner);

        Switch enable = new Switch(this);
        enable.setText("Show status-bar signal notification");
        enable.setTextSize(16);
        enable.setPadding(0, pad / 2, 0, pad / 3);
        enable.setChecked(Prefs.enabled(this));
        enable.setOnCheckedChangeListener((v, on) -> {
            saveCurrentProfileToList();
            Prefs.setEnabled(this, on);
            if (on) ModemService.start(this);
            else ModemService.stop(this);
        });
        root.addView(enable);

        Switch boot = new Switch(this);
        boot.setText("Start automatically on boot");
        boot.setTextSize(16);
        boot.setPadding(0, pad / 3, 0, pad / 2);
        boot.setChecked(Prefs.startOnBoot(this));
        boot.setOnCheckedChangeListener((v, on) -> Prefs.setStartOnBoot(this, on));
        root.addView(boot);

        // --- Profiles section ---
        TextView profHead = heading("Modem profiles (priority order)");
        profHead.setTextSize(18);
        profHead.setPadding(0, pad / 2, 0, pad / 4);
        root.addView(profHead);

        profileSpinner = new Spinner(this);
        profileSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View view, int pos, long id) {
                if (bindingUi) return;
                saveCurrentProfileToList();
                selectedIdx = pos;
                bindSelectedProfile();
            }
            @Override public void onNothingSelected(AdapterView<?> parent) { }
        });
        root.addView(profileSpinner);

        LinearLayout profBtns = new LinearLayout(this);
        profBtns.setOrientation(LinearLayout.HORIZONTAL);
        profBtns.setPadding(0, pad / 4, 0, pad / 2);
        profBtns.addView(smallBtn("+ Add", v -> addProfile()));
        profBtns.addView(smallBtn("↑", v -> moveProfile(-1)));
        profBtns.addView(smallBtn("↓", v -> moveProfile(1)));
        profBtns.addView(smallBtn("Delete", v -> deleteProfile()));
        root.addView(profBtns);

        // Selected profile editor card
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(pad * 3 / 4, pad / 2, pad * 3 / 4, pad / 2);
        card.setBackgroundColor(Color.argb(22, 128, 128, 128));

        card.addView(label("Profile name"));
        profileNameInput = new EditText(this);
        profileNameInput.setSingleLine();
        profileNameInput.setHint("e.g. Nighthawk M8 Pro");
        card.addView(profileNameInput);

        profileEnabledSwitch = new Switch(this);
        profileEnabledSwitch.setText("Profile enabled");
        profileEnabledSwitch.setPadding(0, pad / 3, 0, pad / 3);
        card.addView(profileEnabledSwitch);

        card.addView(label("Activation trigger"));
        triggerSpinner = new Spinner(this);
        Profile.TriggerType[] tTypes = Profile.TriggerType.values();
        String[] tLabels = new String[tTypes.length];
        for (int i = 0; i < tTypes.length; i++) tLabels[i] = tTypes[i].label;
        ArrayAdapter<String> ta = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, tLabels);
        ta.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        triggerSpinner.setAdapter(ta);
        triggerSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View view, int pos, long id) {
                if (bindingUi) return;
                Profile.TriggerType tt = tTypes[pos];
                updateTriggerUi(tt);
                if (tt == Profile.TriggerType.WIFI_SSID || tt == Profile.TriggerType.WIFI_BSSID) {
                    ensureLocationPermission();
                }
            }
            @Override public void onNothingSelected(AdapterView<?> parent) { }
        });
        card.addView(triggerSpinner);

        triggerValueRow = new LinearLayout(this);
        triggerValueRow.setOrientation(LinearLayout.HORIZONTAL);
        triggerValueRow.setGravity(Gravity.CENTER_VERTICAL);
        triggerValueInput = new EditText(this);
        triggerValueInput.setSingleLine();
        LinearLayout.LayoutParams tvLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        triggerValueInput.setLayoutParams(tvLp);
        Button useCurBtn = new Button(this);
        useCurBtn.setText("Use current");
        useCurBtn.setOnClickListener(v -> fillCurrentTrigger());
        triggerValueRow.addView(triggerValueInput);
        triggerValueRow.addView(useCurBtn);
        card.addView(triggerValueRow);

        triggerHint = new TextView(this);
        triggerHint.setTextSize(12);
        triggerHint.setPadding(0, 0, 0, pad / 3);
        card.addView(triggerHint);

        card.addView(label("Modem / Hotspot provider"));
        providerSpinner = new Spinner(this);
        List<String> pNames = new ArrayList<>();
        for (ModemProvider p : Providers.ALL) {
            pNames.add(p.name() + (p.tested() ? "" : " (untested)"));
        }
        ArrayAdapter<String> pa = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, pNames);
        pa.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        providerSpinner.setAdapter(pa);
        providerSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View view, int pos, long id) {
                if (bindingUi) return;
                Profile cur = currentProfile();
                cur.providerId = Providers.ALL.get(pos).id();
                renderProviderFields(cur);
            }
            @Override public void onNothingSelected(AdapterView<?> parent) { }
        });
        card.addView(providerSpinner);

        providerSummary = new TextView(this);
        providerSummary.setTextSize(13);
        providerSummary.setPadding(0, pad / 4, 0, pad / 3);
        card.addView(providerSummary);

        fieldsBox = new LinearLayout(this);
        fieldsBox.setOrientation(LinearLayout.VERTICAL);
        card.addView(fieldsBox);

        root.addView(card);

        // --- Display options ---
        TextView disp = heading("Display options");
        disp.setTextSize(18);
        disp.setPadding(0, pad, 0, 0);
        root.addView(disp);

        root.addView(label("Status-bar icon style"));
        Spinner styleSpinner = new Spinner(this);
        StatusIcon.Style[] styles = StatusIcon.Style.values();
        String[] styleLabels = new String[styles.length];
        int styleIdx = 0;
        StatusIcon.Style curStyle = Prefs.iconStyle(this);
        for (int i = 0; i < styles.length; i++) {
            styleLabels[i] = styles[i].label;
            if (styles[i] == curStyle) styleIdx = i;
        }
        ArrayAdapter<String> sa = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, styleLabels);
        sa.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        styleSpinner.setAdapter(sa);
        styleSpinner.setSelection(styleIdx, false);
        styleSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View view, int pos, long id) {
                Prefs.setIconStyle(MainActivity.this, styles[pos]);
                if (Prefs.enabled(MainActivity.this)) ModemService.start(MainActivity.this);
            }
            @Override public void onNothingSelected(AdapterView<?> parent) { }
        });
        root.addView(styleSpinner);

        Switch dual = new Switch(this);
        dual.setText("Show second status-bar icon for Band / Tech");
        dual.setTextSize(15);
        dual.setPadding(0, pad / 2, 0, pad / 2);
        dual.setChecked(Prefs.dualIcon(this));
        dual.setOnCheckedChangeListener((v, on) -> {
            Prefs.setDualIcon(this, on);
            if (Prefs.enabled(this)) ModemService.start(this);
        });
        root.addView(dual);

        root.addView(label("Poll interval (seconds)"));
        pollInput = new EditText(this);
        pollInput.setSingleLine();
        pollInput.setInputType(InputType.TYPE_CLASS_NUMBER);
        pollInput.setText(String.valueOf(Prefs.pollSeconds(this)));
        root.addView(pollInput);

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setPadding(0, pad / 2, 0, pad / 2);
        Button saveBtn = new Button(this);
        saveBtn.setText("Save & Apply");
        saveBtn.setOnClickListener(v -> {
            saveCurrentProfileToList();
            try { Prefs.setPollSeconds(this, Integer.parseInt(pollInput.getText().toString().trim())); }
            catch (Exception ignored) { }
            refreshProfileSpinner();
            if (Prefs.enabled(this)) ModemService.start(this);
            testPoll();
        });
        Button testBtn = new Button(this);
        testBtn.setText("Test profile now");
        testBtn.setOnClickListener(v -> {
            saveCurrentProfileToList();
            refreshProfileSpinner();
            testPoll();
        });
        actions.addView(saveBtn);
        actions.addView(testBtn);
        root.addView(actions);

        // Live preview box
        LinearLayout previewRow = new LinearLayout(this);
        previewRow.setOrientation(LinearLayout.HORIZONTAL);
        previewRow.setGravity(Gravity.CENTER_VERTICAL);
        previewRow.setPadding(pad / 2, pad / 2, pad / 2, pad / 2);
        previewRow.setBackgroundColor(Color.argb(30, 128, 128, 128));
        iconPreview = new ImageView(this);
        int iconPx = Math.round(36 * getResources().getDisplayMetrics().density);
        LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(iconPx, iconPx);
        ip.setMarginEnd(pad);
        iconPreview.setLayoutParams(ip);
        iconPreview.setBackgroundColor(Color.BLACK);
        previewText = new TextView(this);
        previewText.setText("Tap 'Test profile now' to preview signal & icon.");
        previewText.setTextIsSelectable(true);
        previewRow.addView(iconPreview);
        previewRow.addView(previewText);
        root.addView(previewRow);

        refreshEnvBanner();
        refreshProfileSpinner();
        bindSelectedProfile();

        ScrollView scroll = new ScrollView(this);
        scroll.addView(root);
        setContentView(scroll);
    }

    @Override public void onRequestPermissionsResult(int req, String[] perms, int[] grants) {
        super.onRequestPermissionsResult(req, perms, grants);
        if (req == REQ_LOC) refreshEnvBanner();
    }

    private Profile currentProfile() {
        if (profiles.isEmpty()) {
            profiles.add(new Profile("p1", "Default Modem", "netgear_aircard", true,
                    Profile.TriggerType.AUTO_FALLBACK, "", new LinkedHashMap<>()));
        }
        if (selectedIdx >= profiles.size()) selectedIdx = profiles.size() - 1;
        if (selectedIdx < 0) selectedIdx = 0;
        return profiles.get(selectedIdx);
    }

    private void refreshEnvBanner() {
        TriggerMatcher.Env env = TriggerMatcher.capture(this);
        List<Profile> matched = TriggerMatcher.selectCandidates(profiles, env);
        String activeName = matched.isEmpty() ? "Idle (no match)" : matched.get(0).name;
        envBanner.setText("Active: " + activeName + "\nDetected: " + env.summary() + "  (tap to refresh)");
    }

    private void refreshProfileSpinner() {
        bindingUi = true;
        List<String> labels = new ArrayList<>();
        for (int i = 0; i < profiles.size(); i++) {
            Profile p = profiles.get(i);
            String title = p.name.isEmpty() ? ("Profile " + (i + 1)) : p.name;
            labels.add((i + 1) + ". " + title + " [" + p.triggerSummary() + "]" + (p.enabled ? "" : " (OFF)"));
        }
        ArrayAdapter<String> a = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, labels);
        a.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        profileSpinner.setAdapter(a);
        profileSpinner.setSelection(selectedIdx, false);
        bindingUi = false;
    }

    private void bindSelectedProfile() {
        bindingUi = true;
        Profile p = currentProfile();
        profileNameInput.setText(p.name);
        profileEnabledSwitch.setChecked(p.enabled);

        Profile.TriggerType[] tTypes = Profile.TriggerType.values();
        int tIdx = 0;
        for (int i = 0; i < tTypes.length; i++) if (tTypes[i] == p.triggerType) tIdx = i;
        triggerSpinner.setSelection(tIdx, false);
        triggerValueInput.setText(p.triggerValue);
        updateTriggerUi(p.triggerType);

        int pIdx = 0;
        for (int i = 0; i < Providers.ALL.size(); i++) {
            if (Providers.ALL.get(i).id().equals(p.providerId)) pIdx = i;
        }
        providerSpinner.setSelection(pIdx, false);
        renderProviderFields(p);
        bindingUi = false;
    }

    private void updateTriggerUi(Profile.TriggerType tt) {
        if (tt == Profile.TriggerType.AUTO_FALLBACK) {
            triggerValueRow.setVisibility(View.GONE);
            triggerHint.setText("Used when no higher-priority triggered profile matches.");
        } else {
            triggerValueRow.setVisibility(View.VISIBLE);
            triggerValueInput.setHint(tt.hint);
            if (tt == Profile.TriggerType.WIFI_SSID || tt == Profile.TriggerType.WIFI_BSSID) {
                triggerHint.setText("Comma-separated values allowed. Requires Location permission on Android 10+.");
            } else if (tt == Profile.TriggerType.USB_DEVICE) {
                triggerHint.setText("Hex VID (e.g. 2c7c) or VID:PID (e.g. 0846:68e1). Zero permissions needed.");
            } else {
                triggerHint.setText("Matches active network gateway IP (works for Wi-Fi and USB Ethernet).");
            }
        }
    }

    private void fillCurrentTrigger() {
        Profile.TriggerType tt = Profile.TriggerType.values()[triggerSpinner.getSelectedItemPosition()];
        if (tt == Profile.TriggerType.WIFI_SSID || tt == Profile.TriggerType.WIFI_BSSID) {
            if (!ensureLocationPermission()) return;
        }
        TriggerMatcher.Env env = TriggerMatcher.capture(this);
        refreshEnvBanner();
        String val = null;
        switch (tt) {
            case GATEWAY_IP:
                if (!env.gateways.isEmpty()) val = env.gateways.iterator().next();
                break;
            case WIFI_SSID:
                val = env.wifiSsid;
                break;
            case WIFI_BSSID:
                val = env.wifiBssid;
                break;
            case USB_DEVICE:
                if (!env.usbIds.isEmpty()) val = env.usbIds.iterator().next();
                break;
            default:
                break;
        }
        if (val != null && !val.isEmpty()) {
            triggerValueInput.setText(val);
        } else {
            previewText.setText("No current " + tt.label + " detected. Connect first or check Location permission.");
        }
    }

    private boolean ensureLocationPermission() {
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
            return true;
        }
        requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION}, REQ_LOC);
        return false;
    }

    private void renderProviderFields(Profile prof) {
        fieldsBox.removeAllViews();
        fieldViews.clear();
        ModemProvider p = Providers.byId(prof.providerId);
        providerSummary.setText(p.summary() + (p.tested() ? "" : "\nNote: Untested on physical hardware — feedback & PRs welcome."));
        Map<String, String> cfg = Prefs.resolvedConfig(prof, p);
        if (p.fields().length == 0) {
            TextView none = new TextView(this);
            none.setText("No provider configuration required.");
            none.setPadding(0, 0, 0, pad / 2);
            fieldsBox.addView(none);
            return;
        }
        for (ModemProvider.Field f : p.fields()) {
            if (f.type == ModemProvider.FieldType.TOGGLE) {
                Switch sw = new Switch(this);
                sw.setText(f.label);
                sw.setChecked("true".equals(cfg.get(f.key)));
                fieldsBox.addView(sw);
                fieldViews.put(f.key, sw);
            } else {
                fieldsBox.addView(label(f.label));
                EditText et = new EditText(this);
                et.setSingleLine();
                et.setHint(f.hint);
                et.setText(cfg.get(f.key));
                if (f.type == ModemProvider.FieldType.PASSWORD) {
                    et.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
                } else if (f.type == ModemProvider.FieldType.NUMBER) {
                    et.setInputType(InputType.TYPE_CLASS_NUMBER);
                }
                fieldsBox.addView(et);
                fieldViews.put(f.key, et);
            }
        }
    }

    private void saveCurrentProfileToList() {
        Profile p = currentProfile();
        String name = profileNameInput.getText().toString().trim();
        p.name = name.isEmpty() ? Providers.byId(p.providerId).name() : name;
        p.enabled = profileEnabledSwitch.isChecked();
        p.triggerType = Profile.TriggerType.values()[triggerSpinner.getSelectedItemPosition()];
        p.triggerValue = triggerValueInput.getText().toString().trim();
        ModemProvider prov = Providers.byId(p.providerId);
        Map<String, String> cfg = new LinkedHashMap<>();
        for (ModemProvider.Field f : prov.fields()) {
            View v = fieldViews.get(f.key);
            if (v instanceof Switch) {
                cfg.put(f.key, String.valueOf(((Switch) v).isChecked()));
            } else if (v instanceof EditText) {
                cfg.put(f.key, ((EditText) v).getText().toString().trim());
            }
        }
        p.config = cfg;
        Prefs.saveProfiles(this, profiles);
        refreshEnvBanner();
    }

    private void addProfile() {
        saveCurrentProfileToList();
        String id = "p" + Long.toHexString(System.currentTimeMillis());
        profiles.add(new Profile(id, "Profile " + (profiles.size() + 1), "netgear_aircard", true,
                Profile.TriggerType.GATEWAY_IP, "192.168.1.1", new LinkedHashMap<>()));
        selectedIdx = profiles.size() - 1;
        Prefs.saveProfiles(this, profiles);
        refreshProfileSpinner();
        bindSelectedProfile();
    }

    private void moveProfile(int delta) {
        saveCurrentProfileToList();
        int target = selectedIdx + delta;
        if (target < 0 || target >= profiles.size()) return;
        Profile p = profiles.remove(selectedIdx);
        profiles.add(target, p);
        selectedIdx = target;
        Prefs.saveProfiles(this, profiles);
        refreshProfileSpinner();
        if (Prefs.enabled(this)) ModemService.start(this);
    }

    private void deleteProfile() {
        if (profiles.size() <= 1) {
            previewText.setText("At least one profile is required.");
            return;
        }
        profiles.remove(selectedIdx);
        if (selectedIdx >= profiles.size()) selectedIdx = profiles.size() - 1;
        Prefs.saveProfiles(this, profiles);
        refreshProfileSpinner();
        bindSelectedProfile();
        if (Prefs.enabled(this)) ModemService.start(this);
    }

    private void testPoll() {
        Profile prof = currentProfile();
        ModemProvider p = Providers.byId(prof.providerId);
        Map<String, String> cfg = Prefs.resolvedConfig(prof, p);
        previewText.setText("Polling " + prof.name + " …");
        new Thread(() -> {
            ModemSnapshot snap;
            try {
                snap = p.poll(this, cfg, new HashMap<>());
            } catch (Throwable t) {
                snap = ModemSnapshot.error(prof.name, t.toString());
            }
            ModemSnapshot out = snap;
            runOnUiThread(() -> {
                iconPreview.setImageBitmap(StatusIcon.bitmapFor(out, Prefs.iconStyle(this)));
                previewText.setText(out.title() + "\n" + out.details());
            });
        }).start();
    }

    private Button smallBtn(String text, View.OnClickListener onClick) {
        Button b = new Button(this);
        b.setText(text);
        b.setOnClickListener(onClick);
        return b;
    }

    private TextView heading(String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(22);
        t.setTypeface(null, android.graphics.Typeface.BOLD);
        return t;
    }

    private TextView label(String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(14);
        t.setPadding(0, pad / 2, 0, 0);
        return t;
    }
}
