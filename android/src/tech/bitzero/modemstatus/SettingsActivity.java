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
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.Switch;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Global settings screen using native Android UI elements (ActionBar, Switch, Spinner,
 * AlertDialog with native RadioButton rows, and selectableItemBackground ripples).
 *
 * Supports 2 independent status-bar icons, each with the same display options
 * (and an additional "Off" option at the top of the 2nd icon's list).
 */
public final class SettingsActivity extends Activity {
    private float dp;
    private int pad;
    private ImageView primaryPreview, secondaryPreview;
    private TextView primaryLabel, secondaryLabel;
    private static final int[] POLL_OPTIONS = {2, 3, 5, 10, 15, 30, 60};

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        dp = getResources().getDisplayMetrics().density;
        pad = Math.round(16 * dp);

        ActionBar ab = getActionBar();
        if (ab != null) {
            ab.setDisplayHomeAsUpEnabled(true);
            ab.setTitle("Settings");
        }

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, pad, pad, pad);

        // Service toggles
        Switch enable = new Switch(this);
        enable.setText("Show status-bar signal notification");
        enable.setPadding(0, pad / 3, 0, pad / 2);
        enable.setChecked(Prefs.enabled(this));
        enable.setOnCheckedChangeListener((v, on) -> {
            Prefs.setEnabled(this, on);
            if (on) ModemService.start(this);
            else ModemService.stop(this);
        });
        root.addView(enable);

        Switch boot = new Switch(this);
        boot.setText("Start automatically on boot");
        boot.setPadding(0, pad / 3, 0, pad * 3 / 4);
        boot.setChecked(Prefs.startOnBoot(this));
        boot.setOnCheckedChangeListener((v, on) -> Prefs.setStartOnBoot(this, on));
        root.addView(boot);

        root.addView(divider());

        // Icon 1 row
        root.addView(sectionHeading("Status-bar icons"));
        primaryPreview = makeIconPreviewBox();
        primaryLabel = new TextView(this);
        root.addView(makeIconChoiceRow("Primary icon", primaryPreview, primaryLabel,
                v -> showIconStyleDialog(false)));

        root.addView(divider());

        // Icon 2 row (same options + "Off" at top)
        secondaryPreview = makeIconPreviewBox();
        secondaryLabel = new TextView(this);
        root.addView(makeIconChoiceRow("Secondary icon", secondaryPreview, secondaryLabel,
                v -> showIconStyleDialog(true)));

        root.addView(divider());

        // When disconnected / idle behavior
        root.addView(sectionHeading("When nothing is connected"));
        Spinner discSpinner = new Spinner(this);
        StatusIcon.DisconnectedMode[] modes = StatusIcon.DisconnectedMode.values();
        String[] modeLabels = new String[modes.length];
        int modeIdx = 0;
        StatusIcon.DisconnectedMode curMode = Prefs.disconnectedMode(this);
        for (int i = 0; i < modes.length; i++) {
            modeLabels[i] = modes[i].label;
            if (modes[i] == curMode) modeIdx = i;
        }
        ArrayAdapter<String> ma = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, modeLabels);
        ma.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        discSpinner.setAdapter(ma);
        discSpinner.setSelection(modeIdx, false);
        discSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View view, int pos, long id) {
                Prefs.setDisconnectedMode(SettingsActivity.this, modes[pos]);
                if (Prefs.enabled(SettingsActivity.this)) ModemService.start(SettingsActivity.this);
            }
            @Override public void onNothingSelected(AdapterView<?> parent) { }
        });
        root.addView(discSpinner);

        TextView discHint = new TextView(this);
        discHint.setText("Hide mode switches to a minimal silent channel so the status-bar icon disappears until a modem connects.");
        discHint.setTextAppearance(android.R.style.TextAppearance_DeviceDefault_Small);
        discHint.setPadding(0, pad / 4, 0, pad / 2);
        root.addView(discHint);

        root.addView(divider());

        // Poll interval dropdown (applies immediately)
        root.addView(sectionHeading("Poll interval"));
        Spinner pollSpinner = new Spinner(this);
        String[] pollLabels = new String[POLL_OPTIONS.length];
        int curPoll = Prefs.pollSeconds(this);
        int pollIdx = 2; // default 5s
        for (int i = 0; i < POLL_OPTIONS.length; i++) {
            pollLabels[i] = POLL_OPTIONS[i] + " seconds";
            if (POLL_OPTIONS[i] == curPoll) pollIdx = i;
        }
        ArrayAdapter<String> pa = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, pollLabels);
        pa.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        pollSpinner.setAdapter(pa);
        pollSpinner.setSelection(pollIdx, false);
        pollSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View view, int pos, long id) {
                Prefs.setPollSeconds(SettingsActivity.this, POLL_OPTIONS[pos]);
                if (Prefs.enabled(SettingsActivity.this)) ModemService.start(SettingsActivity.this);
            }
            @Override public void onNothingSelected(AdapterView<?> parent) { }
        });
        root.addView(pollSpinner);

        root.addView(divider());

        // Tethering Host mode (share this Android phone's cellular signal over hotspot)
        root.addView(sectionHeading("Tethering host mode"));
        Switch hostSwitch = new Switch(this);
        hostSwitch.setText("Share this phone's signal over hotspot");
        hostSwitch.setPadding(0, pad / 4, 0, pad / 4);
        hostSwitch.setChecked(Prefs.hostEnabled(this));
        hostSwitch.setOnCheckedChangeListener((v, on) -> {
            if (on && checkSelfPermission(Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{Manifest.permission.READ_PHONE_STATE}, 3);
            }
            Prefs.setHostEnabled(this, on);
            if (on || Prefs.enabled(this)) ModemService.start(this);
            else ModemService.stop(this);
        });
        root.addView(hostSwitch);

        TextView hostHint = new TextView(this);
        hostHint.setText("Serves GET /status on port " + Prefs.hostPort(this)
                + " so tethered devices (Screenmate, macOS, Windows) can display this phone's 5G/LTE bars and bands.");
        hostHint.setTextAppearance(android.R.style.TextAppearance_DeviceDefault_Small);
        hostHint.setPadding(0, 0, 0, pad / 2);
        root.addView(hostHint);

        LinearLayout hostCfgRow = new LinearLayout(this);
        hostCfgRow.setOrientation(LinearLayout.HORIZONTAL);
        hostCfgRow.setGravity(Gravity.CENTER_VERTICAL);
        EditText portIn = new EditText(this);
        portIn.setSingleLine();
        portIn.setInputType(InputType.TYPE_CLASS_NUMBER);
        portIn.setHint("Port (8765)");
        portIn.setText(String.valueOf(Prefs.hostPort(this)));
        portIn.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        EditText pinIn = new EditText(this);
        pinIn.setSingleLine();
        pinIn.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        pinIn.setHint("Optional PIN");
        pinIn.setText(Prefs.hostPin(this));
        pinIn.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.5f));
        Button saveHost = new Button(this);
        saveHost.setText("Save");
        saveHost.setOnClickListener(v -> {
            try { Prefs.setHostPort(this, Integer.parseInt(portIn.getText().toString().trim())); }
            catch (Exception ignored) { }
            Prefs.setHostPin(this, pinIn.getText().toString());
            hostHint.setText("Serves GET /status on port " + Prefs.hostPort(this)
                    + " so tethered devices (Screenmate, macOS, Windows) can display this phone's 5G/LTE bars and bands.");
            if (Prefs.hostEnabled(this) || Prefs.enabled(this)) ModemService.start(this);
        });
        hostCfgRow.addView(portIn);
        hostCfgRow.addView(pinIn);
        hostCfgRow.addView(saveHost);
        root.addView(hostCfgRow);

        refreshIconRows();

        ScrollView scroll = new ScrollView(this);
        scroll.addView(root);
        setContentView(scroll);
    }

    @Override public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == android.R.id.home) {
            finish();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    private LinearLayout makeIconChoiceRow(String title, ImageView preview, TextView subtitle, View.OnClickListener onClick) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(pad / 4, pad * 2 / 3, pad / 4, pad * 2 / 3);
        applySelectableRipple(row);
        row.setOnClickListener(onClick);

        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(
                Math.round(34 * dp), Math.round(34 * dp));
        ilp.setMarginEnd(pad);
        preview.setLayoutParams(ilp);
        row.addView(preview);

        LinearLayout textCol = new LinearLayout(this);
        textCol.setOrientation(LinearLayout.VERTICAL);
        textCol.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TextView t = new TextView(this);
        t.setText(title);
        t.setTextAppearance(android.R.style.TextAppearance_DeviceDefault_Medium);
        subtitle.setTextAppearance(android.R.style.TextAppearance_DeviceDefault_Small);
        textCol.addView(t);
        textCol.addView(subtitle);
        row.addView(textCol);

        return row;
    }

    private ImageView makeIconPreviewBox() {
        ImageView iv = new ImageView(this);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.rgb(18, 20, 24));
        bg.setCornerRadius(6 * dp);
        iv.setBackground(bg);
        int p4 = Math.round(4 * dp);
        iv.setPadding(p4, p4, p4, p4);
        return iv;
    }

    private void refreshIconRows() {
        StatusIcon.Style primary = Prefs.iconStyle(this);
        primaryLabel.setText(primary.label);
        primaryPreview.setImageBitmap(StatusIcon.previewBitmapFor(primary));

        StatusIcon.Style secondary = Prefs.secondaryIconStyle(this);
        if (secondary == null) {
            secondaryLabel.setText("Off");
            secondaryPreview.setImageDrawable(null);
            secondaryPreview.setAlpha(0.35f);
        } else {
            secondaryLabel.setText(secondary.label);
            secondaryPreview.setImageBitmap(StatusIcon.previewBitmapFor(secondary));
            secondaryPreview.setAlpha(1f);
        }
    }

    /** Native AlertDialog choices menu showing each icon style rendered next to a native RadioButton. */
    private void showIconStyleDialog(boolean isSecondary) {
        List<StatusIcon.Style> options = new ArrayList<>();
        if (isSecondary) options.add(null); // "Off" at top of 2nd icon list
        options.addAll(Arrays.asList(StatusIcon.Style.values()));

        StatusIcon.Style current = isSecondary ? Prefs.secondaryIconStyle(this) : Prefs.iconStyle(this);

        BaseAdapter adapter = new BaseAdapter() {
            @Override public int getCount() { return options.size(); }
            @Override public Object getItem(int pos) { return options.get(pos); }
            @Override public long getItemId(int pos) { return pos; }
            @Override public View getView(int pos, View convertView, ViewGroup parent) {
                StatusIcon.Style st = options.get(pos);
                LinearLayout row = new LinearLayout(SettingsActivity.this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(pad, pad * 2 / 3, pad, pad * 2 / 3);

                ImageView iv = makeIconPreviewBox();
                int sz = Math.round(32 * dp);
                LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(sz, sz);
                ilp.setMarginEnd(pad);
                iv.setLayoutParams(ilp);
                if (st != null) {
                    iv.setImageBitmap(StatusIcon.previewBitmapFor(st));
                } else {
                    iv.setAlpha(0.35f);
                }
                row.addView(iv);

                TextView tv = new TextView(SettingsActivity.this);
                tv.setText(st == null ? "Off" : st.label);
                tv.setTextAppearance(android.R.style.TextAppearance_DeviceDefault_Medium);
                tv.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
                row.addView(tv);

                RadioButton rb = new RadioButton(SettingsActivity.this);
                rb.setChecked(st == current);
                rb.setClickable(false);
                rb.setFocusable(false);
                row.addView(rb);

                return row;
            }
        };

        new AlertDialog.Builder(this)
                .setTitle(isSecondary ? "Secondary status-bar icon" : "Primary status-bar icon")
                .setAdapter(adapter, (d, which) -> {
                    StatusIcon.Style picked = options.get(which);
                    if (isSecondary) Prefs.setSecondaryIconStyle(this, picked);
                    else Prefs.setIconStyle(this, picked);
                    refreshIconRows();
                    if (Prefs.enabled(this)) ModemService.start(this);
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void applySelectableRipple(View v) {
        TypedValue tv = new TypedValue();
        if (getTheme().resolveAttribute(android.R.attr.selectableItemBackground, tv, true)) {
            v.setBackgroundResource(tv.resourceId);
        }
    }

    private TextView sectionHeading(String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextAppearance(android.R.style.TextAppearance_DeviceDefault_Small);
        t.setTypeface(null, android.graphics.Typeface.BOLD);
        t.setPadding(0, pad * 3 / 4, 0, pad / 3);
        return t;
    }

    private View divider() {
        View d = new View(this);
        d.setBackgroundColor(Color.argb(40, 128, 128, 128));
        d.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Math.max(1, Math.round(dp))));
        return d;
    }
}
