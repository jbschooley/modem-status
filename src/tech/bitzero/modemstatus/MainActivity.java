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
import android.util.TypedValue;
import android.view.DragEvent;
import android.view.Gravity;
import android.view.Menu;
import android.view.MenuItem;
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
 * Uses native Android ActionBar, OptionsMenu, Switch, PopupMenu, and drag-and-drop.
 */
public final class MainActivity extends Activity {
    private static final int REQ_NOTIF = 1;
    private static final int MENU_SETTINGS = 1;

    private float dp;
    private int pad;
    private List<Profile> profiles;
    private LinearLayout listContainer;
    private TextView statusTitle, statusSubtitle;
    private ImageView statusIconPrimary, statusIconSecondary;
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

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, pad, pad, pad);

        // Live status + master switch row
        LinearLayout statusCard = new LinearLayout(this);
        statusCard.setOrientation(LinearLayout.HORIZONTAL);
        statusCard.setGravity(Gravity.CENTER_VERTICAL);
        statusCard.setPadding(pad * 3 / 4, pad * 2 / 3, pad * 3 / 4, pad * 2 / 3);
        applySelectableRipple(statusCard);
        statusCard.setOnClickListener(v -> refreshStatusCard());

        LinearLayout iconPill = new LinearLayout(this);
        iconPill.setOrientation(LinearLayout.HORIZONTAL);
        iconPill.setGravity(Gravity.CENTER_VERTICAL);
        GradientDrawable pill = new GradientDrawable();
        pill.setColor(Color.rgb(18, 20, 24));
        pill.setCornerRadius(6 * dp);
        iconPill.setBackground(pill);
        int p4 = Math.round(4 * dp);
        iconPill.setPadding(p4, p4, p4, p4);
        LinearLayout.LayoutParams pillLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        pillLp.setMarginEnd(pad * 3 / 4);
        iconPill.setLayoutParams(pillLp);

        int iconPx = Math.round(28 * dp);
        statusIconPrimary = new ImageView(this);
        statusIconPrimary.setLayoutParams(new LinearLayout.LayoutParams(iconPx, iconPx));
        iconPill.addView(statusIconPrimary);

        statusIconSecondary = new ImageView(this);
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(iconPx, iconPx);
        sLp.setMarginStart(Math.round(4 * dp));
        statusIconSecondary.setLayoutParams(sLp);
        iconPill.addView(statusIconSecondary);
        statusCard.addView(iconPill);

        LinearLayout statusTextCol = new LinearLayout(this);
        statusTextCol.setOrientation(LinearLayout.VERTICAL);
        statusTextCol.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        statusTitle = new TextView(this);
        statusTitle.setTextAppearance(android.R.style.TextAppearance_DeviceDefault_Medium);
        statusSubtitle = new TextView(this);
        statusSubtitle.setTextAppearance(android.R.style.TextAppearance_DeviceDefault_Small);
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

        root.addView(divider());

        // Profiles heading + gesture hint
        TextView listHead = new TextView(this);
        listHead.setText("Profiles");
        listHead.setTextAppearance(android.R.style.TextAppearance_DeviceDefault_Medium);
        listHead.setPadding(0, pad * 3 / 4, 0, Math.round(2 * dp));
        root.addView(listHead);

        TextView hint = new TextView(this);
        hint.setText("Tap to edit · Drag handle to reorder priority · Hold to duplicate or delete");
        hint.setTextAppearance(android.R.style.TextAppearance_DeviceDefault_Small);
        hint.setPadding(0, 0, 0, pad / 2);
        root.addView(hint);

        listContainer = new LinearLayout(this);
        listContainer.setOrientation(LinearLayout.VERTICAL);
        root.addView(listContainer);

        Button addBtn = new Button(this);
        addBtn.setText("Add profile");
        LinearLayout.LayoutParams aLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        aLp.topMargin = pad / 2;
        addBtn.setLayoutParams(aLp);
        addBtn.setOnClickListener(v -> startActivity(new Intent(this, ProfileEditActivity.class)));
        root.addView(addBtn);

        ScrollView scroll = new ScrollView(this);
        scroll.addView(root);
        setContentView(scroll);
    }

    @Override public boolean onCreateOptionsMenu(Menu menu) {
        MenuItem settings = menu.add(0, MENU_SETTINGS, 0, "Settings");
        settings.setIcon(android.R.drawable.ic_menu_preferences);
        settings.setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS);
        return true;
    }

    @Override public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == MENU_SETTINGS) {
            startActivity(new Intent(this, SettingsActivity.class));
            return true;
        }
        return super.onOptionsItemSelected(item);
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
        StatusIcon.Style primaryStyle = Prefs.iconStyle(this);
        StatusIcon.Style secondaryStyle = Prefs.secondaryIconStyle(this);

        if (!Prefs.enabled(this)) {
            statusIconPrimary.setImageBitmap(StatusIcon.previewBitmapFor(primaryStyle));
            if (secondaryStyle != null) {
                statusIconSecondary.setVisibility(View.VISIBLE);
                statusIconSecondary.setImageBitmap(StatusIcon.previewBitmapFor(secondaryStyle));
            } else {
                statusIconSecondary.setVisibility(View.GONE);
            }
            statusTitle.setText("Service off");
            statusSubtitle.setText("Detected: " + env.summary());
            return;
        }
        if (snap != null && snap.connected && snap.error == null) {
            statusIconPrimary.setImageBitmap(StatusIcon.bitmapFor(snap, primaryStyle));
            if (secondaryStyle != null) {
                statusIconSecondary.setVisibility(View.VISIBLE);
                statusIconSecondary.setImageBitmap(StatusIcon.bitmapFor(snap, secondaryStyle));
            } else {
                statusIconSecondary.setVisibility(View.GONE);
            }
            String pName = ModemService.lastProfileName != null ? ModemService.lastProfileName + " · " : "";
            statusTitle.setText(pName + snap.title());
            statusSubtitle.setText(snap.details());
        } else {
            List<Profile> matched = TriggerMatcher.selectCandidates(profiles, env);
            statusIconPrimary.setImageBitmap(StatusIcon.bitmapFor(
                    ModemSnapshot.error("Idle", "Disconnected"), primaryStyle));
            statusIconSecondary.setVisibility(View.GONE);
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
            row.setPadding(pad / 4, pad * 2 / 3, pad / 2, pad * 2 / 3);
            applySelectableRipple(row);

            // Drag handle (native Android menu/drag icon)
            ImageView handle = new ImageView(this);
            handle.setImageResource(android.R.drawable.ic_menu_sort_by_size);
            handle.setContentDescription("Reorder profile");
            int hp = Math.round(8 * dp);
            handle.setPadding(hp, hp, hp, hp);
            handle.setAlpha(0.7f);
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
            textCol.setPadding(pad / 4, 0, pad / 4, 0);
            textCol.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

            TextView nameView = new TextView(this);
            String title = (i + 1) + ". " + (p.name.isEmpty() ? "Unnamed profile" : p.name);
            nameView.setText(title + (p.enabled ? "" : " (disabled)"));
            nameView.setTextAppearance(android.R.style.TextAppearance_DeviceDefault_Medium);
            if (!p.enabled) nameView.setAlpha(0.55f);

            ModemProvider prov = Providers.byId(p.providerId);
            TextView subView = new TextView(this);
            subView.setText(prov.name() + " · " + p.triggerSummary() + (isMatched ? " · Active" : ""));
            subView.setTextAppearance(android.R.style.TextAppearance_DeviceDefault_Small);
            if (!p.enabled) subView.setAlpha(0.55f);

            textCol.addView(nameView);
            textCol.addView(subView);
            row.addView(textCol);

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
                        if (draggingIndex >= 0 && draggingIndex != index) v.setAlpha(0.5f);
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
            listContainer.addView(divider());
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

    private void applySelectableRipple(View v) {
        TypedValue tv = new TypedValue();
        if (getTheme().resolveAttribute(android.R.attr.selectableItemBackground, tv, true)) {
            v.setBackgroundResource(tv.resourceId);
        }
    }

    private View divider() {
        View d = new View(this);
        d.setBackgroundColor(Color.argb(40, 128, 128, 128));
        d.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Math.max(1, Math.round(dp))));
        return d;
    }
}
