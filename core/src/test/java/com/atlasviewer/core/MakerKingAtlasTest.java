package com.atlasviewer.core;

import org.junit.Assume;
import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.Assert.assertTrue;

/**
 * Optional integration check that parses every real .atlas file in a MakerKing checkout.
 * The test is skipped when the assets are not available.
 */
public class MakerKingAtlasTest {
    @Test
    public void parsesEveryAtlasInMakerKing() throws Exception {
        String configured = System.getProperty("makerking.assets");
        File root = configured != null
                ? new File(configured)
                : new File(System.getProperty("user.home"),
                        "git/MakerKing/client/assets");
        Assume.assumeTrue("MakerKing assets not found at " + root, root.isDirectory());

        List<Path> atlasFiles = new ArrayList<>();
        try (Stream<Path> paths = Files.walk(root.toPath())) {
            paths.filter(Files::isRegularFile)
                    .filter(path -> path.getFileName().toString().toLowerCase().endsWith(".atlas"))
                    .forEach(atlasFiles::add);
        }
        Assume.assumeFalse("No .atlas files in " + root, atlasFiles.isEmpty());

        int regions = 0;
        for (Path path : atlasFiles) {
            String text = new String(Files.readAllBytes(path), StandardCharsets.UTF_8);
            try {
                AtlasData data = AtlasParser.parse(text);
                regions += data.regions.size;
                assertTrue("No pages in " + path, data.pages.size > 0);
                assertTrue("No regions in " + path, data.regions.size > 0);
            } catch (RuntimeException ex) {
                throw new AssertionError("Could not parse " + path + ": " + ex.getMessage(), ex);
            }
        }
        assertTrue("Expected a substantial MakerKing asset set", atlasFiles.size() > 100);
        System.out.println("Parsed " + atlasFiles.size() + " MakerKing atlases, "
                + regions + " regions total.");
    }
}