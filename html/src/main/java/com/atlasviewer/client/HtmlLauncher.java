package com.atlasviewer.client;

import com.atlasviewer.core.AtlasViewerApp;
import com.badlogic.gdx.ApplicationListener;
import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.backends.gwt.GwtApplication;
import com.badlogic.gdx.backends.gwt.GwtApplicationConfiguration;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.utils.ObjectMap;
import com.google.gwt.core.client.JavaScriptObject;
import com.google.gwt.dom.client.Document;
import com.google.gwt.dom.client.Element;
import com.google.gwt.dom.client.ImageElement;
import com.google.gwt.user.client.Timer;
import com.google.gwt.user.client.Window;

/**
 * GWT entry point. The browser file API is used directly (through small JSNI helpers) so the
 * user can select an atlas together with any number of page textures. Decoded images are handed
 * to the shared core as Pixmaps; no server is involved.
 */
public class HtmlLauncher extends GwtApplication {
    private AtlasViewerApp app;
    private final ObjectMap<String, ImageElement> images = new ObjectMap<>();
    private String atlasText;
    private String atlasName;
    private int pendingReads;
    private int totalReads;
    private int completedReads;
    private int selectionId;
    private long lastReadActivity;
    private boolean busy;
    private String busyText = "Decoding files…";
    private long busySince;
    private int observedRevision = -1;
    private int observedErrorRevision = -1;
    private boolean readHadError;
    private String readErrorMessage = "";
    private final java.util.ArrayList<JavaScriptObject> queuedImageFiles = new java.util.ArrayList<>();
    private boolean startupCheckDone;
    private boolean appStarted;
    private long startupDeadline = System.currentTimeMillis() + 5000;
    private Timer poller;

    @Override
    public GwtApplicationConfiguration getConfig() {
        GwtApplicationConfiguration config = new GwtApplicationConfiguration(true);
        config.padHorizontal = 0;
        config.padVertical = 0;
        config.disableAudio = true;
        config.preserveDrawingBuffer = true;
        return config;
    }

    @Override
    public ApplicationListener createApplicationListener() {
        app = new AtlasViewerApp();
        return app;
    }

    @Override
    public void onModuleLoad() {
        super.onModuleLoad();
        installUi();
        installJavascriptApi();
        poller = new Timer() {
            @Override
            public void run() {
                poll();
            }
        };
        poller.scheduleRepeating(120);

        if ("file:".equals(Window.Location.getProtocol())) {
            startupCheckDone = true;
            showStartupError("This page was opened directly from disk (file://). "
                    + "Browsers block the asset requests the GWT application needs. "
                    + "Serve the html/build/dist directory over HTTP instead.");
        } else if (!hasWebgl()) {
            startupCheckDone = true;
            showStartupError("WebGL is required to display the atlas, but it is not available in this browser. "
                    + "Enable WebGL / hardware acceleration in your browser settings, then reload the page.");
        }
    }

    private void poll() {
        if (app == null) return;
        if (Gdx.graphics != null) updateInsets();

        long now = System.currentTimeMillis();
        if (app.getRenderedFrames() > 0) {
            appStarted = true;
            if (startupCheckDone) {
                startupCheckDone = false;
                hideStartupError();
            }
        } else if (!appStarted && !startupCheckDone && now > startupDeadline) {
            startupCheckDone = true;
            busy = false;
            showStartupError("The libGDX canvas did not start. This viewer requires WebGL. "
                    + "Make sure WebGL/hardware acceleration is enabled, then reload the page. "
                    + "Check the browser developer console for the exact error.");
        }

        if (busy && pendingReads > 0 && now - lastReadActivity > 30000) {
            int waiting = pendingReads;
            selectionId++;
            pendingReads = 0;
            busy = false;
            app.setExternalError("Stopped waiting for " + waiting + " selected file"
                    + (waiting == 1 ? "" : "s") + " to decode. Try again with fewer or smaller page textures.");
        }

        AtlasViewerApp.UiState state = app.getUiState();
        if (busy && (state.revision != observedRevision
                || state.errorRevision != observedErrorRevision
                || System.currentTimeMillis() - busySince > 60000)) {
            busy = false;
            busyText = "Decoding files…";
        }
        observedRevision = state.revision;
        observedErrorRevision = state.errorRevision;
        updateUi(uiJson(state));
    }

