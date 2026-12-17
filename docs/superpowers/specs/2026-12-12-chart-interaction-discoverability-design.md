# Chart interaction discoverability: toolbar, right-click menu, state

**Status:** draft for study. Not filed in Redmine, not reviewed, nothing implemented.
**Origin:** review of the chart mini toolbar, chart menu, axis menu, legend menu and data point menu
after the modern look landed (Look and Feel epic 74519). Users report actions that seem lost, and
"Properties..." appearing under the axis menu.
**Companion doc:** `2026-12-12-component-interaction-scope-design.md` (feature work: how components
respond to brush and drill filter). This doc is the part that can ship without that feature.
**Extends, does not replace:** `lookfeel/chart-card-slice1-design.md`,
`plans/2026-08-05-chart-card-pr3-toolbar-chain.md`, `specs/2026-10-22-corner-kebab-design.md`,
`lookfeel/chart-card-design/Zoom naming - ticket.md`.

## 1. Findings

No action was deleted from the modern chart. They were demoted, and a few were never reachable from
the right-click menu. All of this is from `chart-actions.ts` and `abstract-vs-actions.ts`, plus a
comparison with the classic toolbar. Menus were not inspected in a running build for every target.

1. **Selection actions never reach the strip.**
   - Drill Down/Up Filter, Brush, Zoom, Exclude Data and Show Details are toolbar actions only. None is in
     the right-click menu (`createMenuActions`).
   - The modern strip shows at most three buttons plus the kebab, and `stableFirst` fills them with Show
     Summary Data, Show Enlarged and Properties/Binding.
   - So the actions that depend on what you selected are always in the kebab, at the card's top-right,
     far from the mark you clicked.
   - The classic toolbar showed all of them as icons at once (Hide MiniToolbar, Drill Down Filter, Brush,
     Zoom, Exclude, Show Summary Data, Show Details, Enlarge, Edit, More), with no cap.
   - Below 34px card height there is no strip and no kebab, and right-click cannot reach them either.
2. **"Properties..." is ambiguous and misplaced.** The first menu group runs Axis Properties, Legend
   Properties, Properties, Title Properties, Format, Hide... With an axis selected you see "Axis
   Properties..." then a bare "Properties...", which opens the whole-chart dialog.
3. **Labels and icons disagree.** `chart clear-zoom` is "Clear Zoom" in the toolbar and "View All Data" in
   the menu; `chart clear-brush` is "Clear Brush" and "Clear Brushing". Four phrasings exist for showing
   hidden titles, axes and legends. Filter, Conditions and Date Comparison share one icon, and
   Properties and Legend Properties share another.
4. **Scope is hidden.** Zoom, Exclude and axis drill act on the one chart. Drill Down/Up Filter and Brush
   reach other components on the same data (see companion doc, section 2). Nothing in the names says so.
5. **Drill Up Filter is hard to find.** After a Drill Down Filter it appeared in the kebab only once an
   x-axis label of the filtered chart was clicked. With a bar selected it was absent, the funnel icon on
   the chart did nothing on click, and the axis "−" showed no change.
6. **Axis drill redraws other charts.** Their values did not change. Suspected cause: the drill service
   cancels all queries and returns "input data changed". Not confirmed.

## 2. Interaction model

Today the kebab carries two things: hovering it reveals the strip, clicking it opens the dropdown.
Clicking a data point, axis or legend selects it; clicking elsewhere does nothing.

**Proposed (decided in discussion):** a click anywhere on the chart makes it active.
- Hover is a peek, click is a commitment: the strip stays revealed until a click outside the chart or Esc.
- A click on a blank area or title selects nothing and shows the default strip.
- A click never opens the dropdown. The dropdown opens from the kebab or a right-click.
- Only a plain click counts. A drag that brushes or resizes does not activate the chart.
- It also fixes touch, where hover does not exist. Mobile keeps its own toolbar.
- In the composer a click already selects the object and shows handles. Apply to the viewer first and
  check the composer separately.

## 3. Toolbar content

**Decided: option 2.** The number of strip buttons stays fixed at three plus the kebab (`allowedActionsNum`
keeps shrinking it with card width and height as today). What changes is which three: the default set
when nothing is selected, the selection set when something selectable is.

Priority order for the selection set (first three that are visible win): Drill Down Filter, Drill Up
Filter, Brush, Zoom to Selection, Exclude Data, Show Details. This is the classic order and the existing
contextual order in `createToolbarActions`, so relative positions do not change. **Decided: classic order,
dashboard-wide actions (drill filter, brush) first**, on the condition in section 3.1. Actions that do not fit go to the top group of the
kebab, above the chart-level groups. Visibility rules are the existing predicates (`drillDownVisible`,
`drillUpVisible`, `brushable`, `dataAreaSelected`); no new rule is introduced.

