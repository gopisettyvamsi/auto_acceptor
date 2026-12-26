package com.edvenswa.autoaccept;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.Locale;

/**
 * The earnings chip: one solid block, red / amber / green by rating, white text. One fixed style (no size, transparency or style options).
 * It shows the earning per km, the rating, the total distance, what the rider keeps after fuel, and why the ride is or is not accepted.
 */
class ChipView extends LinearLayout {
    static final String[] SYMBOLS = {"\u2715", "~", "\u2713"}; // low, average, worth it: a shape as well as a colour
    static final int MIN_WIDTH_DP = 200;

    String key = ""; // which card this chip belongs to
    float fit = 1f;  // 1 = full size; smaller when the free space on the card is tight
    private AcceptService.Card lastCard;
    private SharedPreferences lastSp;
    final ImageView logo;
    final TextView main, verdict, keep, status;
    private final Bitmap logoBmp;

    ChipView(Context ctx, Bitmap logoBmp) {
        super(ctx);
        this.logoBmp = logoBmp;
        setOrientation(HORIZONTAL);
        setGravity(Gravity.CENTER_VERTICAL);
        logo = new ImageView(ctx);
        if (logoBmp != null) logo.setImageBitmap(logoBmp);
        addView(logo);
        main = new TextView(ctx);
        main.setTextColor(Color.WHITE);
        main.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        addView(main);
        LinearLayout col = new LinearLayout(ctx);
        col.setOrientation(VERTICAL);
        verdict = new TextView(ctx);
        verdict.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        verdict.setTextColor(Color.WHITE);
        keep = new TextView(ctx);
        keep.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        keep.setTextColor(Color.WHITE);
        col.addView(verdict);
        col.addView(keep);
        status = new TextView(ctx);
        status.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        status.setTextColor(Color.WHITE);
        status.setVisibility(GONE);
        col.addView(status);
        addView(col);
    }

    private float density() { return getResources().getDisplayMetrics().density; }

    /** Natural size, in pixels. */
    int[] naturalSize() {
        fit = 1f;
        if (lastCard != null) bind(lastCard, lastSp);
        measure(View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        return new int[]{getMeasuredWidth(), getMeasuredHeight()};
    }

    /** Shrinks the text step by step until the chip fits in availW x maxH (maxH <= 0 means any height). Never below 70%. */
    void fitTo(int availW, int maxH) {
        for (float f : new float[]{1f, 0.92f, 0.85f, 0.78f, 0.7f}) {
            fit = f;
            if (lastCard != null) bind(lastCard, lastSp);
            measure(View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
            if (getMeasuredWidth() <= availW && (maxH <= 0 || getMeasuredHeight() <= maxH)) return;
        }
    }

    void bind(AcceptService.Card c, SharedPreferences sp) {
        lastCard = c; lastSp = sp;
        float d = density(), s = fit;
        boolean has = c.status != null && !c.status.isEmpty();
        status.setVisibility(has ? VISIBLE : GONE);
        if (has) {
            status.setText(c.status);
            status.setTextSize(10f * s);
            status.setMaxWidth((int) (170 * s * d)); // long text wraps to a second line instead of widening the chip over the card
        }
        setMinimumWidth((int) (MIN_WIDTH_DP * s * d));
        setPadding((int) (8 * s * d), (int) (6 * s * d), (int) (12 * s * d), (int) (6 * s * d));
        logo.setVisibility(logoBmp != null ? VISIBLE : GONE);
        logo.setLayoutParams(new LayoutParams((int) (24 * s * d), (int) (24 * s * d)));
        main.setPadding((int) (8 * s * d), 0, (int) (12 * s * d), 0);

        GradientDrawable bg = new GradientDrawable();
        bg.setColor(c.verdict < 0 ? 0xFF4B5A54 : AcceptService.CHIP_BG[c.verdict]);
        bg.setCornerRadius(14 * d);
        setBackground(bg);

        if (c.verdict < 0) {
            main.setTextSize(16 * s);
            main.setText("\u20B9" + Math.round(c.fare));
            setContentDescription("\u20B9" + Math.round(c.fare));
            verdict.setTextSize(11 * s);
            verdict.setText(I18n.t(sp, "No distance"));
            keep.setVisibility(GONE);
            return;
        }
        String vword = SYMBOLS[c.verdict] + " " + I18n.t(sp, AcceptService.CHIP_NAME[c.verdict]);
        String keepTxt = I18n.t(sp, "Keep") + " \u20B9" + Math.round(c.fare - c.fuel);
        String perKm = "\u20B9" + String.format(Locale.US, "%.1f", c.perKm) + "/km";
        setContentDescription(I18n.t(sp, AcceptService.CHIP_NAME[c.verdict]) + ", " + perKm + ", " + keepTxt);
        main.setTextSize(18 * s); main.setText(perKm);
        verdict.setTextSize(11 * s); verdict.setText(vword + "  \u00B7  " + Engine.fmtDist(c.dist));
        keep.setVisibility(VISIBLE);
        keep.setTextSize(11 * s); keep.setText(keepTxt + "  \u00B7  " + I18n.t(sp, "fuel") + " \u20B9" + Math.round(c.fuel));
    }
}
