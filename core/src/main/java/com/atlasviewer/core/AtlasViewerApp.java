package com.atlasviewer.core;

import com.badlogic.gdx.ApplicationListener;
import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Input;
import com.badlogic.gdx.InputAdapter;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.OrthographicCamera;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.g2d.BitmapFont;
import com.badlogic.gdx.graphics.g2d.GlyphLayout;
import com.badlogic.gdx.graphics.g2d.SpriteBatch;
import com.badlogic.gdx.graphics.g2d.TextureRegion;
import com.badlogic.gdx.graphics.glutils.ShapeRenderer;
import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.utils.Array;
import com.badlogic.gdx.utils.ObjectMap;

/**
 * The shared libGDX application. It has no platform-specific dependencies: the web and desktop
 * launchers both feed it atlas text plus decoded page {@link Pixmap}s.
 */
public class AtlasViewerApp implements ApplicationListener {
    private static final float MIN_LABEL_SCALE = 0.32f;
    private static final float MAX_LABEL_SCALE = 1.05f;
    private static final float SIDE_MARGIN = 28f;
    private static final Color BACKGROUND = new Color(0.055f, 0.067f, 0.086f, 1f);

    public static final class UiState {
        public int revision;
        public int errorRevision;
        public String sourceName = "";
        public String[] pageNames = new String[0];
        public boolean[] pageMissing = new boolean[0];
        public int[] pageRegionCounts = new int[0];
        public int currentPage = -1;
        public int pageCount;
        public int totalRegions;
        public String pageInfo = "";
        public String hoverInfo = "";
        public String errorMessage = "";
        public boolean loading;
        public float zoomPercent = 100f;
        public boolean sizeMismatch;
        public boolean hasModel;
    }

    private static final class LoadedRegion {
        final AtlasData.Region data;
        final int ordinal;
        final Color color = new Color();

        LoadedRegion(AtlasData.Region data, int ordinal, int pageIndex) {
            this.data = data;
            this.ordinal = ordinal;
            int hash = 17;
            String name = data.name;
            for (int i = 0; i < name.length(); i++) hash = hash * 31 + name.charAt(i);
            hash = hash * 31 + data.index * 71 + pageIndex * 131;
            float hue = (float) (((hash % 360) + 360) % 360);
            color.fromHsv(hue, 0.58f, 1f);
        }
    }

    private static final class LoadedPage {
        AtlasData.Page data;
        Texture texture;
        final Array<LoadedRegion> regions = new Array<>();
        String textureNote;
        boolean sizeMismatch;
        int textureWidth;
        int textureHeight;

        boolean isMissing() {
            return texture == null;
        }

        float displayWidth() {
            return texture != null && textureWidth > 0 ? textureWidth : data.width;
        }

        float displayHeight() {
            return texture != null && textureHeight > 0 ? textureHeight : data.height;
        }
    }

    private static final class PendingLoad {
        final String sourceName;
        final String atlasText;
        final ObjectMap<String, Pixmap> images;

        PendingLoad(String sourceName, String atlasText, ObjectMap<String, Pixmap> images) {
            this.sourceName = sourceName;
            this.atlasText = atlasText;
            this.images = images;
        }
    }

    private final ViewTransform view = new ViewTransform();
    private final Array<LoadedPage> pages = new Array<>();
    private final GlyphLayout glyphLayout = new GlyphLayout();
    private final Color color = new Color();
    private final InputAdapter input = new ViewerInput();

    private SpriteBatch batch;
    private ShapeRenderer shapes;
    private BitmapFont font;
    private OrthographicCamera camera;
    private Texture checkerTexture;
    private final TextureRegion checkerRegion = new TextureRegion();

    private AtlasData atlas;
    private String sourceName = "";
    private int currentPage = -1;
    private int revision;
    private int errorRevision;
    private String errorMessage = "";
    private String warningSummary = "";
    private final Array<String> warningList = new Array<>();
    private String pageInfo = "";
    private String hoverInfo = "";
    private boolean dirty = true;
    private float insetTop = 58f;
    private float insetBottom = 32f;

    private PendingLoad pendingLoad;
    private LoadedRegion hovered;
    private LoadedRegion selected;
    private int hoveredPage = -1;

    private boolean initialized;
    private boolean renderFailed;
    private long renderedFrames;

    private boolean dragging;
    private boolean dragMoved;
    private float lastDragX;
    private float lastDragY;
    private float pressX;
    private float pressY;