| You click / state | Strip (three slots) | Top group of the kebab |
|---|---|---|
| Nothing selected, blank plot area, empty plot click | Show Summary Data, Show Enlarged (Show Actual Size in max mode), Properties. Composer: Binding, Properties, Show Summary Data | Everything else |
| Chart title, axis title, legend title | Same as above (not brushable) | |
| Data point(s), field cannot drill | Brush, Zoom to Selection, Exclude Data | Show Details |
| Data point(s), field drills down only | Drill Down Filter, Brush, Zoom to Selection | Exclude Data, Show Details |
| Data point(s), field in the middle of a hierarchy | Drill Down Filter, Drill Up Filter, Brush | Zoom to Selection, Exclude Data, Show Details |
| Data point(s), field at the leaf level or a drill filter active | Drill Up Filter, Brush, Zoom to Selection | Exclude Data, Show Details |
| Axis dimension label | As for data points, using that column's drill level | |
| Dimension legend item | As for data points, using the legend's drill levels | |
| Axis measure label (the numbers) | Default | |
| Continuous or size legend | Default | |
| Axis label of a date-comparison period | Default (`isNotSelectedPeriod` hides the four data actions) | |
| Date comparison defined on the chart | Brush, Zoom to Selection, Exclude Data (drill hidden) | Show Details |
| Histogram | Brush, Zoom to Selection, Exclude Data (no drill filter on the plot) | Show Details |
| Chart sourced from another assembly | Brush, Zoom to Selection, Exclude Data (no drill) | Show Details |
| Mekko top x-axis label | Default | |
| Chart changed by script | Default (selection actions hidden) | |
| Data labels without a data row (`votext`) | Default (not brushable, bug 58236) | |
| Data tip or pop component | Default without Show Enlarged | |
| Mobile | No strip buttons; the kebab is the whole strip. The selection set goes to the top of the kebab | |

Notes on the table:
- Rows are derived from the predicates in `chart-actions.ts` and `chart-tool.ts`, not yet observed in a
  running build. Edge cases (map charts, fake regions, target-line labels, treemap axes) need a pass in
  the UI before the rules are final.
- **Axis drill** ("Drill Down to Month", single drillable field) stays out of the strip. It is a
  chart-level change, not driven by the selection, and the axis already has its own hover pills. It
  remains in the kebab and the right-click menu. (An earlier draft put it on the strip.)
- **Group Items** is not on the strip. It needs more than one selected item and stays in the menu.
- Properties leaves the strip while something selectable is selected. It stays in the right-click menu
  (at the bottom, named for the clicked object) and under Settings in the kebab. No slot is reserved.
- When the selection clears, the strip returns to the default set. The kebab keeps its position.

**Conflict with an existing decision.** `chart-card-slice1-design.md` §5.3 item 1 emits the stable
actions first on purpose: with the old order, "click a data point and Drill Down Filter, Brush and Zoom
seize positions 1–3 and push the chart-level actions out, so icons reshuffle under the pointer on every
selection". This proposal reverses that for the selected state. The argument for doing so, to be
validated: the pointer is on the chart when the user clicks a mark, not on the strip, and the user then
goes to the strip on purpose; the chart-level actions are not lost, they move to the kebab; and the
alternative leaves the most contextual actions furthest from the selection. If the reshuffle concern
holds, the fallback is the mark action bar in section 6.

### 3.1 Order decision and its condition

**Decided: classic order.** Reasons:
- Drill is the main exploration action in comparable tools (Power BI, Tableau), so it takes the first slot
  when the field can drill.
- It matches the classic toolbar and the existing contextual order in `createToolbarActions`, so users
  see the same relative positions.
- A drill filter or brush changes the viewer's own session, not the saved dashboard, so a wrong click is
  cheap if it is visible and undoable.
- Local-first would put Zoom and Exclude in two slots and push Drill Down Filter, the more used action,
  into the kebab.

**Condition:** the state marker and clear control (section 5) and the scope-aware names ship in the same
change as the selection strip. Without them the case for leading with dashboard-wide actions is weaker
and local-first should be reconsidered.

**Revisit if** testing shows people triggering Brush or Drill Down Filter by accident. A cheap mitigation
is a short toast after either action ("Filtered all related charts to 2023 · Undo").

## 4. Right-click menu

Everything for the clicked target, verbs first, the object's own Properties last.

| Target | Order |
|---|---|
| Data point | Drill Down/Up Filter, Brush, Zoom to Selection, Exclude Data, Show Details / Filter, Annotate Point / Format, Chart Properties |
| Axis | Drill Down/Up (axis, named by level), Filter, Group Items / Hide Axis, Annotate Component / Format, Axis Properties |
| Legend | Filter, Group Items / Hide Legend / Format, Legend Properties |
| Title | Hide Title / Format, Title Properties |
| Chart or empty area | Show Enlarged, Show Summary Data, Save as Image, Resize Plot / Show Titles, Show Axes, Show Legends (only when hidden) / Format, Chart Properties, Binding |

