# Embedding patterns for single gauge / progress / KPI widgets

Scope note: ~20 tool calls. Official docs were fetched where possible. Several targeted fetches failed (Tremor source 404, Power BI "embed visual" 404, QuickChart gauge doc 404, Material 3 specs page returned only the title). Those items are in the Gaps sections. Nothing below is from memory unless labelled.

## 1. Embedding mechanisms in current platforms and how they handle theming, sizing, interactivity, security, export and offline

### Takeaway
Platforms now ship all three patterns. Web components (Tableau `<tableau-viz>`, Metabase `<metabase-question>`) are the current direction for embedding a single object. Metabase has deprecated signed iframe "static embedding" in favour of "guest embeds". Grafana's single-panel route is still the iframe (`d-solo`). Images are the only reliable option for email, PDF and offline.

### Cited Findings
- **Tableau Embedding API v3** is a web component, `<tableau-viz>`. The ES6 module is loaded with `type="module"`, and `src` is the view URL. Attributes control toolbar, tabs, device layout and size. The docs say you add a viz "as easily as adding an image, link, or div". The page lists no theming for views (only a Tableau Pulse customization page) and no way to embed a single sheet. The library has been hosted by Tableau since 2021.4. — [Tableau Embedding API](https://help.tableau.com/current/api/embedding_api/en-us/index.html)
- **Metabase** (docs v65) offers:
  - modular embedding of individual components (questions, dashboards and others), as web components (`<metabase-question>`, script tag, no build step) or as a React SDK;
  - full-app iframe embedding;
  - public-link iframes with no authentication;
  - static (signed JWT) iframe embedding, which is deprecated "in favor of guest embeds".

  Guest embeds work on all plans, are view-only, and filter data with locked parameters in a signed token. SSO-based embedding needs Pro/Enterprise and unlocks drill-through, the query builder and advanced theming. Light and dark themes work in both modes, and admins manage themes in the Embedding hub. — [Metabase embedding intro](https://www.metabase.com/docs/latest/embedding/introduction)
- **Grafana** embeds one panel through an iframe on the `d-solo` path with a `panelId`. `theme=dark|light`, `kiosk` and `refresh` can be set in the URL (community source). Self-hosted Grafana needs `allow_embedding = true` (env var `GF_SECURITY_ALLOW_EMBEDDING=true`), which removes the `X-Frame-Options: deny` header. Viewers must be signed in unless you use externally shared (formerly public) dashboards or anonymous access. Community posts disagree on Grafana Cloud: one says embedding is no longer allowed, others say `allow_embedding` is off by default. Check current Cloud docs. — [Grafana blog on embedding](https://grafana.com/blog/how-to-embed-grafana-dashboards-into-web-applications), [community thread](https://community.grafana.com/t/how-to-set-allow-embedding/115601), [Cloud thread](https://community.grafana.com/t/refused-to-display-grafana-cloud-grafana-in-a-frame-because-it-set-x-frame-options-to-deny/145988/2) (community, not official docs).
- **Grafana image renderer** caches an image for 1 minute per panel, and can be run in cluster mode for heavier load. — [Grafana community: image renderer tips](https://community.grafana.com/t/grafana-image-renderer-performance-tips/102612) (community).
- **Power BI custom visuals** are packaged as `.pbiviz`. Certified visuals must not call external services. Licensed visuals are not enforced in some environments, including app-owns-data embedded and Publish to web. Imported AppSource visuals can update automatically. — [Power BI custom visuals](https://learn.microsoft.com/en-us/power-bi/developer/visuals/power-bi-custom-visuals) (updated 2026-11-23). I could not fetch the page on embedding one visual in an app (404).
- **MUI X Gauge** is a React component that renders SVG and styles through `sx` and `gaugeClasses` (`valueText`, `valueArc`, `referenceArc`). The reference arc is typically set from `theme.palette.text.disabled`. — [MUI X Gauge](https://mui.com/x/react-charts/gauge/)
- **Email**: inline SVG is unreliable. Sources conflict in detail but agree PNG is the safe choice.
  - Outlook for Windows uses Word's engine, which has no SVG support.
  - One source reports that since Sept 2025 Outlook web and new Outlook leave a blank space for SVG.
  - Gmail drops inline SVG, and one source says it rasterises linked SVG.
  - Apple Mail and Thunderbird render SVG.
  - These are mostly vendor and marketing blogs, so test in your target clients.
  - [Buttondown](https://buttondown.com/blog/can-i-email-svg), [Bird docs](https://docs.bird.com/applications/content/email-templates/concepts/email-media-support-guide), [allsvgicons 2026](https://www.allsvgicons.com/blog/email-svg-icons/)

### Inferences
- A host dashboard that wants "just a gauge" gets the best theming and sizing integration from a custom element or inline SVG, because tokens and CSS custom properties inherit. This follows from how shadow DOM and CSS inheritance work. I did not find a source that states it for these platforms.
- An iframe forces a theme parameter, a fixed size or `postMessage`, and per-frame overhead. Grafana's `theme=` URL parameter and Metabase's theme config are examples of the workaround.
- The industry direction is web component plus a signed token (Metabase guest embeds, Tableau v3). Plan the server-rendered image as a fallback for email, PDF and print.

### Gaps
- Tableau theming and dark mode for embedded views, and Power BI single-visual embed: not found.
- Looker, Sigma and Superset embed docs: not fetched.
- Datawrapper, Flourish, Observable and Quickchart specifics: not found (QuickChart gauge doc returned 404).
- Per-platform accessibility and print/PDF export details: not confirmed.
- Transparent-background support in each platform: not confirmed.

## 2. Responsive design of small widgets (container queries, aspect ratio, graceful degradation)

### Takeaway
CSS container queries let the widget respond to the size of the slot it is placed in, not to the viewport. That matches a widget dropped into an unknown host. I found no authoritative source giving minimum legible sizes for gauges.

### Cited Findings
- Container queries apply styles based on an ancestor container. `container-type: inline-size | size` sets up the containment, and `container-name` or `container: name / inline-size` scopes the query. Units `cqw`, `cqh`, `cqi`, `cqb`, `cqmin` and `cqmax` size things relative to the container. Without an eligible container they fall back to the small viewport units. MDN explicitly frames this as letting a component adapt to wherever it is placed, such as a main column or sidebar. — [MDN Container queries](https://developer.mozilla.org/en-US/docs/Web/CSS/CSS_containment/Container_queries)
- MDN's fetched excerpt gave no browser-support dates. My recollection (not from the page) is Baseline since Feb 2023. Verify before citing.
- MUI X Gauge sizes the arc to use as much of the drawing area as possible, and exposes `startAngle`/`endAngle` (half arc −90/90, full 0/360), `innerRadius`/`outerRadius` and `cornerRadius` as px or percentages. — [MUI X Gauge](https://mui.com/x/react-charts/gauge/)
- Tableau's `<tableau-viz>` has a `device` attribute (for example `device="phone"`) to switch layout. — [Tableau Embedding API](https://help.tableau.com/current/api/embedding_api/en-us/index.html)

### Inferences
- A sensible degrade ladder driven by `@container` width thresholds would be: ring or arc with label, then number only, then number plus delta. This is a design inference and not a documented standard.
- Declare `container-type: inline-size` on the widget host (a custom element's `:host`, or the wrapper around inline SVG). Inside an iframe, the iframe's own viewport is the container, so ordinary media queries already work. The host page must still size the iframe.

### Gaps
- No source found for minimum legible gauge sizes (px) or gauge-to-number thresholds. Treat any numbers as team decisions to prototype.
- No source on how Grafana, Power BI or Tableau auto-degrade small gauges.

## 3. Performance: SVG vs Canvas for many gauges on one dashboard

### Takeaway
Evidence is mixed and mostly anecdotal. Canvas wins when element counts are large. For gauges (few nodes each), the usual causes of stutter are animation, update frequency and framework re-rendering rather than SVG itself. No authoritative "20+ SVG gauges stutter" source was found.

### Cited Findings
- A 2018 TU Dresden poster found SVG and Canvas perform almost equally, contradicting the common assumption. Both degrade above about 400 nodes. — [Horak 2018 poster](https://mt.inf.tu-dresden.de/cnt/uploads/Horak-2018-Graph-Performance-Poster.pdf) (2018, older).
- A DEV benchmark attributes much of the SVG slowdown to React render cycles rather than the SVG format. — [DEV Community](https://dev.to/jaya_chapparam/svg-renders-telemetry-at-60fps-we-use-canvas-anyway-and-here-is-the-measured-reason-15gc). I saw it only as a search snippet, and its title says canvas was still chosen.
- Polar Signals measured a flame graph at about 3.56x the render time for SVG vs Canvas (164 ms vs 46 ms). Canvas drew fewer elements, so the comparison is not like for like. — [Polar Signals, 2026-07-14](https://www.polarsignals.com/blog/posts/2026/07/14/new-and-faster-profiler) (snippet only).
- Forum reports on Ignition Perspective: a screen with 10 gauges loaded slowly, and another user reported about 10 s with 15 gauges. Commenters suggested disabling animations and updating less often. — [Inductive Automation forum](https://forum.inductiveautomation.com/t/perspective-gauge-increase-view-loading-time/35385) (anecdotal).
- Telerik gauges default to SVG and offer Canvas for cases where rendering speed matters more than zoom and print quality. — [Kendo Angular rendering modes](https://www.telerik.com/kendo-angular-ui/components/gauges/rendering)
- Grafana: a community poster reports degradation beyond about 50–100 rendered panels from repeat variables. Suggested mitigations are pre-aggregation and a minimum 60 s refresh. A community prototype (SlickFast) reports 15 ms to render SVG and 175 ms for a hi-res PNG on a 124-panel dashboard. — [Grafana community thread](https://community.grafana.com/t/grafana-dashboard-becomes-unresponsive-and-heap-memory-increases-with-large-dynamic-panel-repetition/163341), [SlickFast](https://community.grafana.com/t/feedback-wanted-slickfast-rendering-grafana-panels-to-images-without-a-browser/164625.md) (unofficial, self-reported).

### Inferences
- A thin progress bar built from CSS (a div with a transform) or a 2–3 element SVG ring has very few nodes, so it should stay cheap at dozens per page. Measure before assuming.
- Mitigations supported by the sources: skip or reduce animation, throttle updates, aggregate on the server, and fall back to a server-rendered image for very large grids.
- Iframes per widget add a separate document each. I did not find a benchmark, so this is an inference.

### Gaps
- No primary benchmark of N inline-SVG gauges vs N Canvas gauges vs N iframes.
- No cost data on custom elements and shadow DOM at scale.

## 4. Accessibility patterns

### Takeaway
Use `role="meter"` for a value within a range (a gauge) and `role="progressbar"` for task completion. Give it an accessible name, set `aria-valuenow/min/max`, and add `aria-valuetext` when a bare percentage is unclear. Respect `prefers-reduced-motion`. Keep graphical parts at 3:1 contrast.

### Cited Findings
- WAI-ARIA APG Meter pattern:
  - The element has `role="meter"` and requires `aria-valuenow`, `aria-valuemin` and `aria-valuemax`, with min less than max.
  - `aria-valuetext` is optional, for example "50% (6 hours) remaining".
  - Name it with `aria-labelledby` if there is a visible label, otherwise `aria-label`.
  - Keyboard interaction is not applicable.
  - Do not use a meter for progress such as loading or task completion (use `progressbar`).
  - Do not use it for values with no meaningful maximum.
  - [APG Meter](https://www.w3.org/WAI/ARIA/apg/patterns/meter/)
- MUI X Gauge implements this: `meter` role, `aria-labelledby` or `aria-label`, and an `aria-valuetext` override. — [MUI X Gauge](https://mui.com/x/react-charts/gauge/)
- WCAG 2.2 SC 1.4.11 Non-text Contrast (AA) requires 3:1 against adjacent colours for UI components and for graphical objects needed to understand the content. For charts, the lines and elements needed to read the data must contrast with their background. Slices only need to contrast with each other if they are needed to understand the chart, and not when labels and values carry the same information. — [Understanding 1.4.11](https://www.w3.org/WAI/WCAG22/Understanding/non-text-contrast.html)
- WCAG 2.2 SC 2.3.3 Animation from Interactions (AAA) says interaction-triggered motion must be disableable unless essential. The `prefers-reduced-motion` query is a listed sufficient technique (C39 in CSS, SCR40 in JavaScript). — [Understanding 2.3.3](https://www.w3.org/WAI/WCAG22/Understanding/animation-from-interactions.html)

### Inferences
- The `meter` vs `progressbar` split matters for the product. A KPI gauge (value vs target or range) is a meter. A goal "progress toward X" bar is semantically closer to a progressbar only if it represents task completion. For business attainment values, meter is the better fit by the APG wording. This is a judgment call.
- A track that is a faint tint of the fill colour (see section 5) is a non-essential decoration, but the filled indicator and the numeric label must meet 3:1 and 4.5:1 text contrast. A tint like `bg-primary/20` should be checked, because the track edge is not required to be distinguishable if the numeric value is shown. This follows from the 1.4.11 note above.
- Inline SVG and custom elements can expose ARIA directly. A static image needs alt text carrying the value, and an iframe needs a `title`. These follow from standard HTML behaviour and are not sourced.

### Gaps
- `forced-colors` guidance: no source fetched.
- WCAG SC 1.4.1 (use of colour) and 2.2.2 (pause, stop, hide) were not checked.
- Behaviour of screen readers with `role="meter"` across browsers was not researched.

## 5. Visual specs of sleek modern widgets in component libraries

### Takeaway
The common "sleek" progress bar is a slim, fully rounded pill (about 8 px tall in shadcn) with a translucent tint of the brand colour as the track. Arc gauges expose corner radius and inner/outer radius as props. I could verify only shadcn and MUI X with primary sources.

### Cited Findings
- **shadcn/ui Progress (new-york-v4)**: root `h-2` (8 px), `rounded-full`, track `bg-primary/20`. The indicator is `bg-primary`, `h-full w-full flex-1`, with `transition-all`, and its fill is moved by an inline `transform` on `value`. — [source file](https://raw.githubusercontent.com/shadcn-ui/ui/main/apps/v4/registry/new-york-v4/ui/progress.tsx). The docs page shows the newer parts API (`Progress`, `ProgressLabel`, `ProgressValue`, `ProgressTrack`, `ProgressIndicator`) and defers ARIA to Base UI. — [shadcn Progress docs](https://ui.shadcn.com/docs/components/progress). The current docs page and the fetched raw file may differ, so check the file in the repo version you target.
- **MUI X Gauge**: props `startAngle`, `endAngle`, `innerRadius`, `outerRadius` and `cornerRadius` take px or percentages (examples use `'80%'`/`'100%'` and `cornerRadius="50%"`), and the reference arc is styled via `gaugeClasses.referenceArc`. The docs show no default numeric values. — [MUI X Gauge](https://mui.com/x/react-charts/gauge/)

### Inferences
- "Thin pill, tinted track" suggests a token set such as height 6–8 px, radius equal to half the height, and a track at about 20% of the fill colour. The 8 px and 20% values come from shadcn. A range for other libraries is not sourced.
- MUI's `cornerRadius="50%"` with a high `innerRadius` percentage produces the rounded-cap thin ring look. This is a reading of the examples.

### Gaps
- Not obtained: Tremor ProgressBar/ProgressCircle (raw source 404), Mantine, Radix, Carbon, Fluent and Material 3 Expressive specs (the M3 specs page returned only a title), so no stroke widths or radii for those.
- No source fetched for number+delta+sparkline KPI card specs or bullet chart specs.
- shadcn chart docs (radial charts) were not checked.