    @Override
    public void create() {
        batch = new SpriteBatch();
        shapes = new ShapeRenderer();
        camera = new OrthographicCamera();
        font = new BitmapFont(Gdx.files.internal("fonts/ui.fnt"), false);
        font.setUseIntegerPositions(false);
        font.getRegion().getTexture().setFilter(Texture.TextureFilter.Linear, Texture.TextureFilter.Linear);
        font.setColor(Color.WHITE);

        try {
            Pixmap pixmap = new Pixmap(64, 64, Pixmap.Format.RGBA8888);
            pixmap.setColor(0.105f, 0.122f, 0.149f, 1f);
            pixmap.fill();
            pixmap.setColor(0.135f, 0.157f, 0.19f, 1f);
            pixmap.fillRectangle(0, 0, 32, 32);
            pixmap.fillRectangle(32, 32, 32, 32);
            checkerTexture = new Texture(pixmap);
            checkerTexture.setFilter(Texture.TextureFilter.Nearest, Texture.TextureFilter.Nearest);
            checkerTexture.setWrap(Texture.TextureWrap.Repeat, Texture.TextureWrap.Repeat);
            pixmap.dispose();
            checkerRegion.setTexture(checkerTexture);
            checkerRegion.setRegion(0, 0, 1, 1);
        } catch (Throwable ignored) {
            checkerTexture = null;
        }

        Gdx.input.setInputProcessor(input);
        resize(Gdx.graphics.getWidth(), Gdx.graphics.getHeight());
        initialized = true;
    }

    /** True after create() has completed successfully. */
    public boolean isInitialized() {
        return initialized;
    }

    /** Number of render() calls. The web shell uses this to detect a canvas that never starts. */
    public long getRenderedFrames() {
        return renderedFrames;
    }

    public void setViewInsets(float top, float bottom) {
        top = Math.max(0, top);
        bottom = Math.max(0, bottom);
        if (Math.abs(top - insetTop) < 0.5f && Math.abs(bottom - insetBottom) < 0.5f) return;
        insetTop = top;
        insetBottom = bottom;
        if (pages.size > 0) fitView();
        dirty = true;
    }

    public void submitLoad(String sourceName, String atlasText, ObjectMap<String, Pixmap> images) {
        if (pendingLoad != null) disposePixmaps(pendingLoad.images);
        pendingLoad = new PendingLoad(sourceName, atlasText, images);
        dirty = true;
    }

    public void setExternalError(String message) {
        errorMessage = message == null ? "Unknown error." : message;
        errorRevision++;
        dirty = true;
    }

    public void setPage(int index) {
        if (index < 0 || index >= pages.size || index == currentPage) return;
        currentPage = index;
        hovered = null;
        selected = null;
        hoveredPage = -1;
        updatePageInfo();
        fitView();
    }

    public void fitView() {
        if (pages.size == 0) return;
        LoadedPage page = pages.get(currentPage);
        view.setViewport(Gdx.graphics.getWidth(), Gdx.graphics.getHeight());
        view.setPage(page.displayWidth(), page.displayHeight());
        view.fit(insetTop, insetBottom, SIDE_MARGIN);
        dirty = true;
    }

    public void actualSizeView() {
        if (pages.size == 0) return;
        LoadedPage page = pages.get(currentPage);
        view.setViewport(Gdx.graphics.getWidth(), Gdx.graphics.getHeight());
        view.setPage(page.displayWidth(), page.displayHeight());
        view.actualSize(insetTop, insetBottom);
        dirty = true;
    }

    public void zoomBy(float factor) {
        if (pages.size == 0) return;
        view.zoomAt(factor, view.viewportWidth * 0.5f, (insetTop + view.viewportHeight - insetBottom) * 0.5f);
        dirty = true;
    }

    public void clearSelection() {
        selected = null;
        dirty = true;
    }

    @Override
    public void resize(int width, int height) {
        if (camera == null) return;
        camera.setToOrtho(false, Math.max(1, width), Math.max(1, height));
        camera.update();
        view.setViewport(width, height);
        if (pages.size > 0 && currentPage >= 0 && currentPage < pages.size) {
            LoadedPage page = pages.get(currentPage);
            view.setPage(page.displayWidth(), page.displayHeight());
            view.fit(insetTop, insetBottom, SIDE_MARGIN);
        }
        dirty = true;
    }

    @Override
    public void render() {
        renderedFrames++;
        if (renderFailed) return;
        try {
            renderFrame();
        } catch (Throwable t) {
            renderFailed = true;
            if (pendingLoad != null) {
                disposePixmaps(pendingLoad.images);
                pendingLoad = null;
            }
            errorMessage = "Rendering failed: " + safeMessage(t)
                    + " Check the browser console and make sure WebGL is enabled.";
            errorRevision++;
            dirty = false;
        }
    }