Rules:
- The bare "Properties..." becomes "Chart Properties..." and appears only when the chart, plot or empty
  area is the target.
- New menu entries use the same ids as their toolbar twins, so the kebab's de-duplication by id still
  works (`flattenedMoreActions`).
- Menus render labels only, so no glyph is carried across (existing note in slice1 §5.2).
- This also closes the gap that right-click cannot reach the selection actions on a card too short for a
  strip.
- The kebab shows these same items for the same selection, plus the chart-level groups (section 5).
- **Right-click stays, decided.** It acts on the target under the pointer in one gesture, is the route
  when a card is too short for a strip or kebab (below 34px), opens by keyboard (context-menu key, Shift+F10),
  and costs little: the right-click menu and the kebab read the same `menuActions` list.
- A right-click selects its target first, so the strip swaps to the selection set the same way a click
  does. Not yet confirmed that every chart area selects on right-click today; check in the UI.

## 5. Kebab, state, labels

**Kebab (decided, revised 2026-12-14: scope first).** The kebab and the right-click menu list the same
commands, sorted by the scope they act on, not by whether they overflowed from the strip. Top to bottom:
1. **What you clicked.** Selection verbs first (Drill Down/Up Filter, Brush, Zoom, Exclude, Show Details,
   headed "Selection" while a selection exists), then the axis drill pair, then the target's own items
   (Format, hide, and its Properties last). Nothing selected: this part is empty or holds only Format.
2. **The whole chart**, under one "Chart" heading and split by function with dividers, no sub-headings:
   data (Show Summary Data, Date Comparison), view (Show Enlarged / Actual Size, Resize Plot, Show Chart
   Title, Show All Titles), edit (Chart Properties, Binding), export (Save as Image).
3. **Settings:** Hide Toolbar.

An action that acts on the target and is not named as chart-level lands in group 1, so a new target action
needs no registration. Strip overflow no longer leads the list; it joins its scope group. (An earlier
version put the overflow first, which made position depend on whether a command fit the strip.)

Anything already on the strip is left out of the kebab, and an id that appears twice (for example
Chart Properties) is shown once, in its first position. Both are the existing behavior of
`flattenedMoreActions`. Right-click on a blank area shows the chart-level groups, the same as the kebab
with nothing selected. Right-click on a selection shows the selection items only, so it stays short.

Why: touch has no right-click, so the kebab is its only route to the selection items; one list for the
same selection is easier to learn; and the code already appends the menu to the kebab.

| State | Strip | Kebab |
|---|---|---|
| Nothing selected | Show Summary Data, Show Enlarged, Properties | Chart-level groups |
| Data point | Drill Down Filter, Brush, Zoom to Selection | Exclude Data, Show Details / Filter, Annotate Point / Format, Chart Properties / chart-level groups |
| Axis dimension label | Drill Down Filter, Brush, Zoom to Selection | Exclude Data, Show Details / axis drill, Filter, Group Items, Hide Axis, Annotate Component / Format, Axis Properties / chart-level groups |
| Legend item | Drill Down Filter, Brush, Zoom to Selection | Exclude Data, Show Details / Filter, Group Items, Hide Legend, Format, Legend Properties / chart-level groups |
| Title | Default set | Hide Title, Format, Title Properties / chart-level groups |

The list can reach about 15 items. No submenus: the existing kebab design flattened the menu on purpose
(`flattenedMoreActions`: "inside a kebab it is a 'More' within 'More'"). So the earlier "Show Hidden Parts"
submenu is dropped. Each hidden part keeps its own entry, shown only when something is hidden, with one
wording: "Show Titles", "Show Axes", "Show Legends".

**State marker (decided).** One marker per component, a small funnel icon beside the kebab, shown only
while something is active. It opens a popover listing each state with a × to clear it, and "Clear all" for
that component:

| State | Row | Scope |
|---|---|---|
| Drill filter | "Drill filter: Year = 2023" | Dashboard-wide |
| Brush | "Brush: Category = Technology" | Dashboard-wide |
| Zoom | "Zoomed to 2023" | This chart |
| Exclude | "Excluded: 2022, 2024" | This chart |

Rows list values, not the name of the causing chart (dashboard chart titles are often generic). Affected
components start with the icon only, with no tint or border. The marker is on every component that has
a strip (charts, tables, crosstabs, freehand tables); a card without a title lane places it beside the
corner kebab. Touch: tap the icon. Drill Up Filter is reachable from the drill-filter row, not only after
an axis label click.

