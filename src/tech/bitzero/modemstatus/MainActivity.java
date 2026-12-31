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
import java.util.List;
import java.util.Map;
import tech.bitzero.modemstatus.providers.Providers;

public final class MainActivity extends Activity {
    private int pad;
    private LinearLayout fieldsBox;
    private ImageView iconPreview;
    private TextView providerSummary, previewText;
    private final Map<String, View> fieldViews = new HashMap<>();
    private ModemProvider selected;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1);
        }

        pad = Math.round(16 * getResources().getDisplayMetrics().density);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, pad, pad, pad);

        root.addView(heading("Modem Status"));

        Switch enable = new Switch(this);
        enable.setText("Show status-bar signal notification");
        enable.setTextSize(16);
        enable.setPadding(0, pad / 2, 0, pad / 2);
        enable.setChecked(Prefs.enabled(this));
        enable.setOnCheckedChangeListener((v, on) -> {
            saveCurrentFields();
            Prefs.setEnabled(this, on);
            if (on) ModemService.start(this);
            else ModemService.stop(this);
        });
        root.addView(enable);

        Switch boot = new Switch(this);
        boot.setText("Start automatically on boot");
        boot.setTextSize(16);
        boot.setPadding(0, pad / 2, 0, pad);
        boot.setChecked(Prefs.startOnBoot(this));
        boot.setOnCheckedChangeListener((v, on) -> Prefs.setStartOnBoot(this, on));
        root.addView(boot);

        // Device / provider picker
        root.addView(label("Modem / Hotspot"));
        Spinner providerSpinner = new Spinner(this);
        List<String> names = new ArrayList<>();
        selected = Providers.byId(Prefs.providerId(this));
        int selIdx = 0;
        for (int i = 0; i < Providers.ALL.size(); i++) {
            ModemProvider p = Providers.ALL.get(i);
            names.add(p.name() + (p.tested() ? "" : " (untested)"));
            if (p.id().equals(selected.id())) selIdx = i;
        }
        ArrayAdapter<String> pa = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, names);
        pa.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        providerSpinner.setAdapter(pa);
        providerSpinner.setSelection(selIdx, false);
        root.addView(providerSpinner);

        providerSummary = new TextView(this);
        providerSummary.setTextSize(14);
        providerSummary.setPadding(0, pad / 4, 0, pad / 2);
        root.addView(providerSummary);

        fieldsBox = new LinearLayout(this);
        fieldsBox.setOrientation(LinearLayout.VERTICAL);
        root.addView(fieldsBox);

        providerSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View view, int pos, long id) {
                saveCurrentFields();
                selected = Providers.ALL.get(pos);
                Prefs.setProviderId(MainActivity.this, selected.id());
                renderFields();
                if (Prefs.enabled(MainActivity.this)) ModemService.start(MainActivity.this);
            }
            @Override public void onNothingSelected(AdapterView<?> parent) { }
        });

        // Display options
        TextView disp = heading("Display options");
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
        EditText pollInput = new EditText(this);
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
            saveCurrentFields();
            try { Prefs.setPollSeconds(this, Integer.parseInt(pollInput.getText().toString().trim())); }
            catch (Exception ignored) { }
            if (Prefs.enabled(this)) ModemService.start(this);
            testPoll();
        });
        Button testBtn = new Button(this);
        testBtn.setText("Test poll now");
        testBtn.setOnClickListener(v -> {
            saveCurrentFields();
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
        previewText.setText("Tap 'Test poll now' to preview signal & icon.");
        previewText.setTextIsSelectable(true);
        previewRow.addView(iconPreview);
        previewRow.addView(previewText);
        root.addView(previewRow);

        renderFields();

        ScrollView scroll = new ScrollView(this);
        scroll.addView(root);
        setContentView(scroll);
    }

    private void renderFields() {
        fieldsBox.removeAllViews();
        fieldViews.clear();
        providerSummary.setText(selected.summary() + (selected.tested() ? "" : "\nNote: Untested on physical hardware — feedback & PRs welcome."));
        Map<String, String> cfg = Prefs.providerConfig(this, selected);
        if (selected.fields().length == 0) {
            TextView none = new TextView(this);
            none.setText("No configuration required.");
            none.setPadding(0, 0, 0, pad / 2);
            fieldsBox.addView(none);
            return;
        }
        for (ModemProvider.Field f : selected.fields()) {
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

    private void saveCurrentFields() {
        if (selected == null) return;
        for (ModemProvider.Field f : selected.fields()) {
            View v = fieldViews.get(f.key);
            if (v instanceof Switch) {
                Prefs.saveProviderField(this, selected.id(), f.key, String.valueOf(((Switch) v).isChecked()));
            } else if (v instanceof EditText) {
                Prefs.saveProviderField(this, selected.id(), f.key, ((EditText) v).getText().toString().trim());
            }
        }
    }

    private void testPoll() {
        ModemProvider p = selected;
        Map<String, String> cfg = Prefs.providerConfig(this, p);
        previewText.setText("Polling " + p.name() + " …");
        new Thread(() -> {
            ModemSnapshot snap;
            try {
                snap = p.poll(this, cfg, new HashMap<>());
            } catch (Throwable t) {
                snap = ModemSnapshot.error(p.name(), t.toString());
            }
            ModemSnapshot out = snap;
            runOnUiThread(() -> {
                iconPreview.setImageBitmap(StatusIcon.bitmapFor(out, Prefs.iconStyle(this)));
                previewText.setText(out.title() + "\n" + out.details());
            });
        }).start();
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
        t.setTextSize(15);
        t.setPadding(0, pad / 2, 0, 0);
        return t;
    }
}
