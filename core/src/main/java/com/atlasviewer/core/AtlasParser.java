package com.atlasviewer.core;

import com.atlasviewer.core.AtlasData.Page;
import com.atlasviewer.core.AtlasData.Region;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.utils.Array;
import com.badlogic.gdx.utils.ObjectMap;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.StringReader;

/**
 * Parser for libGDX's plain-text atlas format. It intentionally follows the same rules as
 * libGDX's TextureAtlasData, including page metadata, multi-page atlases, old and new field
 * names, 90/180/270 degree rotation metadata, animation indices, whitespace offsets, and
 * unknown extra region fields such as split and pad.
 */
public final class AtlasParser {
    private AtlasParser() {
    }

    public static final class ParseException extends RuntimeException {
        public ParseException(String message) {
            super(message);
        }

        public ParseException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    public static AtlasData parse(String text) {
        if (text == null) throw new ParseException("Atlas text is empty.");
        if (text.length() > 0 && text.charAt(0) == '\uFEFF') text = text.substring(1);
        try {
            return parseInternal(text);
        } catch (ParseException ex) {
            throw ex;
        } catch (RuntimeException ex) {
            throw new ParseException(ex.getMessage() == null ? ex.toString() : ex.getMessage(), ex);
        }
    }

    private static AtlasData parseInternal(String text) {
        AtlasData data = new AtlasData();
        String[] entry = new String[6];
        BufferedReader reader = new BufferedReader(new StringReader(text));
        String line = null;
        int lineNumber = 0;
        int entryLine = 0;

        Page currentPage = null;
        Array<String> extraNames = null;
        Array<int[]> extraValues = null;

        try {
            line = reader.readLine();
            lineNumber++;
            while (line != null && line.trim().isEmpty()) {
                line = reader.readLine();
                lineNumber++;
            }

            // Header entries. libGDX silently ignores everything here; we retain the values so
            // they can be shown in the UI and future fields are not lost.
            while (line != null && !line.trim().isEmpty()) {
                int count = readEntry(entry, line);
                if (count == 0) break;
                data.header.put(entry[0], rawValue(entry, count));
                line = reader.readLine();
                lineNumber++;
            }

            while (true) {
                if (line == null) break;
                if (line.trim().isEmpty()) {
                    currentPage = null;
                    line = reader.readLine();
                    lineNumber++;
                    continue;
                }

                if (currentPage == null) {
                    currentPage = new Page();
                    currentPage.name = line.trim();
                    currentPage.textureFile = currentPage.name;
                    data.pages.add(currentPage);

                    while (true) {
                        entryLine = lineNumber + 1;
                        line = reader.readLine();
                        lineNumber++;
                        int count = readEntry(entry, line);
                        if (count == 0) break;
                        parsePageField(currentPage, entry, count, entryLine);
                    }
                } else {
                    entryLine = lineNumber;
                    Region region = new Region();
                    region.page = currentPage;
                    region.name = line.trim();
                    if (region.name.isEmpty()) {
                        throw new ParseException("line " + lineNumber + ": region name is empty");
                    }

                    while (true) {
                        line = reader.readLine();
                        lineNumber++;
                        int count = readEntry(entry, line);
                        if (count == 0) break;
                        boolean known = parseRegionField(region, entry, count, lineNumber);
                        if (!known) {
                            if (extraNames == null) {
                                extraNames = new Array<>();
                                extraValues = new Array<>();
                            }
                            extraNames.add(entry[0]);
                            int[] values = new int[count];
                            for (int i = 0; i < count; i++) {
                                try {
                                    values[i] = Integer.parseInt(entry[i + 1]);
                                } catch (NumberFormatException ex) {
                                    throw new ParseException("line " + lineNumber
                                            + ": expected an integer for extra field '" + entry[0] + "': "
                                            + entry[i + 1]);
                                }
                            }
                            extraValues.add(values);
                        }
                    }

                    if (region.originalWidth == 0 && region.originalHeight == 0) {
                        region.originalWidth = region.width;
                        region.originalHeight = region.height;
                    }
                    if (extraNames != null && extraNames.size > 0) {
                        String[] names = new String[extraNames.size];
                        int[][] values = new int[extraValues.size][];
                        for (int i = 0; i < names.length; i++) {
                            names[i] = extraNames.get(i);
                            values[i] = extraValues.get(i);
                        }
                        region.extraNames = names;
                        region.extraValues = values;
                        extraNames.clear();
                        extraValues.clear();
                    }
                    if (region.width < 0 || region.height < 0) {
                        throw new ParseException("line " + entryLine + ": region '" + region.name
                                + "' has negative size " + region.width + "x" + region.height);
                    }
                    data.regions.add(region);
                }
            }
        } catch (IOException ex) {
            throw new ParseException("Could not read atlas: " + ex.getMessage(), ex);
        } finally {
            try {
                reader.close();
            } catch (IOException ignored) {
            }
        }

        if (data.pages.size == 0) {
            throw new ParseException("No atlas pages were found. Is this a libGDX .atlas file?");
        }
        if (data.regions.size == 0) {
            throw new ParseException("The atlas contains no regions.");
        }
        for (Page page : data.pages) {
            if (page.width <= 0 || page.height <= 0) {
                throw new ParseException("Page '" + page.name + "' has an invalid size ("
                        + page.width + "x" + page.height + ").");
            }
        }
        return data;
    }