    private void updateInsets() {
        Element toolbar = Document.get().getElementById("toolbar");
        Element statusbar = Document.get().getElementById("statusbar");
        int topCss = toolbar == null ? 56 : toolbar.getOffsetHeight();
        int bottomCss = statusbar == null ? 31 : statusbar.getOffsetHeight();
        double density = 1.0;
        int clientWidth = Window.getClientWidth();
        if (clientWidth > 0) density = (double) Gdx.graphics.getWidth() / clientWidth;
        if (density <= 0 || Double.isNaN(density)) density = 1.0;
        app.setViewInsets((float) (topCss * density), (float) (bottomCss * density));
    }

    private void setBusy(boolean value, String text) {
        busy = value;
        busyText = text == null ? "Decoding files…" : text;
        if (value) busySince = System.currentTimeMillis();
        updateUi(uiJson(app == null ? null : app.getUiState()));
    }

    private void showStartupError(String message) {
        busy = false;
        showStartupErrorNative(message);
    }

    private native void showStartupErrorNative(String message) /*-{
        $wnd.atlasViewerStartupError = message;
        var overlay = $doc.getElementById('fatal-overlay');
        var text = $doc.getElementById('fatal-text');
        if (text) text.textContent = message;
        if (overlay) overlay.classList.add('visible');
        $doc.body.classList.remove('is-busy');
    }-*/;

    private native void hideStartupError() /*-{
        var overlay = $doc.getElementById('fatal-overlay');
        if (overlay) overlay.classList.remove('visible');
        $wnd.atlasViewerStartupError = null;
    }-*/;

    private native boolean hasWebgl() /*-{
        try {
            var canvas = $doc.createElement('canvas');
            var gl = canvas.getContext('webgl') || canvas.getContext('experimental-webgl');
            if (!gl) return false;
            var lose = gl.getExtension('WEBGL_lose_context');
            if (lose) lose.loseContext();
            return true;
        } catch (e) {
            return false;
        }
    }-*/;

    // ------------------------------------------------------------------
    // Files
    // ------------------------------------------------------------------

    public void handleFiles(JavaScriptObject fileList) {
        if (fileList == null) return;
        int count = countFiles(fileList);
        if (count == 0) return;

        JavaScriptObject atlasFile = null;
        int atlasCount = 0;
        java.util.ArrayList<JavaScriptObject> imageFiles = new java.util.ArrayList<>();
        java.util.ArrayList<String> ignored = new java.util.ArrayList<>();

        for (int i = 0; i < count; i++) {
            JavaScriptObject file = getFile(fileList, i);
            String name = fileName(file);
            if (isAtlasName(name)) {
                atlasCount++;
                atlasFile = file;
            } else if (isImageName(name)) {
                imageFiles.add(file);
            } else {
                ignored.add(name);
            }
        }

        if (atlasCount > 1) {
            fail("Select only one .atlas file at a time (found " + atlasCount + ").");
            return;
        }
        if (atlasCount == 0 && atlasText == null) {
            fail("Select a .atlas file together with its page textures. "
                    + "You can add more page images later by selecting only images.");
            return;
        }
        if (atlasCount == 0 && imageFiles.isEmpty()) {
            fail(ignored.isEmpty()
                    ? "No atlas or image files were selected."
                    : "Unsupported file type: " + ignored.get(0)
                    + ". Choose an .atlas file and PNG/JPEG/WebP page images.");
            return;
        }

        int id = ++selectionId;
        readHadError = false;
        readErrorMessage = "";
        if (atlasFile != null) {
            atlasName = fileName(atlasFile);
            atlasText = null;
            // A new atlas starts a fresh image set. Selecting only images afterwards adds to it.
            images.clear();
        }

        pendingReads = (atlasFile != null ? 1 : 0) + imageFiles.size();
        totalReads = pendingReads;
        completedReads = 0;
        lastReadActivity = System.currentTimeMillis();
        queuedImageFiles.clear();
        queuedImageFiles.addAll(imageFiles);
        setBusy(true, decodeBusyText());

        if (atlasFile != null) {
            // Read the (small) atlas first. Large images are started from onAtlasRead so they
            // cannot delay the atlas callback and leave the busy UI at 0 / N.
            try {
                readAtlasFile(atlasFile, id);
            } catch (Throwable ex) {
                queuedImageFiles.clear();
                pendingReads = 0;
                fail("Could not start reading " + fileName(atlasFile) + ": " + message(ex));
                return;
            }
        } else {
            startQueuedImageReads(id);
        }
        if (pendingReads == 0) {
            maybeSubmit();
        } else {
            updateReadProgress();
        }
    }

