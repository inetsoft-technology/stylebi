# Chart rich title, Phase 2: the legend's symbol settings in the legend run's pane

- Date: 2026-12-18
- Feature: #84623, child of #84493 (Phase 2 of the chart rich title, #83691; epic 74519); a follow-up of the legend run
  #84494 (PR stylebi#9879).
- Branch: community `feature-84623`, off `origin/epic-74519` (`c6392ad1b7`). One PR into `epic-74519`, opened after
  #84612 (the Shape select) merges and this branch is rebased onto it.
- Builds on: `2026-12-17-chart-rich-title-p2-legend-key-design.md` (the legend run; its §2, §3 and §4 bind this item).

## 1. Intent

The legend run draws its swatches at the colour legend's Symbol Size and Shape. Once a title shows the legend, the
chart's own legend is usually hidden (the dialog offers to hide it). Legend Properties needs a selected legend, so today
a hidden legend's symbol settings can only be changed by Show Legend, select it, Legend Properties, then Hide Legend.
This item puts the legend's own Symbol Size and Shape in the Rich Title dialog's pane for the legend run.

## 2. Decisions (owner, 2026-12-18)

| # | Question | Owner's answer |
|---|---|---|
| Q1 | (a) a field in the legend run's pane, or (b) a route from Chart Properties to Legend Properties for a hidden legend | "(a) Field in run pane" |
| Q2 | Also the Shape select (Square / Rounded / Dot) that #84612 adds to Legend Properties | "1: Size + Shape": Symbol Size now, Shape after #84612 merges, one PR |
| Q3 | Which legends the fields write when the title's legend draws from several | "A: All it draws from": every such legend; the fields show the first one's value; OK writes only what the author changed |
| Q4 | Where the fields sit and when they show | "A: Own group, always": a "Legend symbols" group, shown with the legend shown or hidden |

Recon behind Q1: Chart Properties has no legend setting, and Legend Properties finds its legend by the drawn legend's
index (`ChartRegionHandler.createLegendFormatDialogModel`, `getLegendAreas()[legendIdx]`), which a hidden legend does
not have. The Rich Title dialog already writes the legend on its OK ("Hide legend").

## 3. Goals, non-goals, anti-goals

**Goals**
- The legend run's pane has the legend's Symbol Size and Shape. They are the legend's own settings: the chart's legend
  and the title's legend stay one setting, shown or hidden.
- The dialog's preview shows an unsaved Symbol Size or Shape at once.
- OK writes them in the same undo step as the title.

