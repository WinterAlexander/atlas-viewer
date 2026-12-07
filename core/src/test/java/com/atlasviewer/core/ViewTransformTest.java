package com.atlasviewer.core;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class ViewTransformTest {
    @Test
    public void fitsPageInsideInsetViewportAndCentersIt() {
        ViewTransform view = new ViewTransform();
        view.setViewport(1000, 800);
        view.setPage(2048, 1024);
        view.fit(60, 30, 20);

        assertEquals(960f / 2048f, view.scale, 0.0001f);
        assertEquals((1000 - 2048 * view.scale) / 2f, view.offsetX, 0.0001f);
        assertEquals(60 + (710 - 1024 * view.scale) / 2f, view.offsetY, 0.0001f);
        assertTrue(view.pageContainsScreen(500, 400));
        assertFalse(view.pageContainsScreen(1, 1));
    }

    @Test
    public void fitUsesHeightWhenThePageIsWide() {
        ViewTransform view = new ViewTransform();
        view.setViewport(1200, 700);
        view.setPage(512, 2048);
        view.fit(50, 40, 20);

        float expected = Math.min((1200 - 40) / 512f, (700 - 90) / 2048f);
        assertEquals(expected, view.scale, 0.0001f);
        assertTrue(view.offsetY >= 50);
        assertTrue(view.offsetY + 2048 * view.scale <= 700 - 40 + 0.001f);
    }

    @Test
    public void zoomKeepsAtlasPointUnderCursor() {
        ViewTransform view = new ViewTransform();
        view.setViewport(800, 600);
        view.setPage(800, 600);
        view.actualSize(0, 0);
        float beforeX = view.atlasX(333);
        float beforeY = view.atlasY(222);

        view.zoomAt(2f, 333, 222);

        assertEquals(beforeX, view.atlasX(333), 0.0001f);
        assertEquals(beforeY, view.atlasY(222), 0.0001f);
        assertEquals(2f, view.scale, 0.0001f);
    }

    @Test
    public void panAndCoordinateRoundTrip() {
        ViewTransform view = new ViewTransform();
        view.setViewport(640, 480);
        view.setPage(100, 100);
        view.actualSize(0, 0);
        float baseX = view.offsetX;
        float baseY = view.offsetY;
        view.pan(17, -9);

        assertEquals(baseX + 17, view.screenX(0), 0.0001f);
        assertEquals(baseX + 17, view.screenX(view.atlasX(baseX + 17)), 0.0001f);
        assertEquals(baseY - 9, view.screenY(0), 0.0001f);
        assertEquals(baseY - 9, view.screenY(view.atlasY(baseY - 9)), 0.0001f);
    }

    @Test
    public void zoomIsClamped() {
        ViewTransform view = new ViewTransform();
        view.setViewport(200, 200);
        view.setPage(200, 200);
        view.fit(0, 0, 0);
        for (int i = 0; i < 1000; i++) view.zoomAt(2f, 100, 100);
        assertEquals(ViewTransform.MAX_SCALE, view.scale, 0.0001f);
        for (int i = 0; i < 1000; i++) view.zoomAt(0.5f, 100, 100);
        assertEquals(ViewTransform.MIN_SCALE, view.scale, 0.0001f);
    }
}