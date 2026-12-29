# Gauge implementation analysis and "ModernGauge" recommendation

Written 2026-12-17. Read-only analysis of `Q:\src\stylebi` (community repo) on branch `epic-74519`. Nothing was changed or built. Companion mockups: `gauge-mapping-mockups.html`. Research: `gauge-research.md`.

## How the gauge works today (verified in code)

| Layer | What it is | Key files |
|---|---|---|
| Assembly + data | `GaugeVSAssemblyInfo` extends `RangeOutputVSAssemblyInfo`. Face id (default 10120), number range (min/max/increment), `rangeValues` + `rangeColors` (small fixed set of slots), `rangeGradient` (final blend colour), `targetValue`, `labelVisible`, `valueFillColor`, tooltip, hyperlinks, pop component, padding, scriptable (`GaugeVSAScriptable`: ranges, rangeColors). | `uql/viewsheet/internal/GaugeVSAssemblyInfo.java`, `RangeOutputVSAssemblyInfo.java` |
| Face definitions | `gauge.xml`, 2,400 lines, about 140 `<face>` entries. Each names a renderer class plus geometry: `angle` (240 for full, 180 half, quarter, eighth, rotated, sector, one bullet), range radius/width, tick radius/length/colour, label font/position. Classes: `DefaultFull` (71 faces), `DefaultHalf` (21), `DefaultQuarter` (19), `DefaultEighth` (13), `RotatedQuarter` (12), `RotatedFull` (3), `Sector` (1), `BulletGraphGauge` (1). | `report/gui/viewsheet/gauge/*.java`, `resources/.../gauge/gauge.xml` |
| Art | About 14 theme folders of SVG panel/needle/needleCircle/label assets: `vista`, `real`, `glass_dark`, `alloy`, `alloy_light`, `blue`, `blue_dark`, `blue_light`, `green`, `green_dark`, `orange`, `outdoor`, `light`, `flat`. `VSGauge.getGauge(id)` adds a theme id (`VSFaceUtil.getCurrentThemeID`) to pick the folder. | `resources/.../gauge/svg/**` |
| Rendering | **Server-side Java2D.** `DefaultVSGauge` loads the panel SVG as an image, then draws ranges (`Arc2D`, `LinearGradientPaint`, round caps via `isRoundRanges()`), ticks and tick labels, the value label, and the needle image. Output is a `BufferedImage` (`getContentImage`) or an SVG (`getContentSvg`, via `SVGSupport`). | `DefaultVSGauge.java` |
| Delivery | REST `getAssemblyImage/{vid}/{aid}/{width}/{height}` renders the image; the Angular `vs-gauge` component displays it as an `<img>`. `VSGaugeModel` carries only hyperlinks, padding and the face id. | `GetImageController`, `vs-gauge.component.html`, `VSGaugeModel.java` |
| Design-time UI | Gauge Properties dialog: General (number range, face picker, size/position, padding, tip), Advanced (ranges, show value). Wizard recommends 3 faces (90820, 10920, 10120). | `GaugePropertyDialogService`, `face-pane.component.*` |

Confirmed facts that shape the decision:

