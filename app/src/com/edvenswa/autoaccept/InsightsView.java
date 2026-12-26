package com.edvenswa.autoaccept;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.MotionEvent;
import android.view.View;

/**
 * A small chart drawn with Canvas: bars (one per label) or a line. No library. Values that are NaN are "no data" and draw nothing.
 * Tap a bar or point to read its value (the label and value also go into the content description for TalkBack).
 * Everything allocated happens in setBars/setLine/onTouchEvent, never in onDraw.
 */
public final class InsightsView extends View {
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), line = new Paint(Paint.ANTI_ALIAS_FLAG), text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final int barColor, negColor, axisColor, textColor, selColor;
    private final float dp;
    private float[] vals = new float[0];
    private String[] labels = new String[0], shown = new String[0];
    private String title = "", note = "", picked = "";
    private boolean asLine;
    private int sel = -1;
    public static boolean animate = true; // set from the system "Remove animations" setting
    private float min, max, grow = 1f;

    /** Colours come from the app theme: bars, negative bars, axis line, text and the selected bar. */
    public InsightsView(Context c, int barColor, int negColor, int axisColor, int textColor, int selColor) {
        super(c);
        this.barColor = barColor; this.negColor = negColor; this.axisColor = axisColor; this.textColor = textColor; this.selColor = selColor;
        dp = c.getResources().getDisplayMetrics().density;
        line.setStrokeWidth(2 * dp); line.setStyle(Paint.Style.STROKE);
        text.setTextSize(11 * dp); text.setColor(textColor);
        setMinimumHeight(Math.round(48 * dp));
        setClickable(true);
    }

    /** labels and values must be the same length; shownValues are the texts to read out, e.g. "₹120". Pass the chart title for accessibility. */
    public void setBars(String title, String[] labels, float[] values, String[] shownValues, String emptyNote) { set(title, labels, values, shownValues, emptyNote, false); }

    public void setLine(String title, String[] labels, float[] values, String[] shownValues, String emptyNote) { set(title, labels, values, shownValues, emptyNote, true); }

    private void set(String t, String[] l, float[] v, String[] s, String empty, boolean isLine) {
        title = t == null ? "" : t; labels = l; vals = v; shown = s; note = empty == null ? "" : empty; asLine = isLine; sel = -1; picked = "";
        min = 0; max = 0; boolean any = false;
        for (float x : v) if (!Float.isNaN(x)) { any = true; if (x < min) min = x; if (x > max) max = x; }
        if (max == min) max = min + 1;
        if (!any) vals = new float[0];
        describe();
        requestLayout(); invalidate();
        if (!asLine && animate && vals.length > 0) { // bars grow from zero
            grow = 0f;
            android.animation.ValueAnimator a = android.animation.ValueAnimator.ofFloat(0f, 1f);
            a.setDuration(260); a.setInterpolator(new android.view.animation.DecelerateInterpolator(1.6f));
            a.addUpdateListener(x -> { grow = (Float) x.getAnimatedValue(); invalidate(); });
            a.start();
        } else grow = 1f;
    }

    private void describe() {
        StringBuilder b = new StringBuilder(title);
        if (vals.length == 0) b.append(". ").append(note);
        else for (int i = 0; i < vals.length; i++) if (!Float.isNaN(vals[i])) b.append(i == 0 ? ": " : ", ").append(labels[i]).append(' ').append(shown[i]);
        setContentDescription(b.toString());
    }

    @Override protected void onMeasure(int w, int h) {
        int want = Math.round(160 * dp);
        setMeasuredDimension(resolveSize(Math.round(48 * dp), w), resolveSize(Math.max(want, getSuggestedMinimumHeight()), h));
    }

    @Override protected void onDraw(Canvas c) {
        int w = getWidth(), h = getHeight(), n = vals.length;
        float top = 16 * dp, bottom = h - 18 * dp, left = 4 * dp, right = w - 4 * dp;
        text.setColor(textColor); text.setTextAlign(Paint.Align.LEFT);
        if (n == 0) { c.drawText(note, left, h / 2f, text); return; }
        float zero = bottom - (0 - min) / (max - min) * (bottom - top);
        line.setColor(axisColor); c.drawLine(left, zero, right, zero, line);
        float slot = (right - left) / n;
        float prevX = 0, prevY = 0; boolean havePrev = false;
        text.setTextAlign(Paint.Align.CENTER);
        int step = Math.max(1, Math.round(n / Math.max(1f, (right - left) / (28 * dp))));
        for (int i = 0; i < n; i++) {
            float cx = left + slot * (i + 0.5f);
            if (i % step == 0) { text.setColor(textColor); c.drawText(labels[i], cx, h - 4 * dp, text); }
            if (Float.isNaN(vals[i])) { havePrev = false; continue; }
            float y = bottom - (vals[i] - min) / (max - min) * (bottom - top);
            if (asLine) {
                line.setColor(i == sel ? selColor : barColor);
                if (havePrev) c.drawLine(prevX, prevY, cx, y, line);
                fill.setColor(i == sel ? selColor : barColor); c.drawCircle(cx, y, (i == sel ? 4 : 2.5f) * dp, fill);
                prevX = cx; prevY = y; havePrev = true;
            } else {
                fill.setColor(i == sel ? selColor : vals[i] < 0 ? negColor : barColor);
                float half = Math.max(1, slot * 0.35f);
                float yy = zero + (y - zero) * grow, rad = Math.min(4 * dp, half);
                c.drawRoundRect(cx - half, Math.min(yy, zero), cx + half, Math.max(yy, zero), rad, rad, fill);
            }
        }
        if (sel >= 0) { text.setTextAlign(Paint.Align.LEFT); text.setColor(textColor); c.drawText(picked, left, 11 * dp, text); }
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        int n = vals.length;
        if (n == 0) return super.onTouchEvent(e);
        if (e.getAction() == MotionEvent.ACTION_DOWN || e.getAction() == MotionEvent.ACTION_MOVE) {
            int i = (int) ((e.getX() - 4 * dp) / ((getWidth() - 8 * dp) / n));
            i = Math.max(0, Math.min(n - 1, i));
            if (i != sel) { sel = i; picked = Float.isNaN(vals[i]) ? labels[i] + ": no data" : labels[i] + ": " + shown[i]; invalidate(); announceForAccessibility(picked); }
            return true;
        }
        if (e.getAction() == MotionEvent.ACTION_UP) performClick();
        return true;
    }

    @Override public boolean performClick() { return super.performClick(); }
}
