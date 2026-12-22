package com.example.adblocker;

import org.junit.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;

/** Import keeps the last download time only when the same lists stay switched on. */
public class ImportSourceMatchTest {
    private static final String A = "https://lists.example.org/a.txt";
    private static final String B = "https://lists.example.org/b.txt";

    @Test public void sameBuiltinsAndNoCustomMatch() {
        assertEquals(FilterSettings.enabledSources(true, true, map()),
                FilterSettings.enabledSources(true, true, map()));
    }

    @Test public void disabledCustomSourcesAndOrderDoNotMatter() {
        assertEquals(FilterSettings.enabledSources(true, false, map(A, true, B, false)),
                FilterSettings.enabledSources(true, false, map(B, false, A, true)));
        assertEquals(FilterSettings.enabledSources(true, false, map()),
                FilterSettings.enabledSources(true, false, map(B, false)));
    }

    @Test public void anyChangeInEnabledListsIsADifference() {
        assertNotEquals(FilterSettings.enabledSources(true, true, map()),
                FilterSettings.enabledSources(true, false, map()));
        assertNotEquals(FilterSettings.enabledSources(false, true, map()),
                FilterSettings.enabledSources(true, true, map()));
        assertNotEquals(FilterSettings.enabledSources(true, false, map(A, true)),
                FilterSettings.enabledSources(true, false, map(A, false)));
        assertNotEquals(FilterSettings.enabledSources(true, false, map(A, true)),
                FilterSettings.enabledSources(true, false, map(B, true)));
    }

    private static Map<String, Boolean> map(Object... pairs) {
        Map<String, Boolean> m = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) m.put((String) pairs[i], (Boolean) pairs[i + 1]);
        return m;
    }
}
