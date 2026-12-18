package com.example.adblocker;

import android.view.View;
import android.widget.TextView;

import androidx.core.view.ViewCompat;

/** Small accessibility helpers; ViewCompat backports these to every supported API level. */
final class A11y {
    private A11y() {}

    /** Marks section titles so screen-reader users can jump between them. */
    static void heading(View... views) {
        for (View view : views) {
            if (view != null) ViewCompat.setAccessibilityHeading(view, true);
        }
    }

    /** Reads a container and its children as one item, e.g. "12 Blocked". */
    static void group(View container) {
        ViewCompat.setScreenReaderFocusable(container, true);
    }

    /** Announces changes to this view's text without stealing focus. */
    static void announceChanges(View view) {
        ViewCompat.setAccessibilityLiveRegion(view, ViewCompat.ACCESSIBILITY_LIVE_REGION_POLITE);
    }

    /** Hides purely visual views that repeat information already given as text. */
    static void decorative(View view) {
        view.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    /** Gives an input or drop-down the visible label above it as its accessible name. */
    static void label(TextView label, View field) {
        if (field.getId() == View.NO_ID) field.setId(View.generateViewId());
        label.setLabelFor(field.getId());
    }
}
