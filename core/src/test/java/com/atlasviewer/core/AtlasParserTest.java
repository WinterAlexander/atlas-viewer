package com.atlasviewer.core;

import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class AtlasParserTest {
    private static final String BASIC = ""
            + "customHeader: hello, world\n"
            + "\n"
            + "packed.png\n"
            + "size: 2048, 1024\n"
            + "format: RGBA8888\n"
            + "filter: MipMapLinearLinear, Linear\n"
            + "repeat: xy\n"
            + "pma: true\n"
            + "scale: 2\n"
            + "normal\n"
            + "  rotate: false\n"
            + "  xy: 10, 20\n"
            + "  size: 30, 40\n"
            + "  orig: 32, 44\n"
            + "  offset: 1, 2\n"
            + "  index: -1\n"
            + "rotated_true\n"
            + "  rotate: true\n"
            + "  bounds: 100, 200, 30, 40\n"
            + "  offsets: 3, 4, 64, 128\n"
            + "  index: 0\n"
            + "rotated_degrees\n"
            + "  rotate: 180\n"
            + "  xy: 300, 400\n"
            + "  size: 50, 60\n"
            + "  orig: 50, 60\n"
            + "  offset: 0, 0\n"
            + "  index: 1\n"
            + "trimmed\n"
            + "  rotate: false\n"
            + "  xy: 500, 600\n"
            + "  size: 10, 12\n"
            + "  split: 1, 2, 3, 4\n"
            + "  pad: 5, 6, 7, 8\n"
            + "  custom: 9, 10\n"
            + "  index: -1\n";

    @Test
    public void parsesPagesAndMetadata() {
        AtlasData data = AtlasParser.parse(BASIC);
        assertEquals(1, data.pages.size);
        AtlasData.Page page = data.pages.get(0);
        assertEquals("packed.png", page.name);
        assertEquals("packed.png", page.textureFile);
        assertEquals(2048f, page.width, 0.001f);
        assertEquals(1024f, page.height, 0.001f);
        assertEquals(Pixmap.Format.RGBA8888, page.format);
        assertEquals(Texture.TextureFilter.MipMapLinearLinear, page.minFilter);
        assertEquals(Texture.TextureFilter.Linear, page.magFilter);
        assertEquals(Texture.TextureWrap.Repeat, page.uWrap);
        assertEquals(Texture.TextureWrap.Repeat, page.vWrap);
        assertTrue(page.pma);
        assertEquals("2", page.extraFields.get("scale"));
        assertEquals("hello, world", data.header.get("customHeader"));
    }

    @Test
    public void parsesAllRegionFeatures() {
        AtlasData data = AtlasParser.parse(BASIC);
        assertEquals(4, data.regions.size);

        AtlasData.Region normal = data.regions.get(0);
        assertEquals("normal", normal.name);
        assertEquals(10, normal.left);
        assertEquals(20, normal.top);
        assertEquals(30, normal.width);
        assertEquals(40, normal.height);
        assertEquals(32, normal.originalWidth);
        assertEquals(44, normal.originalHeight);
        assertEquals(1f, normal.offsetX, 0.001f);
        assertEquals(2f, normal.offsetY, 0.001f);
        assertEquals(-1, normal.index);
        assertFalse(normal.rotate);
        assertEquals(30, normal.packedWidth());
        assertEquals(40, normal.packedHeight());

        AtlasData.Region rotated = data.regions.get(1);
        assertEquals("rotated_true", rotated.name);
        assertEquals(30, rotated.width);
        assertEquals(40, rotated.height);
        assertEquals(40, rotated.packedWidth());
        assertEquals(30, rotated.packedHeight());
        assertEquals(90, rotated.degrees);
        assertTrue(rotated.rotate);
        assertEquals(64, rotated.originalWidth);
        assertEquals(128, rotated.originalHeight);
        assertEquals(3f, rotated.offsetX, 0.001f);
        assertEquals(4f, rotated.offsetY, 0.001f);
        assertEquals(0, rotated.index);

        AtlasData.Region degrees = data.regions.get(2);
        assertEquals(180, degrees.degrees);
        assertFalse(degrees.rotate);
        assertEquals("rotated_degrees [1]", degrees.displayName());

        AtlasData.Region trimmed = data.regions.get(3);
        assertEquals("trimmed", trimmed.name);
        assertNull(trimmed.findExtra("missing"));
        assertEquals(1, trimmed.findExtra("split")[0]);
        assertEquals(4, trimmed.findExtra("split")[3]);
        assertEquals(5, trimmed.findExtra("pad")[0]);
        assertEquals(8, trimmed.findExtra("pad")[3]);
        assertEquals(9, trimmed.findExtra("custom")[0]);
        assertEquals(10, trimmed.findExtra("custom")[1]);
        // libGDX defaults orig to the region size when everything is absent.
        assertEquals(10, trimmed.originalWidth);
        assertEquals(12, trimmed.originalHeight);
    }

    @Test
    public void parsesMultiPageAtlases() {
        String text = ""
                + "first.png\n"
                + "size: 128, 64\n"
                + "format: RGB888\n"
                + "filter: Linear, Nearest\n"
                + "repeat: none\n"
                + "one\n"
                + "  bounds: 0, 0, 32, 32\n"
                + "  rotate: false\n"
                + "  index: -1\n"
                + "two\n"
                + "  bounds: 32, 0, 16, 16\n"
                + "  rotate: false\n"
                + "  index: -1\n"
                + "\n"
                + "second.png\n"
                + "size: 64, 64\n"
                + "format: RGBA8888\n"
                + "filter: Nearest, Nearest\n"
                + "repeat: x\n"
                + "pma: true\n"
                + "three\n"
                + "  bounds: 1, 2, 8, 9\n"
                + "  rotate: true\n"
                + "  index: 7\n";
        AtlasData data = AtlasParser.parse(text);
        assertEquals(2, data.pages.size);
        assertEquals("first.png", data.pages.get(0).name);
        assertEquals("second.png", data.pages.get(1).name);
        assertEquals(Pixmap.Format.RGB888, data.pages.get(0).format);
        assertEquals(Texture.TextureWrap.Repeat, data.pages.get(1).uWrap);
        assertEquals(Texture.TextureWrap.ClampToEdge, data.pages.get(1).vWrap);
        assertEquals(3, data.regions.size);
        assertSame(data.pages.get(0), data.regions.get(0).page);
        assertSame(data.pages.get(0), data.regions.get(1).page);
        assertSame(data.pages.get(1), data.regions.get(2).page);
        // No leading-blank requirement for the first page, but pages must be separated.
        assertEquals("three", data.regions.get(2).name);
        assertEquals(7, data.regions.get(2).index);
    }

    @Test
    public void oldStyleRepeatValuesAndDefaults() {
        String text = ""
                + "p.png\n"
                + "size: 10, 10\n"
                + "format: Alpha\n"
                + "filter: Nearest, Linear\n"
                + "repeat: y\n"
                + "r\n"
                + "  xy: 0, 0\n"
                + "  size: 1, 1\n";
        AtlasData data = AtlasParser.parse(text);
        assertFalse(data.pages.get(0).pma);
        assertEquals(Texture.TextureWrap.ClampToEdge, data.pages.get(0).uWrap);
        assertEquals(Texture.TextureWrap.Repeat, data.pages.get(0).vWrap);
        assertEquals(1, data.regions.get(0).originalWidth);
        assertEquals(1, data.regions.get(0).originalHeight);
    }

    @Test
    public void invalidAtlasesFailWithReadableErrors() {
        assertFails("", "No atlas pages");
        assertFails("p.png\nsize: 10, 10\nfilter: Linear, Linear\n", "no regions");
        assertFails("p.png\nsize: 10, 10\nfilter: Linear, Linear\nr\n  rotate: sideways\n"
                + "  xy: 0, 0\n  size: 1, 1\n", "invalid number");
        assertFails("p.png\nsize: 10, 10\nfilter: Linear, Linear\nr\n  rotate: false\n"
                + "  xy: 0, 0\n  size: -1, 1\n", "negative size");
        assertFails("p.png\nsize: 10, 10\nformat: NOPE\nfilter: Linear, Linear\nr\n"
                + "  rotate: false\n  xy: 0, 0\n  size: 1, 1\n", "invalid page field");
        assertFails("p.png\nsize: 10, 10\nfilter: Linear\nr\n  rotate: false\n  xy: 0, 0\n"
                + "  size: 1, 1\n", "expects 2");
    }

    private static void assertFails(String text, String expectedFragment) {
        try {
            AtlasParser.parse(text);
            fail("Expected parser failure containing: " + expectedFragment);
        } catch (AtlasParser.ParseException ex) {
            assertTrue("Unexpected message: " + ex.getMessage(),
                    ex.getMessage().toLowerCase().contains(expectedFragment.toLowerCase()));
        }
    }

    @Test
    public void unknownRegionFieldWithNonIntegerValueIsRejected() {
        String text = "p.png\nsize: 10, 10\nfilter: Linear, Linear\nr\n  rotate: false\n"
                + "  xy: 0, 0\n  size: 1, 1\n  custom: nope\n";
        try {
            AtlasParser.parse(text);
            fail("Expected failure");
        } catch (AtlasParser.ParseException ex) {
            assertTrue(ex.getMessage().contains("integer"));
        }
    }

    @Test
    public void pageWithoutRegionsIsAllowedButRegionlessAtlasIsNot() {
        String text = "p.png\nsize: 10, 10\nfilter: Linear, Linear\n";
        try {
            AtlasParser.parse(text);
            fail("Expected failure");
        } catch (AtlasParser.ParseException ex) {
            assertTrue(ex.getMessage().contains("no regions"));
        }
    }

    @Test
    public void headerIsOptionalAndPagesCanHaveExtraFields() {
        String text = "someHeader: value\nother: 1, 2, 3, 4, 5\n\np.png\nsize: 20, 30\n"
                + "filter: Nearest, Nearest\nformat: RGBA4444\ncustom: yes\nr\n  rotate: false\n"
                + "  bounds: 2, 3, 4, 5\n  offsets: 1, 2, 40, 50\n";
        AtlasData data = AtlasParser.parse(text);
        assertEquals("value", data.header.get("someHeader"));
        assertEquals("1, 2, 3, 4, 5", data.header.get("other"));
        assertEquals("yes", data.pages.get(0).extraFields.get("custom"));
        assertEquals(Pixmap.Format.RGBA4444, data.pages.get(0).format);
        assertNotNull(data.regions.get(0));
        assertEquals(2, data.regions.get(0).left);
        assertEquals(5, data.regions.get(0).height);
        assertEquals(40, data.regions.get(0).originalWidth);
    }

    @Test
    public void utf8BomIsIgnored() {
        AtlasData data = AtlasParser.parse("\uFEFFp.png\nsize: 10, 10\nfilter: Linear, Linear\nr\n"
                + "  rotate: false\n  xy: 0, 0\n  size: 1, 1\n");
        assertEquals("p.png", data.pages.get(0).name);
        assertEquals("r", data.regions.get(0).name);
    }
}