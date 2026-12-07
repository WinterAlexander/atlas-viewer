# libGDX Atlas Viewer

A browser-based libGDX application (shared core + GWT backend) for inspecting **libGDX texture atlases**.
Select an `.atlas` file together with its page textures and every packed region is drawn as a colored
rectangle with its name in the top-left corner.

The app is an entirely static web build: input files are read locally in the browser, nothing is uploaded.

![Atlas Viewer screenshot](docs/screenshot-basic.png)

## Features

- **Single and multi-page atlases** – page selector, per-page region grouping, texture lookup by
  file name (including directory prefixes in the atlas).
- **Every libGDX text-atlas region field**:
  - `xy` / `size`, and the newer `bounds` / `offsets` spellings
  - `orig` / `offset` whitespace trimming data, shown in the hover details
  - `rotate: true`, `90`, `180`, `270`, with the packed footprint used for the overlay
  - `index` (animation frames are labelled `name [0]`, `name [1]`, …)
  - unknown extra fields such as `split` and `pad` are parsed and shown in the hover details
- **Page metadata** – `format`, `filter`, `repeat`, `pma`; filters and wrapping are applied where the
  browser's WebGL implementation allows. The page info bar shows the values from the atlas.
- **Missing textures** – the atlas layout is still displayed over a checkerboard, with a clear warning
  and an option to add the page images later.
- **Navigation** – scroll to zoom around the cursor, drag to pan, and keyboard shortcuts for
  fit/actual size. The toolbar intentionally has no zoom buttons or hints.
- **Labels** – every region is labelled; labels scale down to fit small regions.
- **Hover / selection** – inspect bounds, rotation, original size, offsets, splits and padding.
- Robust handling of real-world atlases with negative coordinates and regions that bleed a pixel past
  the page edge.
- If a page texture's real dimensions differ from stale atlas metadata, the viewer displays the image
  at its true size so regions stay aligned, and shows a red “image size differs from atlas” status
  warning only for that page.
- File names are matched case-insensitively by base name; a one-page atlas with one selected image also
  accepts an arbitrarily named image.

## Build the web app

Requirements: **JDK 17** (GWT 2.11 needs Java 11+), Python 3 for serving, and internet access for the
first Gradle dependency download.

```bash
export JAVA_HOME=/usr/lib/jvm/java-17-openjdk   # adjust for your system
./gradlew :html:dist
```

The static site is written to `html/build/dist`. Serve it over HTTP (GWT does not work from `file://`):

```bash
python3 -m http.server 8080 --directory html/build/dist
```

Then open <http://localhost:8080/>.

## Deploy to GitHub Pages

The included workflow `.github/workflows/pages.yml` builds and deploys the site on every push to
`main`. To enable it:

1. Make the repository public (or use a plan that supports Pages for private repositories).
2. Open **Settings → Pages** and set **Build and deployment → Source** to **GitHub Actions**.
3. Push to `main` or run the workflow manually.

The site will be available at `https://<user>.github.io/atlas-viewer/`. All asset URLs are relative,
so project-page subpaths work without configuration.

Click **Open files…** and select the `.atlas` file plus **all** of its page images. For a multi-page
atlas, select every image in the same dialog (or add the missing ones later by selecting only images).
You can also drag and drop the files anywhere on the page.

### Troubleshooting local loads

- **Do not open `html/build/dist/index.html` directly from disk.** Browsers block the GWT asset
  requests for `file://` URLs. Always serve the `html/build/dist` folder over HTTP as shown above.
  The app now detects this and shows an explicit error instead of waiting indefinitely.
- **WebGL is required.** If hardware acceleration/WebGL is disabled, the app shows a startup error.
- If a build was just replaced, do a hard reload (`Ctrl+Shift+R` / `Cmd+Shift+R`) so the browser does
  not keep an old GWT cache.
- Large page textures are decoded with browser object URLs, not base64, and the busy indicator shows
  `Decoding files… N / M`. If decoding makes no progress for 30 seconds, the app cancels the wait and
  surfaces an error instead of spinning forever.