    private void startQueuedImageReads(int id) {
        if (queuedImageFiles.isEmpty()) return;
        java.util.ArrayList<JavaScriptObject> files = new java.util.ArrayList<>(queuedImageFiles);
        queuedImageFiles.clear();
        for (int i = 0; i < files.size(); i++) {
            JavaScriptObject file = files.get(i);
            try {
                readImageFile(file, id);
            } catch (Throwable ex) {
                recordReadFailure(id, "Could not start reading " + fileName(file) + ": " + message(ex));
            }
        }
    }

    public void onAtlasRead(int id, String text) {
        if (id != selectionId) return;
        if (pendingReads > 0) pendingReads--;
        completedReads++;
        lastReadActivity = System.currentTimeMillis();
        if (text != null && text.length() > 0 && text.charAt(0) == '\uFEFF') {
            text = text.substring(1);
        }
        atlasText = text == null ? "" : text;
        if (atlasText.isEmpty()) {
            queuedImageFiles.clear();
            pendingReads = 0;
            fail("The selected atlas file is empty.");
            return;
        }
        startQueuedImageReads(id);
        if (pendingReads == 0) maybeSubmit();
        else updateReadProgress();
    }

    public void onImageLoaded(int id, String name, ImageElement image) {
        if (id != selectionId) return;
        if (pendingReads > 0) pendingReads--;
        completedReads++;
        lastReadActivity = System.currentTimeMillis();
        if (image == null || image.getWidth() <= 0 || image.getHeight() <= 0) {
            readHadError = true;
            if (readErrorMessage.isEmpty()) {
                readErrorMessage = "Could not decode image '" + name + "'.";
            }
        } else {
            images.put(name, image);
        }
        if (pendingReads == 0) maybeSubmit();
        else updateReadProgress();
    }

    public void onFileError(int id, String message) {
        if (id != selectionId) return;
        recordReadFailure(id, message);
        if (atlasText == null) {
            // The atlas is the prerequisite for image reads; abandon queued images.
            queuedImageFiles.clear();
            pendingReads = 0;
            fail(readErrorMessage);
            return;
        }
        if (pendingReads == 0) {
            if (atlasName != null) {
                maybeSubmit();
            } else {
                fail(readErrorMessage);
            }
        } else {
            updateReadProgress();
        }
    }

    private void recordReadFailure(int id, String message) {
        if (id != selectionId) return;
        if (pendingReads > 0) pendingReads--;
        completedReads++;
        lastReadActivity = System.currentTimeMillis();
        readHadError = true;
        if (readErrorMessage.isEmpty()) {
            readErrorMessage = message == null || message.isEmpty()
                    ? "A selected file could not be read." : message;
        }
    }

    private void updateReadProgress() {
        if (busy) {
            busyText = decodeBusyText();
            updateUi(uiJson(app == null ? null : app.getUiState()));
        }
    }

