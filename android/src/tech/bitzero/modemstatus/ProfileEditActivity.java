package tech.bitzero.modemstatus;

import android.Manifest;
import android.app.ActionBar;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.Menu;
import android.view.MenuItem;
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

/** Dedicated edit screen for a single modem/hotspot profile using native Android UI elements. */
public final class ProfileEditActivity extends Activity {
    public static final String EXTRA_PROFILE_ID = "profile_id";
    private static final int REQ_LOC = 2;
    private static final int REQ_BT = 3;
    private static final int MENU_SAVE = 1;

    private int pad;
    private float dp;
    private List<Profile> profiles;
    private Profile profile;
    private boolean isNew;

    private EditText nameInput, triggerValueInput;
    private Switch enabledSwitch;
    private Spinner triggerSpinner, providerSpinner;
    private LinearLayout triggerValueRow, fieldsBox;
    private TextView triggerHint, providerSummary, previewText;
    private ImageView iconPreview;
    private final Map<String, View> fieldViews = new HashMap<>();
    private final Map<Profile.TriggerType, String> triggerDrafts = new HashMap<>();
    private Profile.TriggerType currentTriggerType;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        dp = getResources().getDisplayMetrics().density;
        pad = Math.round(16 * dp);

        profiles = Prefs.profiles(this);
        String editId = getIntent().getStringExtra(EXTRA_PROFILE_ID);
        if (editId != null) {
            for (Profile p : profiles) {
                if (editId.equals(p.id)) { profile = p; break; }
            }
        }
        if (profile == null) {
            isNew = true;
            String id = "p" + Long.toHexString(System.currentTimeMillis());
            profile = new Profile(id, "", "netgear_aircard", true,
                    Profile.TriggerType.GATEWAY_IP, "192.168.1.1", new LinkedHashMap<>());
        }

