# Verified gauge claims favor a lean embeddable widget

**Most of the earlier gauge claims hold, but five need correction, and the evidence supports your lean toward a sleeker widget.** The corrections:

- **Grafana GA date.** The revamped gauge reached GA with Grafana 13 on **2026-04-21**, not 2026-02-24. The 24 Feb figure is only the date in the announcement's URL.
- **Mantine `roundCaps`.** It defaults to **false**, not true.
- **Frontiers semicircle result.** The semicircle beat the horizontal bar only in the paper's prose. Its own post-hoc table shows no significant difference. The robust finding is that the full circle is worst.
- **Blascheck effect size.** The "25% vs 27%" figure comes from Study 2. Study 1 reported 24% vs 26%. Either way the bar-over-radial gap is about 2 points and under 100 ms.
- **Few's "faster to read" claim.** No primary test data was found for it.

A further correction concerns the code. Most gauge faces already render as SVG delivered through an `<img>`, not as PNG. The evidence does not show that radial gauges are unreadable. It shows small gaps in speed and accuracy, a clear penalty for full-circle dials, and strong practitioner consensus that dense boards need numbers, bullets or thin bars. Locally, the product **cannot embed a gauge on its own today**. `<inetsoft-chart>` is hard-wired to charts, and `<inetsoft-viewer>` embeds a whole viewsheet. So the choice of widget is also a choice about how much embedding infrastructure to build. Most of the evidence on boards and embedding is vendor or practitioner opinion, not experiment (see the unverified list at the end).

## Five claims need correcting and the rest stand

