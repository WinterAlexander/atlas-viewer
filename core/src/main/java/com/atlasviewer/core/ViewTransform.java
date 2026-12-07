package com.atlasviewer.core;

import com.badlogic.gdx.math.MathUtils;

/**
 * Maps atlas pixel coordinates (origin top-left, y down) to viewport pixels (origin top-left,
 * y down). Keeping this logic separate from rendering makes it straightforward to test.
 */
public final class ViewTransform {
    public static final float MIN_SCALE = 0.02f;
    public static final float MAX_SCALE = 32f;

    public float viewportWidth = 1;
    public float viewportHeight = 1;
    public float pageWidth = 1;
    public float pageHeight = 1;
    public float scale = 1;
    public float offsetX;
    public float offsetY;

    public void setViewport(float width, float height) {
        this.viewportWidth = Math.max(1, width);
        this.viewportHeight = Math.max(1, height);
    }

    public void setPage(float width, float height) {
        this.pageWidth = Math.max(1, width);
        this.pageHeight = Math.max(1, height);
    }

    public void fit(float topInset, float bottomInset, float sideMargin) {
        float availableWidth = Math.max(32, viewportWidth - sideMargin * 2);
        float availableHeight = Math.max(32, viewportHeight - topInset - bottomInset);
        scale = Math.min(availableWidth / pageWidth, availableHeight / pageHeight);
        scale = MathUtils.clamp(scale, MIN_SCALE, 8f);
        offsetX = (viewportWidth - pageWidth * scale) * 0.5f;
        offsetY = topInset + (availableHeight - pageHeight * scale) * 0.5f;
    }

    public void actualSize(float topInset, float bottomInset) {
        scale = 1f;
        offsetX = (viewportWidth - pageWidth) * 0.5f;
        offsetY = topInset + (viewportHeight - topInset - bottomInset - pageHeight) * 0.5f;
    }

    public void centerAt(float newScale, float topInset, float bottomInset, float sideMargin) {
        scale = MathUtils.clamp(newScale, MIN_SCALE, MAX_SCALE);
        float availableWidth = Math.max(32, viewportWidth - sideMargin * 2);
        float availableHeight = Math.max(32, viewportHeight - topInset - bottomInset);
        offsetX = (viewportWidth - pageWidth * scale) * 0.5f;
        offsetY = topInset + (availableHeight - pageHeight * scale) * 0.5f;
    }

    /** Zooms while keeping the atlas point under the given screen position fixed. */
    public void zoomAt(float factor, float screenX, float screenY) {
        float atlasX = (screenX - offsetX) / scale;
        float atlasY = (screenY - offsetY) / scale;
        float newScale = MathUtils.clamp(scale * factor, MIN_SCALE, MAX_SCALE);
        if (newScale == scale) return;
        scale = newScale;
        offsetX = screenX - atlasX * scale;
        offsetY = screenY - atlasY * scale;
    }

    public void pan(float dx, float dy) {
        offsetX += dx;
        offsetY += dy;
    }

    public float screenX(float atlasX) {
        return offsetX + atlasX * scale;
    }

    public float screenY(float atlasY) {
        return offsetY + atlasY * scale;
    }

    public float atlasX(float screenX) {
        return (screenX - offsetX) / scale;
    }

    public float atlasY(float screenY) {
        return (screenY - offsetY) / scale;
    }

    public boolean pageContainsScreen(float screenX, float screenY) {
        return screenX >= offsetX && screenY >= offsetY
                && screenX <= offsetX + pageWidth * scale
                && screenY <= offsetY + pageHeight * scale;
    }

    public boolean intersectsViewport(float x, float y, float width, float height,
                                      float topInset, float bottomInset) {
        return x + width >= 0 && y + height >= topInset
                && x <= viewportWidth && y <= viewportHeight - bottomInset;
    }
}