Backend dependency: the server already sends `drillTip` on the component model (it draws today's
non-clickable funnel, in chart and crosstab only), and the chart model carries flags for its own zoom and
brush state. Nothing confirmed tells a table, freehand table or second chart that another component's
brush or drill filter applies to it. The server needs to send a small per-component list of active shared filters. Not yet sized. Phase 1: state
on the chart acted on, from existing flags. Phase 2: state on affected components. Phase 1 alone does not
meet the condition in section 3.1.

**Viewer toolbar controls.** The viewer toolbar today has Undo, Redo, Edit, Refresh, Email, Share,
Schedule, Print, Export, Import Excel and page Zoom. Intended behavior, regardless of current
behavior:

| Control | Should do | Should not do | Status |
|---|---|---|---|
| Undo / Redo | Step through the user's interaction history, one step per gesture, dashboard-wide | Re-query data or revert a data refresh | Observed: matches (see below) |
| Clear all (new) | Return every component to its authored state. Visible only when something is active, with a count badge, next to Undo and Redo. Clears brush, drill filter, zoom, exclude on all components; not selection lists or parameters. Also add to the mobile toolbar actions. | Touch the user's own selection lists or parameters | Decided: placed on the viewer toolbar |
| Refresh | Fetch fresh data and keep every interaction | Clear any interaction state | **Decided** (below) |
| Tree click (dashboard name in the left panel) | Open the dashboard in its authored state, the same as a browser reload | Restore earlier exploration state | Observed: matches |

**Refresh (decided): never clears interaction state silently.** Drill filter, brush, zoom, exclude,
selection lists, parameters, chart sort and plot size are all kept. This applies to the toolbar Refresh and
to any automatic refresh on a timer. If kept state no longer matches the new data (for example a brush on
a value that has gone), the state stays applied and the marker still lists it, so the user can see why the
component looks empty and clear it. The alternative, clearing it automatically with a notice, was
considered and not chosen; revisit if users find stale brushes annoying. **Refresh adds no Undo step (decided):** it is not an interaction and there is nothing to revert.
Verified on the test server: Undo stayed disabled after one and after two Refresh clicks from the baseline, so
Refresh adds no Undo step today.

**Observed on `Dashboard/test-drill-scope` (local test server, real Portal).**

| Behavior | Result |
|---|---|
| Undo / Redo | Disabled at baseline, enabled after each interaction. Steps through interactions as a stack, dashboard-wide: after a Drill Down Filter and then a Brush, one Undo removes only the brush, a second removes the filter. Redo re-applies. Works for drill filter, brush, zoom and exclude. Matches the intended behavior. |
| Refresh ("Refresh data - Run all queries again for the latest data") | Keeps drill filter, brush, zoom and exclude. Matches the intended behavior. Refresh adds no Undo step (verified: Undo stayed disabled after Refresh from the baseline). |
| Tree click on the open dashboard | Resets to the authored state and replaces the view (same URL, no new tab), with a drill filter or a brush active. Matches the intended behavior. |
| Browser reload (F5) | Resets to the authored state. |
| Open another dashboard, then return by tree click or by its tab | Fresh; the filter does not come back. Opening a different dashboard adds a tab. |
| Existing clear control | None. The toolbar has Undo, Redo, Edit, Refresh, Email, Social Sharing, Schedule, Print, Export, Zoom in/out, Bookmarks and Full Screen. No Reset, Clear or Revert. |
| Existing funnel icon on a filtered chart | Present but not interactive. |

Gaps against the intended behavior:
1. **No Clear all.** Only Undo and Redo clear interactions, one step at a time. The new button is needed.
2. **The funnel icon is already there but does nothing.** The state marker should extend it instead of adding a second icon.
3. **Undo leaves the selection outline.** After undoing a brush, the selected mark in the source chart stays
   outlined. **Decided: Undo also clears the selection**, so the view returns to the state before the
   gesture, not only the data. Redo re-applies the gesture; whether it restores the selection is for the
   implementation to settle, the simplest rule being that it does.
