package com.atlasviewer.core;

import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.utils.Array;
import com.badlogic.gdx.utils.ObjectMap;

/**
 * In-memory representation of a libGDX texture atlas. The fields and parsing rules mirror
 * {@code com.badlogic.gdx.graphics.g2d.TextureAtlas.TextureAtlasData} so every feature of the
 * text atlas format is supported without requiring a file system (which is important for the
 * GWT file picker).
 */
public final class AtlasData {
    public final Array<Page> pages = new Array<>();
    public final Array<Region> regions = new Array<>();
    public final ObjectMap<String, String> header = new ObjectMap<>();

    public static final class Page {
        public String name;
        public String textureFile;
        public float width;
        public float height;
        public Pixmap.Format format = Pixmap.Format.RGBA8888;
        public Texture.TextureFilter minFilter = Texture.TextureFilter.Nearest;
        public Texture.TextureFilter magFilter = Texture.TextureFilter.Nearest;
        public Texture.TextureWrap uWrap = Texture.TextureWrap.ClampToEdge;
        public Texture.TextureWrap vWrap = Texture.TextureWrap.ClampToEdge;
        public boolean pma;
        public final ObjectMap<String, String> extraFields = new ObjectMap<>();
    }

    public static final class Region {
        public Page page;
        public String name;
        public int left;
        public int top;
        public int width;
        public int height;
        public float offsetX;
        public float offsetY;
        public int originalWidth;
        public int originalHeight;
        public int degrees;
        public boolean rotate;
        public int index = -1;
        public String[] extraNames;
        public int[][] extraValues;

        /**
         * Width of the rectangle occupied on the page. TexturePacker stores the unrotated
         * dimensions and marks 90 degree rotations, so swap them here.
         */
        public int packedWidth() {
            return rotate ? height : width;
        }

        public int packedHeight() {
            return rotate ? width : height;
        }

        public int[] findExtra(String name) {
            if (extraNames != null) {
                for (int i = 0; i < extraNames.length; i++) {
                    if (name.equals(extraNames[i])) return extraValues[i];
                }
            }
            return null;
        }

        public String displayName() {
            return index >= 0 ? name + " [" + index + "]" : name;
        }

        public String sizeSummary() {
            return packedWidth() + "x" + packedHeight();
        }
    }
}