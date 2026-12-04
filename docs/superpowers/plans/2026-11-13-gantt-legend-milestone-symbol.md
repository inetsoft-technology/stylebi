# Gantt Legend Milestone Symbol Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** The Gantt chart's color legend draws the milestone's fixed shape (e.g. diamond) in the status color instead of a rectangle.

**Architecture:** `ColorLegend` finds the milestone `PointElement` (hint `HINT_GANTT_MILESTONE`) in the graph and, if its shape frame is a field-less `StaticShapeFrame`, passes its `GShape` to a new optional field on `ColorLegendItem`, which paints it instead of the rectangle.

**Tech Stack:** Java 21, JUnit 5 (core module), `inetsoft.graph` legend/aesthetic classes.

**Spec:** `docs/superpowers/specs/2026-11-13-gantt-legend-milestone-symbol-design.md`

## Global Constraints

- Only Gantt color legends change; other chart types, shape/size/texture legends and the `LegendItem` base class are untouched.
- Existing `ColorLegendItem(Object, Object, VisualFrame)` constructor keeps its behavior.
- Symbol size from `LegendSpec.getSymbolSize()` applies; rounded-corners option does not apply to the shape.
- Repo files are CRLF: preserve line endings (use Edit, not script rewrites).
- Per user workflow: no commits and no intermediate builds. The user builds and commits at the end.

## Review Focus

- Gantt with no milestone field: no milestone element, rectangle kept (Task 2 test).
- Milestone shape frame bound to a field / categorical: rectangle kept (Task 2 test).
- Non-Gantt color legend (e.g. point chart with default static shape): still rectangle (Task 2 test).
- Milestone element carries a different color frame than the legend: not used, rectangle kept (Task 2 test).
- `Legend.findElement` may already resolve to the milestone point (last element wins): lookup must scan the graph, not rely on `getGraphElement()` (Task 2).

---

### Task 1: ColorLegendItem draws an optional shape

**Files:**
- Modify: `core/src/main/java/inetsoft/graph/guide/legend/ColorLegendItem.java`
- Test: `core/src/test/java/inetsoft/graph/guide/legend/ColorLegendItemShapeTest.java` (new; copy the Spring/`@SreeHome`/SVGSupport-stub scaffolding from `LegendItemLabelAlignmentTest`)

**Interfaces:**
- Produces: `public ColorLegendItem(Object label, Object value, VisualFrame frame, GShape symbolShape)`; `symbolShape == null` behaves exactly like the 3-arg constructor.

- [ ] **Step 1: Write failing tests** in `ColorLegendItemShapeTest`: paint an item built with `GShape.FILLED_DIAMOND` onto a `BufferedImage` (symbol size from the frame's legend spec) and assert (a) the symbol-box corner pixel is transparent/background while the center pixel is the status color; (b) the same item with `symbolShape == null` has the corner pixel filled with the status color. Use a `CategoricalColorFrame` with one value, as in the existing alignment test.
- [ ] **Step 2: Verify they fail** (the 4-arg constructor does not exist). Run: `./mvnw test -pl core -Dtest=ColorLegendItemShapeTest` — user runs at end of session.
- [ ] **Step 3: Implement** the 4-arg constructor and a `private final GShape symbolShape`; the 3-arg constructor delegates with `null`. In `paintSymbol`, when `symbolShape != null`, set the item color (same `GTool.getColor(frame.getColor(getValue()), getAlpha())` as today), enable antialiasing, call `symbolShape.paint(g2, x + 2, y + 1, size - 2, size - 2)` (same geometry as `ShapeLegendItem`), dispose, and return; otherwise the existing rectangle path is untouched.
- [ ] **Step 4: Verify tests pass** (same command; user runs at end).

### Task 2: ColorLegend resolves the milestone shape

**Files:**
- Modify: `core/src/main/java/inetsoft/graph/guide/legend/ColorLegend.java`
- Modify: `core/src/main/java/inetsoft/graph/guide/legend/Legend.java` (only if no accessor exists: add `protected EGraph getGraph() { return graph; }` near `getGraphElement()` at ~line 1209)
- Test: `core/src/test/java/inetsoft/graph/guide/legend/ColorLegendMilestoneShapeTest.java` (new, same scaffolding)

**Interfaces:**
- Consumes: Task 1's 4-arg `ColorLegendItem` constructor.
- Produces: `private GShape findMilestoneShape()` in `ColorLegend` (null when none).

- [ ] **Step 1: Write failing tests** building an `EGraph` with an `IntervalElement` and a `PointElement`, both with the same `CategoricalColorFrame("Status")`; then `new ColorLegend(colorFrame, graph)` and inspect the created item (cast/`createLegendItem` via a test subclass in the same package) and assert on `ColorLegendItem`'s painted pixels or exposed shape:
  - `milestoneFixedShape_itemUsesDiamond`: point element has hint `PointElement.HINT_GANTT_MILESTONE = "true"` and `StaticShapeFrame(GShape.FILLED_DIAMOND)` -> diamond drawn.
  - `noMilestone_rectangle`: no point element -> rectangle.
  - `milestoneFieldBoundShape_rectangle`: point shape frame is `CategoricalShapeFrame("Other")` or `StaticShapeFrame` with `setField("Other")` -> rectangle.
  - `milestoneDifferentColorFrame_rectangle`: point element uses a different color frame (different field) -> rectangle.
  - `plainPointChart_rectangle`: point element without the milestone hint, default static shape -> rectangle.
- [ ] **Step 2: Verify they fail** (user runs at end).
- [ ] **Step 3: Implement** `findMilestoneShape()`: loop `getGraph()` elements; skip unless `"true".equals(elem.getHint(PointElement.HINT_GANTT_MILESTONE))`; require `elem.getColorFrame()` to equal `getVisualFrame()` (use `equals`, as `EGraph.getVisualFrames` treats equal frames as shared; builder confirm against a real Gantt that the two elements' color frames compare equal, else compare `getShareId()` as in `Legend.getElementColor`); require `elem.getShapeFrame()` to be a `StaticShapeFrame` with `getField() == null` and `getShape() != null`; return that shape. `createLegendItem` passes the result as the 4th argument. Handle null graph.
- [ ] **Step 4: Verify tests pass** (user runs at end). Then manually open a Gantt with a milestone and a Status color binding and confirm the legend shows diamonds; confirm a Gantt without milestone and a scatter chart still show rectangles.
