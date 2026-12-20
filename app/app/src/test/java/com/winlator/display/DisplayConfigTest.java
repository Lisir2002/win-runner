package com.winlator.display;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.winlator.xserver.ScreenInfo;

import org.junit.Test;

public class DisplayConfigTest {
    @Test
    public void normalizeTierHandlesLegacyAndNullValues() {
        assertEquals("1920", DisplayConfig.normalizeTier(null));
        assertEquals("1920", DisplayConfig.normalizeTier(""));
        assertEquals("1920", DisplayConfig.normalizeTier("1280x720"));
        assertEquals("2560", DisplayConfig.normalizeTier("2560x1440"));
        assertEquals("native", DisplayConfig.normalizeTier("3840x2160"));
        assertEquals("1280", DisplayConfig.normalizeTier("1280"));
        assertEquals("native", DisplayConfig.normalizeTier("NATIVE"));
    }

    @Test
    public void balancedTierKeepsWorkAreaAspectAndEvenSize() {
        ScreenInfo info = DisplayConfig.deriveScreenInfo(2400, 1010, "1920");
        assertEquals(1920, info.width);
        assertEquals(808, info.height);
        assertEquals(0, info.width % 2);
        assertEquals(0, info.height % 2);
        double workRatio = 2400.0 / 1010.0;
        double virtualRatio = (double)info.width / info.height;
        assertTrue(Math.abs(workRatio - virtualRatio) < 0.01);
    }

    @Test
    public void powerSaverAndNativeTiersRespectCaps() {
        ScreenInfo saver = DisplayConfig.deriveScreenInfo(2400, 1010, "1280");
        assertEquals(1280, saver.width);
        assertEquals(538, saver.height);

        ScreenInfo nativeInfo = DisplayConfig.deriveScreenInfo(2400, 1010, "native");
        assertEquals(2400, nativeInfo.width);
        assertEquals(1010, nativeInfo.height);
    }

    @Test
    public void portraitWorkAreaKeepsOrientation() {
        ScreenInfo info = DisplayConfig.deriveScreenInfo(1010, 2400, "1280");
        assertTrue(info.width < info.height);
        assertEquals(1280, info.height);
        assertEquals(0, info.width % 2);
    }

    @Test
    public void smallWorkAreaIsNotUpscaledByTier() {
        ScreenInfo info = DisplayConfig.deriveScreenInfo(600, 300, "2560");
        assertEquals(600, info.width);
        assertEquals(300, info.height);
    }

    @Test
    public void dpiDerivationUsesDensitySteps() {
        assertEquals(96, DisplayConfig.deriveDpi(2400, 1010, 1.0f));
        assertEquals(120, DisplayConfig.deriveDpi(1920, 1080, 1.5f));
        assertEquals(144, DisplayConfig.deriveDpi(2560, 1600, 2.0f));
        assertEquals(168, DisplayConfig.deriveDpi(2400, 1010, 3.0f));
        assertEquals(168, DisplayConfig.deriveDpi(1920, 1080, 2.625f));
        assertEquals(144, DisplayConfig.deriveDpi(2880, 1280, 2.0f));
        assertEquals(100, DisplayConfig.scalePercent(96));
        assertEquals(150, DisplayConfig.scalePercent(144));
    }

    @Test
    public void dpiOverrideWinsOnlyWhenValid() {
        assertEquals(120, DisplayConfig.resolveDpi(96, "120"));
        assertEquals(96, DisplayConfig.resolveDpi(96, ""));
        assertEquals(96, DisplayConfig.resolveDpi(96, "abc"));
        assertEquals(96, DisplayConfig.resolveDpi(96, "999"));
        assertEquals(96, DisplayConfig.resolveDpi(96, null));
    }

    @Test
    public void tierIndexRoundTrip() {
        for (int i = 0; i < DisplayConfig.TIERS.length; i++) {
            assertEquals(i, DisplayConfig.indexOfTier(DisplayConfig.tierAt(i)));
        }
        assertEquals(1, DisplayConfig.indexOfTier("unknown"));
    }
}
