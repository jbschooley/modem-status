package tech.bitzero.modemstatus;

import android.Manifest;
import android.app.Activity;
import android.content.ClipData;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.view.DragEvent;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import java.util.LinkedHashMap;
import java.util.List;
import tech.bitzero.modemstatus.providers.Providers;

/**
 * Home screen showing the priority-ordered list of modem/hotspot profiles.
 * - Tap a profile to edit it.
 * - Drag the handle (☰) to reorder priority.
 * - Tap and hold a profile to Duplicate or Delete it.
 * - Tap the top-right gear (⚙) to open Settings.
 */
public final class MainActivity extends Activity {
    private static final int REQ_NOTIF = 1;

    private float dp;
    private int pad;
    private List<Profile> profiles;
    private LinearLayout listContainer;
    private TextView statusTitle, statusSubtitle;
    private ImageView statusIconView;
    private Switch masterSwitch;
    private int draggingIndex = -1;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTIF);
        }

        dp = getResources().getDisplayMetrics().density;
        pad = Math.round(16 * dp);

        LinearLayout outer = new LinearLayout(this);
        outer.setOrientation(LinearLayout.VERTICAL);

        // Top bar with Settings gear in top right
        LinearLayout topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setBackgroundColor(Color.rgb(28, 30, 34));
        topBar.setPadding(pad, pad * 3 / 4, pad / 2, pad * 3 / 4);

        TextView title = new TextView(this);
        title.setText("Modem Status");
        title.setTextColor(Color.WHITE);
        title.setTextSize(20);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        title.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        topBar.addView(title);

        TextView settingsBtn = new TextView(this);
        settingsBtn.setText("⚙");
        settingsBtn.setTextColor(Color.WHITE);
        settingsBtn.setTextSize(24);
        settingsBtn.setContentDescription("Settings");
        settingsBtn.setPadding(pad / 2, pad / 4, pad / 2, pad / 4);
        settingsBtn.setOnClickListener(v -> startActivity(new Intent(this, SettingsActivity.class)));
        topBar.addView(settingsBtn);
        outer.addView(topBar);

        // Main scrollable content
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, pad, pad, pad);

        // Live status + master switch card
        LinearLayout statusCard = new LinearLayout(this);
        statusCard.setOrientation(LinearLayout.HORIZONTAL);
        statusCard.setGravity(Gravity.CENTER_VERTICAL);
        statusCard.setPadding(pad * 3 / 4, pad * 2 / 3, pad * 3 / 4, pad * 2 / 3);
        GradientDrawable scBg = new GradientDrawable();
        scBg.setColor(Color.argb(28, 128, 128, 128));
        scBg.setCornerRadius(10 * dp);
        statusCard.setBackground(scBg);
        statusCard.setOnClickListener(v -> refreshStatusCard());

        statusIconView = new ImageView(this);
        int iconPx = Math.round(34 * dp);
        LinearLayout.LayoutParams iLp = new LinearLayout.LayoutParams(iconPx, iconPx);
        iLp.setMarginEnd(pad * 3 / 4);
        statusIconView.setLayoutParams(iLp);
        GradientDrawable pill = new GradientDrawable();
        pill.setColor(Color.rgb(18, 20, 24));
        pill.setCornerRadius(8 * dp);
        statusIconView.setBackground(pill);
        int p4 = Math.round(4 * dp);
        statusIconView.setPadding(p4, p4, p4, p4);
        statusCard.addView(statusIconView);

        LinearLayout statusTextCol = new LinearLayout(this);
        statusTextCol.setOrientation(LinearLayout.VERTICAL);
        statusTextCol.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        statusTitle = new TextView(this);
        statusTitle.setTextSize(15);
        statusTitle.setTypeface(null, android.graphics.Typeface.BOLD);
        statusSubtitle = new TextView(this);
        statusSubtitle.setTextSize(12);
        statusTextCol.addView(statusTitle);
        statusTextCol.addView(statusSubtitle);
        statusCard.addView(statusTextCol);

        masterSwitch = new Switch(this);
        masterSwitch.setOnCheckedChangeListener((v, on) -> {
            Prefs.setEnabled(this, on);
            if (on) ModemService.start(this);
            else ModemService.stop(this);
            refreshStatusCard();
        });
        statusCard.addView(masterSwitch);
        root.addView(statusCard);

        // Profiles heading + gesture hint
        TextView listHead = new TextView(this);
        listHead.setText("Profiles");
        listHead.setTextSize(18);
        listHead.setTypeface(null, android.graphics.Typeface.BOLD);
        listHead.setPadding(0, pad, 0, Math.round(2 * dp));
        root.addView(listHead);

        TextView hint = new TextView(this);
        hint.setText("Tap to edit · Drag ☰ to reorder priority · Hold to duplicate or delete");
        hint.setTextSize(12);
        hint.setPadding(0, 0, 0, pad / 2);
        root.addView(hint);

        listContainer = new LinearLayout(this);
        listContainer.setOrientation(LinearLayout.VERTICAL);
        root.addView(listContainer);

        Button addBtn = new Button(this);
        addBtn.setText("+ Add profile");
        LinearLayout.LayoutParams aLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        aLp.topMargin = pad / 2;
        addBtn.setLayoutParams(aLp);
        addBtn.setOnClickListener(v -> startActivity(new Intent(this, ProfileEditActivity.class)));
        root.addView(addBtn);

        ScrollView scroll = new ScrollView(this);
        scroll.addView(root);
        outer.addView(scroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(outer);
    }

    @Override protected void onResume() {
        super.onResume();
        profiles = Prefs.profiles(this);
        masterSwitch.setChecked(Prefs.enabled(this));
        refreshStatusCard();
        renderProfileList();
    }

    private void refreshStatusCard() {
        TriggerMatcher.Env env = TriggerMatcher.capture(this);
        ModemSnapshot snap = ModemService.lastSnapshot;
        if (!Prefs.enabled(this)) {
            statusIconView.setImageBitmap(StatusIcon.previewBitmapFor(Prefs.iconStyle(this)));
            statusTitle.setText("Service off");
            statusSubtitle.setText("Detected: " + env.summary());
            return;
        }
        if (snap != null && snap.connected && snap.error == null) {
            statusIconView.setImageBitmap(StatusIcon.bitmapFor(snap, Prefs.iconStyle(this)));
            String pName = ModemService.lastProfileName != null ? ModemService.lastProfileName + " · " : "";
            statusTitle.setText(pName + snap.title());
            statusSubtitle.setText(snap.details());
        } else {
            List<Profile> matched = TriggerMatcher.selectCandidates(profiles, env);
            statusIconView.setImageBitmap(StatusIcon.bitmapFor(
                    ModemSnapshot.error("Idle", "Disconnected"), Prefs.iconStyle(this)));
            statusTitle.setText(matched.isEmpty() ? "Idle (no matching profile)" : "Connecting: " + matched.get(0).name);
            statusSubtitle.setText("Detected: " + env.summary());
        }
    }

    private void renderProfileList() {
        listContainer.removeAllViews();
        TriggerMatcher.Env env = TriggerMatcher.capture(this);
        List<Profile> matched = TriggerMatcher.selectCandidates(profiles, env);
        String activeId = matched.isEmpty() ? null : matched.get(0).id;

        for (int i = 0; i < profiles.size(); i++) {
            final int index = i;
            final Profile p = profiles.get(i);
            final boolean isMatched = p.id.equals(activeId);

            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(pad / 2, pad * 2 / 3, pad * 3 / 4, pad * 2 / 3);
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(isMatched ? Color.argb(40, 66, 133, 244) : Color.argb(22, 128, 128, 128));
            bg.setCornerRadius(10 * dp);
            if (isMatched) bg.setStroke(Math.round(1.5f * dp), Color.argb(140, 66, 133, 244));
            row.setBackground(bg);
            LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            rLp.bottomMargin = Math.round(8 * dp);
            row.setLayoutParams(rLp);

            // Drag handle (touch & drag immediately to reorder)
            TextView handle = new TextView(this);
            handle.setText("☰");
            handle.setTextSize(20);
            handle.setPadding(pad / 2, pad / 3, pad * 3 / 4, pad / 3);
            handle.setAlpha(0.65f);
            handle.setOnTouchListener((v, ev) -> {
                if (ev.getAction() == MotionEvent.ACTION_DOWN) {
                    draggingIndex = index;
                    ClipData data = ClipData.newPlainText("profile", String.valueOf(index));
                    row.startDragAndDrop(data, new View.DragShadowBuilder(row), p.id, 0);
                    return true;
                }
                return false;
            });
            row.addView(handle);

            // Text content
            LinearLayout textCol = new LinearLayout(this);
            textCol.setOrientation(LinearLayout.VERTICAL);
            textCol.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

            TextView nameView = new TextView(this);
            String title = (i + 1) + ". " + (p.name.isEmpty() ? "Unnamed profile" : p.name);
            nameView.setText(title + (p.enabled ? "" : " (disabled)"));
            nameView.setTextSize(16);
            nameView.setTypeface(null, android.graphics.Typeface.BOLD);
            if (!p.enabled) nameView.setAlpha(0.55f);

            ModemProvider prov = Providers.byId(p.providerId);
            TextView subView = new TextView(this);
            subView.setText(prov.name() + " · " + p.triggerSummary() + (isMatched ? " · Active" : ""));
            subView.setTextSize(13);
            if (!p.enabled) subView.setAlpha(0.55f);

            textCol.addView(nameView);
            textCol.addView(subView);
            row.addView(textCol);

            TextView arrow = new TextView(this);
            arrow.setText("›");
            arrow.setTextSize(22);
            arrow.setAlpha(0.55f);
            arrow.setPadding(pad / 2, 0, 0, 0);
            row.addView(arrow);

            // Tap to edit
            row.setOnClickListener(v -> {
                Intent intent = new Intent(this, ProfileEditActivity.class);
                intent.putExtra(ProfileEditActivity.EXTRA_PROFILE_ID, p.id);
                startActivity(intent);
            });

            // Tap & hold for Duplicate / Delete popup
            row.setOnLongClickListener(v -> {
                showProfilePopup(v, index);
                return true;
            });

            // Drop target for drag reordering
            row.setOnDragListener((v, event) -> {
                switch (event.getAction()) {
                    case DragEvent.ACTION_DRAG_ENTERED:
                        if (draggingIndex >= 0 && draggingIndex != index) {
                            v.setAlpha(0.55f);
                        }
                        return true;
                    case DragEvent.ACTION_DRAG_EXITED:
                        v.setAlpha(1f);
                        return true;
                    case DragEvent.ACTION_DROP:
                        v.setAlpha(1f);
                        if (draggingIndex >= 0 && draggingIndex != index && draggingIndex < profiles.size()) {
                            Profile moved = profiles.remove(draggingIndex);
                            profiles.add(index, moved);
                            draggingIndex = -1;
                            Prefs.saveProfiles(this, profiles);
                            if (Prefs.enabled(this)) ModemService.start(this);
                            renderProfileList();
                            refreshStatusCard();
                        }
                        return true;
                    case DragEvent.ACTION_DRAG_ENDED:
                        v.setAlpha(1f);
                        draggingIndex = -1;
                        return true;
                    default:
                        return true;
                }
            });

            listContainer.addView(row);
        }
    }

    private void showProfilePopup(View anchor, int index) {
        PopupMenu menu = new PopupMenu(this, anchor);
        menu.getMenu().add(0, 1, 0, "Duplicate");
        menu.getMenu().add(0, 2, 1, "Delete");
        menu.setOnMenuItemClickListener(item -> {
            if (item.getItemId() == 1) {
                duplicateProfile(index);
                return true;
            } else if (item.getItemId() == 2) {
                deleteProfile(index);
                return true;
            }
            return false;
        });
        menu.show();
    }

    private void duplicateProfile(int index) {
        Profile src = profiles.get(index);
        String newId = "p" + Long.toHexString(System.currentTimeMillis());
        Profile copy = new Profile(newId, src.name + " (copy)", src.providerId, src.enabled,
                src.triggerType, src.triggerValue, new LinkedHashMap<>(src.config));
        profiles.add(index + 1, copy);
        Prefs.saveProfiles(this, profiles);
        renderProfileList();
        refreshStatusCard();
    }

    private void deleteProfile(int index) {
        if (profiles.size() <= 1) {
            Toast.makeText(this, "At least one profile is required.", Toast.LENGTH_SHORT).show();
            return;
        }
        profiles.remove(index);
        Prefs.saveProfiles(this, profiles);
        if (Prefs.enabled(this)) ModemService.start(this);
        renderProfileList();
        refreshStatusCard();
    }
}