    private void renderFrame() {
        applyPendingLoad();

        int width = Gdx.graphics.getWidth();
        int height = Gdx.graphics.getHeight();
        if (view.viewportWidth != width || view.viewportHeight != height) {
            resize(width, height);
        }

        Gdx.gl.glViewport(0, 0, width, height);
        Gdx.gl.glClearColor(BACKGROUND.r, BACKGROUND.g, BACKGROUND.b, 1f);
        Gdx.gl.glClear(GL20.GL_COLOR_BUFFER_BIT);

        if (pages.size == 0 || currentPage < 0 || currentPage >= pages.size) return;

        camera.update();
        batch.setProjectionMatrix(camera.combined);
        shapes.setProjectionMatrix(camera.combined);

        LoadedPage page = pages.get(currentPage);
        view.setPage(page.displayWidth(), page.displayHeight());

        float pageX = view.offsetX;
        float pageYTop = view.offsetY;
        float pageW = page.displayWidth() * view.scale;
        float pageH = page.displayHeight() * view.scale;
        float pageYUp = height - pageYTop - pageH;

        // Shadow behind the page.
        enableBlending();
        shapes.begin(ShapeRenderer.ShapeType.Filled);
        shapes.setColor(0f, 0f, 0f, 0.45f);
        shapes.rect(pageX - 7, pageYUp - 7, pageW + 14, pageH + 14);
        shapes.end();

        batch.begin();
        if (checkerTexture != null) {
            float tilesX = Math.max(4f, page.displayWidth() / 64f);
            float tilesY = Math.max(4f, page.displayHeight() / 64f);
            checkerRegion.setRegion(0, 0, tilesX, tilesY);
            batch.draw(checkerRegion, pageX, pageYUp, pageW, pageH);
        }
        if (page.texture != null) {
            if (page.data.pma) {
                batch.setBlendFunction(GL20.GL_ONE, GL20.GL_ONE_MINUS_SRC_ALPHA);
                batch.draw(page.texture, pageX, pageYUp, pageW, pageH);
                batch.setBlendFunction(GL20.GL_SRC_ALPHA, GL20.GL_ONE_MINUS_SRC_ALPHA);
            } else {
                batch.draw(page.texture, pageX, pageYUp, pageW, pageH);
            }
        }
        batch.end();

        // Region fills.
        enableBlending();
        shapes.begin(ShapeRenderer.ShapeType.Filled);
        for (int i = 0; i < page.regions.size; i++) {
            LoadedRegion region = page.regions.get(i);
            float x = view.screenX(region.data.left);
            float y = view.screenY(region.data.top);
            float w = region.data.packedWidth() * view.scale;
            float h = region.data.packedHeight() * view.scale;
            if (!view.intersectsViewport(x, y, w, h, insetTop, insetBottom)) continue;
            boolean active = region == hovered || region == selected;
            color.set(region.color);
            shapes.setColor(color.r, color.g, color.b, active ? 0.34f : 0.16f);
            shapes.rect(x, height - y - h, w, h);
        }
        shapes.end();

        // Region borders.
        enableBlending();
        shapes.begin(ShapeRenderer.ShapeType.Filled);
        for (int i = 0; i < page.regions.size; i++) {
            LoadedRegion region = page.regions.get(i);
            float x = view.screenX(region.data.left);
            float y = view.screenY(region.data.top);
            float w = region.data.packedWidth() * view.scale;
            float h = region.data.packedHeight() * view.scale;
            if (!view.intersectsViewport(x, y, w, h, insetTop, insetBottom)) continue;
            boolean active = region == hovered || region == selected;
            color.set(region.color);
            float thickness = active ? 2.2f : 1f;
            shapes.setColor(color.r, color.g, color.b, active ? 1f : 0.82f);
            fillOutline(x, y, w, h, thickness);
        }
        // Page border.
        shapes.setColor(0.72f, 0.8f, 0.92f, 0.55f);
        fillOutline(pageX, pageYTop, pageW, pageH, 1f);
        shapes.end();

        if (page.texture == null) {
            drawMissingTextureNotice(page, pageX, pageYTop, pageW, pageH);
        }

        drawLabels(page, width, height);
    }

    private void drawMissingTextureNotice(LoadedPage page, float x, float y, float w, float h) {
        batch.begin();
        font.getData().setScale(1f);
        font.setColor(1f, 0.55f, 0.45f, 0.95f);
        String message = "Missing page texture: " + page.data.textureFile;
        glyphLayout.setText(font, message);
        float tx = Math.max(8, x + (w - glyphLayout.width) * 0.5f);
        float ty = Math.min(Gdx.graphics.getHeight() - insetBottom - 8,
                Math.max(insetTop + glyphLayout.height + 8, y + h * 0.5f));
        font.draw(batch, message, tx, Gdx.graphics.getHeight() - ty);
        batch.end();
        font.getData().setScale(1f);
    }

    private void drawLabels(LoadedPage page, int width, int height) {
        batch.begin();
        for (int i = 0; i < page.regions.size; i++) {
            LoadedRegion region = page.regions.get(i);
            if (region == hovered || region == selected) continue;
            drawRegionLabel(region, width, height, false);
        }
        if (hovered != null && hoveredPage == currentPage) {
            drawRegionLabel(hovered, width, height, true);
        }
        if (selected != null && selected != hovered) {
            drawRegionLabel(selected, width, height, true);
        }
        batch.end();
        font.getData().setScale(1f);
    }

