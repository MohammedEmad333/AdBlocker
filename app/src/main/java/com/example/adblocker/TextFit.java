package com.example.adblocker;

import android.text.Editable;
import android.text.TextPaint;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.widget.TextView;

/**
 * Keeps very large display text from breaking a word across lines ("PROTECTE / D")
 * at the biggest font sizes. Text still scales with the user's font setting; it only
 * shrinks when the longest single word would not fit the available width.
 */
final class TextFit {
    private TextFit() {}

    /** The text size that lets a word measured at {@code basePx} fit {@code availablePx}. */
    static float sizeForLongestWord(float basePx, float wordWidthAtBase, float availablePx) {
        if (basePx <= 0 || wordWidthAtBase <= 0 || availablePx <= 0
                || wordWidthAtBase <= availablePx) return basePx;
        // Small margin so rounding in the real layout never breaks the word again.
        return basePx * (availablePx / wordWidthAtBase) * 0.97f;
    }

    static void keepWordsWhole(TextView view) {
        final float basePx = view.getTextSize();
        Runnable fit = () -> {
            int available = view.getWidth() - view.getTotalPaddingLeft()
                    - view.getTotalPaddingRight();
            if (available <= 0) return;
            TextPaint paint = new TextPaint(view.getPaint());
            paint.setTextSize(basePx);
            float widest = 0;
            for (String word : view.getText().toString().split("\\s+"))
                widest = Math.max(widest, paint.measureText(word));
            float size = sizeForLongestWord(basePx, widest, available);
            if (Math.abs(view.getTextSize() - size) > 0.5f)
                view.setTextSize(TypedValue.COMPLEX_UNIT_PX, size);
        };
        view.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (r - l != or - ol) v.post(fit);
        });
        view.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void afterTextChanged(Editable s) { view.post(fit); }
        });
        view.post(fit);
    }
}
