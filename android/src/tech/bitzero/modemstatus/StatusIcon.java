package tech.bitzero.modemstatus;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.Icon;
import java.util.Arrays;

/**
 * Renders crisp monochrome status-bar icons in multiple selectable styles.
 * Android tints notification small icons automatically based on alpha channel.
 */
public final class StatusIcon {
    public enum Style {
        BARS_TECH("bars_tech", "Bars + Tech (stacked)"),
        BARS_TECH_COMPACT("bars_tech_compact", "Bars + Tech (wide bars)"),
        BARS_RSRP("bars_rsrp", "Bars + RSRP"),
        DOTS_TECH("dots_tech", "Signal dots + Tech"),
        BARS_ONLY("bars_only", "Signal bars only"),
        RSRP("rsrp", "RSRP number (-88)"),
        BAND("band", "Band (B66 / n77)"),
        TECH_ONLY("tech_only", "Tech badge only (5G / LTE)");

        public final String id, label;
        Style(String id, String label) { this.id = id; this.label = label; }

        public static Style fromId(String id) {
            for (Style s : values()) if (s.id.equals(id)) return s;
            return BARS_TECH;
        }
    }

    public enum DisconnectedMode {
        HIDE("hide", "Hide status-bar icon (quiet idle)"),
        SHOW_X("show_x", "Show disconnected icon (bars + X)");

        public final String id, label;
        DisconnectedMode(String id, String label) { this.id = id; this.label = label; }

        public static DisconnectedMode fromId(String id) {
            for (DisconnectedMode m : values()) if (m.id.equals(id)) return m;
            return HIDE;
        }
    }

    private static final int SIZE = 72; // 24dp @ xxhdpi

    public static final ModemSnapshot SAMPLE_SNAPSHOT = new ModemSnapshot.Builder()
            .connected(true)
            .tech("5G")
            .bars(4)
            .rsrp(-88)
            .rsrq(-9)
            .sinr(16.2)
            .primaryBand("n77")
            .caBands(Arrays.asList("B66", "n77"))
            .carrier("Verizon")
            .deviceName("Preview")
            .build();

    public static Icon iconFor(ModemSnapshot s, Style style) {
        return Icon.createWithBitmap(bitmapFor(s, style));
    }

    public static Bitmap previewBitmapFor(Style style) {
        return bitmapFor(SAMPLE_SNAPSHOT, style);
    }

    public static Bitmap bitmapFor(ModemSnapshot s, Style style) {
        Bitmap bmp = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        if (s.error != null || !s.connected) {
            drawDisconnected(c);
            return bmp;
        }
        switch (style) {
            case RSRP:
                drawText(c, s.rsrp != null ? String.valueOf(s.rsrp) : "--");
                break;
            case BAND: {
                String band = s.primaryBand != null && !s.primaryBand.isEmpty() ? s.primaryBand : s.tech;
                drawText(c, band.isEmpty() ? "--" : band);
                break;
            }
            case TECH_ONLY:
                drawText(c, !s.tech.isEmpty() ? s.tech : "OK");
                break;
            case BARS_ONLY:
                drawBars(c, s.bars, s.maxBars, 6, 66, 10, 64);
                break;
            case BARS_TECH_COMPACT:
                drawBars(c, s.bars, s.maxBars, 4, 68, 12, 66);
                if (!s.tech.isEmpty()) drawTopLeftTag(c, s.tech, 22f);
                break;
            case BARS_RSRP:
                drawTopCenterText(c, s.rsrp != null ? String.valueOf(s.rsrp) : "--", 24f);
                drawBars(c, s.bars, s.maxBars, 10, 62, 32, 66);
                break;
            case DOTS_TECH:
                if (!s.tech.isEmpty()) drawTopCenterText(c, s.tech, 26f);
                drawDots(c, s.bars, s.maxBars, 6, 66, 48);
                break;
            case BARS_TECH:
            default:
                if (!s.tech.isEmpty()) drawTopLeftTag(c, s.tech, s.tech.length() <= 2 ? 26f : 21f);
                drawBars(c, s.bars, s.maxBars, 10, 68, 28, 66);
                break;
        }
        return bmp;
    }