    private void drawRegionLabel(LoadedRegion region, int width, int height, boolean active) {
        float x = view.screenX(region.data.left);
        float y = view.screenY(region.data.top);
        float w = region.data.packedWidth() * view.scale;
        float h = region.data.packedHeight() * view.scale;
        if (!view.intersectsViewport(x, y, w, h, insetTop, insetBottom)) return;

        String label = region.data.displayName();
        if (label.length() == 0) return;

        font.getData().setScale(1f);
        glyphLayout.setText(font, label);
        float baseTextWidth = Math.max(1f, glyphLayout.width);
        float baseLineHeight = Math.max(1f, font.getLineHeight());
        float availableW = Math.max(1f, w - 6f);
        float availableH = Math.max(1f, h - 4f);
        float labelScale = Math.min(availableW / baseTextWidth, availableH / baseLineHeight);
        labelScale = MathUtils.clamp(labelScale, MIN_LABEL_SCALE, MAX_LABEL_SCALE);

        float textHeight = baseLineHeight * labelScale;
        float lx = x + 3f;
        float ly = y + 2f;

        if (ly + textHeight < insetTop || ly > height - insetBottom) return;

        font.getData().setScale(labelScale);
        if (active) {
            font.setColor(1f, 0.95f, 0.55f, 1f);
        } else {
            font.setColor(1f, 1f, 1f, 0.93f);
        }
        font.draw(batch, label, lx, height - ly);
    }

    private void fillOutline(float x, float y, float width, float height, float thickness) {
        float t = Math.max(1f, thickness);
        float yUp = Gdx.graphics.getHeight() - y - height;
        float w = Math.max(t, width);
        float h = Math.max(t, height);
        shapes.rect(x, yUp, w, t);
        shapes.rect(x, yUp + h - t, w, t);
        shapes.rect(x, yUp, t, h);
        shapes.rect(x + w - t, yUp, t, h);
    }

    private void enableBlending() {
        Gdx.gl.glEnable(GL20.GL_BLEND);
        Gdx.gl.glBlendFunc(GL20.GL_SRC_ALPHA, GL20.GL_ONE_MINUS_SRC_ALPHA);
    }

    private void applyPendingLoad() {
        if (pendingLoad == null) return;
        PendingLoad request = pendingLoad;
        pendingLoad = null;
        try {
            applyLoad(request);
        } catch (Throwable t) {
            errorMessage = "Could not load the atlas: " + safeMessage(t)
                    + " Check the browser console for details.";
            errorRevision++;
            dirty = true;
        } finally {
            // Textures have all been uploaded; the source pixels are no longer needed.
            disposePixmaps(request.images);
        }
    }

