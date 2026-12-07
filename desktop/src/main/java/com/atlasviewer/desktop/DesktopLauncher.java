package com.atlasviewer.desktop;

import com.atlasviewer.core.AtlasData;
import com.atlasviewer.core.AtlasParser;
import com.atlasviewer.core.AtlasViewerApp;
import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.backends.lwjgl3.Lwjgl3Application;
import com.badlogic.gdx.backends.lwjgl3.Lwjgl3ApplicationConfiguration;
import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.PixmapIO;
import com.badlogic.gdx.utils.Array;
import com.badlogic.gdx.utils.ObjectMap;
import com.badlogic.gdx.utils.ScreenUtils;
import com.badlogic.gdx.utils.ObjectSet;

import java.io.File;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;

/** Desktop helper used for local viewing and for generating screenshots during development. */
public final class DesktopLauncher {
    public static void main(String[] args) {
        Lwjgl3ApplicationConfiguration config = new Lwjgl3ApplicationConfiguration();
        config.setTitle("libGDX Atlas Viewer");
        config.setWindowedMode(1440, 900);
        config.setResizable(true);
        config.useVsync(true);
        config.setForegroundFPS(60);
        config.setBackBufferConfig(8, 8, 8, 8, 16, 0, 4);
        new Lwjgl3Application(new DesktopApp(args), config);
    }

    static final class DesktopApp extends AtlasViewerApp {
        private final List<String> positional = new ArrayList<>();
        private String screenshotPath;
        private int screenshotFrame = 12;
        private int frame;

        DesktopApp(String[] args) {
            String atlas = null;
            List<String> textures = new ArrayList<>();
            for (int i = 0; i < args.length; i++) {
                String arg = args[i];
                if ("--screenshot".equals(arg) && i + 1 < args.length) {
                    screenshotPath = args[++i];
                } else if ("--frames".equals(arg) && i + 1 < args.length) {
                    try {
                        screenshotFrame = Integer.parseInt(args[++i]);
                    } catch (NumberFormatException ignored) {
                    }
                } else if ("--atlas".equals(arg) && i + 1 < args.length) {
                    atlas = args[++i];
                } else if ("--textures".equals(arg) && i + 1 < args.length) {
                    String[] values = args[++i].split(File.pathSeparator);
                    for (String value : values) if (!value.isEmpty()) textures.add(value);
                } else {
                    positional.add(arg);
                }
            }
            for (String value : positional) {
                if (atlas == null && value.toLowerCase().endsWith(".atlas")) atlas = value;
                else textures.add(value);
            }
            if (atlas == null) {
                File fallback = new File("../test-fixtures/basic.atlas");
                if (!fallback.exists()) fallback = new File("test-fixtures/basic.atlas");
                if (fallback.exists()) {
                    atlas = fallback.getAbsolutePath();
                    textures.add(new File(fallback.getParentFile(), "basic.png").getAbsolutePath());
                }
            }
            this.atlasPath = atlas;
            this.texturePaths.addAll(textures);
        }

        private final String atlasPath;
        private final List<String> texturePaths = new ArrayList<>();

        @Override
        public void create() {
            super.create();
            if (atlasPath == null) {
                setExternalError("No atlas supplied. On desktop pass an .atlas path, or launch with --atlas and --textures.");
                return;
            }
            try {
                FileHandle atlasFile = Gdx.files.absolute(new File(atlasPath).getAbsolutePath());
                String text = atlasFile.readString("UTF-8");
                AtlasData parsed = AtlasParser.parse(text);

                ObjectMap<String, Pixmap> images = new ObjectMap<>();
                ObjectSet<String> used = new ObjectSet<>();
                for (String texturePath : texturePaths) {
                    FileHandle file = Gdx.files.absolute(new File(texturePath).getAbsolutePath());
                    if (!file.exists()) continue;
                    images.put(file.name(), new Pixmap(file));
                    used.add(file.name().toLowerCase());
                }
                File parent = new File(atlasPath).getAbsoluteFile().getParentFile();
                for (AtlasData.Page page : parsed.pages) {
                    String name = new File(page.textureFile.replace('\\', '/')).getName();
                    if (used.contains(name.toLowerCase())) continue;
                    File candidate = new File(parent, page.textureFile);
                    if (!candidate.exists()) candidate = new File(parent, name);
                    if (candidate.exists()) {
                        images.put(name, new Pixmap(Gdx.files.absolute(candidate.getAbsolutePath())));
                        used.add(name.toLowerCase());
                    }
                }
                submitLoad(new File(atlasPath).getName(), text, images);
            } catch (Throwable ex) {
                setExternalError("Could not load atlas: " + ex.getMessage());
            }
        }

        @Override
        public void render() {
            super.render();
            frame++;
            if (screenshotPath != null && frame == screenshotFrame) {
                try {
                    Pixmap pixmap = ScreenUtils.getFrameBufferPixmap(0, 0,
                            Gdx.graphics.getWidth(), Gdx.graphics.getHeight());
                    flipVertically(pixmap);
                    FileHandle out = Gdx.files.absolute(new File(screenshotPath).getAbsolutePath());
                    PixmapIO.writePNG(out, pixmap);
                    pixmap.dispose();
                    System.out.println("Screenshot written to " + out.file().getAbsolutePath());
                } catch (Throwable ex) {
                    ex.printStackTrace();
                }
                Gdx.app.exit();
            }
        }

        private static void flipVertically(Pixmap pixmap) {
            ByteBuffer pixels = (ByteBuffer) pixmap.getPixels();
            int width = pixmap.getWidth();
            int height = pixmap.getHeight();
            int rowBytes = width * 4;
            byte[] temp = new byte[rowBytes];
            for (int y = 0; y < height / 2; y++) {
                int top = y * rowBytes;
                int bottom = (height - 1 - y) * rowBytes;
                for (int i = 0; i < rowBytes; i++) {
                    byte value = pixels.get(top + i);
                    temp[i] = value;
                    pixels.put(top + i, pixels.get(bottom + i));
                    pixels.put(bottom + i, temp[i]);
                }
            }
        }
    }
}