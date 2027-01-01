package tech.bitzero.modemstatus;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.Switch;
import android.widget.TextView;

/** Global settings screen with visual status-bar icon style picker. */
public final class SettingsActivity extends Activity {
    private float dp;
    private int pad;
    private ImageView stylePreviewPrimary, stylePreviewBadge;
    private TextView styleSelectedLabel;
    private EditText pollInput;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        dp = getResources().getDisplayMetrics().density;
        pad = Math.round(16 * dp);

        LinearLayout outer = new LinearLayout(this);
        outer.setOrientation(LinearLayout.VERTICAL);

        // Top bar
        LinearLayout topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setBackgroundColor(Color.rgb(28, 30, 34));
        topBar.setPadding(pad / 2, pad * 3 / 4, pad / 2, pad * 3 / 4);

        TextView back = new TextView(this);
        back.setText("←");
        back.setTextColor(Color.WHITE);
        back.setTextSize(22);
        back.setPadding(pad / 2, 0, pad, 0);
        back.setOnClickListener(v -> { savePollInterval(); finish(); });
        topBar.addView(back);

        TextView title = new TextView(this);
        title.setText("Settings");
        title.setTextColor(Color.WHITE);
        title.setTextSize(20);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        topBar.addView(title);
        outer.addView(topBar);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, pad, pad, pad);

        // Service toggles
        Switch enable = new Switch(this);
        enable.setText("Show status-bar signal notification");
        enable.setTextSize(16);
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
        boot.setTextSize(16);
        boot.setPadding(0, pad / 3, 0, pad);
        boot.setChecked(Prefs.startOnBoot(this));
        boot.setOnCheckedChangeListener((v, on) -> Prefs.setStartOnBoot(this, on));
        root.addView(boot);

        // Visual Status-bar icon style selector
        root.addView(sectionHeading("Status-bar icon style"));

        LinearLayout styleCard = new LinearLayout(this);
        styleCard.setOrientation(LinearLayout.HORIZONTAL);
        styleCard.setGravity(Gravity.CENTER_VERTICAL);
        styleCard.setPadding(pad * 3 / 4, pad * 2 / 3, pad * 3 / 4, pad * 2 / 3);
        GradientDrawable cardBg = new GradientDrawable();
        cardBg.setColor(Color.argb(26, 128, 128, 128));
        cardBg.setCornerRadius(10 * dp);
        styleCard.setBackground(cardBg);
        styleCard.setOnClickListener(v -> showIconStyleDialog());

        // Simulated status-bar dark pill showing live preview of primary (+ optional second) icon
        LinearLayout barPill = new LinearLayout(this);
        barPill.setOrientation(LinearLayout.HORIZONTAL);
        barPill.setGravity(Gravity.CENTER_VERTICAL);
        GradientDrawable pillBg = new GradientDrawable();
        pillBg.setColor(Color.rgb(18, 20, 24));
        pillBg.setCornerRadius(8 * dp);
        barPill.setBackground(pillBg);
        int p6 = Math.round(6 * dp);
        barPill.setPadding(p6, p6, p6, p6);

        int iconPx = Math.round(28 * dp);
        stylePreviewPrimary = new ImageView(this);
        stylePreviewPrimary.setLayoutParams(new LinearLayout.LayoutParams(iconPx, iconPx));
        barPill.addView(stylePreviewPrimary);

        stylePreviewBadge = new ImageView(this);
        LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(iconPx, iconPx);
        bLp.setMarginStart(Math.round(4 * dp));
        stylePreviewBadge.setLayoutParams(bLp);
        barPill.addView(stylePreviewBadge);

        LinearLayout.LayoutParams pillLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        pillLp.setMarginEnd(pad);
        styleCard.addView(barPill, pillLp);

        LinearLayout labelCol = new LinearLayout(this);
        labelCol.setOrientation(LinearLayout.VERTICAL);
        labelCol.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        styleSelectedLabel = new TextView(this);
        styleSelectedLabel.setTextSize(16);
        styleSelectedLabel.setTypeface(null, android.graphics.Typeface.BOLD);
        TextView tapHint = new TextView(this);
        tapHint.setText("Tap to choose from all icon styles");
        tapHint.setTextSize(13);
        labelCol.addView(styleSelectedLabel);
        labelCol.addView(tapHint);
        styleCard.addView(labelCol);

        TextView chevron = new TextView(this);
        chevron.setText("▾");
        chevron.setTextSize(20);
        styleCard.addView(chevron);
        root.addView(styleCard);

        Switch dual = new Switch(this);
        dual.setText("Show second status-bar icon for Band / Tech");
        dual.setTextSize(15);
        dual.setPadding(0, pad * 3 / 4, 0, pad / 2);
        dual.setChecked(Prefs.dualIcon(this));
        dual.setOnCheckedChangeListener((v, on) -> {
            Prefs.setDualIcon(this, on);
            refreshIconPreview();
            if (Prefs.enabled(this)) ModemService.start(this);
        });
        root.addView(dual);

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
        discHint.setText("Hide mode switches to a silent minimal channel so the status-bar icon disappears until a modem connects.");
        discHint.setTextSize(12);
        discHint.setPadding(0, pad / 4, 0, pad / 2);
        root.addView(discHint);

        // Poll interval
        root.addView(sectionHeading("Poll interval (seconds)"));
        LinearLayout pollRow = new LinearLayout(this);
        pollRow.setOrientation(LinearLayout.HORIZONTAL);
        pollRow.setGravity(Gravity.CENTER_VERTICAL);
        pollInput = new EditText(this);
        pollInput.setSingleLine();
        pollInput.setInputType(InputType.TYPE_CLASS_NUMBER);
        pollInput.setText(String.valueOf(Prefs.pollSeconds(this)));
        pollInput.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        Button applyBtn = new Button(this);
        applyBtn.setText("Apply");
        applyBtn.setOnClickListener(v -> {
            savePollInterval();
            if (Prefs.enabled(this)) ModemService.start(this);
        });
        pollRow.addView(pollInput);
        pollRow.addView(applyBtn);
        root.addView(pollRow);

        refreshIconPreview();

        ScrollView scroll = new ScrollView(this);
        scroll.addView(root);
        outer.addView(scroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(outer);
    }

    private void refreshIconPreview() {
        StatusIcon.Style st = Prefs.iconStyle(this);
        styleSelectedLabel.setText(st.label);
        stylePreviewPrimary.setImageBitmap(StatusIcon.previewBitmapFor(st));
        if (Prefs.dualIcon(this)) {
            stylePreviewBadge.setVisibility(View.VISIBLE);
            stylePreviewBadge.setImageBitmap(StatusIcon.badgeBitmapFor(StatusIcon.SAMPLE_SNAPSHOT));
        } else {
            stylePreviewBadge.setVisibility(View.GONE);
        }
    }

    /** Visual choices menu showing each icon style rendered next to its name. */
    private void showIconStyleDialog() {
        StatusIcon.Style[] styles = StatusIcon.Style.values();
        StatusIcon.Style current = Prefs.iconStyle(this);

        BaseAdapter adapter = new BaseAdapter() {
            @Override public int getCount() { return styles.length; }
            @Override public Object getItem(int pos) { return styles[pos]; }
            @Override public long getItemId(int pos) { return pos; }
            @Override public View getView(int pos, View convertView, ViewGroup parent) {
                StatusIcon.Style st = styles[pos];
                LinearLayout row = new LinearLayout(SettingsActivity.this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(pad, pad * 2 / 3, pad, pad * 2 / 3);

                ImageView iv = new ImageView(SettingsActivity.this);
                int sz = Math.round(34 * dp);
                LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(sz, sz);
                ilp.setMarginEnd(pad);
                iv.setLayoutParams(ilp);
                GradientDrawable bg = new GradientDrawable();
                bg.setColor(Color.rgb(18, 20, 24));
                bg.setCornerRadius(7 * dp);
                iv.setBackground(bg);
                int p4 = Math.round(4 * dp);
                iv.setPadding(p4, p4, p4, p4);
                iv.setImageBitmap(StatusIcon.previewBitmapFor(st));
                row.addView(iv);

                TextView tv = new TextView(SettingsActivity.this);
                tv.setText(st.label);
                tv.setTextSize(16);
                tv.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
                if (st == current) tv.setTypeface(null, android.graphics.Typeface.BOLD);
                row.addView(tv);

                TextView check = new TextView(SettingsActivity.this);
                check.setText(st == current ? "✓" : "");
                check.setTextSize(18);
                check.setTypeface(null, android.graphics.Typeface.BOLD);
                row.addView(check);

                return row;
            }
        };

        new AlertDialog.Builder(this)
                .setTitle("Choose status-bar icon style")
                .setAdapter(adapter, (d, which) -> {
                    Prefs.setIconStyle(this, styles[which]);
                    refreshIconPreview();
                    if (Prefs.enabled(this)) ModemService.start(this);
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void savePollInterval() {
        try {
            Prefs.setPollSeconds(this, Integer.parseInt(pollInput.getText().toString().trim()));
        } catch (Exception ignored) { }
    }

    private TextView sectionHeading(String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(15);
        t.setTypeface(null, android.graphics.Typeface.BOLD);
        t.setPadding(0, pad / 2, 0, pad / 3);
        return t;
    }
}