    private void applyLoad(PendingLoad request) {
        AtlasData parsed;
        try {
            parsed = AtlasParser.parse(request.atlasText);
        } catch (RuntimeException ex) {
            errorMessage = "Could not read atlas: " + safeMessage(ex);
            errorRevision++;
            dirty = true;
            return;
        }

        ObjectMap<String, String> imageKeys = new ObjectMap<>();
        Array<String> availableKeys = new Array<>();
        for (String key : request.images.keys()) {
            imageKeys.put(normalizeName(key), key);
            availableKeys.add(key);
        }

        Array<LoadedPage> loadedPages = new Array<>();
        Array<String> warnings = new Array<>();
        int loadedRegionOrdinal = 0;

        for (int p = 0; p < parsed.pages.size; p++) {
            AtlasData.Page meta = parsed.pages.get(p);
            LoadedPage loaded = new LoadedPage();
            loaded.data = meta;

            String imageKey = findImageKey(imageKeys, meta.textureFile);
            if (imageKey == null && parsed.pages.size == 1 && availableKeys.size == 1) {
                imageKey = availableKeys.get(0);
            }

            Pixmap pixmap = imageKey == null ? null : request.images.get(imageKey);
            if (pixmap == null) {
                loaded.textureNote = "missing texture";
                warnings.add("Missing page texture '" + meta.textureFile + "'.");
            } else {
                loaded.textureWidth = pixmap.getWidth();
                loaded.textureHeight = pixmap.getHeight();
                Texture createdTexture = null;
                try {
                    boolean pot = MathUtils.isPowerOfTwo(pixmap.getWidth())
                            && MathUtils.isPowerOfTwo(pixmap.getHeight());
                    boolean mipMaps = meta.minFilter.isMipMap();
                    Texture.TextureFilter minFilter = meta.minFilter;
                    Texture.TextureWrap uWrap = meta.uWrap;
                    Texture.TextureWrap vWrap = meta.vWrap;

                    if (!pot && mipMaps) {
                        minFilter = downgradeMipMap(minFilter);
                        warnings.add("Page '" + meta.textureFile
                                + "' is not power-of-two; mipmap filtering was replaced with "
                                + minFilter + ".");
                    }
                    if (!pot && uWrap == Texture.TextureWrap.Repeat) {
                        uWrap = Texture.TextureWrap.ClampToEdge;
                        warnings.add("Page '" + meta.textureFile
                                + "' is not power-of-two; horizontal repeat was clamped.");
                    }
                    if (!pot && vWrap == Texture.TextureWrap.Repeat) {
                        vWrap = Texture.TextureWrap.ClampToEdge;
                        warnings.add("Page '" + meta.textureFile
                                + "' is not power-of-two; vertical repeat was clamped.");
                    }

                    createdTexture = new Texture(pixmap, Pixmap.Format.RGBA8888,
                            pot && mipMaps);
                    createdTexture.setFilter(minFilter, meta.magFilter);
                    createdTexture.setWrap(uWrap, vWrap);
                    loaded.texture = createdTexture;
                } catch (Throwable ex) {
                    if (createdTexture != null) createdTexture.dispose();
                    warnings.add("Could not create texture for '" + meta.textureFile + "': "
                            + safeMessage(ex));
                    loaded.texture = null;
                    loaded.textureNote = "texture upload failed";
                }

                if ((int) meta.width != loaded.textureWidth || (int) meta.height != loaded.textureHeight) {
                    loaded.sizeMismatch = true;
                }
            }

            for (int r = 0; r < parsed.regions.size; r++) {
                AtlasData.Region region = parsed.regions.get(r);
                if (region.page != meta) continue;
                LoadedRegion loadedRegion = new LoadedRegion(region, loadedRegionOrdinal++, p);
                loaded.regions.add(loadedRegion);
            }
            loadedPages.add(loaded);
        }

        // Textures have all been uploaded.
        int preservedPage = 0;
        if (atlas != null && sourceName.equals(request.sourceName)
                && samePageFiles(atlas, parsed) && currentPage >= 0) {
            preservedPage = currentPage;
        }

        disposeModel();
        pages.clear();
        pages.addAll(loadedPages);
        atlas = parsed;
        sourceName = request.sourceName == null ? "" : request.sourceName;
        currentPage = Math.min(preservedPage, pages.size - 1);
        selected = null;
        hovered = null;
        hoveredPage = -1;
        errorMessage = "";
        warningSummary = warnings.size == 0 ? "" : buildWarningSummary(warnings);
        warningList.clear();
        warningList.addAll(warnings);
        revision++;
        updatePageInfo();
        fitView();
        dirty = true;
    }

    private static String findImageKey(ObjectMap<String, String> imageKeys, String textureFile) {
        if (textureFile == null) return null;
        return imageKeys.get(normalizeName(textureFile));
    }

    private static boolean samePageFiles(AtlasData a, AtlasData b) {
        if (a.pages.size != b.pages.size) return false;
        for (int i = 0; i < a.pages.size; i++) {
            String fa = a.pages.get(i).textureFile;
            String fb = b.pages.get(i).textureFile;
            if (fa == null ? fb != null : !fa.equals(fb)) return false;
        }
        return true;
    }

    private static String normalizeName(String name) {
        if (name == null) return "";
        name = name.replace('\\', '/');
        int slash = name.lastIndexOf('/');
        if (slash >= 0) name = name.substring(slash + 1);
        return name.toLowerCase();
    }

    private static Texture.TextureFilter downgradeMipMap(Texture.TextureFilter filter) {
        switch (filter) {
            case MipMapNearestNearest:
            case MipMapNearestLinear:
                return Texture.TextureFilter.Nearest;
            default:
                return Texture.TextureFilter.Linear;
        }
    }

    private static String buildWarningSummary(Array<String> warnings) {
        if (warnings.size == 0) return "";
        if (warnings.size == 1) return warnings.get(0);
        return warnings.size + " warnings: " + warnings.get(0) + " (+" + (warnings.size - 1)
                + " more)";
    }

    private static String safeMessage(Throwable ex) {
        String message = ex.getMessage();
        if (message == null || message.trim().isEmpty()) message = ex.toString();
        return message;
    }

    private void updatePageInfo() {
        if (pages.size == 0 || currentPage < 0) {
            pageInfo = "";
            return;
        }
        LoadedPage page = pages.get(currentPage);
        AtlasData.Page data = page.data;
        StringBuilder sb = new StringBuilder();
        sb.append(page.data.textureFile);
        sb.append("  ·  ").append((int) page.displayWidth()).append(" x ")
                .append((int) page.displayHeight());
        sb.append("  ·  ").append(page.regions.size).append(" regions");
        sb.append("  ·  ").append(data.format);
        sb.append("  ·  ").append(data.minFilter).append(" / ").append(data.magFilter);
        String repeat = wrapString(data.uWrap, data.vWrap);
        sb.append("  ·  repeat ").append(repeat);
        if (data.pma) sb.append("  ·  PMA");
        if (page.textureNote != null) sb.append("  ·  ").append(page.textureNote);
        pageInfo = sb.toString();
    }

