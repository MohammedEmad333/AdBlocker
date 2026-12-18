package com.example.adblocker;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class TextFitTest {
    @Test public void keepsSizeWhenTheWordFits() {
        assertEquals(100f, TextFit.sizeForLongestWord(100f, 500f, 600f), 0f);
        assertEquals(100f, TextFit.sizeForLongestWord(100f, 600f, 600f), 0f);
    }

    @Test public void shrinksJustEnoughForAWordThatIsTooWide() {
        float size = TextFit.sizeForLongestWord(100f, 800f, 600f);
        assertTrue(size < 75f);
        assertTrue(size > 70f);
        // Text width scales with size, so the word now fits.
        assertTrue(800f * size / 100f <= 600f);
    }

    @Test public void ignoresUnmeasuredLayouts() {
        assertEquals(100f, TextFit.sizeForLongestWord(100f, 800f, 0f), 0f);
        assertEquals(100f, TextFit.sizeForLongestWord(100f, 0f, 600f), 0f);
    }
}