- If the canvas starts but texture upload fails, the error is written to the status/toast and the
  renderer keeps running.

### Controls

| Input | Action |
| --- | --- |
| Mouse wheel | Zoom around the cursor |
| Drag | Pan |
| Click a region | Select and show details in the status bar |
| `F` | Fit page |
| `0` | Actual size (1:1) |
| `[` / `]` or PageUp/PageDown | Previous / next atlas page |

## Tests

### Core tests

```bash
./gradlew :core:test
```

Covers the atlas parser (all page/region fields, multi-page parsing, malformed input) and the
viewport-fit/zoom/pan transform maths. When a MakerKing checkout is available, an optional
integration test parses all 145 `.atlas` files in `client/assets` (6,504 regions).

### Browser end-to-end tests

The GWT build is exercised in headless Chromium with Playwright. The test suite verifies:

- initial UI, file picker, rendering pixels, labels, hover hit-testing
- rotation, animation indices, split/pad extras, non-ASCII names, out-of-bounds regions
- zoom buttons, wheel zoom, drag pan, page switching via the toolbar, responsive resize/mobile layout
- multi-page texture matching by basename and path
- missing textures, adding page images later, warnings
- stale atlas page-size metadata: the real texture dimensions are used and rectangles stay aligned
- premultiplied alpha against an equivalent straight-alpha fixture
- malformed atlases, selecting multiple atlases, and selecting images before an atlas
- startup failures: WebGL disabled and opening the build via `file://` show actionable errors
- real MakerKing atlases (object thumbnails, wide background layers with out-of-bounds regions,
  an NPOT page with mipmap/repeat downgrade handling, and the 403-region menu atlas)
- no uncaught browser errors and no failed HTTP requests

```bash
npm install
npm run test:web
```

The test script starts its own static HTTP server. It uses the system Chromium at `/usr/bin/chromium`
by default; set `CHROMIUM_PATH` to override, `MAKERKING_ASSETS` to point at another MakerKing
installation, and `SHOT_DIR` to change where screenshots are written (default: a temporary directory).
Build `:html:dist` first.

Screenshots from the latest run are written to the chosen output directory. The web suite was run
against the bundled fixtures and MakerKing assets at `~/git/MakerKing/client/assets`.

### Desktop helper

A small LWJGL3 launcher is included for local debugging and for producing deterministic screenshots:

```bash
./gradlew :desktop:run --args="\
  --atlas /path/to/atlas.atlas \
  --textures /path/to/page.png \
  --screenshot /tmp/atlas.png --frames 12"
```

It accepts `--atlas` and `--textures` (multiple paths separated by `:`), or positional arguments.
The shared UI is the same core renderer; the browser app is the primary target.

## Project layout

```
core/            shared libGDX app, atlas parser, rendering and view maths
desktop/         optional LWJGL3 launcher / screenshot helper
html/            GWT module, launcher, file picker and DOM UI
html/webapp/     index.html, CSS, icons
assets/fonts/    generated BMFont used for region labels
test-fixtures/   generated atlases + images covering every atlas feature
tools/           font and fixture generators
tests/           Playwright end-to-end suite
```

The region-label BMFont was generated from DejaVu Sans Bold (free license) by
`tools/generate_font.py`; it contains white glyphs with a baked dark outline for readability over
arbitrary artwork.

## Notes and limitations

- libGDX's own atlas format is the plain-text `.atlas` format. JSON atlas files are not a libGDX
  texture-atlas format and are rejected with a parse error.
- WebGL 1 cannot use mipmaps or repeat wrapping on non-power-of-two textures. The viewer detects
  this and falls back to linear/nearest filtering or clamped wrapping. The fallback is listed in the
  debug API, but is not shown in the status bar. Page size metadata and all region geometry remain exact.
- Textures are decoded by the browser, so the actual uploaded format is the image's RGBA data; the
  atlas `format` field is metadata and is shown in the page info.
- When page metadata disagrees with the actual PNG size, the PNG size wins for layout and alignment.
  A red “image size differs from atlas” status warning appears for affected pages.