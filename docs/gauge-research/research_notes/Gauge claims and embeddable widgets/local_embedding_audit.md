# Local embedding audit: can a gauge be embedded standalone, and what does that mean for a modern gauge widget?

Scope: read-only audit of Q:/src/stylebi (community edition). No builds or runs. All paths are relative to Q:/src/stylebi unless noted. Line numbers were taken from grep or Read output at audit time. "Unverified" means the code alone did not settle it. The task said no web research, and none was done, so citations are file:line rather than URLs.

Note: web/CLAUDE.md and core/CLAUDE.md only list "elements" and "viewer-element" as projects (web/CLAUDE.md:5-10). They are not separate source directories. Both are extra `ng build` targets over `projects/portal` (web/angular.json:346-438 "elements", 440-531 "viewer-element"; entry points `projects/portal/src/main-elements.ts` and `main-viewer-element.ts`).

## 1. What custom elements exist, what inputs they take, and can they embed a single assembly?

### Takeaway
Two custom elements exist. `<inetsoft-viewer>` embeds a whole viewsheet. `<inetsoft-chart>` embeds ONE named assembly, but the client component is hard-wired to charts (`VSChartModel`, `<vs-chart>`). A gauge cannot be embedded standalone today without either (a) a new element or generalising `EmbedChartComponent`, or (b) wrapping the gauge in a viewsheet and using `<inetsoft-viewer>`. The server side of "single assembly" is mostly assembly-type-agnostic, but the size handling is chart-only.

### Cited Findings
- `inetsoft-chart` is registered in `web/projects/portal/src/main-elements.ts:40-41` (`createCustomElement(EmbedChartComponent…)`, `customElements.define("inetsoft-chart", …)`). It is the only element in that bundle.
- `inetsoft-viewer` is registered in `web/projects/portal/src/main-viewer-element.ts:168` (`customElements.define("inetsoft-viewer", embedViewer)`). `EmbedToken` is provided as `true` there (about line 200), which makes `ContextProvider` report embed mode.
- `<inetsoft-chart>` inputs: only `url` (`web/projects/portal/src/app/embed/chart/embed-chart.component.ts` `@Input() url`, about line 117 in the raw file). The url is `[global|user/<owner>]/<dashboard path>/<assemblyName>`. The last path segment is the assembly name and the rest is the dashboard path. The matcher is `embed/chart/embed-chart-url-matcher.ts:23-60`, e.g. `url.slice(1, url.length - 1)`. Query-string params are forwarded as viewsheet parameters (embed-chart.component.ts:206 `queryParams = tree.queryParams`, and the loop near line 450).
- `<inetsoft-viewer>` inputs: `url` (embed-viewer.component.ts:71) and booleans `globalLoadingIndicator`, `hideLoadingIndicator`, `hideMiniToolbar`, `hideToolbar`, `scale` (lines 73-116). The defaults are `hideToolbar=true`, `hideMiniToolbar=true`, `globalLoadingIndicator=true` and `scale=false` (lines 118-122). `isTrue` accepts `true`, `"true"` and `""` (line 262). `scale` sets query param `__scaleToScreen__=true` (line 168-170). `disableParameterSheet=true` is always set (line 166). Other query params from the url are forwarded (lines 172-180). Pinned by `embed-viewer.component.spec.ts` ("has the embed defaults" 107, "scales the viewer to the screen only when scale is set" 154).
- The viewer renders a whole `<viewer-app [embedViewer]="true">` (embed-viewer.component.html:23-37). There is no input to select a single assembly.
- Chart-only on the client: `EmbedChartComponent.processAddVSObjectCommand` ignores every command whose `name != assemblyName` (embed-chart.component.ts:314-318) and casts the model to `VSChartModel`. The template renders only `<vs-chart>` (embed-chart.component.html:31). `isMiniToolbarVisible` also checks `objectType == "VSChart"` (embed-chart.component.ts about line 370).
- Server side of "embed assembly": `OpenViewsheetEvent.embedAssemblyName` / `embedAssemblySize` (core/src/main/java/inetsoft/web/viewsheet/event/OpenViewsheetEvent.java:422-436, 501-502). `CoreLifecycleService.java:3248-3258` only checks `vs.containsAssembly(name)` and stores an `EmbedAssemblyInfo` (core/.../web/embed/EmbedAssemblyInfo.java, name + size). It does not restrict by type, so a gauge name would be accepted. `OpenViewsheetController.java:175-179` sends `EmbedErrorCommand` on failure.
- Refresh filtering is generic: `CoreLifecycleService.java:1588-1593` returns early for any assembly whose name is not the embedded one. But the sizing branch is chart-only: `if(info instanceof ChartVSAssemblyInfo) { setMaxSize(embedSize); setPixelSize(embedSize) }` (CoreLifecycleService.java:1595-1602). A gauge would keep its designed pixel size and ignore the element size.
- Other embed-mode gates are chart-flavoured: `VSChartRefreshService.java:86`, and the axes, legends and titles visibility services (e.g. `VSChartAxesVisibilityService.java:145`). Data refresh is skipped when embedded (`CoreLifecycleService.java:2387`, `2456`, `2480`). Scale-to-screen is explicitly disabled for single-assembly embeds (`CoreLifecycleService.java:586`).
- Build output names: gulp concatenates polyfills, scripts and the rebundled `main-*.js` into `app/elements.js` (web/gulp/elements.js:85-90) and produces `app/elements.css` from `projects/portal/src/elements.scss`; the viewer equivalents are `viewer-element.js` and `viewer-element.css` (gulp/viewer-element.js). These are classic scripts, not ES modules (gulp/elements.js:36-48, `verifyClassicScriptBundle`).
- The whole portal bundle is pulled in. Both `angular.json` targets use `projects/portal/tsconfig.app.json` and `projects/portal/src/styles.scss`, with stompjs, acorn and tern, plus the ai-assistant UMD, as global scripts (angular.json:376-390, 470-484). A tiny gauge widget would ship that same runtime unless a third, slim entry point is added. Bundle size is not measured here (unverified).
- No other `createCustomElement` or `customElements.define` calls exist in `web/projects` (grep). There is no gauge, KPI or generic-assembly element.

