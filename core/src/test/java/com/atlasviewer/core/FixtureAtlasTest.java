package com.atlasviewer.core;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class FixtureAtlasTest {
    private static String read(String name) throws IOException {
        File file = new File("../test-fixtures/" + name);
        if (!file.exists()) file = new File("test-fixtures/" + name);
        return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
    }

    @Test
    public void basicFixtureParses() throws IOException {
        AtlasData data = AtlasParser.parse(read("basic.atlas"));
        assertEquals(1, data.pages.size);
        assertEquals(20, data.regions.size);
        assertEquals("basic.png", data.pages.get(0).textureFile);
        assertEquals(512, (int) data.pages.get(0).width);
        AtlasData.Region rotated = null;
        for (AtlasData.Region region : data.regions) {
            if ("rotated_true".equals(region.name)) rotated = region;
        }
        assertTrue(rotated != null);
        assertEquals(80, rotated.width);
        assertEquals(40, rotated.height);
        assertTrue(rotated.rotate);
        assertEquals(40, rotated.packedWidth());
        assertEquals(80, rotated.packedHeight());
    }

    @Test
    public void multipageFixtureParses() throws IOException {
        AtlasData data = AtlasParser.parse(read("multipage.atlas"));
        assertEquals(2, data.pages.size);
        assertEquals(8, data.regions.size);
        assertEquals("textures/particles.png", data.pages.get(0).textureFile);
        assertEquals("textures/embers.png", data.pages.get(1).textureFile);
        assertEquals(5, countFor(data, 0));
        assertEquals(3, countFor(data, 1));
    }

    @Test
    public void premultipliedAlphaFlagParses() throws IOException {
        assertTrue(AtlasParser.parse(read("pma.atlas")).pages.get(0).pma);
        assertFalse(AtlasParser.parse(read("straight.atlas")).pages.get(0).pma);
    }

    private static int countFor(AtlasData data, int pageIndex) {
        int count = 0;
        for (AtlasData.Region region : data.regions) {
            if (region.page == data.pages.get(pageIndex)) count++;
        }
        return count;
    }
}