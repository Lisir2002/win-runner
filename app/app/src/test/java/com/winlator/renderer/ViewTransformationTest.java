package com.winlator.renderer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class ViewTransformationTest {
    @Test
    public void mapsScreenCoordinatesThroughWorkAreaOrigin() {
        ViewTransformation transformation = new ViewTransformation();
        transformation.originX = 100;
        transformation.originY = 40;
        transformation.update(1920, 808, 1920, 808);

        assertEquals(1.0f, transformation.aspect, 0.0001f);
        assertEquals(100f, transformation.toViewX(0), 0.01f);
        assertEquals(60f, transformation.toViewY(20), 0.01f);
        assertEquals(500f, transformation.toVirtualX(600), 0.01f);
        assertEquals(320f, transformation.toVirtualY(360), 0.01f);
    }

    @Test
    public void letterboxesWhenAspectMismatch() {
        ViewTransformation transformation = new ViewTransformation();
        transformation.update(1000, 1000, 2000, 1000);
        assertEquals(0.5f, transformation.aspect, 0.0001f);
        assertEquals(250, transformation.viewOffsetY);
        assertEquals(250f, transformation.toViewY(0), 0.01f);
        assertEquals(1000f, transformation.toVirtualX(500), 0.01f);
    }

    @Test
    public void shrinksViewportWithImeInsetWithoutChangingVirtualSize() {
        ViewTransformation transformation = new ViewTransformation();
        transformation.update(1920, 608, 1920, 808);
        assertEquals(608f / 808f, transformation.aspect, 0.0001f);
        // 等比缩小后水平方向居中留边，虚拟桌面尺寸不变。
        assertEquals(0, transformation.viewOffsetY);
        assertEquals(1920f, transformation.viewWidth / transformation.aspect, 2f);
        assertTrue(transformation.viewOffsetX > 0);
    }
}