**Non-goals**
- Any other legend setting in the Rich Title dialog (title, alias, position, gap, padding, scale).
- A route to Legend Properties for a hidden legend; a legends section in Chart Properties (Q1 b).
- A swatch style that belongs to the run rather than the legend (#84612 D3).
- Other run kinds, plain titles, classic charts (the legend run is modern only).

**Anti-goals** (Phase 1 §2 and the legend run's §3, binding)
- A chart without a rich title, or a rich title without a legend run, changes in any byte (XML, client model JSON,
  export output).
- Opening the dialog and pressing OK changes any legend setting: only a value the author changed is written (Q3).
- The title changes the chart behind the author's back: the group says these are the chart legend's settings (Q4).
- The title height depends on the data (H1): see §4.4.

## 4. Design

### 4.1 Which legends (Q3)

The legends the title's legend draws from are the frames `ChartKeyTable.of` reads: `EGraph.getKeyFrames()` filtered by
`ChartKeyTable.isKeyFrame` (each colour frame, and a shape, line or texture frame a colour frame is merged into; never
the engine's own hides). Each frame names its legend descriptor exactly as a drawn legend does
(`LegendArea`: `GTool.getFrameType(frame.getClass())`, `frame.getField()`, `GraphUtil.getTargetFields(frame, egraph)`,
`GraphUtil.isNodeAestheticFrame`) and `GraphUtil.getLegendDescriptor(info, legends, field, targetFields, type, node)`,
as `ChartRegionHandler.updateLegendProperties` does. So the pane reaches the same descriptors Legend Properties would
edit if each of those legends were shown. Frames are de-duplicated by descriptor, in key order.

A frame whose descriptor does not resolve (for example a frame made by script) is left out. When none resolves, the
group is left out (as for a chart with no colour legend).

### 4.2 What the dialog knows

- The preview (`RichTitleDialogService.preview0`, which already reads the plot's key frames) reports, when the title
  has a legend run and at least one legend resolves: the legends (type, field, target fields, node), the first one's
  stored Symbol Size and Shape, and whether Shape and Dot are offered. Shape and Dot are offered when any of the
  legends offers them, by #84612's rules (`LegendFormatDialogModel.isSymbolShapeVisible` / `isSymbolDotVisible`).
  A title without a legend run gets nothing new in its preview model.
- The dialog holds the author's unsaved edits beside the draft, as it holds "Hide legend": a value is null until the
  author changes it. The fields show the edit, else the stored value.
- The edits ride where "Hide legend" rides: the dialog result, `ChangeRichTitleEvent` (direct path),
  `TitlePropPaneModel` (opened from Chart Properties, applied on its OK), and the launcher's seed (reopening the dialog
  inside the same Chart Properties session shows the pending values). Each carries the legends from §4.1 with the
  edits, so the OK needs no plot.

### 4.3 The pane (Q4)

- In the legend run's pane, a group "Legend symbols" between Content and Colour:
  - "Symbol Size": the number stepper Legend Properties uses, 6 to 50, with its range warning.
  - "Shape": #84612's select (Square / Rounded / Dot) through its shared helpers (`legend-symbol-shape.ts`), shown when
    Shape is offered; Dot listed when Dot is offered.
  - One line under them: "These are the chart legend's own settings, so they change the chart's legend too."
- Shown whether the chart's legend is shown or hidden. Left out when the title's legend has no legend to draw from (the
  existing note "This chart has no colour legend, so the title's legend is empty." says why).
- Labels reuse Legend Properties' catalog keys; the group heading and the note are new keys in the five catalogs.

### 4.4 Preview

- The preview request carries the unsaved edits. The preview builds the key's entries from the plot's own frames, as
  today, and gives each new legend item of an edited legend a copy of its frame's `LegendSpec` carrying the edits
  (`LegendItem` paints its symbol from that copy instead of the frame's spec). The items are new for each preview, so
  the cached plot is never changed and no plot is rebuilt. Entries without an edit are built as today. (Copying the
  frames instead fails: a legend finds its graph element by frame identity, `Legend.findElement`, and uses it for
  alpha, item order and a merged legend's colours.)
- Height (H1, legend design §4.4): the swatch height is 0.75 em x Symbol Size / 12 clamped to the line (D1 b), so
  Symbol Size never changes the title's height. It changes the stand-in width (swatch plus eight "0"), which is a
  setting, not data.
- A line swatch keeps its default box at any Symbol Size (D1 b), so on a line legend the title does not change; the
  chart's legend still takes the size.

### 4.5 Apply

- Both OK paths (`ComposerObjectService.changeRichTitle` and `ChartPropertyDialogService.applyRichTitle`) apply the
  edits only when the title being applied has a legend run, before the plot is cleared, next to `hideColorLegends`.
- Each edited value is written to every legend from §4.1 and to every colour legend "Hide legend" acts on
  (`GraphUtil.getLegendDescriptors(..., COLOR_LEGEND)`), so a colour legend merged into a shape, line or texture legend
  takes the value too (Q3). It goes on the design descriptor and on the runtime descriptor when there is one (as
  `hideColorLegends` does). The fields show the stored (design) value, as Legend Properties does. Symbol Size through `setSymbolSize` (clamped 6-50). Shape through #84612's
  mapping: Square and Rounded go to legends that offer Shape; Dot goes to legends that offer Dot, and the others keep
  their value.
- A value not edited is not written. No edit: no descriptor changes.
- Undo: one step with the title (both paths are `@Undoable`; the viewsheet checkpoint holds the descriptors, as
  `ChartRichTitleCheckpointTest` shows for "Hide legend").

### 4.6 Sequencing with #84612

Symbol Size, the legends of §4.1, the state of §4.2, the preview and the apply are built first. The Shape select is added
after #84612 is on `epic-74519`, by rebasing onto it and reusing its descriptor field `symbolDot`, its
`LegendFormatGeneralPaneModel` mapping and its helpers. The PR opens after that.

## 5. Tests

Core (each new or changed class run alone too):
- Legends (§4.1): a colour legend; a multi-style chart's per-measure colour legends; colour merged into a shape and into
  a line legend on one field (the merged legend's descriptor); a network's node colour legend; a hidden colour legend
  (still found); a size legend and a gradient (not found); de-duplication and order.
- Preview: the swatch at an edited size (box and SVG equal a plot built at that size); Rounded and Dot after the
  rebase; the cached plot's frames unchanged; no edits give today's entries; the title height unchanged across sizes 6,
  12 and 50; a title without a legend run gets no new field.
- Apply, both paths: only edited values written, to every legend, design and runtime descriptors; no edit leaves the
  XML bytes equal; a title without a legend run ignores edits; undo restores the size and shape with the title.
- The legend run's existing classes and `Legend*Test` stay green.

Web:
- Run pane: the group for a legend run with legends; left out with none; stepper range and warning; the Shape select
  and its Dot option follow the offers; edits held and shown after selecting another run; the note.
- Dialog, launcher and Chart Properties: edits in the result, the event and `TitlePropPaneModel`; the reseed; the
  preview request carries them.

## 6. Live check (private server)

`Rich Title Demo/key-followups-check/` copies with the colour legend hidden: change Symbol Size and Shape through the
pane without showing the legend. The title's swatches follow in the viewer and in PNG/PDF exports; Show Legend shows
the same size and shape; undo restores both; OK alone changes nothing; a chart without a legend run is unchanged. Also
a multi-style chart and a colour + shape chart, and a dashboard 08 copy with Dot.

## 7. Claude's calls

- The legends are found from the plot's key frames with Legend Properties' own descriptor lookup (§4.1), not from a
  binding rule, so the pane edits exactly what the swatches are drawn from.
- The dialog carries the legends it found to the OK, so applying needs no plot.
- The preview paints an edited legend's swatches through a spec override on its own new legend items (§4.4); the chart
  engine gains that one hook on `LegendItem`, which changes no drawn output when unset.
- Both descriptors (design and runtime) are written, as "Hide legend" does.
- A Dot picked on a key whose legends offer Dot only in part goes only to those; the others keep their shape.
- On a line-only legend the Symbol Size field still shows (it is the legend's setting); the title's line swatch does
  not change.