    private String decodeBusyText() {
        if (totalReads > 1) {
            return "Decoding files… " + completedReads + " / " + totalReads;
        }
        return "Decoding files…";
    }

    private void maybeSubmit() {
        if (pendingReads > 0) return;
        if (atlasText == null || atlasName == null) {
            fail("The atlas text could not be read.");
            return;
        }

        ObjectMap<String, Pixmap> pixmaps = new ObjectMap<>();
        try {
            for (ObjectMap.Entry<String, ImageElement> entry : images.entries()) {
                pixmaps.put(entry.key, new Pixmap(entry.value));
            }
        } catch (Throwable ex) {
            for (Pixmap pixmap : pixmaps.values()) pixmap.dispose();
            fail("Could not prepare page textures: " + message(ex));
            return;
        }

        app.submitLoad(atlasName, atlasText, pixmaps);
        if (readHadError) {
            app.setExternalError(readErrorMessage);
            readHadError = false;
        }
        busyText = "Uploading textures…";
        updateUi(uiJson(app.getUiState()));
    }

    private void fail(String message) {
        busy = false;
        if (app != null) app.setExternalError(message);
        updateUi(uiJson(app == null ? null : app.getUiState()));
    }

    public void pageSelected(int index) {
        if (app != null) app.setPage(index);
    }

    public void fitView() {
        if (app != null) app.fitView();
    }

    public void actualSizeView() {
        if (app != null) app.actualSizeView();
    }

    public void zoomBy(float factor) {
        if (app != null) app.zoomBy(factor);
    }

    public String debugJson() {
        return app == null ? "{}" : app.debugJson();
    }

    public String currentUiJson() {
        return app == null ? "{}" : uiJson(app.getUiState());
    }

    // ------------------------------------------------------------------
    // UI serialization
    // ------------------------------------------------------------------

    private String uiJson(AtlasViewerApp.UiState state) {
        StringBuilder sb = new StringBuilder(512);
        sb.append('{');
        if (state == null) {
            sb.append("\"revision\":-1,\"errorRevision\":0,\"pages\":[],\"hasModel\":false,")
                    .append("\"busy\":").append(busy).append(",\"busyText\":");
            jsonString(sb, busyText);
            sb.append('}');
            return sb.toString();
        }
        fieldRaw(sb, "revision", state.revision);
        sb.append(',');
        fieldRaw(sb, "errorRevision", state.errorRevision);
        sb.append(',');
        fieldString(sb, "source", state.sourceName);
        sb.append(',');
        fieldRaw(sb, "currentPage", state.currentPage);
        sb.append(',');
        fieldRaw(sb, "pageCount", state.pageCount);
        sb.append(',');
        fieldRaw(sb, "totalRegions", state.totalRegions);
        sb.append(',');
        fieldString(sb, "pageInfo", state.pageInfo);
        sb.append(',');
        fieldString(sb, "hoverInfo", state.hoverInfo);
        sb.append(',');
        fieldString(sb, "error", state.errorMessage);
        sb.append(',');
        fieldRaw(sb, "hasModel", state.hasModel);
        sb.append(',');
        fieldRaw(sb, "loading", state.loading);
        sb.append(',');
        fieldRaw(sb, "busy", busy);
        sb.append(',');
        fieldString(sb, "busyText", busyText);
        sb.append(',');
        fieldRaw(sb, "zoom", state.zoomPercent);
        sb.append(',');
        fieldRaw(sb, "sizeMismatch", state.sizeMismatch);
        sb.append(",\"pages\":[");
        for (int i = 0; i < state.pageNames.length; i++) {
            if (i > 0) sb.append(',');
            sb.append('{');
            fieldString(sb, "name", state.pageNames[i]);
            sb.append(',');
            fieldRaw(sb, "missing", state.pageMissing[i]);
            sb.append(',');
            fieldRaw(sb, "regions", state.pageRegionCounts[i]);
            sb.append('}');
        }
        sb.append("]}");
        return sb.toString();
    }

