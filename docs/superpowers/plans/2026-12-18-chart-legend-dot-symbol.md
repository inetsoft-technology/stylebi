# Chart legend Dot symbol shape Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A colour legend on a modern chart can draw its swatches as dots (Shape: Square / Rounded / Dot), and the rich title's legend run follows with no rich-title code.

**Architecture:** A new boolean `symbolDot` travels the same route as `symbolRoundCorners`: `LegendDescriptor` (XML only when true) → `GraphGenerator.setLegendProperties` (modern only) → `LegendSpec` → `ColorLegendItem.paintSymbol` (an `Ellipse2D` in the same box). The title's swatches come from the same `ColorLegendItem`, so they follow. The Legend Properties check box becomes a "Shape" select through shared helpers that #84623 reuses.

**Tech Stack:** Java 21 (core, JUnit 5, Spring test context), Angular 21 (portal, Vitest), Java2D/Batik SVG.

**Spec:** `docs/superpowers/specs/lookfeel/2026-12-18-chart-legend-dot-symbol-design.md`

## Global Constraints

- Community repo only; worktree `E:/StyleBI/git-worktree/rt-f-84612`, branch `feature-84612`. Always `git -C <wt>`; never `git stash`; commit as FigurePaper; commit messages start `Feature #84612, L&F:` and end with `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`; pass messages with `-F <file>` (PowerShell strips quotes).
- A chart without Dot changes in no byte: `symbolDot` is written to XML only when true; `symbolRoundCorners` keeps its current always-written form.
- Dot draws only on a modern chart (`VizContext.modern`), only in `ColorLegendItem`, only when there is no milestone marker. `createSymbolRect`, `SizeLegendItem`, `TextureLegendItem`, `ShapeLegendItem`, `LineLegendItem` and every rich-title file stay unchanged.
- The dot fills the swatch box: `Ellipse2D.Double(x, y, size, size)`, antialiased. Item sizes and layout don't change.
- Field and helper names are fixed (promised to #84623): `LegendDescriptor.isSymbolDot/setSymbolDot`, `LegendSpec.isSymbolDot/setSymbolDot`, pane model `symbolDot`/`symbolDotVisible` (beside `symbolRoundCorners`/`symbolRoundCornersVisible`), `LegendFormatDialogModel.isSymbolShapeVisible(String, boolean, VizContext)` and `isSymbolDotVisible(String, boolean, VizContext)` (static, pure), TS `graph/dialog/legend-symbol-shape.ts` with `LegendSymbolShape`, `getLegendSymbolShape`, `setLegendSymbolShape`, `legendSymbolShapeOptions`.
- Code comments: one short clause, no issue or design references. No comments in Angular `.html` templates.
- Core tests: from the worktree, `./mvnw -o -q test -pl core -Dtest=<A>,<B>` (comma-separated). Check `Tests run:` > 0 and `BUILD SUCCESS` in a log file, not through a pipe. Known failures that are not ours: `LegendAlignmentTest.centreLeavesEqualGapsWhenTheRowCannotCentreOnThePlot`, 2 in `GanttSummaryRenderTest`.
- Portal tests: from `<wt>/web`, `CI=true npx ng test portal --include="<glob>"`; strip ANSI, grep `Test Files|Tests`. Never run the full TL suite. `npx ng lint portal` must report 0 errors.

## Review Focus

1. A classic chart whose saved XML or script carries `symbolDot="true"` must still draw squares, in the legend and the title. (Task 2, `aClassicChartIgnoresDot`.)
2. A near-white series colour with Dot gets its grey border as a circle, not a square box around a circle. (Task 2, `aNearWhiteDotHasARoundBorder`.)
3. A script `legends.symbolDot = true` reaches size and texture legends through `AllLegendDescriptor`; they must draw exactly as before. (Task 2, `sizeAndTextureIgnoreDot`.)
4. A highlighted chart wraps the colour frame in a composite; the title and legend must still draw dots (the guide-frame copy). (Task 2, `aHighlightedBarKeepsItsDots`.)
5. A size legend whose descriptor holds `symbolDot = true` opens with Square or Rounded shown (no Dot offered), and picking one clears the flag. (Task 4, helper spec.)

---

### Task 1: Descriptor, XML and script

**Files:**
- Modify: `core/src/main/java/inetsoft/uql/viewsheet/graph/LegendDescriptor.java` (getter/setter beside `isSymbolRoundCorners` ~273; `equalsContent` ~562; `writeAttributes` ~608; `parseAttributes` ~771; `LegendArray` ~1025; field ~1064)
- Modify: `core/src/main/java/inetsoft/report/internal/AllLegendDescriptor.java` (~263-271)
- Modify: `core/src/main/java/inetsoft/report/script/LegendScriptable.java` (~68)
- Create: `core/src/test/java/inetsoft/uql/viewsheet/graph/LegendSymbolDotTest.java` (Spring context as `LegendTitleFlagTest`, `@Tag("core")`)
- Modify: `core/src/test/java/inetsoft/report/script/LegendScriptableTest.java`

**Interfaces:**
- Produces: `boolean LegendDescriptor.isSymbolDot()`, `void LegendDescriptor.setSymbolDot(boolean)` (default false), overridden in `LegendArray` and `AllLegendDescriptor` to broadcast/read the last, as round corners do; script property `symbolDot`.

- [ ] **Step 1: Write the failing tests** in `LegendSymbolDotTest` (write/parse helpers as `LegendTitleFlagTest`):
  - `aLegendWithoutDotWritesNoAttribute`: `write(new LegendDescriptor())` does not contain `"symbolDot"`; nor does a descriptor with `setSymbolRoundCorners(false)`.
  - `dotRoundTrips`: `setSymbolDot(true)` → XML contains `symbolDot="true"`; `parse(xml).isSymbolDot()` is true and `isSymbolRoundCorners()` keeps its value.
  - `anOldFileReadsNoDot`: XML without the attribute, and XML with `symbolDot="false"`, parse to `isSymbolDot() == false`.
  - `equalsContentTellsDotApart`: two descriptors differing only in Dot are not `equalsContent`; equal after setting both.
  - `cloneKeepsDot`: `((LegendDescriptor) d.clone()).isSymbolDot()` is true.
  - `legendArrayBroadcastsDot`: `new LegendDescriptor.LegendArray(new LegendDescriptor[] { a, b }).setSymbolDot(true)` sets both; `isSymbolDot()` reads the last.
  
  In `LegendScriptableTest`: `symbolDotPropertyRoutesToDescriptor` (default `Boolean.FALSE`; `putMember("symbolDot", TRUE)` sets it) and `symbolDotBroadcastsAcrossAllLegendDescriptor`.

- [ ] **Step 2: Run and see them fail**
  Run: `./mvnw -o -q test -pl core -Dtest=LegendSymbolDotTest,LegendScriptableTest` → compile failure (`isSymbolDot` not found).

- [ ] **Step 3: Implement** the field, getter/setter, `equalsContent` term, `writeAttributes` (`if(symbolDot) writer.print(" symbolDot=\"true\" ");`), `parseAttributes` (`symbolDot = "true".equals(Tool.getAttribute(tag, "symbolDot"));`), the `LegendArray` and `AllLegendDescriptor` overrides, and `addProperty("symbolDot", "isSymbolDot", "setSymbolDot", boolean.class, LegendDescriptor.class)`.

- [ ] **Step 4: Run and see them pass** (same command; `Tests run:` > 0, `BUILD SUCCESS`). Also run `LegendTitleFlagTest,SizeLegendSeedTest,LegendFormatDialogModelTest` unchanged and green.

- [ ] **Step 5: Commit** `Feature #84612, L&F: legend descriptor and script carry a Dot symbol flag`.

### Task 2: Spec, wiring and the dot painter

**Files:**
- Modify: `core/src/main/java/inetsoft/graph/LegendSpec.java` (accessors beside `isSymbolRoundCorners` ~223; `equals` ~449; `hashCode` ~464; field ~486)
- Modify: `core/src/main/java/inetsoft/uql/viewsheet/internal/VSChartChromeDefaults.java` (beside `resolveSymbolRoundCorners` ~288)
- Modify: `core/src/main/java/inetsoft/report/composition/graph/GraphGenerator.java` (`setLegendProperties` ~8268; composite guide copy ~2027)
- Modify: `core/src/main/java/inetsoft/graph/guide/legend/ColorLegendItem.java` (`paintSymbol` 64-96)
- Create: `core/src/test/java/inetsoft/graph/guide/legend/ColorLegendItemDotTest.java` (context and `SVGSupport` stub as `ColorLegendItemShapeTest`)
- Modify: `core/src/test/java/inetsoft/uql/viewsheet/internal/VSChartChromeDefaultsTest.java`
- Modify: `core/src/test/java/inetsoft/report/composition/graph/ChartKeyTableTest.java`
- Modify: `core/src/test/java/inetsoft/report/composition/graph/LegendKeyFramesTest.java`

**Interfaces:**
- Consumes: `LegendDescriptor.isSymbolDot()` (Task 1).
- Produces: `boolean LegendSpec.isSymbolDot()`, `void LegendSpec.setSymbolDot(boolean)` (default false, in `equals`/`hashCode`); `static boolean VSChartChromeDefaults.resolveSymbolDot(boolean current, VizContext ctx)` = `ctx.modern && current`; package-private `RectangularShape ColorLegendItem.createSwatch(double x, double y, int size)` returning `Ellipse2D.Double(x, y, size, size)` when the spec has Dot, else `createSymbolRect(x, y, size, size)`.

- [ ] **Step 1: Write the failing tests.**
  `ColorLegendItemDotTest` (frame as `ColorLegendItemShapeTest.frame()`; paint `paintSymbol(g, 10, 10)` at 2x as `TextureLegendItemLinearSwatchTest.paint`):
  - `dotIsACircleInTheSquaresBox`: with `spec.setSymbolDot(true)`, `createSwatch(10, 10, 12)` is an `Ellipse2D` with bounds `(10, 10, 12, 12)`; without, it is not an `Ellipse2D` and has the same bounds.
  - `dotLeavesTheCornersEmpty`: painted with Dot, the pixel at user (11.0, 11.0) has alpha < 40 and the centre (16, 16) alpha > 200; painted without Dot (sharp square), (11.0, 11.0) alpha > 200.
  - `aNearWhiteDotHasARoundBorder`: colour `#FFFFFF` with Dot: pixel (11.0, 11.0) stays transparent (alpha < 40), the left edge midpoint (10.25, 16) is the border grey (alpha > 100).
  - `theMilestoneMarkerWinsOverDot`: a `ColorLegendItem` with a mocked `GShape` marker and Dot paints the marker in the `size x size` box (verify as `ColorLegendItemShapeTest`).
  - `sizeAndTextureIgnoreDot`: a `SizeLegendItem` (frame as an existing size test uses, or a `LinearSizeFrame` on 0..300) and a `TextureLegendItem` (`GridTextureFrame` as `TextureLegendItemLinearSwatchTest`) paint the same pixels with `symbolDot` true and false (compare `getRGB` arrays).
  - `specEqualityTellsDotApart`: two `LegendSpec`s differing only in Dot are not `equals`; their `clone()` keeps it.
  
  `VSChartChromeDefaultsTest.symbolDotOnlyForAModernChart`: the five assertions of `symbolRoundCornersOnlyForAModernChart`, for `resolveSymbolDot`.
  
  `ChartKeyTableTest` (use `generate(..., VizMark.MODERN_LIGHT, ...)` through a `chart` variant that takes a mark; colour descriptor `setSymbolDot(true)`):
  - `aDotLegendGivesDotSwatches`: on a modern bar coloured by Region, `swatchImage(swatch, 8)` has the corner pixel (2, 2) transparent and the centre (6, 6) painted (the proof); the first swatch's `svg(8)` differs from the same chart's without Dot and contains no `<rect`; `height(8)` is 8 and `width(8)` is 8, the same as without Dot.
  - `aDotSwatchFollowsSymbolSize`: with Symbol Size 15, `height(8)` is 10 and `swatchImage(swatch, 10)` has the corner (2, 2) transparent and the centre painted.
  - `aClassicChartIgnoresDot`: the same chart with a null mark and Dot set gives the same `svg(8)` as without Dot.
  - `aMergedLineIgnoresDot`: `lineAtSymbolSize(12)` with the colour descriptor's Dot set gives the same `svg(8)` as without.
  
  `LegendKeyFramesTest.aHighlightedBarKeepsItsDots`: a modern (`VizMark.MODERN_LIGHT`) highlighted bar (as `highlightedBar`) with the colour descriptor's Dot set: the key frame (`graph.getKeyFrames()[0]`) has `getLegendSpec().isSymbolDot()` true.

- [ ] **Step 2: Run and see them fail**
  Run: `./mvnw -o -q test -pl core -Dtest=ColorLegendItemDotTest,VSChartChromeDefaultsTest,ChartKeyTableTest,LegendKeyFramesTest` → compile failure (`setSymbolDot` on `LegendSpec`).

- [ ] **Step 3: Implement** `LegendSpec` accessors and equality terms; `resolveSymbolDot`; in `setLegendProperties`, `legend.setSymbolDot(VSChartChromeDefaults.resolveSymbolDot(desc.isSymbolDot(), vizContext));`; beside `gspec.setSymbolRoundCorners(...)`, `gspec.setSymbolDot(legend.isSymbolDot());`; in `ColorLegendItem.paintSymbol`, use `createSwatch` and turn antialiasing on when the spec has round corners or Dot.

- [ ] **Step 4: Run and see them pass** (same command). Then the regression set: `-Dtest=Legend*Test,ColorLegendItemShapeTest,TextureLegendItemLinearSwatchTest,ChartKeyTableTest,RichTitleKeyLayoutTest,RichTitleDialogServiceTest,RichTitleKeyDraftTest,LegendKeyFramesTest,RichTitlePainterTest,RichTitleKeyFitTest,RichTitleResolverKeyTest,ChartRichTitleKeyHeightTest,RichTitleLayoutTest,GeneratedLegendItemGapTest` (only the known failures may fail).

- [ ] **Step 5: Commit** `Feature #84612, L&F: a colour legend with Dot draws round swatches on modern charts`.

### Task 3: Dialog model (Java)

**Files:**
- Modify: `core/src/main/java/inetsoft/web/graph/model/dialog/LegendFormatGeneralPaneModel.java` (beside `symbolRoundCorners` ~148-181)
- Modify: `core/src/main/java/inetsoft/web/graph/model/dialog/LegendFormatDialogModel.java` (constructor ~119-128; `updateLegendFormatDialogModel` ~262)
- Modify: `core/src/test/java/inetsoft/web/graph/model/dialog/LegendFormatDialogModelTest.java`

**Interfaces:**
- Consumes: `LegendDescriptor.isSymbolDot/setSymbolDot` (Task 1).
- Produces: pane model `boolean isSymbolDot()/setSymbolDot`, `boolean isSymbolDotVisible()/setSymbolDotVisible` (JSON `symbolDot`, `symbolDotVisible`); `public static boolean isSymbolShapeVisible(String aestheticType, boolean dimension, VizContext ctx)` (today's round-corner rule: `ctx.modern && ("Color" && dimension || "Size" || "Texture")`); `public static boolean isSymbolDotVisible(String aestheticType, boolean dimension, VizContext ctx)` (`ctx.modern && "Color".equals(aestheticType) && dimension`).

- [ ] **Step 1: Write the failing tests** in `LegendFormatDialogModelTest`:
  - `symbolShapeAndDotVisibility`: the static helpers. `isSymbolShapeVisible` matches every case of `symbolRoundCornersToggleIsShownOnlyForAModernChart`. `isSymbolDotVisible` is true only for `("Color", true, modern)`, false for Size, Texture, Shape, Line, `("Color", false, modern)` and `("Color", true, LEGACY)`.
  - `theDialogShowsDotOnlyForAModernColourDimensionLegend`: through the constructor (as `visibleFor`), `getLegendFormatGeneralPaneModel().isSymbolDotVisible()` follows `isSymbolDotVisible`, and `isSymbolDot()` reads the descriptor's value.
  - `symbolDotIsWrittenToEditedLegendOnly`: as `symbolRoundCornersIsWrittenToEditedLegendOnly`, with `pane.setSymbolDot(true)`: the edited legend has Dot; the unrelated one does not.

- [ ] **Step 2: Run and see them fail**: `-Dtest=LegendFormatDialogModelTest` → compile failure.

- [ ] **Step 3: Implement** the pane fields; the two static helpers; the constructor sets `symbolRoundCornersVisible` from `isSymbolShapeVisible(...)`, `symbolDot` from the descriptor, and `symbolDotVisible` from `isSymbolDotVisible(...)`; the update writes `legendDesc.setSymbolDot(generalPaneModel.isSymbolDot())`.

- [ ] **Step 4: Run and see them pass**: `-Dtest=LegendFormatDialogModelTest,LegendSymbolDotTest`.

- [ ] **Step 5: Commit** `Feature #84612, L&F: Legend Properties' model offers Dot on modern colour legends`.

### Task 4: The Shape select (portal) and catalogs

**Files:**
- Create: `web/projects/portal/src/app/graph/dialog/legend-symbol-shape.ts`
- Create: `web/projects/portal/src/app/graph/dialog/legend-symbol-shape.spec.ts`
- Modify: `web/projects/portal/src/app/graph/model/dialog/legend-format-general-pane-model.ts` (add `symbolDot: boolean; symbolDotVisible: boolean;`)
- Modify: `web/projects/portal/src/app/graph/dialog/legend-format-general-pane.component.ts` and `.component.html` (187-198: the check box)
- Modify: `web/projects/portal/src/app/graph/dialog/legend-format-general-pane.spec.ts` (`createModel` gains `symbolDot: false, symbolDotVisible: true`)
- Modify catalogs: `core/src/main/resources/inetsoft/util/srinter.properties` (add `Rounded`, `Square`; remove `Round\ Symbol\ Corner`, now unused), `community-examples/localize/srinter_{en_US,fr_FR,ja_JP,zh_CN}.properties` (add both), each in alphabetical position.

**Interfaces:**
- Consumes: JSON fields `symbolRoundCorners`, `symbolRoundCornersVisible`, `symbolDot`, `symbolDotVisible` (Task 3).
- Produces (reused by #84623):
  - `export type LegendSymbolShape = "Square" | "Rounded" | "Dot";`
  - `export interface LegendSymbolShapeModel { symbolRoundCorners: boolean; symbolDot: boolean; symbolDotVisible: boolean; }`
  - `export function getLegendSymbolShape(model: LegendSymbolShapeModel): LegendSymbolShape`: Dot if `symbolDotVisible && symbolDot`, else Rounded if `symbolRoundCorners`, else Square.
  - `export function setLegendSymbolShape(model: LegendSymbolShapeModel, shape: LegendSymbolShape): void`: Square → round false, dot false; Rounded → round true, dot false; Dot → dot true, round unchanged.
  - `export function legendSymbolShapeOptions(dotVisible: boolean): CustomSelectOption<LegendSymbolShape>[]`: labels `"_#(js:Square)"`, `"_#(js:Rounded)"`, `"_#(js:Dot)"`, in that order, without Dot when `dotVisible` is false.

- [ ] **Step 1: Write the failing tests.**
  `legend-symbol-shape.spec.ts`: each mapping above, including: `getLegendSymbolShape({ symbolRoundCorners: true, symbolDot: true, symbolDotVisible: false })` is `"Rounded"` and `setLegendSymbolShape(that, "Square")` leaves `symbolDot` false; Dot keeps `symbolRoundCorners` true when it was true; `legendSymbolShapeOptions(false).map(o => o.value)` equals `["Square", "Rounded"]`.
  Pane spec:
  - `shows the Shape select in place of the round-corner check box`: `[data-test="legend-symbol-shape"]` exists, `#symbolRoundCorners` does not, its label is `_#(Shape)`.
  - `offers Dot on a colour legend`: three options; with `symbolDotVisible = false`, two.
  - `hides the select where the model hides it`: `symbolRoundCornersVisible = false` → no select.
  - `writes a pick back to the two flags`: `selectOption` Dot → `symbolDot` true; then Square → both false.

- [ ] **Step 2: Run and see them fail**
  Run: `CI=true npx ng test portal --include="**/graph/dialog/legend-*.spec.ts"` → fails (module not found / select missing).

- [ ] **Step 3: Implement** the helper file; the component gets `symbolShapeOptions` (getter from `legendSymbolShapeOptions(this.model.symbolDotVisible)`) and a `symbolShape` getter/setter over the helpers; the template replaces the check box block with a `col-6 form-floating` `custom-select` (`[options]="symbolShapeOptions"`, `[(ngModel)]="symbolShape"`, `[ngModelOptions]="{standalone: true}"`, `data-test="legend-symbol-shape"`) and `<label><span>_#(Shape)</span></label>`, as the alignment select is written. Catalog values: en `Square=Square`, `Rounded=Rounded`; fr `Carr\u00e9`, `Arrondi`; ja `\u6b63\u65b9\u5f62`, `\u89d2\u4e38`; zh `\u6b63\u65b9\u5f62`, `\u5706\u89d2`.

- [ ] **Step 4: Run and see them pass** (same command), then `--include="**/vsobjects/dialog/rich-title/*.spec.ts"` and `--include="**/vsobjects/objects/title/*.spec.ts"` unchanged and green, and `npx ng lint portal` with 0 errors.

- [ ] **Step 5: Commit** `Feature #84612, L&F: Legend Properties' Shape select (Square, Rounded, Dot)`.

## Final verification (controller, after the whole-branch review)

- Core: the regression set of Task 2 Step 4 plus `LegendSymbolDotTest,LegendScriptableTest,LegendFormatDialogModelTest,LegendTitleFlagTest,SizeLegendSeedTest`.
- Portal: the three `--include` runs of Task 4 and lint.
- Live check on the private server (:18393/18394, cluster port 5721), per the spec §6.