4. **Switching tabs discards state.** Interaction state is not stored anywhere, so returning to an open
   dashboard by its tab gives a fresh one. **Decided: a tab keeps its interaction state** (drill filter,
   brush, zoom, exclude, selections, Undo history) while it is open. Tree click on a dashboard already open
   in a tab still resets it (decided above), as does F5. Questions for the implementation:
   - Server memory and session cost per open tab, and the idle timeout. What happens to a tab's state when
     the server evicts its session? (It should come back fresh and say so, not fail.)
   - Whether returning to a tab refreshes its data. Rule from the Refresh decision: if it does, state is
     kept.
   - Whether the state survives closing and reopening a tab: no, closing a tab ends its state.

   **Findings (2026-12-14, Redmine #83917).** Confirmed in the portal on Sales Summary: ticking a selection
   value, switching to another dashboard tab and back gives a fresh dashboard (filter gone, Undo greyed).
   - *Cause.* Each portal dashboard tab is a route into the viewer. Leaving it destroys `ViewerAppComponent`;
     `beforeDestroy()` sends the close-viewsheet event, so the server drops the runtime viewsheet that holds
     all the state. Coming back opens by asset id, which makes a new runtime. The viewer can already open an
     existing runtime by `runtimeId` (links and drill-through use it), and `beforeDestroy()` already skips the
     close for the binding pane and for drill-down.
   - *Server lifetime.* A runtime viewsheet must pass two checks. Heartbeat: dropped after 3 minutes without
     one (`viewsheet.heartbeat.timeout`, default and minimum 3 min). Idle: dropped after `asset.max.idle`
     without user activity (default 2 h, capped by `http.session.timeout`). The viewer's 60 s poll only
     refreshes the heartbeat, so a displayed tab with no clicks still expires at the idle limit. A parked tab
     follows the same rules: it needs a heartbeat so it is not dropped at 3 minutes, and it expires on the
     same idle clock. Parking never extends a dashboard's life.
   - *Limits.* `viewsheet.user.instance.limit` (off by default) closes a user's oldest open dashboards when a
     new one would exceed it; `http.session.maxWebsocketPerUser` (default 20) caps connections per HTTP
     session and each open viewer holds one. `asset.worksheet.max` (500) only evicts preview sheets. Neither
     limit is in EM or documented; Redmine #83978 asks for documentation, not an EM page.

   **Plan (option 1: keep the runtime, rebuild the view).**
   1. A client service remembers the `runtimeId` of each portal dashboard tab.
   2. On route destroy, skip the close event for a dashboard that stays open (the same way the binding pane
      and drill-down cases skip it).
   3. On return, open by `runtimeId`. If the server says the runtime expired or was closed by the quota, open
      a fresh dashboard quietly instead of showing the red expired banner (to be verified: how the
      open-by-runtime-id path reacts to an expired runtime).
   4. While a tab is parked, send a light heartbeat with no `update=true` refresh (that refresh re-sends every
      object). Open decision: one shared connection touching all parked runtimes, which needs a new server
      event, versus keeping each tab's own socket, which counts against the 20-per-session cap.
   5. Release a parked runtime on F5, on a tree click on that dashboard, on closing the tab, on logout and on
      session end.
   6. Tests: switch away and back keeps a selection, a drill and Undo history; the 3-minute heartbeat; the
      expired and quota-closed fallback; two tabs with state at once; the chips and the Clear filters pill
      after a reopen.
   Left for a decision: whether to ship a default for `viewsheet.user.instance.limit`. Today it is unlimited,
   and kept tabs raise the number of runtimes a user holds.

Side notes from the run: opening a second dashboard raised an "Asset is locked" modal that blocks clicks until
dismissed (unrelated to this work), and the test dashboard still has Enable Drilling unchecked on its crosstab.

### 5.1 Two small decisions: selection border, and the Date Comparison icon

**Selection border: keep the split (decided).** Data-mark selections stay solid with a fill; chrome
selections (axes, legend, axis titles) stay 2px dashed `--inet-viz-selected-border`. This is the recorded
decision 4 of Bug #78999 (`lookfeel/2026-10-21-selection-outline-decisions.md`): dashes already mean
something inside chart data, break up on small marks, collide with the teal series in dark mode, and the
split says "this part" (chrome) versus "these values" (data). Wrinkle to accept: a dimension axis label
or legend item gets the dashed outline yet acts like a data selection in the strip (Brush, Zoom, Drill
Filter). The strip content, not the border, tells the user what the selection can do. Whether light-mode
orange moves to blue is a separate open question outside this work.

**Date Comparison icon: its own icon (decided).** Date Comparison is a persistent mode of the chart that
opens its dialog on click, not session state, so it does not fold into the funnel marker and "Clear all"
never touches it. Both icons sit in one row to the left of the strip, in the title lane, in this order
(left to right): Date Comparison, funnel, strip. The row replaces the `dateComparisonTipStyle` offset and the
`move-down` workaround (`isTipOverlapToolbar`, `top: 32px` on hover), because the row cannot overlap the
strip. A card with no lane places the row beside the corner kebab. The funnel becomes clickable (opens the
popover above). Crosstab gets the same row.

**Both icons follow the strip's real look (corrected).** The first draft of this section gave them pill
chrome, based on a wrong picture of the strip. Measured on the live portal (`mini-toolbar--anchored`, modern
on): in a card with a title lane the strip is a transparent row of bare 26px icon buttons with no fill and no
border, and the kebab shows a grey tile while hovered. The pill (border, `--inet-shell-surface-default`,
`--inet-shadow-low`) is only for the no-lane corner kebab. So:

| Case | Spec |
|---|---|
| Card with a title lane | The two icons are the same 26px transparent icon buttons as the strip, in one row with it: Date Comparison, funnel, then the strip. Same hover tile and focus ring as the strip buttons. No chip chrome. |
| No lane (corner kebab) | Pill chips like the corner kebab: 26px, `--inet-radius-pill`, `1px solid var(--inet-default-border-color)`, `--inet-shadow-low` |
| Glyphs | Funnel: `drill-filter` plus a count badge. Date Comparison: `calendar-double`. 16px, `--inet-text-color`, full opacity (drop the 0.8) |
| Warning | Date Comparison defined but not applied: red glyph (lane) or red glyph and border (corner), as the red tip today |
| Dark | Same tokens as the strip in dark mode (`--inet-viz-text-dark`, `--inet-viz-hairline-dark`) |
| Hidden | Follow `isAnchoredChromeSuppressed` (cards under 34px show neither); hidden on mobile as today; classic charts keep the bare icons |
| Shared | One small `chart-state-chip` style used by chart and crosstab |

Mockup of the chip row (light, dark, warning, with count, corner case): section 9, last block of the mockups file.

### 5.2 Labels

**Decided:**
1. **Zoom naming.** Adopt the existing zoom rename ticket: "Zoom to Selection" (with a selection-scoped
   glyph) and "View All Data" as the one label for the reset. The old "Zoom Chart" sounded chart-wide but
   zooms to the selected values.
2. **Reach in the names.** Drill Down Filter and Brush change other components, so they say so. Strip
   buttons keep the short names and carry a tooltip ("Filters all related components", "Highlights in
   related charts"). The right-click menu and kebab add a muted suffix: "Drill Down Filter · all",
   "Brush · related charts", "Zoom to Selection · this chart", "Exclude Data · this chart". This is the
   scope-aware naming that section 3.1 makes a condition of the order decision.
3. **Properties naming.** "Chart Properties...", "Axis Properties...", "Legend Properties...",
   "Title Properties...", each only when that object is the target. The bare "Properties..." goes, except
   on the default strip, where the chart is the only target.
4. **Hide Toolbar** is the one wording (not "Hide MiniToolbar").

### 5.3 Icons

Review of what the chart actions use today, from `chart-actions.ts` and the inet icon set
(`assets/ineticons`):

| Problem | Today |
|---|---|
| Filter, Conditions, Date Comparison and Highlight share one icon | all `fa fa-filter`, a Font Awesome class, not an inet icon |
| Properties entries are inconsistent | strip and Axis Properties: gear (`setting`); Legend and Chart Properties: `fa-slider`; Title Properties: `fa-sliders` |
| Exclude Data shares an icon with Hide Title / Axis / Legend | all `eye-off` |
| View All Data has two icons | `eye-plus` (menu) and `zoom-no` (strip) |
| Zoom suggests a viewport zoom | `zoom-in` magnifier for "zoom to the selected values" |
| Date Comparison tip is a balance scale | `compare`; my chip mockup used a calendar as a stand-in |

Already distinct and unchanged: Drill Down / Up Filter, Brush / Clear Brush, Show Summary Data, Show
Details, Show Enlarged / Show Actual Size.

**Decided** (new icons are acceptable, so these are requests to the designer):
- **Date Comparison:** the inet `calendar-double` icon, for both the menu entry and the chip. It reads as
  two periods; the balance scale does not. Replaces `compare` on the tip.
- **Filter:** the inet `chart-funnel` icon, a plain funnel, replacing `fa-filter`.
- **Conditions:** needs its own icon, not the funnel. New.
- **Highlight:** needs its own icon, not the funnel. New.
- **Exclude Data:** a new icon. `eye-off` stays for the Hide entries only.
- **Zoom to Selection:** a new selection-scoped glyph (magnifier over a marquee). View All Data uses one
  icon on the strip and in the menu: `zoom-no` unless the designer replaces the pair.
- **State marker funnel:** a new design (see the brief). `drill-filter` is the placeholder until then; users already see it on filtered charts, so the new one should still read as a funnel.
- **Properties:** the gear on every entry. The label names the target (section 5.2), so the icon does not
  have to. The slider icons go.
- Menus show labels only (slice1 §5.2), so these changes show on the strip, the kebab and the chips.

**Who draws them (decided): the implementer or a designer, later, from a brief.** The glyphs should match the
inet set's stroke weight and corner style, so they are not drawn in this design. Until they exist the
structure ships with existing icons as placeholders (`chart-funnel` for Filter, `calendar-double` for Date
Comparison, the gear for Properties), so a new icon lands as a drop-in. Brief for the four new icons and the two drill filter redesigns:

| Icon | Meaning | Must not resemble |
|---|---|---|
| Conditions | Edit the filter conditions of the chart | The plain funnel (Filter), the state-marker funnel |
| Highlight | Mark matching values with a highlight format | Brush (paintbrush), Filter |
| Exclude Data | Remove the selected values from this chart | Eye-off (Hide), Zoom |
| Zoom to Selection | Zoom to the selected values, this chart only | The plain magnifier (viewport zoom), Brush |
| Drill Down Filter / Drill Up Filter (redesign) | Filter all related components one hierarchy level down / up | Each other, the plain funnel (Filter), the active-filters marker. Today both are a funnel plus a screw; at 16px the screw is muddy and the pair differs only by the arrow |
| Active-filters marker (redesign) | Something is filtering or highlighting this component; opens the popover | Drill Down / Up Filter. Today `drill-filter` (funnel plus screw); it must carry a count badge and stay legible beside it |

Sizes: 16px glyph in the chips, the strip-button glyph size elsewhere, legible at 1x on the light and dark
surfaces. Pair with the reset icon: View All Data keeps `zoom-no` unless the designer replaces the pair.

**Other icons that need an update (found in the review; not yet checked in a running portal).**

| # | Icon | Problem | Action |
|---|---|---|---|
| 1 | Show Chart Title | uses `eye-off`, the same as Hide Title (Show Legend and the other Show entries use `eye`) | Use `eye`. One-line fix, goes into slice 2 |
| 2 | Annotate Point / Annotate Component and Binding | both use `edit-icon`, a pencil, for unrelated actions | New or different icon for one of them; in the brief |
| 3 | Brush | a paintbrush suggests formatting, and sits close to the new Highlight action and the format painter | Test whether users read it as "highlight in related charts" before redrawing |
| 4 | Show Details | microscope is dense at 16px | Optional |
| 5 | Resize Plot | plain plus, the same family as the axis drill plus and minus; menu only | Optional |
| 6 | Auto / Manual Refresh | one filled circle that differs only by a class; not on the chart strip | Optional |
| 7 | Clear Zoom / View All Data | `zoom-no` on the strip, `eye-plus` in the menu | One icon for both (see above) |

**Font Awesome usage (study #83892, done).** The portal was meant to use its own icon font, yet 39 portal
files carried 149 `fa fa-*` class uses (32 distinct names). Findings:
- Font Awesome was never loaded: no package, stylesheet or font in `web/projects`, `server` or `enterprise`.
  Checked in a running portal: all 32 names rendered nothing (`::before` content `none`, 0px wide).
- Only one of them was ever drawn, `fa-bars` on the composer mobile toolbar's Show Menu button. The rest were
  action `icon()` strings that no template draws: the chart's right-click and kebab menus, and the composer
  menus, show labels only, and the toolbar templates draw only toolbar-group actions, which already used
  inet classes. So the table in this section describes the strings in the code, not icons users saw.
- Converted to inet classes in #9796 (`format-icon`, `setting-icon`, `slider-icon`, `filter-conditions-icon`,
  `share-link-icon`, `add-icon` and so on), and in #9797 for the three that had no glyph: `unlock-icon`,
  `ungrouping-icon` (Tabler `stack-pop`) and `text-size-icon`. No `fa fa-*` string is left under
  `web/projects`. A menu that starts to show icons will need its rows checked for width and alignment first.

**Redraw.** Find out why axis drill refreshes unaffected components and stop it if it is not needed.

### 5.4 Backend sizing for the state marker (rough, from reading the code)

What the server sends today:
- `VSObjectModel.drillTip`: the drill-filter description of that component, only when it is a
  `DrillFilterVSAssembly` (chart or crosstab) and no date comparison is applied. Tables and freehand
  tables never get it, even though a Drill Down Filter filters them.
- `VSChartModel.brushed`: true only on a chart that holds the brush selection (`containsBrushSelection`),
  i.e. the source chart. Charts, tables and gauges the brush reaches get nothing.
- `VSChartModel.zoomed`: one flag for zoom and exclude together (set from `getZoomSelection` or
  `getExcludeSelection`). The popover needs them apart.

| Piece | Work | Size |
|---|---|---|
| Phase 1: popover on the chart acted on | Split `zoomed` into zoom and exclude, add a short value text for brush, zoom and exclude (the drill text exists), client popover with × per row | Small to medium |
| Phase 2: marker on affected components | Per component, ask the sandbox for the brushing chart (`getBrushingChart`, one lookup) and for the drill filter in effect, and send a small list of states. Drill filter on tables and freehand tables is the unknown: it is not yet traced where that condition reaches them | Medium, with a risk until traced |
| Clear one state from a non-source component | The × must route to the source chart: clear its brush or its drill filter. Brush clearing exists (`clear-brush`); a drill-filter clear from another component does not | Medium |
| Clear all (viewer toolbar) | New dashboard-wide event: clear brush, drill filter, zoom, exclude on every component, as one Undo step, plus the toolbar button, count badge and the mobile action | Medium |
| Tab keeps its state | Server session per open tab, idle timeout and eviction behavior (section 5) | Largest, and can ship after the rest |

Suggested order: phase 1, then Clear all, then phase 2. Phase 1 alone does not meet the condition in
section 3.1 (the order decision needs the marker on affected components), so phase 2 must ship with the
selection strip, or the strip order is reconsidered.

## 6. Optional second phase: action bar at the mark

A small bar next to the clicked mark with Drill, Keep Only, Exclude, Zoom and Show Data, as Tableau and
Power BI do. The strip then keeps only chart-level actions and never changes. More work than section 3,
and it is the fallback if the reshuffle concern holds.

## 7. Prior art (from general knowledge, verify before citing)

- Excel and Google Sheets keep a chart's controls visible once the chart is clicked.
- Power BI keeps a visual's header icons visible after selection and shows filter state on the visual.
- Tableau shows a command bar at a clicked mark (Keep Only, Exclude, View Data) and an overflow menu apart.

## 8. Risks and checks

- i18n: renamed labels are translation keys; every locale bundle needs the new keys.
- `chart-actions.spec.ts` asserts menu and toolbar contents by position and label; update in the same change.
- Embedded chart (`embed-chart-actions.ts`) has its own copy of the toolbar actions; keep it in step or
  decide it stays as is.
- Gate everything on `vizModern`; classic charts keep today's behavior.
- Check data tips, pop components and the wizard preview, which already suppress several actions.
- `isActionVisibleInViewer` lets scripts hide individual actions; new menu entries must respect it.

## 9. Mockups

A first set of static mockups: `2026-12-12-chart-interaction-discoverability-mockups.html` (same
folder). They show the current and proposed strip, the data point and axis right-click menus, and the
kebab, plus the phase-2 bar. Mockup 4 (kebab) was redrawn for the decided kebab rule. Mockups 1 to 3 still predate the
decisions in sections 2 and 3 (strip pinned after a click, the selection set and its order); redraw them
before using them for review.

## 10. Test plan

Use `Dashboard/test-drill-scope` on the local test server. For each target in section 3, check the
strip, the right-click menu and the kebab, on a tall card, a short card, and a card with no title lane.
Repeat in the composer, the viewer, max mode and the embedded chart.

## 11. Implementation slices (draft, not filed)

Each slice is sized to be one Redmine issue and one PR. Modern look only (`viz-modern`); classic charts keep
today's toolbar. Routes: **LF** = file under epic 74519 and run `/lf-implement` (its visual verifier checks
every theme, size and state); **Plan** = superpowers plan, then subagent-driven implementation.

| # | Slice | Contents | Depends on | Route |
|---|---|---|---|---|
| 1 | Labels | Section 5.2: Zoom to Selection / View All Data, Chart / Axis / Legend / Title Properties, Hide Toolbar, scope tooltips on strip buttons and the muted suffix in menus | none | LF |
| 2 | Icons, placeholders | Section 5.3 with existing icons: `chart-funnel` for Filter, `calendar-double` for Date Comparison, gear for every Properties entry, `eye-off` for Hide entries only. Brief for the four new icons goes to the designer | 1 (labels settle the entries) | LF |
| 3 | Chip row | Section 5.1: Date Comparison and funnel chips in one row with the strip, no overlap, no `move-down`, chart and crosstab, light and dark, warning state | none (funnel not yet clickable) | LF |
| 4 | Strip by selection | Section 3: default set, selection set, priority order, kebab top group; composer variant | 1; **not shipped alone** (see 7) | LF |
| 5 | Kebab and right-click | Sections 4 and 5: flattened kebab groups (View / Data / Export / Settings), per-target right-click order, shown-when-hidden entries | 1, 4 | LF |
| 6 | Marker, chart acted on | Section 5.4 phase 1: split zoom from exclude, value texts, clickable funnel with popover and × per row | 3 | Plan |
| 7 | Marker, affected components | Section 5.4 phase 2: brush and drill filter state on tables, freehand tables, other charts; routes × to the source. Needs the drill-filter trace first | 6 | Plan |
| 8 | Clear all | Viewer toolbar button with count badge, one Undo step, mobile action | 6 | Plan |
| 9 | Undo clears selection | Section 5 gap 3 | none | Plan (small) |
| 10 | Tab keeps state | Section 5 gap 4: server memory and idle timeout, eviction | 8 | Plan, can follow later |

Ship rule from section 3.1: slice 4 (strip by selection) goes out only together with 7 and 8, or the strip
order is reconsidered. Slices 1 to 3 are safe to ship first on their own.

Not in this list: the Font Awesome study (Redmine #83892), the new icon drawings, the per-component response
setting and Highlight for tables (`2026-12-12-component-interaction-scope-design.md`), which still needs the
drill-filter trace and its open questions answered.

Suggested start: slices 1 to 3 as three LF issues, and in parallel the drill-filter trace that slice 7 and the
scope design both need.