| Claim | Status | What changes |
|---|---|---|
| Grafana revamped gauge: preview Jan 2026, in 12.4, GA in Grafana 13 | **Corrected** | Preview note dated 2026-01-19. The 12.4 blog (2026-02-25) calls it "public preview". The Grafana 13 blog (2026-04-21) says it is "now generally available". The GA note's slug date, 2026-02-24, conflicts with the 13 release. Use **GA = Grafana 13, 2026-04-21**. The 13.0.0 tag date is unverified ([preview](https://grafana.com/whats-new/2026-01-19-revamped-gauge-visualization/), [GA note](https://grafana.com/whats-new/2026-02-24-revamped-gauge-visualization-is-generally-available/), [12.4](https://grafana.com/blog/grafana-12-4-release-all-the-latest-features/), [13](https://grafana.com/blog/grafana-13-release-all-the-latest-features)) |
| Mantine GaugeChart defaults to round caps | **Corrected** | Source defaults are `roundCaps` false, thickness 12, size 200, angles -120/120. `role="meter"` is confirmed ([source](https://github.com/mantinedev/mantine/blob/master/packages/%40mantine/charts/src/GaugeChart/GaugeChart.tsx)) |
| Frontiers 2025: semicircle fastest and most accurate | **Narrowed** | All numbers are confirmed. Semicircle 2,253 ms / 0.943 error, horizontal bar 2,322 / 1.014, vertical bar 2,604 / 1.178, circular 2,830 / 1.286. But semicircle vs horizontal bar at 4 s is p = 0.377 in Table 8. "Semicircle ≈ horizontal bar, both better than full circle" is the defensible reading ([Frontiers](https://www.frontiersin.org/journals/psychology/articles/10.3389/fpsyg.2025.1635951/full)) |
| Blascheck 2023: bar beats radial by ~2 points | **Corrected detail** | Study 1: bar 24% vs radial 26% error, radial 79 ms slower. Study 2: 25% vs 27%. Study 3 (14 participants) found no overall difference. The authors describe radial as having a slight aesthetic edge ([PDF](https://tingying-he.github.io/assets/publications/papers/Blascheck_2023_Studies.pdf)) |
| Few: bullet graphs are read faster than gauges | **Not confirmed** | Few's spec states a design purpose and no test results. Vendor pages say "research has shown" without naming a study. Cleveland & McGill and Heer & Bostock concern pies and bars, not gauges ([Few spec](https://www.telerik.com/docs/default-source/blogs-docs/bullet_graph_design_spec-pdf)) |
| Gauges render as server PNG | **Corrected (code)** | `getGaugeSVG` runs first and returns SVG for the `DefaultVSGauge` faces (Eighth, Full, Half, Quarter, rotated variants, Sector). Only `BulletGraphGauge` and any SVG failure fall back to PNG. Exports still rasterize everything (see below) |
| Highcharts 13.0.0 gauge facelift | **Confirmed** | Released 2026-06-11 with a "major facelift" of gauge and polar defaults. Visual specifics are not described ([changelog](https://changelog.highcharts.com/highcharts/13.0.0/)). 13.1.0 was not checked |
| bklit gauge dials (notched track, ruler, glow, spring sweep, reduced motion) | **Confirmed**, dated 2026-11-08 | The library's adoption is unknown. Treat it as a design reference ([changelog](https://bklit.com/changelog/2026-11-08-gauge-dials)) |
| Plotly: bullets suit KPI panels, angular gauges are space-hungry | **Confirmed**, 2026-10-24 | The guide labels rings "worse". Its ranking of rings below angular gauges is implied by list order ([guide](https://plotly.com/blog/gauge-chart-guide/)) |
| NN/g: angle communicates poorly, gauges waste space | **Confirmed but dated** | Published 2017. It is opinion, not an experiment ([NN/g](https://www.nngroup.com/articles/dashboards-preattentive/)) |
| CGF 2025 smartwatch study: radial/donut most effective | **Incomplete** | The abstract also says bar charts were fastest on every task. The full text was inaccessible ([EG DL](https://diglib.eg.org/handle/10.1111/cgf70224)) |
| Power BI Nov 2026 style presets | **Confirmed** | Style presets are GA. The card trend chart is still preview ([Learn](https://learn.microsoft.com/en-us/power-bi/fundamentals/whats-new)) |
| Tableau radial/gauge changes in 2026 | **Not verified** | The July page returned 403. No native gauge change appeared in snippets |

Three points matter beyond the table. The corrected Frontiers reading removes the strongest pro-semicircle argument. A semicircle is no longer shown to beat a horizontal bar. It merely avoids the full-circle penalty. The study also used a driving dashboard with 30 postgraduates and did not report arc geometry, so it says nothing direct about KPI tiles. The same paper found that fill bars (alone or combined with a pointer) produced lower error than a pointer alone ([Frontiers](https://www.frontiersin.org/journals/psychology/articles/10.3389/fpsyg.2025.1635951/full)). That supports filled-arc or bar styles over needles. The JMIR smartwatch study, known only from its abstract summary, found that high stylization raised error by 4.52 points (P<.001) ([JMIR](https://mhealth.jmir.org/2026/1/e81972)). It did not compare bars with rings. It is a caution against ornament, not a verdict on shape.

## The evidence favors thin and plain, not a verdict against radial

Across the controlled studies, the effect sizes are small. Bars beat radial forms by about 2 percentage points and about 80 ms in the best glanceability work ([Blascheck](https://tingying-he.github.io/assets/publications/papers/Blascheck_2023_Studies.pdf)). The size and speed of the penalty is far smaller than the rhetoric around gauges suggests. The largest measured penalty is the full circle, which was 577 ms slower than the semicircle in the Frontiers task. No study found measured KPI tiles in business dashboards, wall displays or viewing distance. That absence matters for the embedding question, because every claim about wall boards is practitioner opinion.

Practitioner sources agree with each other, though. Geckoboard says gauges "rely on angles", which makes them harder to read quickly and from a distance. It says several gauges on one board mean a number with a comparison would work better ([teardown](https://www.geckoboard.com/blog/data-visualization-for-tv-dashboards-a-teardown), [support](https://support.geckoboard.com/en/articles/8979585-when-to-use-a-number-vs-a-gauge-viz)). Klipfolio advises shrinking gauges so they do not dominate the layout ([Klipfolio](https://www.klipfolio.com/articles/best-practices-large-screen-wallboard-tv-dashboard)). Plotly recommends bullets for KPI panels because they share one scale ([Plotly](https://plotly.com/blog/gauge-chart-guide/)). Counter-evidence exists. ThoughtSpot and one manufacturing guide still endorse a gauge for a single bounded hero KPI such as OEE ([iFactory](https://ifactoryapp.com/analytics-reporting/manufacturing-dashboards-55-inch-tv-design-rules)). No source found claims gauges beat bullets.

The vendor shipping evidence points the same way. The 2026 redesigns thin strokes and add data (sparkline, threshold band, gradient, rounded ends) instead of adding chrome. That is how Grafana 13's gauge and the bklit dials moved, and Highcharts 13 shipped new gauge defaults in the same direction. Grafana kept the arc and made it a ~240° circle. Radial is still wanted, but it has to carry context. A "sleek" widget in the sense the evidence supports is therefore a **number-first tile**: a large value, a target or delta, a status cue that is not colour alone, and a thin progress fill that can be a bar or a ring. The shadcn Progress source gives a concrete token set: 8 px height, fully rounded, a track at 20% tint of the fill ([source](https://raw.githubusercontent.com/shadcn-ui/ui/main/apps/v4/registry/new-york-v4/ui/progress.tsx)). That is one library's convention and not a standard.

## Boards are built from status, number and trend, so a lone gauge is a poor tier-board tile

"Tierboard" was read two ways, and the answers differ little. For **lean tier boards** (SQDC-style daily management), the sources describe a summary tile per metric with red/green status against a target, a short trend or run chart, "days since" counters and an owner and action list ([Tulip](https://support.tulip.co/docs/digital-tierboard), [Fabriq](https://fabriq.tech/en/2026/08/17/sqcdp-in-practice/)). None of the lean sources found uses or recommends radial gauges, though absence is not a prohibition. For **generic tiled boards and wallboards**, the sources emphasize fewer, larger, high-contrast elements. The numeric guidance (24 px text at 15 ft on a 55-inch TV, 36–48 px metric values, 4.5:1 contrast, status by colour plus a dot or arrow) comes from one vendor blog and should be treated as a starting point ([iFactory](https://ifactoryapp.com/analytics-reporting/manufacturing-dashboards-55-inch-tv-design-rules)).

This implies a widget requirement set. The value must scale with the tile. The status must not rely on colour alone. Reading must not depend on animation. There must be a dark, high-contrast variant. The tile must degrade gracefully when small. CSS container queries fit this, since they respond to the slot the widget is placed in instead of the viewport ([MDN](https://developer.mozilla.org/en-US/docs/Web/CSS/CSS_containment/Container_queries)). A sensible ladder is ring or arc with label, then number only, then number plus delta. That ladder is a design inference, as are the tile sizes: no source gives a minimum legible gauge size. Accessibility has a clear anchor. The WAI-ARIA meter pattern fits a value within a range and the progressbar role fits task completion ([APG](https://www.w3.org/WAI/ARIA/apg/patterns/meter/)). WCAG 1.4.11 asks for 3:1 contrast on graphical objects needed to read the data ([W3C](https://www.w3.org/WAI/WCAG22/Understanding/non-text-contrast.html)).

Peer products show what an embed contract usually exposes. These are theme flags (light, dark, sometimes auto), a transparent-background option, a minimal chrome-free single-chart view and `postMessage` events ([MongoDB Charts](https://mongodb.com/docs/charts/embedded-charts-options/iframe), [Datawrapper](https://developer.datawrapper.de/docs/render-flags), [Lightdash](https://docs.lightdash.com/embed/iframe)). The direction is web components with signed tokens (Tableau's `<tableau-viz>`, Metabase's guest embeds, which replace its deprecated signed iframes) ([Tableau](https://help.tableau.com/current/api/embedding_api/en-us/index.html), [Metabase](https://www.metabase.com/docs/latest/embedding/introduction)). Grafana still uses an iframe per panel ([Grafana](https://grafana.com/blog/how-to-embed-grafana-dashboards-into-web-applications)). Several of these pages were seen only as search summaries, and no standard auto-resize handshake was found. For email, PDF and print, a raster image remains the safe fallback because Outlook and Gmail handle inline SVG poorly ([Buttondown](https://buttondown.com/blog/can-i-email-svg)). Those email sources are marketing blogs, so test in the target clients.

## The local embedding stack cannot host a standalone gauge yet

The codebase embeds charts and whole viewsheets but nothing in between. Findings below are from reading code; nothing was run.

**What exists.** Two custom elements exist. `<inetsoft-chart>` takes one `url` ending in the assembly name and embeds a single assembly (`web/projects/portal/src/main-elements.ts:40-41`, `embed/chart/embed-chart.component.ts`). `<inetsoft-viewer>` embeds a whole viewsheet with inputs for toolbar hiding, loading indicator and `scale` (`main-viewer-element.ts:168`, `embed-viewer.component.ts:71-122`). No other `createCustomElement` or `customElements.define` calls exist.

**Why a gauge does not fit.**
- The chart element ignores any command not matching its assembly name, casts the model to `VSChartModel` and renders only `<vs-chart>` (`embed-chart.component.ts:314-318`, `.html:31`).
- The server accepts any assembly name for embedding (`CoreLifecycleService.java:3248-3258`).
- Its size branch applies only to `ChartVSAssemblyInfo` (`CoreLifecycleService.java:1595-1602`). A gauge keeps its design pixel size.
- Today the only route to "just a gauge" is a one-gauge viewsheet in `<inetsoft-viewer>`. That works but ships the whole portal runtime. Both element builds use the portal tsconfig and styles (`web/angular.json:376-390, 470-484`), and bundle size was not measured.

**How the gauge renders.**
- `VSGauge` builds an `<img>` URL to `getAssemblyImage` from the design-time width and height plus `genTime` (`vs-gauge.component.ts:102-109`).
- A resize produces a new image only in `scale` mode, via a 300 ms debounced server round trip (`viewer-app.component.ts:1124-1131, 3816-3845`).
- There is no devicePixelRatio handling for gauges (`AssemblyImageService.java:621`).
- Each refresh replaces the image, so the gauge cannot animate between values.
- The gauge has no theme awareness. `vs-gauge.component.scss` has no viz rules, and the server renderer never consults `VizContext`.
- No `prefers-color-scheme` handling exists anywhere in the frontend. Dark mode is a per-assembly property and never follows the host page.
- The SVG that does flow is flattened Batik output with no `role="meter"` and no element ids. Inlining would give crisp output but no hooks.
- Every exporter (PDF, HTML, SVG, PNG) rasterizes the gauge through `VSGauge.getImage(true)`, so exports are always raster (`AbstractVSExporter.java:822-888`).

**Data access.** `VSGaugeModel` carries only hyperlinks, padding and face id (`VSGaugeModel.java:79-81`). The numbers exist server-side in `RangeOutputVSAssemblyInfo` (value, min, max, target, ranges, colours) and no REST endpoint exposes them. A client-rendered gauge needs those fields added to the model. Because the model already travels over STOMP refresh commands, they would reach both the portal and the embed with no new endpoint. A host outside the viewsheet runtime would need a new read-only endpoint with matching security semantics.

**Embed-risk items.**
- The element app is zoneless, so a new gauge element must copy the chart element's forced change detection (`CD_TICK_COMMAND_TYPES`, bug #76903).
- Each embedded element opens its own runtime and STOMP connection (`embed-chart.component.ts` providers). Many tiles on one board multiplies sessions. Load was not measured.
- Auth is cookie-based and there is no CORS configuration. Cross-origin embedding depends on `same.site=none` or `isSecurityAllowIframe`, and the `inetsoftLogin` Basic-auth fetch looks unlikely to work cross-origin. Neither was tested.
- Isolation is by selector prefixing, with no shadow DOM. A new tag needs its own scss wrapper and gulp rewrite.
- Overlays such as tooltips attach to a shared container and can clip inside host cards.

## Four options, and the one the evidence favors

| Option | Evidence fit | Embedding fit with today's code | Main cost and risk |
|---|---|---|---|
| A. Restyle the classic faces (server SVG, `<img>`) | Weak. Avoids stylization penalty only if plain. No animation, no theme, fixed size | Best, because nothing in the embedding path changes | Static, exports unchanged. Cannot reach the look of 2026 vendor redesigns without new art |
| B. Modern client-rendered gauge family inside the viewsheet (arc, ring, bar) | Good. Can follow the semicircle/fill-bar findings and carry context | Poor standalone. Only usable via `<inetsoft-viewer>`, which is heavy | Needs the model extension, theme classes, ARIA and an export fallback |
| C. B plus a new slim `<inetsoft-gauge>` custom element | Best. Number-first tile fits tier boards and wallboards | Requires new element, size branch, CD ticks, scss wrapper and auth testing | Most work. Session-per-tile load and cross-origin auth remain open |
| D. Lean tile (number, delta, status, thin bar or bullet, optional sparkline) with an arc as one style | Best against the board evidence and the shipped vendor direction | Same as C | Same as C, plus product decisions on a KPI card and bullet |

**Recommendation.** Build option D on top of B's data model, and add the embeddable element in C only if clients actually ask to place the widget in their own boards. This follows the evidence. The sleeker widget is better supported for dense boards, with the arc kept as an optional style for a hero tile. The client-rendered data model is a prerequisite either way, because embedding, animation, dark mode and accessibility all depend on getting the numbers into the client. A server-image fallback must stay for exports and email. That is a requirement carried forward from the earlier research, and the local audit confirms the exporters rasterize regardless.

## What remains unverified

- Whether radial gauges perform worse than bars for KPI reading in real dashboards. No study exists on BI tasks, wall displays or viewing distance.
- The CGF 2025 smartwatch study's full text, sample size and effect sizes (403), and the JMIR study (known only from abstract summaries, with the exact date unconfirmed).
- Few's original test, if any. Whether Frontiers' circular form was a full ring and what pointer styles each form used.
- Exact Grafana 13.0.0 release-tag date, and whether glow, thickness and endpoint-marker options appear in current docs. Highcharts 13.1.0. Tableau Next radial layout (403). Power BI's Nov 2025 card and Aug 2026 donut-centre claims. Metabase, Superset, Sigma, Looker Studio, Qlik, Tremor and MUI X were not researched.
- Lean tier-board visuals from primary lean sources (LEI, Gemba) and from vendors such as iObeya and Evocon. Pixel tile sizes in Geckoboard, Klipfolio and Grafana. No source for minimum legible gauge size.
- The Geckoboard and Think Design pieces were read through search summaries in part, and the Think Design date was not verified.
- Locally: bundle size of the element builds, browser caching of `getAssemblyImage` (no cache headers are set), cross-origin cookie behaviour, `#inetsoft-viewer-overlay` pointer-events, the load of many concurrent runtimes, scheduled and email gauge export, `_viz-tokens.scss` status colour tokens and the full gauge script property list. No tests were run, and the enterprise tree may add endpoints not visible in this checkout.

## Conclusion

The earlier research was right on direction and wrong on several details. The corrections remove two supports for the "semicircle default" argument (the Frontiers prose and the Few claim) but leave the practical conclusion intact: avoid full circles, prefer filled arcs or bars over needles, and give every tile a number and a target. What the new round adds is that the embedding question dominates the design question. A beautiful gauge that can only be embedded as a whole viewsheet, in a gauge-specific image path with no theme, no animation and no values in the client, will not fit in a client's board.

The sequencing follows from that. Extend the model with numeric fields first, because every option beyond A depends on it, and then decide on the widget's shape and the dedicated element on evidence from your clients' boards. The most useful next evidence is cheap and local. Measure the element bundle, test cross-origin cookies, and prototype the container-query degrade ladder at the actual tile sizes your clients use.