### Inferences
- Embedding "just the gauge" today means authoring a one-gauge viewsheet and embedding it with `<inetsoft-viewer>`. The viewer sizes the host element to the assembly bounds unless `scale` is set (see Q3), so a one-gauge dashboard is workable but heavy.
- A first-class `<inetsoft-gauge>` (or `<inetsoft-assembly>`) would reuse the `EmbedChartComponent` pattern. It would send `embedAssemblyName` and `embedAssemblySize`, filter commands by name, and the server would need a size branch for `GaugeVSAssemblyInfo` (or just use the client size).

### Gaps
- Attribute-to-input mapping (`global-loading-indicator`, `hide-toolbar`) is Angular Elements' standard kebab-case convention. The repo has no doc or test that spells it out, so it is unverified in this repo. No user-facing embedding docs were found in the repo (grep for "inetsoft-viewer" and "inetsoft-chart" hits only `.claude/angular-ui.md`, CLAUDE.md, docs/superpowers/specs/lookfeel/*.md and build config).

## 2. Auth, theming, sizing, transparent background and CSS isolation

### Takeaway
Auth is cookie/session based, bootstrapped through global JS functions on `window`. There is no shadow DOM; isolation is by CSS selector prefixing to the host tag. The element CSS is built as a nested `inetsoft-chart { … }` / `inetsoft-viewer, #inetsoft-viewer-overlay { … }` rule, so clashes with a host page are limited but not zero. Dark mode is a per-viewsheet design property, not driven by the host page. Sizing is 100% of the host for the chart element, and content-derived for the viewer.

### Cited Findings
- Auth/bootstrap helpers in `web/projects/portal/src/main-base-element.ts`:
  - `window.inetsoftLogin(user, pass)` sends Basic auth via `fetch` (line 31-49). The `fetch` has no `credentials` option, so it defaults to same-origin.
  - `window.inetsoftSSOLogin(options)` (51-66).
  - `window.checkInetsoftConnection(options, logError)` (91-105).
  - `window.inetsoftConnected` is a `BehaviorSubject(false)` (29).
  - Both entry files call `checkInetsoftConnection(null, false)` on load (main-elements.ts:48, main-viewer-element.ts:223).
  - The base URL comes from an `<inetsoft-base href>` element, or else `<base href>` (main-base-element.ts:71-86 and embed-element.config.ts:37-40, 70).
  - Both embed components wait for `inetsoftConnected` and show an error after 1s (chart, embed-chart.component.ts:226-231) or 2s (viewer, embed-viewer.component.ts:194-200) with "InetSoft client not connected".
