package tech.bitzero.modemstatus;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.Icon;

/**
 * Renders crisp monochrome status-bar icons (bars + tech badge, RSRP number, band label, or bars only).
 * Android tints notification small icons automatically based on alpha channel.
 */
public final class StatusIcon {
    public enum Style {
        BARS_TECH("bars_tech", "Signal bars + LTE/5G"),
        RSRP("rsrp", "RSRP number (e.g. -88)"),
        BAND("band", "Band (e.g. B66 / n77)"),
        BARS_ONLY("bars_only", "Signal bars only");

        public final String id, label;
        Style(String id, String label) { this.id = id; this.label = label; }

        public static Style fromId(String id) {
            for (Style s : values()) if (s.id.equals(id)) return s;
            return BARS_TECH;
        }
    }

    private static final int SIZE = 72; // 24dp @ xxhdpi

    public static Icon iconFor(ModemSnapshot s, Style style) {
        return Icon.createWithBitmap(bitmapFor(s, style));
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
            case BAND:
                String band = s.primaryBand != null && !s.primaryBand.isEmpty() ? s.primaryBand : s.tech;
                drawText(c, band.isEmpty() ? "--" : band);
                break;
            case BARS_ONLY:
                drawBars(c, s.bars, 6, 66, 10, 64);
                break;
            case BARS_TECH:
            default:
                if (!s.tech.isEmpty()) drawTechTag(c, s.tech);
                drawBars(c, s.bars, 10, 68, 28, 66);
                break;
        }
        return bmp;
    }

    /** Optional secondary icon showing just the band or tech label. */
    public static Icon badgeIconFor(ModemSnapshot s) {
        Bitmap bmp = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        String label = (s.primaryBand != null && !s.primaryBand.isEmpty()) ? s.primaryBand : s.tech;
        drawText(c, label.isEmpty() ? "--" : label);
        return Icon.createWithBitmap(bmp);
    }

    private static void drawTechTag(Canvas c, String tech) {
        String shortTech = tech.length() > 4 ? tech.substring(0, 4) : tech;
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(Color.WHITE);
        p.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
        p.setTextSize(shortTech.length() <= 2 ? 26f : shortTech.length() == 3 ? 22f : 18f);
        c.drawText(shortTech, 2f, 24f, p);
    }

    private static void drawBars(Canvas c, int bars, float left, float right, float top, float bottom) {
        int count = 5;
        float gap = 3.5f;
        float w = (right - left - gap * (count - 1)) / count;
        Paint active = new Paint(Paint.ANTI_ALIAS_FLAG);
        active.setColor(Color.WHITE);
        Paint dim = new Paint(Paint.ANTI_ALIAS_FLAG);
        dim.setColor(Color.argb(85, 255, 255, 255));
        float maxH = bottom - top;
        for (int i = 0; i < count; i++) {
            float x = left + i * (w + gap);
            float h = maxH * (0.24f + 0.19f * i);
            RectF r = new RectF(x, bottom - h, x + w, bottom);
            c.drawRoundRect(r, 2f, 2f, i < bars ? active : dim);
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
        drawBars(c, 0, 10, 68, 22, 66);
        Paint x = new Paint(Paint.ANTI_ALIAS_FLAG);
        x.setColor(Color.WHITE);
        x.setStrokeWidth(5f);
        x.setStrokeCap(Paint.Cap.ROUND);
        c.drawLine(8f, 10f, 28f, 30f, x);
        c.drawLine(28f, 10f, 8f, 30f, x);
    }
}