    private static String wrapString(Texture.TextureWrap u, Texture.TextureWrap v) {
        boolean ux = u == Texture.TextureWrap.Repeat;
        boolean vy = v == Texture.TextureWrap.Repeat;
        if (!ux && !vy) return "none";
        if (ux && vy) return "xy";
        return ux ? "x" : "y";
    }

    private void updateHoverInfo() {
        LoadedRegion region = hovered != null ? hovered : selected;
        if (region == null) {
            hoverInfo = "";
            return;
        }
        AtlasData.Region data = region.data;
        StringBuilder sb = new StringBuilder();
        sb.append(data.displayName());
        sb.append("  ·  ").append(data.sizeSummary());
        if (data.rotate) sb.append("  ·  rotated 90°");
        else if (data.degrees != 0) sb.append("  ·  rotated ").append(data.degrees).append("°");
        if (data.originalWidth != data.packedWidth() || data.originalHeight != data.packedHeight()) {
            sb.append("  ·  orig ").append(data.originalWidth).append(" x ")
                    .append(data.originalHeight);
            sb.append("  ·  offset ").append((int) data.offsetX).append(", ")
                    .append((int) data.offsetY);
        }
        sb.append("  ·  xy ").append(data.left).append(", ").append(data.top);
        if (data.extraNames != null) {
            for (String extra : data.extraNames) {
                if ("split".equals(extra) || "pad".equals(extra)) {
                    int[] values = data.findExtra(extra);
                    if (values != null) {
                        sb.append("  ·  ").append(extra).append(' ');
                        for (int i = 0; i < values.length; i++) {
                            if (i > 0) sb.append(',');
                            sb.append(values[i]);
                        }
                    }
                }
            }
        }
        hoverInfo = sb.toString();
    }

    private void disposeModel() {
        for (LoadedPage page : pages) {
            if (page.texture != null) page.texture.dispose();
        }
        pages.clear();
    }

    private static void disposePixmaps(ObjectMap<String, Pixmap> images) {
        if (images == null) return;
        for (Pixmap pixmap : images.values()) {
            if (pixmap != null) pixmap.dispose();
        }
    }

    @Override
    public void pause() {
    }

    @Override
    public void resume() {
    }

    @Override
    public void dispose() {
        if (pendingLoad != null) {
            disposePixmaps(pendingLoad.images);
            pendingLoad = null;
        }
        disposeModel();
        if (checkerTexture != null) checkerTexture.dispose();
        if (font != null) font.dispose();
        if (shapes != null) shapes.dispose();
        if (batch != null) batch.dispose();
    }

    public UiState getUiState() {
        UiState state = new UiState();
        state.revision = revision;
        state.errorRevision = errorRevision;
        state.sourceName = sourceName;
        state.pageCount = pages.size;
        state.currentPage = currentPage;
        state.totalRegions = atlas == null ? 0 : atlas.regions.size;
        state.pageNames = new String[pages.size];
        state.pageMissing = new boolean[pages.size];
        state.pageRegionCounts = new int[pages.size];
        for (int i = 0; i < pages.size; i++) {
            LoadedPage page = pages.get(i);
            state.pageNames[i] = page.data.textureFile;
            state.pageMissing[i] = page.isMissing();
            state.pageRegionCounts[i] = page.regions.size;
        }
        state.pageInfo = pageInfo;
        updateHoverInfo();
        state.hoverInfo = hoverInfo;
        state.errorMessage = errorMessage;
        state.loading = pendingLoad != null;
        state.zoomPercent = view.scale * 100f;
        if (currentPage >= 0 && currentPage < pages.size) {
            state.sizeMismatch = pages.get(currentPage).sizeMismatch;
        }
        state.hasModel = pages.size > 0;
        return state;
    }