- Interceptors: CSRF, X-Requested-With, SSO heartbeat and `BaseUrlInterceptor` (prefixes relative URLs with the token base href; embed-element.config.ts:71-76 and common/services/base-url-interceptor.ts:31-37). Live updates use STOMP at `../vs-events` with a `customElement` flag (common/viewsheet-client/viewsheet-client.service.ts:97-106).
- Cookie `SameSite` follows the server property `same.site` (default Lax). `SameSite=None; Secure` is set only if `isSecurityAllowIframe()` or `same.site=none` (core/.../web/security/CSRFFilter.java:115-125, DefaultAuthorizationFilter.java:184-187, BasicAuthenticationFilter.java:186-189). Grep for `cors`, `allowedOrigins`, `frame-ancestors` and `X-Frame` in core/src/main and server/src/main found no CORS configuration, so cross-origin embeds rely on cookies and the host being same-site or on `same.site=none` (grep only, absence not proven).
- Isolation: no `attachShadow` or `ViewEncapsulation.ShadowDom` anywhere in `web/projects` (grep). The custom elements render in light DOM with Angular emulated encapsulation. `ShadowDomService` (embed/shadow-dom.service.ts:31-60, spec shadow-dom.service.spec.ts) only handles the case where a HOST page puts the element inside its own shadow root: it re-registers `SharedStylesHost` for that root and, if no element is outside a shadow root, removes `document.head` as a style host.
- CSS scoping: `projects/portal/src/elements.scss:19` wraps the whole concatenated sheet in `inetsoft-chart { @import … }`. `viewer-element.scss:19` wraps it in `inetsoft-viewer, #inetsoft-viewer-overlay {…}`. The gulp tasks rewrite `inetsoft-chart :root` and `inetsoft-chart body` to just `inetsoft-chart` (gulp/elements.js:118-119) and the viewer equivalents (gulp/viewer-element.js:106-109). `@font-face` is lifted with `@at-root` (gulp/elements.js:110). Token overrides (`--inet-input-border-color`, `--inet-control-edge-*`) are reset on the host (elements.scss:22-27).
- Residual clash risks (from the code, not from a browser test): (a) the Angular production build still emits component styles into `document.head` (the ShadowDomService comment confirms this); (b) `#inetsoft-viewer-overlay` is appended to `document.body` as a fixed 100vw×100vh div (embed-viewer.component.ts:301-309, viewer-element.scss `#inetsoft-viewer-overlay {position: fixed; width:100vw; height:100vh…}`), and its pointer-events behaviour was not read (unverified); (c) global `<script>` tags for stomp, acorn and tern are attached to `window`.
- Sizing, chart element: `.viewer-root {width:100%; height:100%}` (embed-chart.component.scss:19-24). On open, the element measures `viewerRoot.offsetWidth/Height` and sends them as `embedAssemblySize` (embed-chart.component.ts:306-313, 440-446). `(resized)="onResize()"` is wired in the template (embed-chart.component.html line about 27) via `ResizedDirective`.
- Sizing, viewer element: `<div class="embed-viewer" [style.width.px]="width" [style.height.px]="height">` (embed-viewer.component.html:19-22) where `width` and `height` come from `onViewerSizeChanged`. The viewer app emits the bounding box of all assemblies (viewer-app.component.ts:3991-4019). With `scale=true` the layout is scaled to the host and `width` is null in fit-to-width mode.
- Transparent background: the gauge `div.vs-object` takes `style.background` from `model.objectFormat.background` (vs-gauge.component.html:20) and border and radius from the object format. A "no fill" format should render transparent, but I found no embed-specific transparency switch (unverified for the viewer's outer `viewer-root` background).
- Theming: dark/modern state is `vizModern`/`vizDark`/`vizDensity` on every `VSObjectModel`, derived from the assembly's own provenance mark (`VizContext.of(info)`, core/.../uql/viewsheet/internal/VizContext.java:107-110; applied in VSObjectModel.java:103-105; TS `web/.../vsobjects/model/vs-object-model.ts:83`, "never true unless vizModern is true"). `<inetsoft-chart>` applies them as classes `viz-modern`, `viz-dark` and `viz-density-*` on its root (embed-chart.component.html:23-27). The org gate only stamps new assemblies; the mark decides how they render (VizContext.java comment). No `prefers-color-scheme` media query exists in web/projects scss or ts (grep), so dark mode never follows the host page or OS.
- Reusable theming surface for a client widget: CSS custom properties in `_viz-tokens.scss` (referenced from `VSObjectChromeDefaults.java` javadoc, e.g. `--border-default`, `--surface-canvas`, `--dark-surface-default`, `--inet-viz-selected-border-modern`/`-dark`). The Java side mirrors them as constants: `VSObjectChromeDefaults.objectBorderColor/pageBackgroundCss/cardBackgroundCss(ctx)` (core/.../uql/viewsheet/internal/VSObjectChromeDefaults.java:54, 73-80, 83-90). I did not open `_viz-tokens.scss` itself, so exact token names for gauge-relevant colors are unverified.
- The server gauge renderer does NOT consult `VizContext` (grep of `report/gui/viewsheet/gauge/*.java` for VizContext, vizMark, isDark returned nothing). The existing image gauge therefore ignores light/dark modern theming apart from the background colour applied by the DOM `div`.

### Inferences
- A client-side SVG widget could take `vizDark`/`vizModern` from the existing model and style via CSS variables on `.viz-dark`. To honour a host dashboard's own theme it would need a new input (a `theme` attribute or inherited CSS custom properties), since nothing follows `prefers-color-scheme` now.
- CSS leakage: the nested-selector approach limits rules to descendants of `inetsoft-chart` and `inetsoft-viewer`. A new tag name would need its own `elements.scss` wrapper and gulp rewrite tasks, or else a shadow root.

### Gaps
- Whether `inetsoftLogin`'s Basic-auth `fetch` stores a session cookie for a cross-origin host (no `credentials: "include"` is set in main-base-element.ts:32-37). I did not test it, and it looks unlikely to work cross-origin.
- Whether `getAssemblyImage` `<img>` requests carry the session cookie on a cross-site host depends on `same.site` / `isSecurityAllowIframe` settings (see above). Not tested.
- I did not open the compiled `elements.css`, so the true residual global rules (if any, e.g. un-nested `@keyframes`, `@font-face`) are unverified.

## 3. How a gauge renders in the viewer (also in the embedded viewer): image URL, resize, DPR, caching, refresh

### Takeaway
The embedded `<inetsoft-viewer>` renders gauges exactly like the portal viewer. It uses the same `VSGauge` component, which shows an `<img>` pointing at `getAssemblyImage`. The URL embeds the model's design-time pixel size and `genTime`. There is no devicePixelRatio handling for gauges. Resize only produces a new image if the whole viewsheet is re-laid out on the server (scale-to-screen mode).

### Cited Findings
- `VSGauge.getSrc()` builds `linkUri + "getAssemblyImage/" + byteEncode(runtimeId) + "/" + byteEncode(absoluteName) + "/" + getWidth(false) + "/" + getHeight(false) + "?" + model.genTime` (web/projects/portal/src/app/vsobjects/objects/output/gauge/vs-gauge.component.ts:102-109). `getWidth(false)` is `objectFormat.width` minus border margins and padding (lines 78-100). It is a template `<img [src]="src">` inside `@if (vsInfo?.linkUri)` (vs-gauge.component.html:47-54). There is a `loading` flag, set when `src` changes (ts:64-76).
- The viewer uses the same component. `embed-viewer` hosts `<viewer-app>`, which instantiates the standard vsobjects. There is no embed-specific gauge code (grep for gauge in `web/projects/portal/src/app/embed` returned nothing).
- Layout sizes come from the server: the model's `objectFormat` width and height (VSObjectModel), not the DOM size. The image is placed in `div.vs-object` with `top/left/width/height` from `objectFormat` and `position:absolute` in viewer mode (vs-gauge.component.html:19-30).
- Resize path: `ViewerAppComponent.onViewerRootResizeEvent` triggers `onViewerRootResize()` only if `scaleToScreen` is true (viewer-app.component.ts:1124-1131). `onViewerRootResize` debounces 300ms then calls `refreshViewsheet(false, true)` (viewer-app.component.ts:3816-3845). The server re-lays out, sends new `objectFormat` sizes, and Angular rebuilds `src` with new width and height, so the image is re-requested. Without `scale`, the host element resize does not re-request anything; the viewer just reports its bounding box (4019). Server side, scale-to-screen is skipped when an assembly-embed is active (CoreLifecycleService.java:586).
- No DPR handling for the gauge. Grep for `devicePixelRatio` in `web/projects` hits only chart-area/chart-tool/chart-axis-area, not vsobjects/gauge. The raster path renders at 72 dpi (`final int dpi = 72;` AssemblyImageService.java:621; `VSUtil.getImageBytes(image, dpi)` line 730). The chart branch uses `scale = 2` for hi-dpi (line 626), the gauge branch has no equivalent. For SVG-faced gauges this is irrelevant (vector), for PNG faces it means blur on retina.
- SVG vs PNG for gauges today: `AssemblyImageService.processGetAssemblyImage1` (lines 684-691) first calls `getGaugeSVG(...)` and falls back to `getGaugeImage(...)` (PNG) only when it returns null. `getGaugeSVG` returns null unless the face is a `DefaultVSGauge` (AssemblyImageService.java:1053-1060). Faces extending `DefaultVSGauge`: Eighth, Full, Half, Quarter, RotatedFull, RotatedQuarter, Sector (report/gui/viewsheet/gauge/*.java). `BulletGraphGauge` extends `VSGauge` directly (BulletGraphGauge.java:38), so it is PNG. Content type switches accordingly (`image/png` vs `image/svg+xml`, AssemblyImageService.java:1222-1225). So "gauge = server PNG" is only partly true: most faces already return an SVG document, but the browser shows it through `<img>`.
- Caching: URL cache-busting is `?genTime`, where `genTime` is stamped when the model is constructed (VSObjectModel.java:239, getter 516). The 4-param route `GetMapping("/getAssemblyImage/{vid}/{aid}/{width}/{height}")` (GetImageController.java:121) ignores the query string. `processImageRenderResult` sets only Content-Type, optional gzip (AssemblyImageService.java:1204-1238) and a `Retry-After` for pending charts (1209-1212). No Cache-Control, ETag or Expires is set there. The only global no-store interceptor is mapped to `/api/**` (WebConfig.java:143, CacheInterceptor.java:35-40), and `getAssemblyImage` is not under `/api`, so caching is left to browser heuristics (unverified in a live browser). `vs-gauge.component.spec.ts:198` pins "should have different src url when model changes" via `genTime`.
- The `{genTime}/{svg}` path variant is chart-only: `GetMapping("/getAssemblyImage/{vid}/{aid}/{width}/{height}/{maxWidth}/{maxHeight}/{aname}/{index}/{row}/{col}/{genTime}/{svg}")` (GetImageController.java:172) plus `?noanim`. It ends in `processGetAssemblyImageInHostScope(... svg ...)`, which accepts any assembly type, but the gauge component never calls it.
- Refresh intervals: the viewer app, not the gauge, drives polling. `updateEnabled` and `touchInterval` arrive in `SetViewsheetInfoCommand`. `setServerUpdateInterval` runs a heartbeat every `touchInterval` seconds (default 60s) that sends `TouchAssetEvent(update=true)` with the root size (viewer-app.component.ts:1546-1570; set at 3301-3306). The server re-executes and the models arrive with a new `genTime`, so the `<img>` URL changes and re-loads. There is no per-gauge poll. In `<inetsoft-chart>` the same logic exists (embed-chart.component.ts, `processSetViewsheetInfoCommand`, about lines 119-132), but it is only a touch, and `refreshData` is skipped for embeds (CoreLifecycleService.java:2456).
- Error/loading: `(load)="loaded(true)" (error)="loaded(false)"` on the `<img>`; `vs-loading-display` shows while loading (html:47-61).

### Inferences
- Every data refresh reloads the whole image, so a gauge cannot animate from the old value to the new one (a new `<img>` replaces the old). Smooth transitions, count-up and hover would need client rendering.
- A server-rendered widget in a host dashboard that resizes cells fluidly will either blur (PNG, no DPR) or stay at design size (SVG as `<img>` with fixed width/height). Only `scale` mode forces a re-render at the new size, and it costs a server round trip plus a 300ms debounce.

### Gaps
- Whether a browser actually caches `getAssemblyImage` responses (no cache headers, so heuristics apply). Not tested.
- Which faces are in each class is from file names; the registered face ids per class (`gauge.xml`) were not enumerated.

## 4. Other output paths: PNG, PDF, email and HTML exports; any SVG route a client can inline

### Takeaway
All exporters rasterise gauges through the same `VSGauge.getImage(true)` BufferedImage path, even the SVG exporter and PDF. Inlineable SVG is available only through the live `getAssemblyImage` endpoint (and its download variant). The client does not currently inline it.

### Cited Findings
- `AbstractVSExporter.getImage(VSAssembly, Image)` handles `GAUGE_ASSET` by `VSGauge.getGauge(face)`, `VSGauge.setGaugeName(info.getName())` (AbstractVSExporter.java:822-825), then sets `setDrawbg(false)` (884-886, "background should be drawn after shadow") and calls `((VSFloatable) obj).getImage(true)`, a `BufferedImage` (888). The dispatcher calls `writeGauge` at line 1544-1545; abstract at 2676.
- `SVGVSExporter.writeGauge` -> `writePicture(assembly)` (svg/SVGVSExporter.java:206-208). `PDFVSExporter.writeGauge` -> `writePicture` (pdf/PDFVSExporter.java:500-502). `HTMLVSExporter.writeGauge` -> `writePicture` (html/HTMLVSExporter.java:405-407). `CSVVSExporter.writeGauge` is a no-op (excel/CSVVSExporter.java:125-126). So even the "SVG exporter" embeds a raster gauge (via `helper.drawImage`) rather than vector paths. `PNGVSExporter` is in the same package (not read in detail, unverified).
- Email/scheduled output goes through the same exporters (unverified in detail; schedule classes were not read).
- SVG endpoints: `GET /downloadAssemblyImage/{vid}/{aid}/{width}/{height}/{svg}` returns an attachment named `<aid>.svg` or `.png` (GetImageController.java:85-106). `GET /getAssemblyImage/{vid}/{aid}/{width}/{height}` (121-136) currently passes `svg=true` to `processGetAssemblyImage`, so a gauge request already yields SVG for `DefaultVSGauge` faces. The 13-segment variant takes `{svg}` as a path boolean (172-198). A client can fetch the SVG text and inline it with `fetch` plus `innerHTML`, but needs the runtime id and an authenticated session.
- Gauge SVG generation: `DefaultVSGauge.getContentSvg(isShadow)` builds an SVG Graphics2D from the panel SVG, then `fillRanges`, `fillHighlight` (empty hook), `drawTicksAndValues`, and `drawSVGNeedle` (report/gui/viewsheet/gauge/DefaultVSGauge.java:83-117, 153+). `getGaugeSVG` wraps it with `SVGSupport.transcodeSVGImage` (AssemblyImageService.java:1053-1090). Nothing in the gauge package emits animation or element ids (grep for "animat" in `report/gui/viewsheet/gauge` returned nothing), so an inlined SVG would be static.
- `getFaceImage/{type}/{id}` renders 100×100 gauge previews as PNG for the face picker (GetImageController.java:250-296).

### Inferences
- The server SVG is a flattened vector drawing (Batik output), not a data-bearing markup. Inlining gives crisp output but no semantic hooks (no `role="meter"`, no element ids to animate).

### Gaps
- Behaviour of the scheduled and email export of gauges (they should reuse the exporters above), PNG exporter specifics, and font embedding in the Batik SVG were not read.

## 5. Is there a REST or script API for the numbers behind a gauge?

### Takeaway
Not for external hosts, and not in the client model. The numbers exist on the server (`GaugeVSAssemblyInfo` / `RangeOutputVSAssemblyInfo` and the script object), but `VSGaugeModel` exposes only face, padding and hyperlinks, plus the inherited tooltip and annotation strings. I found no REST endpoint that returns an output assembly's value, min, max, ranges or target.

### Cited Findings
- `VSGaugeModel` fields: `hyperlinks`, `face`, `padding` only (core/.../web/viewsheet/model/VSGaugeModel.java:79-81; getters 53-62). The TS interface is `{hyperlinks: HyperlinkModel[]; face?: number}` (web/.../vsobjects/model/output/vs-gauge-model.ts). The base `VSOutputModel` adds `defaultAnnotationContent`, `hasOnClick`, `emptyBinding`, `tooltipVisible`, `customTooltipString` (VSOutputModel.java:182-186; TS vs-output-model.ts). `defaultAnnotationContent` = "binding description: formatted value" and is only set when a binding exists (VSOutputModel.java:35-60). So a client can currently read only a formatted string like "Sales: 1,234", not a number. `customTooltipString` is formatted similarly.
- The server has all the numbers. `RangeOutputVSAssemblyInfo` (core/.../uql/viewsheet/internal/RangeOutputVSAssemblyInfo.java) exposes `getDoubleValue` (210), `getMax` (218), `getMin` (227), `getMajorInc` (236), `getMinorInc` (245), `getTarget` (253), `getRanges` (354), `getRangeColors` (386) and `getRangeRenderColors` (414), `isRangeGradient` (261), `getDefaultValueFormat` (514), and the string forms `getMaxValue`, `getMinValue`, `getTargetValue`, `getRangeValues` (49-144, 290). `GaugeVSAssemblyInfo` adds `isLabelVisible`, `getValueFillColor`, and shadow and round-range flags (GaugeVSAssemblyInfo.java:51-120). Binding and format come from `OutputVSAssemblyInfo.getScalarBindingInfo()`, `getFormat()` and `getDefaultFormat()` (used in VSOutputModel.java:25-33, 134-146).
- Script API (server-side only, runs in viewsheet scripts): `GaugeVSAScriptable extends RangeOutputVSAScriptable` (core/.../report/script/viewsheet/GaugeVSAScriptable.java:31). Property list lives in its parent and was not read in full (unverified). Tests: `core/src/test/java/inetsoft/report/script/viewsheet/GaugeVSAScriptableTest.java`.
- REST controllers under `core/.../web/viewsheet/controller` expose open, refresh, touch, bookmarks, calendar, selection, tab, data-tip, images etc. None returns output-assembly values; `OpenViewsheetController` has `api/vs/route-data` only. The grep for `/api/` mappings in this package shows no gauge or output endpoint. `outputValue` appears only in `GaugePropertyDialogService` (composer dialog) and unrelated test code. The values do reach a client only as pixels, as the formatted text above, or in the composer dialog model.
- The existing live-update channel is STOMP commands (`AddVSObjectCommand`, `RefreshVSObjectCommand` carrying the `VSObjectModel`). `EmbedChartComponent` already consumes these (processAddVSObjectCommand/processRefreshVSObjectCommand at embed-chart.component.ts:314-338). Adding numeric fields to `VSGaugeModel` therefore reaches both the portal and the embed with no new endpoint.

### Inferences
- Minimum server change for a client-rendered gauge: extend `VSGaugeModel` (and `vs-gauge-model.ts`) with `value`, `min`, `max`, `majorInc`/`minorInc`, `target`, `ranges[]` + `rangeColors[]`, `rangeGradient`, `formattedValue`, `labelVisible` and the resolved number-format pattern. It is a small constructor change because `info.getDoubleValue()` etc. already exist. Leaving the image path in place for non-modern faces keeps compatibility. The model is re-sent on refresh, so a new value arrives with no extra plumbing.
- An external host (not using the viewsheet runtime) has no supported way to read gauge values today. A new read-only REST endpoint (or a scripted JSON) would be required; it must apply the same security and variable semantics as `OpenViewsheetEvent`. This is a design item, not an existing feature.
- Locale/number formatting is applied server-side (`getInitialFormat`, VSOutputModel.java:134-147; locale override at AssemblyImageService.java:1060-1073). A client widget must receive the formatted string or the pattern, or it will format differently from the image.

### Gaps
- Full list of script properties for gauge (parent `RangeOutputVSAScriptable`); the enterprise tree (`../`) may add endpoints not visible in this community checkout.

## 6. Dark mode and theming reuse

### Takeaway
See Q2. Light/dark is per-assembly (`vizDark`) from a stored provenance mark; the viewer decides via CSS classes (`viz-modern`, `viz-dark`) on the container. Server-rendered gauges ignore it. A client widget can reuse the tokens and `VSObjectChromeDefaults` constants.

### Cited Findings
- `VizContext.of(VSAssemblyInfo)`: `modern = mark != null`, `dark = modern && mark == MODERN_DARK` (VizContext.java:107-110). `VSObjectModel` copies `vizModern`, `vizDark` and `vizDensity` into every model (VSObjectModel.java:103-105; TS vs-object-model.ts:80-85).
- Client class usage: composer canvas (`editable-object-container.component.html:24`, `385`, `417`), layouts, the wizard and the embed chart (embed-chart.component.html:23-27, 55-60) apply `[class.viz-dark]="vsObject.vizDark"`. Several vsobjects components have `.viz-dark` rules (calendar, chart, combo-box, selection, slider, crosstab, image, mini-toolbar scss files listed by grep). `vs-gauge.component.scss` has no viz rules (only image/annotation layout), and `vs-gauge.component.html` does not set the viz classes, so the gauge is not theme-aware on the client at all today.
- Constants/defaults reusable from Java: `VSObjectChromeDefaults` (objectBorderColor, activeIndicatorColor, pageBackground, cardBackgroundCss(ctx): white in legacy and light modern, a lifted dark surface in dark; VSObjectChromeDefaults.java:54-90). Palette helpers: `VSChartPaletteDefaults.activePalette(ctx)` and `directionDown(ctx)` (referenced at VSObjectChromeDefaults.java:~104-120) and traffic-light colors `trafficLightColors(ctx)`.
- No `prefers-color-scheme` handling (grep over web/projects scss and ts, excluding specs, returned nothing). The shell dark mode is a separate server-stored setting (`core/.../web/portal/ShellDarkMode.java`, cookie-based) and only styles the portal shell.
- The `elements` build explicitly keeps "today's edges" and does not take the shell-dark control-edge tokens (elements.scss:22-27, viewer-element.scss:22-27).

### Inferences
- If a modern gauge is built as a new Angular component, adding `[class.viz-modern]`/`[class.viz-dark]` on its root and using `_viz-tokens.scss` variables follows the existing convention. A host dashboard wanting its own theme would need an extra explicit input.

### Gaps
- `_viz-tokens.scss` content and which tokens exist for status colors (good/warn/bad) were not read.

## 7. Existing tests and specs that pin the embedding contract

### Takeaway
Web: nine spec files cover the embed components and the URL matchers. Server: nothing specific to embed-assembly was found; the gauge tests cover the property dialog and script.

### Cited Findings
- `web/projects/portal/src/app/embed/viewer/embed-viewer.component.spec.ts`: embed defaults (107), url -> asset id (132), disables parameter sheet (139), query params (146), `scale` flag (154), no-url behaviour (165), connection and error timing (191-250), removal before connect (251), viewer errors (279), loading indicator (307), overlay container creation and reuse (350-374), sizing and offset (403-431), data tip and downloads (440-470).
- `embed/viewer/embed-viewer-url-matcher.spec.ts`.
- `embed/chart/embed-chart-url-matcher.spec.ts` (global/user scopes, last segment is the assembly name; lines 29-72).
- `embed/chart/embed-chart.component.spec.ts` (connection error 38-117, close before open 118-250, login subscription release 252-298, url without path 299+).
- `embed/chart/embed-chart.component.connection.spec.ts`.
- `embed/chart/embed-chart.route-providers.spec.ts` (root-level providers needed because the element is created via `createCustomElement`; see the comment at main-elements.ts:29-35).
- `embed/shadow-dom.service.spec.ts` (when a host page puts the element in a shadow root).
- `web/projects/portal/src/app/common/viewsheet-client/viewsheet-client.service.spec.ts` (mentions embed; not read in detail).
- Gauge component: `vsobjects/objects/output/gauge/vs-gauge.component.spec.ts` (hyperlinks at 113 and 155; "different src url when model changes" at 198; a test marked "broken test" at 212 for alpha). `vsobjects/action/gauge-actions.spec.ts` (+ snapshot). `composer/dialog/vs/gauge-property-dialog.spec.ts`. `web/projects/portal/src/scss/shell-dark-gauge-faces.spec.ts` (shell-dark wizard preview assets only).
- Java: `core/src/test/java/inetsoft/web/viewsheet/controller/AssemblyImageBackgroundTest.java`, `core/src/test/java/inetsoft/report/script/viewsheet/GaugeVSAScriptableTest.java`, `core/src/test/java/inetsoft/web/composer/vs/dialog/GaugePropertyDialogServiceTest.java`, `GaugeRangeGradientBlendPathTest.java`. No test found for `EmbedAssemblyInfo`, `embedAssemblyName` handling, or the gauge-SVG fallback (grep). No gulp or build test verifies that the elements CSS stays scoped, apart from the `verifyClassicScriptBundle` check on the JS (gulp/elements.js:96-98).

### Gaps
- I did not run the specs, so whether they currently pass is unverified. Untracked planning docs (`docs/superpowers/plans/2026-12-17-modern-gauge-phase1.md`, `docs/gauge-research/*`) contain claims about the gauge pipeline. The ones I cross-checked match the code: gauge-implementation-analysis.md:13 ("VSGaugeModel carries only hyperlinks, padding and the face id"; true, plus the inherited tooltip strings) and the `getContentSvg` reuse claim. One nuance the docs may undersell is that SVG is already the delivered format for most `DefaultVSGauge` faces (Q3).

## 8. Risks for interactive/animated gauges inside the embedded element

### Takeaway
The main risks are structural: refresh replaces the whole model, the element is zoneless, and there is a single global overlay and style environment.

### Cited Findings
- Zoneless: the elements app is created with `createApplication()` and NgZone is a no-op, so field changes from STOMP callbacks schedule no change detection. `EmbedChartComponent` forces `cdRef.detectChanges()` after five command types (embed-chart.component.ts:111-117 comment and subscription in the constructor, `CD_TICK_COMMAND_TYPES`, bug #76903). Another `<inetsoft-chart>` on the same page ticking only refreshes its own view. A new gauge element must copy this pattern, or any animation or value update will stall until something else triggers CD.
- Model replacement on refresh: `processRefreshVSObjectCommand` and `processAddVSObjectCommand` clone and replace the object with the new model (embed-chart.component.ts:314-338). A client animation must diff old to new value inside the component (e.g. an `@Input` setter) to tween rather than re-mount. The `<img>` path cannot (Q3).
- Every command is filtered by assembly name in `EmbedChartComponent`. With several embedded elements on one page, each opens its own viewsheet runtime and STOMP connection (each component provides its own `ViewsheetClientService`, embed-chart.component.ts providers list). Many gauges on a dashboard means many runtimes and sockets; load impact was not measured (unverified).
- Lifecycle bugs are already visible in the chart element: opening and closing races (#77292), a connection-error flag (#77291), the heartbeat touch (`TOUCH_ASSET_URI`, embed-chart.component.ts:~250) that prevents expiry. A gauge element inherits the same server session semantics (the runtime viewsheet expires without touch).
- Interaction hooks present for the image gauge: hyperlink click via `clickHyperlink` and `showHyperlinks`, tooltip via `wTooltip`, data tip and pop-component directives (`VSDataTip`, `VSPopComponent`), and annotations (vs-gauge.component.ts:117-132, html:19-26, 66-80). A client SVG must re-implement or keep this wrapper, or hyperlink, tooltip and data-tip behaviour is lost. `getOpacity()` applies the data-tip alpha to the `<img>` only (ts:134-140).
- Overlays leave the element: `FixedDropdownService`, tooltips and dialogs use `#inetsoft-viewer-overlay` in the viewer element (embed-viewer.component.ts:207-214, 301-309) and the chart root in `<inetsoft-chart>` (embed-chart.component.ts ngAfterViewInit). Gauge hover tooltips inside a host dashboard card with `overflow:hidden` can clip when the container is the element itself.
- Accessibility today: image only, `alt = objectType + " " + name`, `role="img"` (vs-gauge.component.html:49-50). The doc plan mentions `role="meter"` for a client SVG; nothing in the code does this yet.
- Reduced motion: no `prefers-reduced-motion` handling was checked for gauges (unverified; the chart entrance-animation constants live in `AnimationConstants.java`, per project memory, not audited here).

### Gaps
- Performance and memory with N embedded elements on one page; the effect on the 60s default `touchInterval` with many runtimes. Not measurable by reading code.
