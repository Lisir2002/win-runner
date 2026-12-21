package com.winlator.display;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class TapGestureRulesTest {
    @Test
    public void secondTapRequiresRecentFirstTapAndNearbyPoint() {
        long first = 10_000L;
        assertTrue(TapGestureRules.isSecondTap(first + 400, first, 100f, 100f, 100, 100));
        assertFalse(TapGestureRules.isSecondTap(first + 401, first, 100f, 100f, 100, 100));
        assertFalse(TapGestureRules.isSecondTap(first + 100, 0, 100f, 100f, 100, 100));
        assertTrue(TapGestureRules.isSecondTap(first + 100, first, 147f, 100f, 100, 100));
        assertFalse(TapGestureRules.isSecondTap(first + 100, first, 148f, 100f, 100, 100));
    }

    @Test
    public void doubleClickTimingStaysInsideWineWindow() {
        assertTrue(InputTokens.DOUBLE_TAP_MILLISECONDS < InputTokens.WINE_DOUBLE_CLICK_MILLIS);
        assertTrue(InputTokens.DOUBLE_TAP_CLICK_DECISION_MILLIS < InputTokens.WINE_DOUBLE_CLICK_MILLIS);
        assertEquals(300L, TapGestureRules.secondTapClickDeadline(1_000L) - 1_000L);
    }

    @Test
    public void tapSlopMatchesTapTravelLimit() {
        assertTrue(TapGestureRules.withinTapSlop(9.99f));
        assertFalse(TapGestureRules.withinTapSlop(10f));
    }

    @Test
    public void dragEscapeOffsetLeavesWineDoubleClickRect() {
        int offset = TapGestureRules.doubleClickEscapeOffset();
        assertTrue(TapGestureRules.withinWineDoubleClickRect(0, 0));
        assertTrue(TapGestureRules.withinWineDoubleClickRect(1, 1));
        assertFalse(TapGestureRules.withinWineDoubleClickRect(2, 0));
        assertFalse(TapGestureRules.withinWineDoubleClickRect(0, -2));
        assertFalse(TapGestureRules.withinWineDoubleClickRect(offset, 0));
    }

    @Test
    public void escapeDeltaAwayFromEdgesOnBothAxes() {
        assertEquals(14, TapGestureRules.escapeDeltaX(100, 1920));
        assertEquals(-14, TapGestureRules.escapeDeltaX(1910, 1920));
        int dy = TapGestureRules.escapeDeltaY(100, 1080);
        assertTrue(dy >= 4);
        assertEquals(-dy, TapGestureRules.escapeDeltaY(1079, 1080));
        assertFalse(TapGestureRules.withinWineDoubleClickRect(14, dy));
    }
}