    /** Optional secondary icon showing just the band or tech label. */
    public static Icon badgeIconFor(ModemSnapshot s) {
        return Icon.createWithBitmap(badgeBitmapFor(s));
    }

    public static Bitmap badgeBitmapFor(ModemSnapshot s) {
        Bitmap bmp = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        String label = (s.primaryBand != null && !s.primaryBand.isEmpty()) ? s.primaryBand : s.tech;
        drawText(c, label.isEmpty() ? "--" : label);
        return bmp;
    }

    private static void drawTopLeftTag(Canvas c, String tech, float size) {
        String t = tech.length() > 4 ? tech.substring(0, 4) : tech;
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(Color.WHITE);
        p.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
        p.setTextSize(t.length() >= 4 ? Math.min(size, 18f) : size);
        c.drawText(t, 2f, 23f, p);
    }

    private static void drawTopCenterText(Canvas c, String text, float size) {
        String t = text.length() > 4 ? text.substring(0, 4) : text;
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(Color.WHITE);
        p.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
        p.setTextAlign(Paint.Align.CENTER);
        p.setTextSize(t.length() >= 4 ? Math.min(size, 21f) : size);
        c.drawText(t, SIZE / 2f, 25f, p);
    }

    private static void drawBars(Canvas c, int bars, int maxBars, float left, float right, float top, float bottom) {
        int count = Math.max(3, Math.min(5, maxBars));
        float gap = 3.5f;
        float w = (right - left - gap * (count - 1)) / count;
        Paint active = new Paint(Paint.ANTI_ALIAS_FLAG);
        active.setColor(Color.WHITE);
        Paint dim = new Paint(Paint.ANTI_ALIAS_FLAG);
        dim.setColor(Color.argb(85, 255, 255, 255));
        float maxH = bottom - top;
        for (int i = 0; i < count; i++) {
            float x = left + i * (w + gap);
            float frac = 0.24f + (0.76f * i / Math.max(1, count - 1));
            float h = maxH * frac;
            RectF r = new RectF(x, bottom - h, x + w, bottom);
            c.drawRoundRect(r, 2f, 2f, i < bars ? active : dim);
        }
    }

    private static void drawDots(Canvas c, int bars, int maxBars, float left, float right, float cy) {
        int count = Math.max(3, Math.min(5, maxBars));
        float r = 5.2f;
        float span = (right - left) - 2 * r;
        float step = span / Math.max(1, count - 1);
        Paint active = new Paint(Paint.ANTI_ALIAS_FLAG);
        active.setColor(Color.WHITE);
        Paint dim = new Paint(Paint.ANTI_ALIAS_FLAG);
        dim.setColor(Color.argb(85, 255, 255, 255));
        for (int i = 0; i < count; i++) {
            float cx = left + r + i * step;
            c.drawCircle(cx, cy, r, i < bars ? active : dim);
        }
    }

    private static void drawText(Canvas c, String text) {
        String t = text.length() > 4 ? text.substring(0, 4) : text;
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(Color.WHITE);
        p.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
        p.setTextAlign(Paint.Align.CENTER);
        p.setTextSize(t.length() <= 2 ? 42f : t.length() == 3 ? 34f : 27f);
        Paint.FontMetrics fm = p.getFontMetrics();
        float y = (SIZE - fm.ascent - fm.descent) / 2f;
        c.drawText(t, SIZE / 2f, y, p);
    }

    private static void drawDisconnected(Canvas c) {
        drawBars(c, 0, 5, 10, 68, 22, 66);
        Paint x = new Paint(Paint.ANTI_ALIAS_FLAG);
        x.setColor(Color.WHITE);
        x.setStrokeWidth(5f);
        x.setStrokeCap(Paint.Cap.ROUND);
        c.drawLine(8f, 10f, 28f, 30f, x);
        c.drawLine(28f, 10f, 8f, 30f, x);
    }
}