    public String debugJson() {
        StringBuilder sb = new StringBuilder(4096);
        updateHoverInfo();
        sb.append('{');
        jsonField(sb, "revision", revision);
        sb.append(',');
        jsonField(sb, "errorRevision", errorRevision);
        sb.append(',');
        jsonField(sb, "source", sourceName);
        sb.append(',');
        jsonField(sb, "hasModel", pages.size > 0);
        sb.append(',');
        jsonField(sb, "currentPage", currentPage);
        sb.append(',');
        jsonField(sb, "pageCount", pages.size);
        sb.append(',');
        jsonField(sb, "totalRegions", atlas == null ? 0 : atlas.regions.size);
        sb.append(',');
        jsonField(sb, "loading", pendingLoad != null);
        sb.append(',');
        jsonField(sb, "error", errorMessage);
        sb.append(',');
        jsonField(sb, "hover", hoverInfo);
        sb.append(',');
        jsonField(sb, "warnings", warningSummary);
        sb.append(',');
        sb.append("\"warningList\":[");
        for (int i = 0; i < warningList.size; i++) {
            if (i > 0) sb.append(',');
            jsonString(sb, warningList.get(i));
        }
        sb.append(']');
        sb.append(',');
        sb.append("\"view\":{");
        jsonFieldRaw(sb, "scale", view.scale);
        sb.append(',');
        jsonFieldRaw(sb, "x", view.offsetX);
        sb.append(',');
        jsonFieldRaw(sb, "y", view.offsetY);
        sb.append(',');
        jsonFieldRaw(sb, "width", view.viewportWidth);
        sb.append(',');
        jsonFieldRaw(sb, "height", view.viewportHeight);
        sb.append(',');
        jsonFieldRaw(sb, "insetTop", insetTop);
        sb.append(',');
        jsonFieldRaw(sb, "insetBottom", insetBottom);
        sb.append('}');

        sb.append(",\"pages\":[");
        for (int i = 0; i < pages.size; i++) {
            if (i > 0) sb.append(',');
            LoadedPage page = pages.get(i);
            sb.append('{');
            jsonField(sb, "file", page.data.textureFile);
            sb.append(',');
            jsonField(sb, "name", page.data.name);
            sb.append(',');
            jsonFieldRaw(sb, "width", page.data.width);
            sb.append(',');
            jsonFieldRaw(sb, "height", page.data.height);
            sb.append(',');
            jsonFieldRaw(sb, "displayWidth", page.displayWidth());
            sb.append(',');
            jsonFieldRaw(sb, "displayHeight", page.displayHeight());
            sb.append(',');
            jsonField(sb, "sizeMismatch", page.sizeMismatch);
            sb.append(',');
            jsonFieldRaw(sb, "regions", page.regions.size);
            sb.append(',');
            jsonField(sb, "missing", page.isMissing());
            sb.append(',');
            jsonField(sb, "format", page.data.format.toString());
            sb.append(',');
            jsonField(sb, "filter", page.data.minFilter + "," + page.data.magFilter);
            sb.append(',');
            jsonField(sb, "repeat", wrapString(page.data.uWrap, page.data.vWrap));
            sb.append(',');
            jsonField(sb, "pma", page.data.pma);
            sb.append(',');
            jsonField(sb, "textureWidth", page.textureWidth);
            sb.append(',');
            jsonFieldRaw(sb, "textureHeight", page.textureHeight);
            sb.append('}');
        }
        sb.append(']');

        sb.append(",\"regions\":[");
        if (currentPage >= 0 && currentPage < pages.size) {
            LoadedPage page = pages.get(currentPage);
            for (int i = 0; i < page.regions.size; i++) {
                if (i > 0) sb.append(',');
                LoadedRegion region = page.regions.get(i);
                AtlasData.Region data = region.data;
                sb.append('{');
                jsonField(sb, "name", data.name);
                sb.append(',');
                jsonField(sb, "displayName", data.displayName());
                sb.append(',');
                jsonFieldRaw(sb, "index", data.index);
                sb.append(',');
                jsonFieldRaw(sb, "x", data.left);
                sb.append(',');
                jsonFieldRaw(sb, "y", data.top);
                sb.append(',');
                jsonFieldRaw(sb, "width", data.packedWidth());
                sb.append(',');
                jsonFieldRaw(sb, "height", data.packedHeight());
                sb.append(',');
                jsonFieldRaw(sb, "rawWidth", data.width);
                sb.append(',');
                jsonFieldRaw(sb, "rawHeight", data.height);
                sb.append(',');
                jsonField(sb, "rotate", data.rotate);
                sb.append(',');
                jsonFieldRaw(sb, "degrees", data.degrees);
                sb.append(',');
                jsonFieldRaw(sb, "origWidth", data.originalWidth);
                sb.append(',');
                jsonFieldRaw(sb, "origHeight", data.originalHeight);
                sb.append(',');
                jsonFieldRaw(sb, "offsetX", data.offsetX);
                sb.append(',');
                jsonFieldRaw(sb, "offsetY", data.offsetY);
                sb.append(',');
                jsonFieldRaw(sb, "page", currentPage);
                if (data.extraNames != null && data.extraNames.length > 0) {
                    sb.append(',');
                    sb.append("\"extras\":{");
                    for (int e = 0; e < data.extraNames.length; e++) {
                        if (e > 0) sb.append(',');
                        jsonString(sb, data.extraNames[e]);
                        sb.append(":[");
                        int[] values = data.extraValues[e];
                        for (int v = 0; v < values.length; v++) {
                            if (v > 0) sb.append(',');
                            sb.append(values[v]);
                        }
                        sb.append(']');
                    }
                    sb.append('}');
                }
                sb.append('}');
            }
        }
        sb.append("]}");
        return sb.toString();
    }