    private static void fieldString(StringBuilder sb, String key, String value) {
        jsonString(sb, key);
        sb.append(':');
        jsonString(sb, value == null ? "" : value);
    }

    private static void fieldRaw(StringBuilder sb, String key, int value) {
        jsonString(sb, key);
        sb.append(':').append(value);
    }

    private static void fieldRaw(StringBuilder sb, String key, boolean value) {
        jsonString(sb, key);
        sb.append(':').append(value);
    }

    private static void fieldRaw(StringBuilder sb, String key, float value) {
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

    private static String message(Throwable ex) {
        String message = ex.getMessage();
        if (message == null || message.trim().isEmpty()) message = ex.toString();
        return message;
    }

    private static boolean isAtlasName(String name) {
        if (name == null) return false;
        String lower = name.toLowerCase();
        return lower.endsWith(".atlas") || lower.endsWith(".txt");
    }

    private static boolean isImageName(String name) {
        if (name == null) return false;
        String lower = name.toLowerCase();
        return lower.endsWith(".png") || lower.endsWith(".jpg") || lower.endsWith(".jpeg")
                || lower.endsWith(".webp") || lower.endsWith(".gif") || lower.endsWith(".bmp")
                || lower.endsWith(".avif");
    }

    // ------------------------------------------------------------------
    // Browser glue
    // ------------------------------------------------------------------

    private native void installUi() /*-{
        var self = this;
        function byId(id) { return $doc.getElementById(id); }
        function openPicker(event) {
            if (event) { event.preventDefault(); event.stopPropagation(); }
            var input = byId('file-input');
            if (input) input.click();
        }
        byId('open-btn').addEventListener('click', openPicker);
        byId('empty-open').addEventListener('click', openPicker);
        byId('empty-state').addEventListener('click', function (event) {
            if (event.target === this) openPicker(event);
        });

        byId('file-input').addEventListener('change', function () {
            var files = this.files;
            if (files && files.length) {
                self.@com.atlasviewer.client.HtmlLauncher::handleFiles(Lcom/google/gwt/core/client/JavaScriptObject;)(files);
            }
            this.value = '';
        });

        byId('page-select').addEventListener('change', function () {
            var value = parseInt(this.value, 10);
            if (!isNaN(value)) {
                self.@com.atlasviewer.client.HtmlLauncher::pageSelected(I)(value);
            }
        });
        byId('toast-close').addEventListener('click', function () {
            byId('toast').classList.remove('visible');
        });
        byId('fatal-reload').addEventListener('click', function () {
            $wnd.location.reload();
        });

        // Drag and drop, anywhere on the page.
        var depth = 0;
        var overlay = byId('drop-overlay');
        $doc.addEventListener('dragenter', function (event) {
            event.preventDefault();
            depth++;
            overlay.classList.add('visible');
        });
        $doc.addEventListener('dragover', function (event) {
            event.preventDefault();
            if (event.dataTransfer) event.dataTransfer.dropEffect = 'copy';
        });
        $doc.addEventListener('dragleave', function (event) {
            event.preventDefault();
            depth--;
            if (depth <= 0) { depth = 0; overlay.classList.remove('visible'); }
        });
        $doc.addEventListener('drop', function (event) {
            event.preventDefault();
            depth = 0;
            overlay.classList.remove('visible');
            var files = event.dataTransfer && event.dataTransfer.files;
            if (files && files.length) {
                self.@com.atlasviewer.client.HtmlLauncher::handleFiles(Lcom/google/gwt/core/client/JavaScriptObject;)(files);
            }
        });

        // Keyboard shortcuts not consumed by libGDX (for example when a toolbar select has focus).
        $doc.addEventListener('keydown', function (event) {
            if (event.target && /^(INPUT|SELECT|TEXTAREA)$/.test(event.target.tagName)) return;
            if (event.key === 'f' || event.key === 'F') {
                event.preventDefault();
                self.@com.atlasviewer.client.HtmlLauncher::fitView()();
            } else if (event.key === '0') {
                event.preventDefault();
                self.@com.atlasviewer.client.HtmlLauncher::actualSizeView()();
            }
        });

        $wnd.atlasViewerShowToast = function (text, warn) {
            var toast = byId('toast');
            byId('toast-text').textContent = text;
            toast.classList.toggle('warn', !!warn);
            toast.classList.add('visible');
            if ($wnd.atlasToastTimer) clearTimeout($wnd.atlasToastTimer);
            $wnd.atlasToastTimer = setTimeout(function () {
                toast.classList.remove('visible');
            }, warn ? 9000 : 11000);
        };
    }-*/;

    private native void installJavascriptApi() /*-{
        var self = this;
        $wnd.atlasViewer = {
            getDebug: function () {
                try { return JSON.parse(self.@com.atlasviewer.client.HtmlLauncher::debugJson()()); }
                catch (e) { return { error: String(e) }; }
            },
            getUi: function () {
                try { return JSON.parse(self.@com.atlasviewer.client.HtmlLauncher::currentUiJson()()); }
                catch (e) { return { error: String(e) }; }
            },
            setPage: function (index) {
                self.@com.atlasviewer.client.HtmlLauncher::pageSelected(I)(index | 0);
            },
            fit: function () { self.@com.atlasviewer.client.HtmlLauncher::fitView()(); },
            actualSize: function () { self.@com.atlasviewer.client.HtmlLauncher::actualSizeView()(); },
            zoom: function (factor) {
                self.@com.atlasviewer.client.HtmlLauncher::zoomBy(F)(factor || 1);
            },
            open: function () { $doc.getElementById('file-input').click(); },
            getStartupError: function () { return $wnd.atlasViewerStartupError || null; }
        };
    }-*/;

    private native void updateUi(String json) /*-{
        var state;
        try { state = JSON.parse(json); } catch (e) { return; }
        var doc = $doc;
        function byId(id) { return doc.getElementById(id); }
        var empty = byId('empty-state');
        var pageControl = byId('page-control');
        var pageSelect = byId('page-select');
        var statusLeft = byId('status-left');
        var hover = byId('hover-info');
        var statusRight = byId('status-right');

        if (!$wnd.atlasViewerUiState) {
            $wnd.atlasViewerUiState = {
                revision: -1,
                errorRevision: -1,
                pageSignature: '',
                warnedRevision: -1
            };
        }
        var ui = $wnd.atlasViewerUiState;

        if (state.revision !== ui.revision) {
            ui.revision = state.revision;
            byId('toast').classList.remove('visible');
            if (state.hasModel) {
                var missing = 0;
                for (var i = 0; i < state.pages.length; i++) if (state.pages[i].missing) missing++;
                if (missing > 0 && ui.warnedRevision !== state.revision) {
                    ui.warnedRevision = state.revision;
                    if (!state.error) {
                        $wnd.atlasViewerShowToast(missing === 1
                            ? 'One page texture is missing. Use Open files… to add the missing image; regions are still shown.'
                            : missing + ' page textures are missing. Use Open files… to add them; layout overlays are still shown.', true);
                    }
                }
            }
        }

        if (state.errorRevision !== ui.errorRevision) {
            ui.errorRevision = state.errorRevision;
            if (state.error) {
                byId('toast').classList.remove('warn');
                $wnd.atlasViewerShowToast(state.error, false);
            }
        }

        $doc.body.classList.toggle('is-busy', !byId('fatal-overlay').classList.contains('visible')
            && !!(state.busy || state.loading));
        byId('busy-text').textContent = state.busyText || 'Decoding files…';
        empty.classList.toggle('hidden', !!state.hasModel);
        pageControl.classList.toggle('hidden', !state.hasModel);
        if (state.hasModel) {
            byId('status-left').textContent = (state.source ? state.source + '  ·  ' : '') + state.pageInfo;
        } else {
            byId('status-left').textContent = 'No atlas loaded';
        }
        byId('hover-info').textContent = state.hoverInfo || '';
        byId('size-warning').classList.toggle('hidden', !state.sizeMismatch);

        var pageSig = state.pages.map(function (p) {
            return p.name + ':' + (p.missing ? 1 : 0) + ':' + p.regions;
        }).join('|');
        if (pageSig !== ui.pageSignature) {
            ui.pageSignature = pageSig;
            pageSelect.innerHTML = '';
            for (var p = 0; p < state.pages.length; p++) {
                var option = doc.createElement('option');
                option.value = String(p);
                option.textContent = (p + 1) + '. ' + state.pages[p].name
                    + (state.pages[p].missing ? '  (missing)' : '')
                    + '  ·  ' + state.pages[p].regions;
                pageSelect.appendChild(option);
            }
        }
        if (state.hasModel) {
            pageSelect.value = String(state.currentPage);
            byId('status-right').textContent = state.pageCount + ' page'
                + (state.pageCount === 1 ? '' : 's') + '  ·  '
                + state.totalRegions + ' regions';
        } else {
            byId('status-right').textContent = '';
        }
        if (state.hasModel) {
            doc.title = (state.source || 'Atlas') + ' — Atlas Viewer';
        } else {
            doc.title = 'libGDX Atlas Viewer';
        }
    }-*/;

    private native int countFiles(JavaScriptObject files) /*-{
        return files && files.length ? files.length : 0;
    }-*/;

    private native JavaScriptObject getFile(JavaScriptObject files, int index) /*-{
        return files[index];
    }-*/;

    private native String fileName(JavaScriptObject file) /*-{
        return (file && file.name) ? String(file.name) : 'file';
    }-*/;

    private native void readAtlasFile(JavaScriptObject file, int id) /*-{
        var self = this;
        var name = (file && file.name) ? String(file.name) : 'atlas';
        var reader = new FileReader();
        reader.onload = function (event) {
            try {
                self.@com.atlasviewer.client.HtmlLauncher::onAtlasRead(ILjava/lang/String;)(id, String(event.target.result));
            } catch (e) {
                self.@com.atlasviewer.client.HtmlLauncher::onFileError(ILjava/lang/String;)(id, 'Could not read ' + name + ': ' + e);
            }
        };
        reader.onerror = function () {
            self.@com.atlasviewer.client.HtmlLauncher::onFileError(ILjava/lang/String;)(id, 'Could not read ' + name + '.');
        };
        reader.readAsText(file);
    }-*/;

    private native void readImageFile(JavaScriptObject file, int id) /*-{
        var self = this;
        var name = (file && file.name) ? String(file.name) : 'image';
        var url = null;
        try {
            url = URL.createObjectURL(file);
        } catch (e) {
            self.@com.atlasviewer.client.HtmlLauncher::onFileError(ILjava/lang/String;)(id, 'Could not read ' + name + ': ' + e);
            return;
        }
        var image = new Image();
        var finished = false;
        var cleanup = function () {
            if (finished) return;
            finished = true;
            try { URL.revokeObjectURL(url); } catch (ignored) {}
        };
        image.onload = function () {
            cleanup();
            try {
                self.@com.atlasviewer.client.HtmlLauncher::onImageLoaded(ILjava/lang/String;Lcom/google/gwt/dom/client/ImageElement;)(id, name, image);
            } catch (e) {
                self.@com.atlasviewer.client.HtmlLauncher::onFileError(ILjava/lang/String;)(id, 'Could not prepare ' + name + ': ' + e);
            }
        };
        image.onerror = function () {
            cleanup();
            self.@com.atlasviewer.client.HtmlLauncher::onFileError(ILjava/lang/String;)(id, 'Could not decode image ' + name + '. Is it a supported image format?');
        };
        image.src = url;
    }-*/;
}