    private static void parsePageField(Page page, String[] entry, int count, int line) {
        String key = entry[0];
        try {
            switch (key) {
                case "size":
                    requireValues(key, count, 2, line);
                    page.width = Float.parseFloat(entry[1]);
                    page.height = Float.parseFloat(entry[2]);
                    break;
                case "format":
                    requireValues(key, count, 1, line);
                    page.format = Pixmap.Format.valueOf(entry[1]);
                    break;
                case "filter":
                    requireValues(key, count, 2, line);
                    page.minFilter = Texture.TextureFilter.valueOf(entry[1]);
                    page.magFilter = Texture.TextureFilter.valueOf(entry[2]);
                    break;
                case "repeat":
                    requireValues(key, count, 1, line);
                    if (entry[1].indexOf('x') != -1) page.uWrap = Texture.TextureWrap.Repeat;
                    if (entry[1].indexOf('y') != -1) page.vWrap = Texture.TextureWrap.Repeat;
                    break;
                case "pma":
                    requireValues(key, count, 1, line);
                    page.pma = "true".equalsIgnoreCase(entry[1]);
                    break;
                default:
                    page.extraFields.put(key, rawValue(entry, count));
                    break;
            }
        } catch (IllegalArgumentException ex) {
            throw new ParseException("line " + line + ": invalid page field '" + key + "' value '"
                    + rawValue(entry, count) + "'");
        }
    }

    /** @return true if the field is one defined by libGDX, false for extra name/value pairs. */
    private static boolean parseRegionField(Region region, String[] entry, int count, int line) {
        String key = entry[0];
        try {
            switch (key) {
                case "xy":
                    requireValues(key, count, 2, line);
                    region.left = Integer.parseInt(entry[1]);
                    region.top = Integer.parseInt(entry[2]);
                    return true;
                case "size":
                    requireValues(key, count, 2, line);
                    region.width = Integer.parseInt(entry[1]);
                    region.height = Integer.parseInt(entry[2]);
                    return true;
                case "bounds":
                    requireValues(key, count, 4, line);
                    region.left = Integer.parseInt(entry[1]);
                    region.top = Integer.parseInt(entry[2]);
                    region.width = Integer.parseInt(entry[3]);
                    region.height = Integer.parseInt(entry[4]);
                    return true;
                case "offset":
                    requireValues(key, count, 2, line);
                    region.offsetX = Integer.parseInt(entry[1]);
                    region.offsetY = Integer.parseInt(entry[2]);
                    return true;
                case "orig":
                    requireValues(key, count, 2, line);
                    region.originalWidth = Integer.parseInt(entry[1]);
                    region.originalHeight = Integer.parseInt(entry[2]);
                    return true;
                case "offsets":
                    requireValues(key, count, 4, line);
                    region.offsetX = Integer.parseInt(entry[1]);
                    region.offsetY = Integer.parseInt(entry[2]);
                    region.originalWidth = Integer.parseInt(entry[3]);
                    region.originalHeight = Integer.parseInt(entry[4]);
                    return true;
                case "rotate":
                    requireValues(key, count, 1, line);
                    String value = entry[1];
                    if ("true".equals(value)) {
                        region.degrees = 90;
                    } else if (!"false".equals(value)) {
                        region.degrees = Integer.parseInt(value);
                    } else {
                        region.degrees = 0;
                    }
                    region.rotate = region.degrees == 90;
                    return true;
                case "index":
                    requireValues(key, count, 1, line);
                    region.index = Integer.parseInt(entry[1]);
                    return true;
                default:
                    return false;
            }
        } catch (NumberFormatException ex) {
            throw new ParseException("line " + line + ": invalid number in region field '" + key
                    + "': " + rawValue(entry, count));
        }
    }

    private static void requireValues(String key, int count, int expected, int line) {
        if (count < expected) {
            throw new ParseException("line " + line + ": field '" + key + "' expects " + expected
                    + " value(s), found " + Math.max(0, count - 1));
        }
    }

    private static String rawValue(String[] entry, int count) {
        if (count < 1) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 1; i <= count; i++) {
            if (i > 1) sb.append(", ");
            sb.append(entry[i]);
        }
        return sb.toString();
    }

    /** Mirrors TextureAtlasData.readEntry: returns the number of values, 0 on a blank/non-entry line. */
    private static int readEntry(String[] entry, String line) {
        if (line == null) return 0;
        line = line.trim();
        if (line.isEmpty()) return 0;
        int colon = line.indexOf(':');
        if (colon == -1) return 0;
        entry[0] = line.substring(0, colon).trim();
        for (int i = 1, lastMatch = colon + 1; i <= 5; i++) {
            int comma = line.indexOf(',', lastMatch);
            if (comma == -1) {
                entry[i] = line.substring(lastMatch).trim();
                return i;
            }
            entry[i] = line.substring(lastMatch, comma).trim();
            lastMatch = comma + 1;
            if (i == 5) return 5;
        }
        return 0;
    }
}