    private static void jsonField(StringBuilder sb, String key, String value) {
        jsonString(sb, key);
        sb.append(':');
        jsonString(sb, value == null ? "" : value);
    }

    private static void jsonField(StringBuilder sb, String key, boolean value) {
        jsonString(sb, key);
        sb.append(':').append(value);
    }

    private static void jsonField(StringBuilder sb, String key, int value) {
        jsonString(sb, key);
        sb.append(':').append(value);
    }

    private static void jsonFieldRaw(StringBuilder sb, String key, float value) {
        jsonString(sb, key);
        sb.append(':');
        if (Float.isNaN(value) || Float.isInfinite(value)) sb.append('0');
        else sb.append(value);
    }

    private static void jsonFieldRaw(StringBuilder sb, String key, int value) {
        jsonString(sb, key);
        sb.append(':').append(value);
    }

    private static void jsonString(StringBuilder sb, String value) {
        sb.append('"');
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '"':
                    sb.append("\\\"");
                    break;
                case '\\':
                    sb.append("\\\\");
                    break;
                case '\n':
                    sb.append("\\n");
                    break;
                case '\r':
                    sb.append("\\r");
                    break;
                case '\t':
                    sb.append("\\t");
                    break;
                default:
                    if (c < 0x20) sb.append(' ');
                    else sb.append(c);
            }
        }
        sb.append('"');
    }

    private LoadedRegion hitTest(float screenX, float screenY) {
        if (currentPage < 0 || currentPage >= pages.size) return null;
        LoadedPage page = pages.get(currentPage);
        for (int i = page.regions.size - 1; i >= 0; i--) {
            LoadedRegion region = page.regions.get(i);
            float x = view.screenX(region.data.left);
            float y = view.screenY(region.data.top);
            float w = region.data.packedWidth() * view.scale;
            float h = region.data.packedHeight() * view.scale;
            if (screenX >= x && screenY >= y && screenX <= x + w && screenY <= y + h) {
                return region;
            }
        }
        return null;
    }

    private void syncHover(float screenX, float screenY) {
        LoadedRegion hit = hitTest(screenX, screenY);
        if (hit != hovered) {
            hovered = hit;
            hoveredPage = currentPage;
            dirty = true;
        }
    }

    private class ViewerInput extends InputAdapter {
        @Override
        public boolean mouseMoved(int screenX, int screenY) {
            syncHover(screenX, screenY);
            return true;
        }

        @Override
        public boolean touchDown(int screenX, int screenY, int pointer, int button) {
            dragging = true;
            dragMoved = false;
            lastDragX = screenX;
            lastDragY = screenY;
            pressX = screenX;
            pressY = screenY;
            syncHover(screenX, screenY);
            return true;
        }

        @Override
        public boolean touchDragged(int screenX, int screenY, int pointer) {
            if (!dragging) return false;
            float dx = screenX - lastDragX;
            float dy = screenY - lastDragY;
            if (!dragMoved && Math.abs(screenX - pressX) + Math.abs(screenY - pressY) > 4) {
                dragMoved = true;
            }
            if (dragMoved) {
                view.pan(dx, dy);
                dirty = true;
            }
            lastDragX = screenX;
            lastDragY = screenY;
            return true;
        }

        @Override
        public boolean touchUp(int screenX, int screenY, int pointer, int button) {
            if (dragging && !dragMoved) {
                selected = hitTest(screenX, screenY);
                hovered = selected;
                hoveredPage = currentPage;
                dirty = true;
            }
            dragging = false;
            return true;
        }

        @Override
        public boolean scrolled(float amountX, float amountY) {
            float factor = (float) Math.pow(1.14, -amountY);
            view.zoomAt(factor, Gdx.input.getX(), Gdx.input.getY());
            syncHover(Gdx.input.getX(), Gdx.input.getY());
            dirty = true;
            return true;
        }

        @Override
        public boolean keyDown(int keycode) {
            switch (keycode) {
                case Input.Keys.F:
                    fitView();
                    return true;
                case Input.Keys.NUM_0:
                case Input.Keys.NUMPAD_0:
                    actualSizeView();
                    return true;
                case Input.Keys.PAGE_UP:
                case Input.Keys.LEFT_BRACKET:
                    setPage(currentPage - 1);
                    return true;
                case Input.Keys.PAGE_DOWN:
                case Input.Keys.RIGHT_BRACKET:
                    setPage(currentPage + 1);
                    return true;
                case Input.Keys.ESCAPE:
                    clearSelection();
                    return true;
                default:
                    return false;
            }
        }
    }
}