- **The look is art, not parameters.** Faces are SVG assets per theme. "Modern" cannot be reached by tweaking numbers in `gauge.xml`, because needles, panels and label backdrops are baked images. The user's "Vista days" instinct is literally correct: a `vista` theme folder exists, alongside `real`, `glass_dark` and `alloy`. The `flat` theme is closest to modern but still has a needle, tick labels and a decorative panel (see `refs/current-faces-contact-sheet.png`).
- **It is already 240° and 180°.** Full faces have `angle="240"` and Half faces are 180°. Grafana 13 and Mantine also default to about 240°. The geometry is not the weakness.
- **Round range ends, range gradient, ticks and value labels already exist** in `DefaultVSGauge` (`isRoundRanges`, `fillRanges0` with `LinearGradientPaint`, `drawTicksAndValues`).
- **`targetValue` is only drawn by the Bullet face.** `BulletGraphGauge` calls `presenter.setTarget(info.getTarget())`; no dial face reads it. A target tick on a dial is therefore new drawing code, though the data already exists.
- **The Angular side is a dumb image viewer.** There is no value, range or format in the client model, so animation, count-up, live hover and sparklines are impossible without model changes.
- **Dark mode is not handled in the image.** Faces are drawn with fixed colours and no background; the dialog's face tiles sit on a paper colour (`shell-dark-gauge-faces.spec.ts`). `isDrawbg` exists, so transparency is workable.
- **Accessibility is minimal.** The `<img>` `alt` is `objectType + absoluteName`, with no value, target or status.
- **Export parity is a strength and a risk.** The same server renderer feeds viewer, PNG, PDF and email, so what you see is what exports. But Redmine shows repeated export bugs for specific faces and shadows (#67304 PNG cutoff, #57821/#57666 shadow display, #58500 value wrong in some export types), so any new face must be tested against every export path.
- **Heavy recent maintenance.** Dozens of 2026 Redmine fixes touch gauge ranges, gradient and script writes (e.g. #76909, #77585, #78009, #78086, #78464, #79720). The range/gradient model is fragile when changed; do not redesign it.

## Verdict: the data layer is good, the rendering layer is the weak part

| Question | Answer |
|---|---|
| Is the **current implementation** too weak to restyle? | The **face art and renderer** are too weak; the **assembly, dialog, scripting, wizard and export plumbing** are not. Restyling inside the existing SVG-asset system will not produce a modern gauge. |
| Do we need a brand-new assembly (a separate "ModernGauge" object type)? | **No.** A new assembly would fork scripting, the dialog, the wizard recommender, hyperlinks, pop components, export and the 140 existing faces' backward compatibility. That is a lot of duplicated surface for a rendering problem. |
| Do we need a new **renderer** ("ModernGauge")? | **Yes, in two phases** (below). |

## Recommended path

### Phase 1: "Modern" face family, server-rendered, programmatic (no SVG art)

A new `VSGauge` subclass (working name `ModernArcGauge`, optionally `ModernBulletGauge`) registered in `gauge.xml` as a handful of new face ids, drawing everything with Java2D from parameters instead of panel/needle images:

- thin track + rounded value arc, outer threshold band from `rangeValues`/`rangeColors`, pointer dot, target tick from `targetValue`, big centre value, status text, optional glow, light and dark ink.
- 180° and 240° variants, plus notched-ruler and segmented variants.
- Reuses: number range, ranges, gradient, tooltip, hyperlinks, scripting, wizard, export, `getContentSvg`.
- New: a face-level `dark` ink option, `target` drawing, status label, and `alt` text built from value/target/range (that last one is an Angular one-liner plus a model field).

Result: static but export-safe, immediately usable by every existing dashboard, and reversible (old faces stay). In the mapping mockup this is sections 1 and 2 (green DIRECT and amber EXTENSION items).

### Phase 2: client-side interactive renderer (only if the wow/animation goal needs it)

- Extend `VSGaugeModel` with value, min/max/increment, ranges + colours, target, number format, label, status.
- New Angular component renders the same modern face as inline SVG (sweep, count-up, hover/keyboard tooltips, `role="meter"`, reduced-motion), selected when the face belongs to the modern family. Fall back to the Phase 1 image for export and when scripts alter a face in unsupported ways.
- Optional sparkline needs a second data binding on the assembly (a real model change).

Risks to plan for: **two renderers must look the same** (a Phase 1 image and a Phase 2 SVG), so define the geometry once (shared spec/golden images) and add visual regression tests; and client rendering still needs a static fallback for every export path.

### Not a gauge: concentric rings and KPI cards

Concentric multi-measure rings and a number+delta+sparkline card do not fit "one value per gauge". Treat them as a separate decision (new component, or a KPI preset built from existing Text and chart objects), not part of ModernGauge.

## Cost and ordering (rough, unvalidated)

| Item | Where it lands | Relative size |
|---|---|---|
| Modern face family, one arc variant (180°/240°), light + dark | Phase 1 | Smallest meaningful slice; mostly one new Java class + `gauge.xml` entries + preview SVG for the face picker |
| Target tick, status text, alt text, glow | Phase 1 | Small each |
| Notched / segmented / bullet restyle | Phase 1 | Small each once the base class exists |
| Model expansion + Angular component + animation | Phase 2 | Medium; needs design for parity and fallback |
| Sparkline binding | Phase 2+ | Medium-large; touches assembly, dialog, scripting |

These are relative impressions from reading the code, not estimates; nobody has built or profiled any of it.

## Open questions for the team

1. **Customer dependence on old faces.** How many saved dashboards use vista/real/alloy faces? They must keep rendering, so the old classes stay; the question is only whether we hide them in the face picker.
2. **Theme mechanism.** `VSFaceUtil.getCurrentThemeID` offsets face ids per theme. Should "modern" be a new theme offset or new base ids? I did not trace this path fully.
3. **`fillRanges` semantics.** I did not confirm exactly how "fill ranges up to the value" behaves per face, which decides how directly the thin-track + value-arc look maps. A one-hour spike on `DefaultVSGauge.fillRanges0` would answer it.
4. **Is interactivity required?** If static images are acceptable, Phase 1 alone may satisfy the goal, and Phase 2 can wait for user feedback on the mockups.
5. **Redmine data gaps.** The tracker returned QA bugs only; there is no customer-request signal about gauges, so priority needs input from support or product.

## What I did not do

No code was run, built, or modified. The Java was read, not executed; claims about render behaviour come from reading `DefaultVSGauge`, `VSGauge`, `BulletGraphGauge`, `gauge.xml`, `VSGaugeModel` and the Angular component, plus the Redmine subjects.

## Corrections after the Phase 1 spike (2026-12-17)

Reading the face registry more closely changed two statements above:

1. **Only 14 faces are visible to users today, and all are the `flat` theme.** `VSGauge.getPrefixIDs()` hides ids <= 10000, the runtime colour theme is hard-coded to `"granite"` (`PortalThemesManager.getColorTheme()`), and every visible face id ends in 6. The vista/real/alloy/glass art is reachable only through legacy ids in old saved dashboards. So "the Vista look" is what old dashboards still show; the picker's own faces are flat but dated (needle + panel + orange ticks). See `refs/visible-faces-contact-sheet.png`. The conclusion (restyle needs new code, not new theme folders) stands, but the "140 faces" framing overstated what a new user can choose. Please confirm which of the two you were reacting to.
2. **A value-progress arc already exists** as a primitive: `RotatedFullVSGauge.drawNeedleColor` fills from the start angle to the value using `valueFillColor`. `fillRanges` is only the static colour bands. So the modern value arc is an extension of existing machinery, not a new technique.

Also: ranges have colours and values only, with no names, so a text status label ("At risk", mockup card G) needs a model change and was removed from Phase 1. The detailed plan is `docs/superpowers/plans/2026-12-17-modern-gauge-phase1.md`.
