# Chart rich title, Phase 2 item 0: fix wave F1-F7

- Date: 2026-12-17
- Branch: community `rich-title-p2-fixwave` (local; renamed `bug-<fix-wave issue id>` once the issue exists), base
  `origin/epic-74519` `2fea2159b3`. One PR into `epic-74519` (owner, P2).
- Feature: #84493 (Phase 2 of #83691, epic 74519); this item is its fix-wave Bug.
- Evidence: `E:/Temp/rich-title-p2-fixwave-2026-12-17/verify/F<n>/report.md` (one verification report per item, live on
  :18380) and `summary.md`. Decisions log: `notes.md` in the same folder.

## 1. Intent

Fix the Phase 1 leftovers that are live on the epic and cheap to fix, before Phase 2 adds new run kinds. Each item was
reproduced on the current epic head first; two of the handoff's accounts were wrong in detail (F1, F6) and the
corrections are below. Nothing here changes what a chart without a rich title or a classic chart stores, sends or
exports.

## 2. Goals, non-goals, anti-goals

| # | Problem (as verified) | Decision (owner, 2026-12-17) |
|---|---|---|
| F1 | A failing run expression costs the chart its plot in the viewer and the composer ("Failed to generate graph" and a Warning); the title still draws with "—". Exports already skip it. The dialog names the failing field but never says the plot won't draw. Plus: the hidden plain title can fail the plot after convert; the run keeps a stale value; OK hides the failure until Refresh. | (a): a dialog note only. The viewer and composer keep failing the plot, as for a plain title. The three small follow-ups are fixed. |
| F2 | "+ Text" after a text run joins the words ("Weekly Active BaseText"); typing over the default appends to "Text"; with a row selected the run always lands in column 1. | A "Space before" option on text runs, ticked by + Text after a text run; the default text is selected on focus; a selected row's new run goes to its first empty column. |
| F3 | In the composer, an assembly within 20 px of the canvas top gets the hover strip over the title's left 143 px; a click there opens Show Summary Data. | (a): right-align the strip for every modern assembly on the composer canvas. Re-rules the 12-14 "stays". |
| F4 | The fit removes a badge that fits because the label after it can't keep one character. | (a): rule C + E (§4.4). The s5 design text changes. |
| F5 | Title height costs 6-9 µs a call, 0.1-0.6 % of server time. | Closed, no code (Claude's call, not objected to). |
| F6 | Sideways scroll below 800 px; the Cell band 0-4.5 px under the pane above; the classic-shell Type label over the band; #9794 left stepper labels 5.5 px off centre and two label styles. | One CSS-only commit; labels above their boxes in the modern style (Claude's call). |
| F7 | 11 unused catalog keys, internal references in test comments and names, end-of-file and whitespace errors. | One mechanical commit; rename the 4 `aSliceN` tests; leave local paths in committed docs and the fr note (Claude's call). |

Non-goals: per-run isolation in the viewer (F1 (b) was declined); changing how a plain title fails; the composer strip on
other hosts (embedded chart, wizards); anchoring the composer strip in the lane; the Phase 2 items; the "seen along the
way" findings in `summary.md`.

Anti-goals (Phase 1 §2, still binding): a chart without a rich title changes in any byte (XML, client model JSON, export
output); a classic chart changes in any way; the screen and an export show different text; an author's chart script that
sets `title` stops working. F3 moves modern plain-title charts' composer strip too: chrome only, owner-approved, no bytes
change.

## 3. Approaches considered (per item; the owner picked in the session)

- **F1.** (a) dialog note only — picked; (b) per-run fallback everywhere, plot draws, INFO toast (Claude's pick: the
  table title, Text, hyperlink and cell-format values already fail softly, and #82616 left the viewer unchanged without
  arguing for it); (c) follow #82616: same as (a) plus the export test. The owner chose to keep the rich title failing
  exactly like a plain title.
- **F2.** "Space before" flag — picked; always space touching text runs with a "Join" opt-out (reverses N17/s3 Q4/s5 C5
  and changes existing glued pairs); a leading space in the default text (lost on retype, paste, "Use a Text value" and
  translation, because the pane trims and `.properties` drop leading whitespace).
- **F3.** All modern assemblies on the composer canvas — picked; rich-title charts only (plain modern charts keep the
  problem, a strip jumps sides when a title turns rich); leave it.
- **F4.** Rule C + E — picked; C alone; leave the rule (rare: the 90 demo rich titles hold one badge or symbol).
  Rejected earlier by the analysis: B and D (they leave dangling arrows or cut the headline to keep a badge).

## 4. Design

### 4.1 F1: say the plot won't draw, and the three follow-ups

1. **Dialog note.** Every "This expression failed: …" note the dialog shows for a rich-title expression
   (`rich-title-checks.ts` `~308`, used by the run pane fields and the Title pane's Screen reader text) gains a second
   sentence saying the chart won't draw in the viewer or the composer until it is fixed, and that exports skip it.
   Suggested text: "Until it's fixed, the chart shows "Failed to generate graph" in the viewer and the composer.
   Exports skip it." One new catalog key in `core/src/main/resources/inetsoft/util/srinter.properties` and the four
   `community-examples/localize/srinter_*.properties`. Highlight-rule thresholds are unchanged (an unreadable driver is
   no match, s8 C11) and get no note.
2. **Hidden plain title.** When a chart has a rich title, its plain `title` dynamic value is not evaluated (it is not
   drawn: a modern chart draws the rich title, a classic chart draws the rich title's flattened text). Builder must
   first prove nothing reads the plain value's runtime value while a rich title is set: N9 (`title` read and write go
   through the rich title), the auto title carry-over (N4), bookmarks, convert-to-plain (`ComposerObjectService` ~742
   sets the plain value only when converting back), the Recommender. If something does read it, tolerate its failure
   instead (log at debug, never rethrow). Charts without a rich title: unchanged by construction (gate on
   `richTitle != null`).
3. **OK shows the result at once.** After `changeRichTitle`, the composer clears the chart's cached graph, as the
   hide-legend branch of the same service already does (`ComposerObjectService` ~760-764), so a failing run shows its
   failure immediately and a fixed one draws immediately.
4. **No stale run value.** When a rich-title value fails to evaluate, its runtime value is cleared before the failure
   propagates, so the title draws the run's Missing text (or hides it under Hide when missing, or shows "—") instead of
   the value from an earlier state. In the data phase (`ViewsheetSandbox.updateAssembly`, the per-title-value loop
   added by #82616) all title values are evaluated and the first failure is rethrown after the loop, so a later run is
   not left stale either; outside an export the plot still fails exactly as today. The view phase
   (`ViewsheetSandbox.executeView`, which runs the chart's dynamic values, title included, unguarded) gets only the
   clearing: a failing rich-title value's runtime value is cleared before the failure goes on to the existing catch, and
   nothing else about what `executeView` runs or skips changes. The acceptance test is the live "Selection" check of
   the F1 report (§2.3): after the selection is cleared, the run shows its Missing text or "—", not "in NORTH"; if the
   two phases' order still leaves a stale value, find out why before widening the change. The plain title's own
   runtime-value handling is unchanged.
5. **Missing test.** An export test for a failing rich-title run (the plot is built, the warning is set, the run is
   "—"), next to `AbstractVSExporterDynamicValueFailureTest`'s plain-title cases.

Tests: the note in `rich-title-checks.spec.ts` and the Title pane spec; a sandbox test (Spring context, `@SreeHome`) for
item 4 in both phases (good value, then failing value: runtime value null, through `updateAssembly` and through
`executeView`; a working run after a failing one is evaluated in `updateAssembly`; outside an export the failure still
propagates; what `executeView` skips after a failure is unchanged); item 2 (a chart with a rich title and a failing plain value draws; without a rich
title the plain failure still propagates: `failingChartTitleStillFailsOutsideExport` stays green); item 3 in the composer
service test; item 5.

### 4.2 F2: "Space before", select on focus, first empty column

- **Model.** `TextRun` gains `spaceBefore` (boolean, default false), with read/write, `equals`, `hashCode` and `clone`.
  XML writes the attribute only when true; absent reads false, so every existing title and its XML stay byte-identical.
  Server draft (`RichTitleDraft`/`RichTitleDrafts`) and the TS draft (`rich-title-draft.ts`) carry it. The model lives in
  the host-neutral `richtitle` package (KPI card can use it).
- **Layout** (`RichTitleLayout.Line.update`). Between two runs on the same drawn line, when the later run is a text run
  with `spaceBefore` and the earlier run is a text run, the gap is the width of one space in the later run's font
  (through the `TextMeasurer`). No gap at the start of a line or cell, after `breakBefore`, or at a wrap break. No extra
  gap when the earlier run's text ends, or the later run's text starts, with whitespace. After a symbol or badge the
  existing automatic gap applies and the flag adds nothing.
- **Fit** (`RichTitleFit`). A flagged join is a possible wrap break (s5 C5's "never between touching text runs" still
  holds for unflagged joins); the gap is dropped at the break.
- **Flattened text** (`RichTitleText.cellText`). A flagged join inserts one " " unless whitespace is already there, so
  the screen reader text, the hover text, the info label and convert-to-plain agree with the drawing.
- **Dialog.** A "Space before" checkbox in the run pane's "Place in title" group, for text runs, beside "Start a new
  line". + Text ticks it whenever the new run lands directly after a text run in the same line, however it was
  targeted: a run selected, or a row selected whose new run falls back to a column that already has runs (the demo
  case: "Weekly Active Base", then Row 1 + Text, reads "Weekly Active Base Text"). It is not ticked when the run starts
  an empty column or follows a symbol or badge. One new catalog key (five catalogs).
- **Select on focus.** After + Text or + Badge, `RichTitleRunPane.focusValue()` selects the default value, so typing
  replaces "Text"/"Badge".
- **First empty column.** With a row selected, + Text, + Symbol and + Badge go to the row's first column with no runs and
  not covered by a span; when every column has runs, today's rule stands (the first uncovered column, after its last
  run). `addRun` and the dialog's `textTargetFull` cap check stay in sync. The s2 design's placement sentence is
  superseded by this design (the committed s2 file is not edited).
- Unchanged: N17 and s3 Q4 for an unflagged join ("joined as written"); `textRunsAbutInALine` and
  `textRunsJoinAsWrittenAndCellsWithASeparator` stay green.

Tests (from the F2 report §6): draft-ops (flag set after a text run whether a run or a row was selected, not after a
symbol or badge, not in an empty column; first empty column chosen; full row falls back to today's column; cap still
counts); run-pane (checkbox for text runs, round trip; value selected after + Text);
`RichTitleLayoutTest` (one-space gap with the flag, none without; none at line start, after `breakBefore`, at a wrap
break; no double gap with a typed space); `RichTitleFitTest` (a flagged join is a break point); `RichTitleTextTest` /
`RichTitleSpeechTest` (one space inserted, never doubled, hidden runs still collapse); XML round trip (absent = false and
not written; `spaceBefore="true"` survives).

### 4.3 F3: right-align the composer strip for modern assemblies

- `mini-toolbar.component.ts`: a new input (for example `alignEnd`), default false, set only by the composer canvas mount
  (`editable-object-container.component.html` ~380).
- When `alignEnd` and the strip is modern, the host takes the assembly's width (`mini-toolbar.component.html` ~28) and the
  pill is pushed to the right end with one scss rule (`margin-left: auto`), the same layout as the anchored strip. A card
  that runs past the visible canvas clamps as a classic strip does (`MiniToolbarService.getToolbarWidth`).
- Classic strips, the anchored and corner-kebab strips, the viewer, the binding pane, the wizards, the embedded chart and
  the data-tip/pop-component path (`topY`/`leftPx` NaN) are unchanged. `MiniToolbar.topY` is unchanged.
- On a top-row chart the strip now covers row 1's end on hover, as D13 accepts in the viewer.

Tests: TL cases (a modern floating strip with `alignEnd` spans the bound width and its pill's right edge equals the
host's; a classic strip keeps today's width bindings; anchored and corner strips unchanged); the existing `topY` cases in
`mini-toolbar.component.spec.ts` unchanged. Regression sweep on the composer canvas: chart, table, crosstab, calc table,
selection list/tree/container, calendar; light and dark; top ≤ 20 and > 20; wide, narrower than the pill, past the visible
canvas; zoom 50/100/200 %; Hide MiniToolbar; keyboard focus (`forceShow`); the data-tip path.

### 4.4 F4: keep a badge or info symbol that fits

`RichTitleFit.fitZone` (C1 step 1). When a label can't keep one character before "…", it is removed. Then:
- **C.** A direction or dot symbol directly before it goes with it (Q3's reason: no symbol pointing at a gone number).
  A badge or info symbol before it stays while the line fits; if the line still doesn't fit, kept marks are dropped from
  the end, a dropped badge taking the symbol that leads it, before the cut moves to the zone's previous label. So no
  text, "…" position or value size ever differs from today; only marks survive.
- **E.** A direction or dot symbol also goes with its label when no label precedes it in the zone (after a value run or at
  the line start), so "$4.82M ▲ 12.4% vs Q2" with a Shrink-when-narrow headline drops "▲" with "12.4%" instead of
  shrinking the headline to keep a lone arrow.
- The committed s5 design (`docs/superpowers/specs/lookfeel/2026-12-11-chart-rich-title-s5-fit-design.md`) gets one
  sentence each in C1 step 1 and the Q3 note, pointing to this design.

Tests (`RichTitleFitTest`, `FakeTextMeasurer`, fill cell): a badge before a label that goes stays when it fits and drops
when it doesn't; a symbol before a label that goes still goes; an info symbol stays with the text before it; kept marks
never change the texts (sweep every width against today's texts with the marks removed); a dropped badge takes its
leading symbol; E's arrow after a marked headline; a wrap case where line 2 keeps the badge. All existing layout, fit and
wrap tests stay green (the F4 probe ran 130 unchanged). Only RTB Fonts Chart3 and its dark copy change at their saved
size (probe over 400 saved charts).

### 4.5 F5: closed

No code. Rule carried into the Phase 2 designs (added to the Phase 2 handoff): nothing derived from the plot (legend
entries, targets, rule results) is computed inside the title-height `content()` path; it is recorded once per plot build,
as series colours already are.

### 4.6 F6: dialog CSS

All dialog-only CSS, measured by injection on the live page at 1600/1280/1024/800/640/560 px, light and dark, en and fr
(F6 report §5, rules in `verify/F6/tooling/css/`):
1. Narrow widths: the font-pane row wraps (`flex-wrap: wrap`, `row-gap`, `> .col { width: auto }` — without the last the
   row wraps at 1600 too); the cell pane's padding grid goes to one column below 800 px (a media query matching the
   dialog width rule in `_dialog.scss`; a container query was rejected because it clips fixed-position popups); check box
   labels in the groups wrap; the rule's Custom font popup gets `max-width: 100%`.
2. Classic shell: the field after a scope band gets `margin-top: var(--inet-space-4)` (`:where(body:not(.viz-shell))`).
3. Cell band: `.rich-title-cell-pane { margin-top: 0.75rem; }`, matching the highlight and title panes (14.5 px ink
   gap). Re-measure: one F6 screenshot taken with the injected rules still showed the band close under "Driver now".
4. #9794 fallout, modern shell only: plain `label.form-label` in `.shell-form-row--field` (and nested kids) stand above
   their box in the modern label style (12 px, weight 500, line-height 1.4, `--inet-text-muted-color`). Row span, Column
   span, Radius and Height rows grow by one label line (a text run's panes about 35 px taller at 1600).

Tests: source guards for each rule (the `*.source.spec.ts` pattern) and a live re-measure at the six widths, every pane.

### 4.7 F7: mechanical

From the F7 report §2 (exact lists there): delete the 11 unused keys from the five catalogs
(`verify/F7/tooling/drop-unused-keys.js` does exactly that and keeps line endings); replace the 7 test comments with
internal references and rename the 4 `aSliceN…` test methods; remove the 3 end-of-file blank lines and the 2
whitespace-only lines in the s4 plan. The specs that assert those strings are absent stay as they are.

## 5. Verification

- Core: each new or changed test class alone (`-Dtest=<Class>`), then the rich-title sets (`RichTitle*Test`,
  `ChartRichTitle*Test`, the s5 fit set) and the plain-title byte checks: `TitleInfoTest`,
  `VisibleDesignValueRoundTripTest`, `TitleLaneHeightRowTest`, `VSChartModelTitleLaneTest`, `ChartAutoTitleTest`,
  `ExporterDarkOptOutTest`, `CardTintExportTest`, `AbstractVSExporterDynamicValueFailureTest`. Web: the changed specs with
  `--include`, the TL specs of mini-toolbar and the run pane with `portal:test-tl --include`, then the full portal suite
  (`CI=true`, one known Windows CRLF failure in `file-format-pane.component.source.spec.ts`).
- Live hand check on :18380 (private home): F1 fixtures `Rich Title P2/F1/` (dialog note, convert-then-fix draws, OK
  shows the result, no stale value after a selection clears; exports unchanged); F2 the demo case (screen reader text
  "Weekly Active Base Text", PNG/PDF show the space, viewer and export agree) and placement; F3 the sweep in §4.3;
  F4 RTB Fonts Chart3 at 376 in viewer, composer, PNG and PDF (badge ends at 247) and RT6 Close at a lane of about 170;
  F6 the six widths. A plain-title chart beside each to prove it unchanged.

## 6. Claude's calls (the owner may overrule)

- F1.4 covers both evaluation phases, but changes the view phase only by clearing the failing value (not by evaluating
  the remaining title values apart), so the hot path keeps its current flow.
- F2's first-empty-column rule keeps today's fallback (first uncovered column, after its last run) when every column has
  runs; the committed s2 design is not edited.
- F5 closed with no code; F6 includes the zoom-only widths and puts labels above their boxes; F7 renames the four
  `aSliceN` tests and leaves local paths in the committed docs.

## 7. Left to the builder

Exact strings (within the meaning above); test names; whether item F1.2 skips or tolerates the plain value (decided by
the read check it describes); the helper shape in `ViewsheetSandbox`; the order of commits (one per item is expected).