        ActionBar ab = getActionBar();
        if (ab != null) {
            ab.setDisplayHomeAsUpEnabled(true);
            ab.setTitle(isNew ? "New Profile" : "Edit Profile");
        }

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, pad, pad, pad);

        root.addView(label("Profile name"));
        nameInput = new EditText(this);
        nameInput.setSingleLine();
        nameInput.setHint("e.g. Nighthawk M8 Pro");
        nameInput.setText(profile.name);
        root.addView(nameInput);

        enabledSwitch = new Switch(this);
        enabledSwitch.setText("Profile enabled");
        enabledSwitch.setPadding(0, pad / 2, 0, pad / 2);
        enabledSwitch.setChecked(profile.enabled);
        root.addView(enabledSwitch);

        // Trigger section
        root.addView(label("Activation trigger"));
        triggerSpinner = new Spinner(this);
        Profile.TriggerType[] tTypes = Profile.TriggerType.values();
        String[] tLabels = new String[tTypes.length];
        int tIdx = 0;
        for (int i = 0; i < tTypes.length; i++) {
            tLabels[i] = tTypes[i].label;
            if (tTypes[i] == profile.triggerType) tIdx = i;
        }
        ArrayAdapter<String> ta = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, tLabels);
        ta.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        triggerSpinner.setAdapter(ta);
        triggerSpinner.setSelection(tIdx, false);
        currentTriggerType = profile.triggerType;
        triggerDrafts.put(profile.triggerType, profile.triggerValue);
        triggerSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View view, int pos, long id) {
                Profile.TriggerType tt = tTypes[pos];
                if (tt != currentTriggerType) {
                    triggerDrafts.put(currentTriggerType, triggerValueInput.getText().toString().trim());
                    currentTriggerType = tt;
                    String saved = triggerDrafts.get(tt);
                    triggerValueInput.setText(saved != null ? saved : "");
                }
                updateTriggerUi(tt);
                if (tt == Profile.TriggerType.WIFI_SSID || tt == Profile.TriggerType.WIFI_BSSID) {
                    ensureLocationPermission();
                }
            }
            @Override public void onNothingSelected(AdapterView<?> parent) { }
        });
        root.addView(triggerSpinner);

        triggerValueRow = new LinearLayout(this);
        triggerValueRow.setOrientation(LinearLayout.HORIZONTAL);
        triggerValueRow.setGravity(Gravity.CENTER_VERTICAL);
        triggerValueInput = new EditText(this);
        triggerValueInput.setSingleLine();
        triggerValueInput.setText(profile.triggerValue);
        triggerValueInput.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        Button useCur = new Button(this);
        useCur.setText("Use current");
        useCur.setOnClickListener(v -> fillCurrentTrigger());
        triggerValueRow.addView(triggerValueInput);
        triggerValueRow.addView(useCur);
        root.addView(triggerValueRow);

        triggerHint = new TextView(this);
        triggerHint.setTextAppearance(android.R.style.TextAppearance_DeviceDefault_Small);
        triggerHint.setPadding(0, 0, 0, pad / 2);
        root.addView(triggerHint);
        updateTriggerUi(profile.triggerType);

        // Provider section
        root.addView(label("Modem / Hotspot provider"));
        providerSpinner = new Spinner(this);
        List<NativeCore.ProviderMeta> allProviders = NativeCore.providers();
        List<String> pNames = new ArrayList<>();
        int pIdx = 0;
        for (int i = 0; i < allProviders.size(); i++) {
            NativeCore.ProviderMeta p = allProviders.get(i);
            pNames.add(p.name + (p.tested ? "" : " (untested)"));
            if (p.id.equals(profile.providerId)) pIdx = i;
        }
        ArrayAdapter<String> pa = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, pNames);
        pa.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        providerSpinner.setAdapter(pa);
        providerSpinner.setSelection(pIdx, false);
        providerSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View view, int pos, long id) {
                profile.providerId = allProviders.get(pos).id;
                renderProviderFields();
                if ("ios_tethering".equals(profile.providerId) && !HfpLink.hasPermission(ProfileEditActivity.this)) {
                    requestPermissions(new String[]{Manifest.permission.BLUETOOTH_CONNECT}, REQ_BT);
                }
            }
            @Override public void onNothingSelected(AdapterView<?> parent) { }
        });
        root.addView(providerSpinner);

        providerSummary = new TextView(this);
        providerSummary.setTextAppearance(android.R.style.TextAppearance_DeviceDefault_Small);
        providerSummary.setPadding(0, pad / 4, 0, pad / 3);
        root.addView(providerSummary);

        fieldsBox = new LinearLayout(this);
        fieldsBox.setOrientation(LinearLayout.VERTICAL);
        root.addView(fieldsBox);
        renderProviderFields();

        // Test button + preview
        Button testBtn = new Button(this);
        testBtn.setText("Test profile now");
        testBtn.setOnClickListener(v -> testPoll());
        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        tLp.topMargin = pad / 2;
        tLp.bottomMargin = pad / 2;
        testBtn.setLayoutParams(tLp);
        root.addView(testBtn);

        LinearLayout previewRow = new LinearLayout(this);
        previewRow.setOrientation(LinearLayout.HORIZONTAL);
        previewRow.setGravity(Gravity.CENTER_VERTICAL);
        previewRow.setPadding(pad / 2, pad / 2, pad / 2, pad / 2);

        iconPreview = new ImageView(this);
        int iconPx = Math.round(36 * dp);
        LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(iconPx, iconPx);
        ip.setMarginEnd(pad);
        iconPreview.setLayoutParams(ip);
        GradientDrawable pill = new GradientDrawable();
        pill.setColor(Color.rgb(18, 20, 24));
        pill.setCornerRadius(6 * dp);
        iconPreview.setBackground(pill);
        int p4 = Math.round(4 * dp);
        iconPreview.setPadding(p4, p4, p4, p4);

        previewText = new TextView(this);
        previewText.setText("Tap 'Test profile now' to preview signal & icon.");
        previewText.setTextIsSelectable(true);
        previewRow.addView(iconPreview);
        previewRow.addView(previewText);
        root.addView(previewRow);

        ScrollView scroll = new ScrollView(this);
        scroll.addView(root);
        setContentView(scroll);
    }

    @Override public boolean onCreateOptionsMenu(Menu menu) {
        MenuItem save = menu.add(0, MENU_SAVE, 0, "Save");
        save.setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS);
        return true;
    }

    @Override public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == android.R.id.home) {
            finish();
            return true;
        }
        if (item.getItemId() == MENU_SAVE) {
            saveAndFinish();
            return true;
        }
        return super.onOptionsItemSelected(item);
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
                triggerHint.setText("Matches active network gateway IP (works for Wi-Fi, USB Ethernet and Bluetooth tethering).");
            }
        }
    }

    private void fillCurrentTrigger() {
        Profile.TriggerType tt = Profile.TriggerType.values()[triggerSpinner.getSelectedItemPosition()];
        if (tt == Profile.TriggerType.WIFI_SSID || tt == Profile.TriggerType.WIFI_BSSID) {
            if (!ensureLocationPermission()) return;
        }
        TriggerMatcher.Env env = TriggerMatcher.capture(this);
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
            case USB_DEVICE: {
                List<TriggerMatcher.UsbInfo> devices = TriggerMatcher.listUsbDevices(this);
                if (devices.isEmpty()) {
                    previewText.setText("No USB devices attached.");
                } else if (devices.size() == 1) {
                    triggerValueInput.setText(devices.get(0).vidPid);
                } else {
                    String[] labels = new String[devices.size()];
                    for (int i = 0; i < devices.size(); i++) labels[i] = devices.get(i).label;
                    new AlertDialog.Builder(this)
                            .setTitle("Select USB device")
                            .setItems(labels, (d, which) -> triggerValueInput.setText(devices.get(which).vidPid))
                            .setNegativeButton("Cancel", null)
                            .show();
                }
                return;
            }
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

    private void renderProviderFields() {
        fieldsBox.removeAllViews();
        fieldViews.clear();
        NativeCore.ProviderMeta p = NativeCore.providerById(profile.providerId);
        providerSummary.setText(p.summary + (p.tested ? "" : "\nNote: Untested on physical hardware — feedback & PRs welcome."));
        Map<String, String> cfg = Prefs.resolvedConfig(profile, p);
        if (p.fields.isEmpty()) {
            TextView none = new TextView(this);
            none.setText("No provider configuration required.");
            none.setPadding(0, 0, 0, pad / 2);
            fieldsBox.addView(none);
            return;
        }
        for (NativeCore.FieldMeta f : p.fields) {
            if (f.type == NativeCore.FieldType.TOGGLE) {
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
                if (f.type == NativeCore.FieldType.PASSWORD) {
                    et.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
                } else if (f.type == NativeCore.FieldType.NUMBER) {
                    et.setInputType(InputType.TYPE_CLASS_NUMBER);
                }
                fieldsBox.addView(et);
                fieldViews.put(f.key, et);
            }
        }
    }

    private void applyUiToProfile() {
        NativeCore.ProviderMeta prov = NativeCore.providerById(profile.providerId);
        String name = nameInput.getText().toString().trim();
        profile.name = name.isEmpty() ? prov.name : name;
        profile.enabled = enabledSwitch.isChecked();
        profile.triggerType = Profile.TriggerType.values()[triggerSpinner.getSelectedItemPosition()];
        profile.triggerValue = triggerValueInput.getText().toString().trim();
        Map<String, String> cfg = new LinkedHashMap<>();
        for (NativeCore.FieldMeta f : prov.fields) {
            View v = fieldViews.get(f.key);
            if (v instanceof Switch) {
                cfg.put(f.key, String.valueOf(((Switch) v).isChecked()));
            } else if (v instanceof EditText) {
                cfg.put(f.key, ((EditText) v).getText().toString().trim());
            }
        }
        profile.config = cfg;
    }

    private void saveAndFinish() {
        applyUiToProfile();
        if (isNew) profiles.add(profile);
        Prefs.saveProfiles(this, profiles);
        if (Prefs.enabled(this)) ModemService.start(this);
        finish();
    }

    private void testPoll() {
        applyUiToProfile();
        previewText.setText("Polling " + profile.name + " …");
        new Thread(() -> {
            ModemSnapshot snap;
            try {
                snap = NativeCore.pollProfile(this, profile, TriggerMatcher.capture(this));
            } catch (Throwable t) {
                snap = ModemSnapshot.error(profile.name, t.toString());
            }
            ModemSnapshot out = snap;
            runOnUiThread(() -> {
                iconPreview.setImageBitmap(StatusIcon.bitmapFor(out, Prefs.iconStyle(this)));
                previewText.setText(out.title() + "\n" + out.details());
            });
        }).start();
    }

    private TextView label(String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextAppearance(android.R.style.TextAppearance_DeviceDefault_Small);
        t.setPadding(0, pad / 2, 0, 0);
        return t;
    }
}
