# Chart Rich Title Dialog: Settings Grouped by What They Depend On — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Reorganize the rich title dialog's right-hand panes so every setting a choice reveals reads as belonging to that choice:
- menu-style group headers;
- nested reveals with a rail;
- Driver heading a Data checks group;
- scope bands;
- inline reasons.

Plus one server rule: a Driver is kept whenever it is set.

**Architecture:**
- The work is template, stylesheet and component-getter changes in the five dialog panes and the two colour fields, sharing one new stylesheet `rich-title-groups.scss`.
- Three pure helpers in `rich-title-rule-ops.ts` decide Driver visibility, its "Used by" list and the Hide label.
- The server change is one line in `RichTitleDrafts.applyCommon`.
- The model, the XML format, resolution and drawing don't change.

**Tech Stack:** Angular 21 standalone components, Vitest (portal and TL targets), Java 21 with JUnit 5.

**Spec:** `docs/superpowers/specs/lookfeel/2026-12-16-chart-rich-title-dialog-groups-design.md`. Section numbers below (§4.3 etc.) refer to it, and implementers read it in full. The mock-up the owner chose from is `E:/Temp/feature-83691/work/dialog-clarity/index.html`, Option B.

## Global Constraints

- **Workspace:** only `E:/StyleBI/git-worktree/feature-83691` (community repo, branch `feature-83691`; the base is this plan's commit). No push, no PR, no Redmine or GitHub posts.
- **Commits:** implementers never run `git add`, `git commit` or `git stash`. The controller commits each task after its review.
  - Messages start with `Feature #83691, ` and end with `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`.
  - Use separate `git -C <path>` commands, never `&&`.
- **Anti-goals (spec §2).** The work fails if any of these happen:
  - Any setting behaves differently, or an untouched OK changes a saved title. The only intended change to saved output is §4.10.
  - A revealed setting appears anywhere except directly under its trigger, in DOM order and in tab order.
  - An existing element id changes. Ids listed in this plan are new, and every other id stays as it is.
  - A new string is missing from any of the four catalogs.
  - The dialog scrolls sideways at its default width.
- **Markup patterns** (exact class names; every task uses them):
  - Scope band: `<div class="rich-title-scope"><span class="rich-title-scope-title">…</span><span class="rich-title-scope-note">…</span></div>`. The note span is present only when there is a note.
  - Group: `<div class="rich-title-group" role="group" aria-labelledby="rich-title-group-<name>">`, with `<div class="rich-title-group-heading" id="rich-title-group-<name>">…</div>` as its first child.
    - Exception, the **Colour** group: it has no `role` or `aria-labelledby`, and its heading has `aria-hidden="true"`. The colour field inside is already a group named "Colour", and the TL spec looks it up by that name.
  - Nested block: `<div class="rich-title-kids">…</div>`, the element directly after the trigger's own row (`.shell-form-row--field` or `.form-check`). It renders only when it has content.
  - Inline reason: `<div class="rich-title-why small" id="…">…</div>`, inside the disabled control's `.form-check`, after the label.
- **Strings:**
  - A `_#(js:…)` macro never contains `(`, `)`, `"` or non-ASCII.
  - Numbers, `·`, `—` and punctuation that join pieces go outside the macros.
  - The exact pieces are in Task 8, and every task uses them verbatim.
- **Style:**
  - No comments in `.html` templates.
  - Code comments are short clauses.
  - No ticket, design-doc or mock-up references in code.
  - Only `--inet-*` tokens and Bootstrap 5.2 variables already used in the portal, with no fixed colours. `--bs-tertiary-bg` does not exist in 5.2.
- **Commands,** with web commands run from `E:/StyleBI/git-worktree/feature-83691/web`:
  - One spec: `npx ng test portal --include="**/<file>.spec.ts" --watch=false`.
  - All dialog specs: `npx ng test portal --include="**/rich-title-*.spec.ts" --watch=false`.
  - TL: `npx ng run portal:test-tl --include='**/rich-title-run-pane.component.tl.spec.ts'`. Use only this target: `ng test portal --include='**/*.tl.spec.ts'` matches nothing and exits 0.
  - Lint: `npx eslint <changed .ts files>`.
  - Core, from the worktree root: `./mvnw -o test -pl core -Dtest=<Class>`.
  - Never `npx vitest`. Never the full TL suite. Never two Maven builds at once. Never install into `E:/StyleBI`.

## Pre-check findings (2026-12-16, read-only at `052a6e1ab7`)

- **Driver storage:** `RichTitleDrafts.applyCommon` (core/…/web/composer/vs/richtitle, line 177) runs `run.setDriver(auto || group != null || r.isHideWhenEmpty() ? r.getDriver() : null)`.
  - Info symbols are cleared after it, at lines 394-399.
  - The only test pinning the old rule is `RichTitleDraftsTest.driversFollowTheStorageRule` (line 327).
  - The XML-model tests (`RichTitleXmlTest`) don't go through drafts.
- **Visibility today:** `showsDriver` and `showsLeadingDriver` in `rich-title-rule-ops.ts` (177-189) are used only by `rich-title-run-pane.component.ts`. `hasRules` (173) isn't exported.
- **Helpers:**
  - `isSeriesColor`, `isInfoSymbol` and `spansFillColumn(draft, cell)` are in `rich-title-draft-ops.ts`. `rule-ops` already imports `draft-ops`, so there is no cycle.
  - `isUneditedPair` is exported from `rule-ops`.
- **Placeholder:** `dynamic-combo-box` puts `promptString` on its editable text input.
- **Selection:** the run pane is reused across run selections (the dialog's `@if (selectedRun; as sel)` only changes inputs), so per-run pane state must key on the run object.
- **Catalogs:**
  - The four files are `community-examples/localize/srinter_{en_US,fr_FR,ja_JP,zh_CN}.properties`.
  - Each key is the escaped English text (`\ ` for a space, `\:` for a colon), and non-ASCII values use `\uXXXX`. Entries are in ASCII key order.
  - Glossary: run = segment / 要素 / 片段; driver = valeur pilote / 判定値 / 判定值.
  - Existing wrong-sense ids: `richTitle.driver|run|width.fill|align.start|align.end|shape.up|shape.down`.
- **Specs that pin today's layout:**
  - `rich-title-run-pane.component.spec.ts`, around lines 312-369 (Driver visibility, order lists), 614 (state word hover), 642-700 (`theDriverFieldFollowsTheTable`, polarity and state word), 765-824 and 1131-1167.
  - `rich-title-title-pane.component.spec.ts`: the footnote cases at lines 47-123.
  - `rich-title-highlight-pane.component.spec.ts:223`, the section label.
  - TL `rich-title-run-pane.component.tl.spec.ts`: lines 86-100 (`Driven by`; the text-run Driver rendered with only Hide on).
  - `rich-title-dialog.component.spec.ts:1010` focuses a new symbol's Driver. It still holds, because symbols always show the field.

## Review Focus

1. Pressing "Use a different number" on one text run, then selecting another text run without a Driver: the second run shows the one-line form, not an empty field. The test is in Task 4.
2. Switching a symbol's Shape from Info to Auto and back: the footnote checkbox comes back still checked. `draft.infoFootnote` is untouched by the switch. The test is in Task 3.
3. Polarity on a badge whose rules were edited, answered "No" in the confirm: the "Sets up the Better and Worse rules" note doesn't show, because the rules aren't the unedited pair. The test is in Task 4.
4. Binding or unbinding a series colour while Hide is on: the Hide label and the Used by list switch between the series and Driver forms at once. The test is in Task 4.
5. The font pane and formatting pane inside a nested block at the dialog's default width: no sideways scroll in the detail pane. This is checked live in Task 9 (jsdom has no layout).

---

### Task 1: The server keeps a Driver whenever it is set

**Files:**
- Modify: `core/src/main/java/inetsoft/web/composer/vs/richtitle/RichTitleDrafts.java:172-181` (`applyCommon` and its Javadoc; callers at 392 and 415).
- Test: `core/src/test/java/inetsoft/web/composer/vs/richtitle/RichTitleDraftsTest.java:327` (`driversFollowTheStorageRule`).

**Interfaces:**
- Produces: a converted run keeps `r.getDriver()` whenever it is set. Info symbols are still cleared by the existing block after `applyCommon`.

- [ ] **Step 1: Update the test.**
  - Rename it `driversAreKeptWheneverSet`.
  - Every existing `assertDriver(false, …)` case becomes `assertDriver(true, …)`.
  - Add `assertDriver(false, "symbol", "INFO", true, true)`: an info symbol drops its Driver even with a rule and Hide. Check that `assertDriver`'s helper accepts `"INFO"`, and extend it if it doesn't.
- [ ] **Step 2: Run it and confirm it fails.** Run `./mvnw -o test -pl core -Dtest=RichTitleDraftsTest`. Expected: FAIL on the first former `false` case.
- [ ] **Step 3: Implement.**
  - `applyCommon` sets `run.setDriver(r.getDriver())`.
  - Remove the now-unused `auto` parameter if nothing else in the method reads it, and update both callers.
  - The Javadoc becomes one clause: the driver is kept whenever set, and info symbols clear it afterwards.
- [ ] **Step 4: Run and confirm it passes.** Run `./mvnw -o test -pl core -Dtest="RichTitleDraftsTest,RichTitleDialogServiceTest,ChartRichTitleApplyTest"`. Expected: all pass.
- [ ] **Step 5: Commit** with the message `Feature #83691, rich title keeps a Driver whenever it is set`.

### Task 2: Pure helpers for Driver visibility, Used by and the Hide label

**Files:**
- Modify: `web/projects/portal/src/app/vsobjects/dialog/rich-title/rich-title-rule-ops.ts:173-189`.
- Test: `web/projects/portal/src/app/vsobjects/dialog/rich-title/rich-title-rule-ops.spec.ts`.

**Interfaces:**
- Consumes: `isInfoSymbol` and `isSeriesColor` from `./rich-title-draft-ops`.
- Produces:
  - `driverFieldShown(run: RichTitleRunDraft, opened: boolean): boolean`.
  - `driverUsers(run: RichTitleRunDraft): string[]`.
  - `hideLabel(run: RichTitleRunDraft): string`.
- `showsDriver` stays until Task 4 removes its last use, and `showsLeadingDriver` is unchanged.

- [ ] **Step 1: Write the failing tests** in `rich-title-rule-ops.spec.ts`, under `describe("driver helpers")`. Each case below names the input, then the expected result.

  `driverFieldShown`:
  - An info symbol: `false`, even when `opened` is true.
  - A symbol `UP` with no rules and no Hide: `true`.
  - A badge whose `shape` is null: `true`.
  - A text run with `driver` null, not opened: `false`.
  - The same run opened: `true`.
  - A text run with `driver` `"=x"`: `true`.

  `driverUsers`, in this order:
  - A symbol `AUTO`: `["_#(js:Auto shape)"]`.
  - A badge with `shape` `AUTO` and `leadingDriver` null: `["_#(js:Leading symbol)"]`. With `leadingDriver` `"=q"`: `[]`.
  - A text run with `highlights = seedPair("HIGHER_BETTER")`: `["_#(js:Highlight rules) (2)"]`. A rule with `conditions: []` isn't counted.
  - A text run with `hideWhenEmpty`: `["_#(js:Hide when missing)"]`.
    - With `foreground` `"series:f=Region;v=East"` and no Driver: `[]`.
    - With the series and `driver` `"=x"`: `["_#(js:Hide when missing)"]`.
  - A symbol `AUTO` with the pair and Hide: `["_#(js:Auto shape)", "_#(js:Highlight rules) (2)", "_#(js:Hide when missing)"]`.

  `hideLabel`:
  - A text run with no Driver: `"_#(js:Hide when the value is missing)"`.
  - A text run with `driver` `"=x"`: `"_#(js:Hide when the Driver is missing)"`.
  - A badge with no Driver: the value form.
  - A symbol with no Driver: the Driver form.
  - A text run with a series and no Driver: `"_#(js:Hide when its series isn't in the chart)"`.
  - A symbol with a series and `driver` `"=x"`: `"_#(js:Hide when its series isn't in the chart or the Driver is missing)"`.

- [ ] **Step 2: Run them and confirm they fail.** Run `npx ng test portal --include="**/rich-title-rule-ops.spec.ts" --watch=false`. Expected: FAIL (not exported).
- [ ] **Step 3: Implement the three exports** in `rich-title-rule-ops.ts`.
  - A rule counts for Used by when `r.conditions?.length > 0`, the same test as `hasRules`.
  - The Highlight entry is `"_#(js:Highlight rules) (" + n + ")"`.
  - A series counts when `isSeriesColor(run.foreground)`. Badges never carry one.
- [ ] **Step 4: Run and confirm they pass**, then run eslint on the changed `.ts` files.
- [ ] **Step 5: Commit** with the message `Feature #83691, rich title helpers for Driver visibility, its users and the Hide label`.

### Task 3: Shared group styles, and the run pane's groups and nesting

**Files:**
- Create: `web/projects/portal/src/app/vsobjects/dialog/rich-title/rich-title-groups.scss`.
- Modify:
  - `rich-title-run-pane.component.html`, `.ts` (`styleUrls` and `setInfoFootnote`) and `.scss`.
  - `rich-title-title-pane.component.html` and `.ts` (the footnote leaves).
- Test:
  - `rich-title-run-pane.component.spec.ts`.
  - `rich-title-title-pane.component.spec.ts`.
  - A new `rich-title-groups.source.spec.ts`, which reads the scss the way `rich-title-dialog.component.source.spec.ts` does.

**Interfaces:**
- Produces the stylesheet classes `.rich-title-scope`, `.rich-title-scope-title`, `.rich-title-scope-note`, `.rich-title-group`, `.rich-title-group-heading`, `.rich-title-kids` and `.rich-title-why`. Tasks 5-7 add this file to their components' `styleUrls`.
- Produces `RichTitleRunPane.setInfoFootnote(on: boolean): void` and the getter `valueRunApplies: boolean` (`spansFillColumn(this.draft, this.cell)`).

`rich-title-groups.scss` sets these values. Every component that uses the classes lists the file in its `styleUrls`.
- `.rich-title-scope`:
  - flex row, wrapping, aligned on the baseline, `gap: 0 var(--inet-space-2)`;
  - `padding: var(--inet-space-1) var(--inet-space-2)`;
  - `margin: var(--inet-space-4) 0 var(--inet-space-2)`, and `margin-top: 0` when it is the host's first child;
  - `background: var(--inet-table-heading-bg-color)`;
  - `border-block: 1px solid var(--inet-default-border-color)`.
- `.rich-title-scope-title`: weight 600.
- `.rich-title-scope-note`: `color: var(--inet-text-muted-color)` and `font-size: 0.875em`.
- `.rich-title-group`: `border-top: 1px solid var(--inet-default-border-color)`, `margin-top: var(--inet-space-3)` and `padding-top: var(--inet-space-2)`.
- `.rich-title-group-heading`: copies `.contextmenu-group-heading` (`font-size: 0.75em`, weight 600, `text-transform: uppercase`, `opacity: 0.6`), plus `margin-bottom: var(--inet-space-2)`.
- `.rich-title-kids`:
  - `margin: calc(-1 * var(--inet-space-1)) 0 var(--inet-space-3) var(--inet-space-2)`;
  - `padding: var(--inet-space-2) 0 0 var(--inet-space-3)`;
  - `border-left: 2px solid var(--inet-default-border-color)`.
- `.rich-title-why`: `color: var(--inet-text-muted-color)`.

The run pane's order follows spec §4.1. Task 4 changes behaviour inside Data checks, and Task 5 moves Show state word.
1. A band with the title `_#(js:This run)` replaces the `richTitle.run` section label.
2. Type.
3. A text run or badge gets group **Content** (`rich-title-group-content`):
   - the Value row;
   - nested: the null-text row, labelled `_#(js:If the value is missing, show)`, with placeholder `—`;
   - the Format row, with the formatting pane nested;
   - the Font row, with its FONT findings in the row; the font pane is nested, and when it is open the FONT findings move after it.
4. A symbol gets group **Symbol** (`rich-title-group-symbol`):
   - the Shape row. Nested under it:
     - for Auto, a `.small` note with the existing string `_#(js:Auto follows the Driver: up above zero, down below zero, flat at zero or with no number.)`;
     - for Info, the Tooltip row (unchanged), then the footnote `.form-check` (`rich-title-footnote`, moved with its label and tooltip from the title pane), then `<div class="rich-title-why small" id="rich-title-footnote-note">_#(js:Applies to every info symbol in this title.)</div>`.
   - the Size row, with the pixel input nested.
5. A badge gets group **Leading symbol** (`rich-title-group-leading`):
   - the `rich-title-leading` row, with its label changed to `_#(js:Shape)`;
   - nested, when Auto: the leading-driver row, with its label changed to `_#(js:Follows)` and its note `Empty means the badge's driver.` removed.
6. Group **Data checks** (`rich-title-group-checks`), for any run that isn't an info symbol. In this task it holds the existing Driver row, the Hide checkbox and the badge's Polarity row, moved here unchanged.
7. Group **Colour**: the colour field and the add-dot button.
   - Remove the visible `<label class="form-label">Colour</label>`.
   - The heading has `aria-hidden="true"`, as the Colour exception requires.
8. Group **Place in title** (`rich-title-group-place`): Column, Start a new line, then Shrink when narrow on text runs.
   - When `!valueRunApplies`, Shrink when narrow is `[disabled]`, keeps `[checked]="!!run.valueRun"`, and adds `<div class="rich-title-why small" id="rich-title-value-run-why">_#(js:Only works in a Fill column.)</div>`.
9. Show state word stays in place, after Place in title, until Task 5.

- [ ] **Step 1: Write the failing tests** in the run pane spec. Use the fixture's cell 0, which spans the FILL column, and cell 1 at col 2, which is AUTO.

```ts
function headings(): string[] {
   return Array.from<HTMLElement>(comp.nativeElement.querySelectorAll(".rich-title-group-heading"))
      .map(h => h.textContent.trim());
}
// the nested block right after the trigger's own row
function kidsOf(id: string): HTMLElement {
   const row = comp.nativeElement.querySelector("#" + id).closest(".shell-form-row--field, .form-check");
   const next = row.nextElementSibling as HTMLElement;
   expect(next?.classList.contains("rich-title-kids")).toBe(true);
   return next;
}
```

- `groupsATextRun`:
  - `headings()` is `["_#(js:Content)", "_#(js:Data checks)", "_#(js:Colour)", "_#(js:Place in title)"]`.
  - `.rich-title-scope-title` is `"_#(js:This run)"`.
- `groupsASymbol` (`symbolRun()`):
  - `headings()` is `["_#(js:Symbol)", "_#(js:Data checks)", "_#(js:Colour)", "_#(js:Place in title)"]`.
  - With Info chosen, `"_#(js:Data checks)"` is gone.
- `groupsABadge`: `headings()` is `["_#(js:Content)", "_#(js:Leading symbol)", "_#(js:Data checks)", "_#(js:Colour)", "_#(js:Place in title)"]`.
- `namesEachGroupByItsHeading`:
  - Every `.rich-title-group[role=group]`'s `aria-labelledby` is the id of its own first-child heading.
  - The Colour group has no `role`, and its heading has `aria-hidden="true"`.
- `nestsRevealsUnderTheirTrigger`. Each case below sets up a run, then names a block that is inside `kidsOf` its trigger:
  - A text run: `#rich-title-null-text` inside `kidsOf("rich-title-value")`.
  - Format set: `formatting-pane` inside `kidsOf("rich-title-format-mode")`.
  - Custom font: `font-pane` inside `kidsOf("rich-title-font-mode")`.
  - A badge with Auto: `#rich-title-leading-driver` inside `kidsOf("rich-title-leading")`.
  - A symbol with Info: `#rich-title-tooltip` and `#rich-title-footnote` inside `kidsOf("rich-title-shape")`.
  - A symbol with Pixels: `#rich-title-size` inside `kidsOf("rich-title-size-mode")`.
- `relabelsNestedFields`:
  - The label of `#rich-title-null-text` is `"_#(js:If the value is missing, show)"`.
  - The leading select's label is `"_#(js:Shape)"`.
  - On a badge with Auto, `labels()` includes `"_#(js:Follows)"` and not `"_#(js:Driven by)"`, and the text doesn't contain `"_#(js:Empty means the badge's driver.)"`.
- `theFootnoteSitsUnderAnInfoShape` (Review Focus 2). Move the title pane spec's footnote cases here (lines 84-123): the hover hint, and the box setting `infoFootnote` while emitting `changed`.
  - On a symbol with Info, check `rich-title-footnote` → `draft.infoFootnote` is `true`.
  - `#rich-title-footnote-note` reads `"_#(js:Applies to every info symbol in this title.)"`.
  - Choose `AUTO`: `#rich-title-footnote` is null and `draft.infoFootnote` is still `true`.
  - Choose `INFO`: the box is back, checked.
- `shrinkWhenNarrowNeedsAFillColumn`:
  - On cell 0, `#rich-title-value-run` is enabled and `#rich-title-value-run-why` is null.
  - Use `create(d => { d.cells[1].runs[0].valueRun = true; })`, then `pane.cell = draft.cells[1]` and `pane.run = draft.cells[1].runs[0]`:
    - the box is disabled and checked;
    - `#rich-title-value-run-why` reads `"_#(js:Only works in a Fill column.)"`.
- Update the order lists at lines 353 and 368 to the new label order:
  - Drop `"_#(js:Colour)"`.
  - Change `"_#(js:When empty)"` to `"_#(js:If the value is missing, show)"`.
  - Change `"_#(js:Leading symbol)"` to `"_#(js:Shape)"`.
  - Change `"_#(js:Driven by)"` to `"_#(js:Follows)"`.
  - Hide, Polarity and the Driver keep their labels and visibility in this task.
- In the title pane spec, the footnote tests become `hasNoFootnoteBox`: `#rich-title-footnote` is null.
- In `rich-title-groups.source.spec.ts`, assert the copied heading rule (`text-transform: uppercase`, `opacity: 0.6`), and that `.rich-title-kids` has a `border-left`.

- [ ] **Step 2: Run them and confirm they fail.** Run `npx ng test portal --include="**/rich-title-{run-pane,title-pane}.component.spec.ts" --watch=false`, then the source spec. Expected: FAIL.
- [ ] **Step 3: Implement** the stylesheet, the run pane template, `setInfoFootnote(on)` (`this.draft.infoFootnote = on; this.changed.emit()`) and `valueRunApplies`.
  - Remove the footnote and `setInfoFootnote` from the title pane.
  - Add `rich-title-groups.scss` to the run pane's `styleUrls`.
- [ ] **Step 4: Run and confirm they pass**, along with all dialog specs, the TL run pane spec (its only expected failures are the `Driven by` name, which Task 4 fixes), and eslint.
  - If the TL spec fails on `Driven by`, change only that name to `"_#(js:Follows)"` here.
- [ ] **Step 5: Commit** with the message `Feature #83691, rich title run settings in groups, each reveal nested under its choice`.

### Task 4: Data checks — the Driver line, Used by, the Hide label and the Polarity note

**Files:**
- Modify:
  - `rich-title-run-pane.component.html`, `.ts`;
  - `rich-title-rule-ops.ts` (delete `showsDriver`).
- Test:
  - `rich-title-run-pane.component.spec.ts`;
  - `rich-title-run-pane.component.tl.spec.ts`.

**Interfaces:**
- Consumes `driverFieldShown`, `driverUsers` and `hideLabel` (Task 2), and `isUneditedPair`.
- Produces, in `RichTitleRunPane`:
  - `driverOpenedFor: RichTitleRunDraft | null`;
  - `openDriver(): void`;
  - the getters `driverShown: boolean`, `driverUsersText: string`, `hideText: string` and `polarityNote: boolean`.

The order inside Data checks (spec §4.3):
1. When `driverShown`, the Driver row. Its label and tooltip are unchanged. Its `promptString`:
   - text and badges: `_#(js:Empty: the value)`;
   - symbols: none.
   - Its note is `driverNote` for symbols only. The text and badge string `Empty means the value.` is no longer shown.
   - DRIVER findings, traps and links follow, unchanged.
2. Otherwise, `<div class="rich-title-driver-line" id="rich-title-driver-line">`:
   - the text `_#(js:Driver: the value)`;
   - then `<button type="button" class="btn btn-link btn-sm" id="rich-title-driver-open">_#(js:Use a different number)</button>`, calling `openDriver()`.
   - The line has a dashed border in `--inet-default-border-color`, styled in the run pane scss.
3. `<div class="rich-title-why small" id="rich-title-driver-users">{{driverUsersText}}</div>`:
   - when there are users: `"_#(js:Used by:) " + users.join(", ")`;
   - otherwise: `_#(js:Highlight rules, Hide when missing and Auto symbols read this number.)`.
4. The Hide checkbox, with label `{{hideText}}` and the tooltip unchanged.
5. Badges: the Polarity row.
   - Nested, when `polarityNote` (`isUneditedPair(this.run)`): `<div class="rich-title-why small" id="rich-title-polarity-note">_#(js:Sets up the Better and Worse rules under Highlight.)</div>`.
6. Follows (Task 3's nested leading driver) gets `promptString="_#(js:Empty: the Driver)"`.

How the getters behave:
- `driverShown = driverFieldShown(this.run, this.driverOpenedFor === this.run)`.
- `openDriver()` sets `driverOpenedFor = this.run`, then `afterNextRender` focuses `#rich-title-driver input`.
- `tipsHost` uses `driverShown` in place of `showsDriver`.

- [ ] **Step 1: Write the failing tests.** Attach the fixture to `document.body` when asserting focus, and remove it after.
  - `aTextRunShowsTheDriverAsOneLine`:
    - A text run: `#rich-title-driver` is null, and `#rich-title-driver-line` contains `"_#(js:Driver: the value)"`.
    - Click `#rich-title-driver-open`: `#rich-title-driver` shows, and `document.activeElement` is its input.
  - `aTextRunWithADriverShowsTheField`: with `driver = "=x"`, the field shows and the line doesn't.
  - `tickingHideKeepsTheDriverInPlace` (F2):
    - On a text run, record the `labels()` before Hide, then check Hide.
    - The labels before Hide are the same.
    - `#rich-title-driver-line` is still there, and the Hide label is now `"_#(js:Hide when the value is missing)"`.
  - `theOpenedDriverBelongsToOneRun` (Review Focus 1):
    - Open the Driver on cell 0's run.
    - Set `pane.cell = draft.cells[1]` and `pane.run = draft.cells[1].runs[0]`, then call `detectChanges()`.
    - `#rich-title-driver-line` shows.
  - `symbolsAndBadgesAlwaysShowTheDriver`:
    - A symbol with UP and no rules or Hide: the field shows.
    - A badge with leading NONE: the field shows.
    - An info symbol: no field, no line and no `#rich-title-driver-users`.
    - Replace the old tests "the symbol driver shows only for auto…", "the badge driver shows only for an auto leading symbol", "the badge driver survives…" and `theDriverFieldFollowsTheTable`. Keep their value-survival assertions (`pane.run.driver` stays `"[x]"`).
  - `usedByNamesTheCurrentReaders`:
    - A symbol with AUTO: `"_#(js:Used by:) _#(js:Auto shape)"`.
    - With no readers (a text run): the full no-readers sentence.
  - `hideLabelFollowsTheSeries` (Review Focus 4):
    - A symbol with Hide on: `"_#(js:Hide when the Driver is missing)"`, and the users include `"_#(js:Hide when missing)"`.
    - Set `foreground = "series:f=Region;v=East"` and call `detectChanges()`: the label is `"_#(js:Hide when its series isn't in the chart)"`, and the users don't include it.
    - Keep the `driverNote` assertions of "an empty Driver hides a symbol unless its series decides".
  - `polarityNoteOnlyForTheSeededPair` (Review Focus 3):
    - A badge: choose `HIGHER_BETTER`, and `#rich-title-polarity-note` shows.
    - A new badge with `edited(run)`: spy `ComponentTool.showConfirmDialog` to resolve `"no"`, choose `HIGHER_WORSE`, await, then call `detectChanges()`. `pane.run.polarity` is `"HIGHER_WORSE"`, and the note is null.
  - `placeholdersShowTheFallback`:
    - A badge with Auto: `#rich-title-leading-driver input` has placeholder `"_#(js:Empty: the Driver)"`, and `#rich-title-driver input` has `"_#(js:Empty: the value)"`.
    - A symbol: the Driver input's placeholder is `""`.
  - In the TL spec, "names a text run's driver after its label" renders `textRun("Sales", { driver: "=x" })`. Add "names the Use a different number button": `getByRole("button", { name: "_#(js:Use a different number)" })` on a text run without a Driver.
- [ ] **Step 2: Run them and confirm they fail.** Run the run pane spec. Expected: FAIL.
- [ ] **Step 3: Implement.** Remove `showsDriver` from `rule-ops.ts` and from the pane's imports. `showsLeadingDriver` stays.
- [ ] **Step 4: Run and confirm they pass.** Run the run pane spec, all dialog specs, the TL run pane spec, `rich-title-dialog.component.spec.ts` (its "adds a symbol and focuses its driver" case must still pass), and eslint.
- [ ] **Step 5: Commit** with the message `Feature #83691, rich title Data checks keep the Driver in place and name what reads it`.

### Task 5: The Highlight pane's band, the nested rule detail, and Show state word

**Files:**
- Modify:
  - `rich-title-highlight-pane.component.html`, `.ts` (`styleUrls`, `setStateWord` and `stateWordFindings`) and `.scss`;
  - `rich-title-run-pane.component.html` and `.ts` (remove Show state word and its STATE_WORD findings).
- Test:
  - `rich-title-highlight-pane.component.spec.ts`;
  - `rich-title-run-pane.component.spec.ts`.

**Interfaces:**
- Consumes the Task 3 classes.
- Produces, in `RichTitleHighlightPane`:
  - `setStateWord(on: boolean): void`, which sets `run.showStateWord` and emits `changed`;
  - `get stateWordFindings(): RichTitleFinding[]` (`findings` where `field === "STATE_WORD" && !rule`).

The order:
1. The band: `_#(js:Highlight)` with the note `_#(js:this run)`, replacing `.rich-title-section-label`.
2. Add and Edit conditions.
3. The rules list.
4. Rename, Up, Down and Delete.
5. Nested, when a rule is selected: its Colour, then its Font row, with the font pane nested under the Font row, then the rule's findings.
6. The Driver now line.
7. The colour-alone hint.
8. Badges: the `rich-title-state-word` `.form-check`, with its label and tooltip moved verbatim from the run pane, then its STATE_WORD findings, using the warning-line markup.

- [ ] **Step 1: Write the failing tests.**
  - Change line 223 to `text(".rich-title-scope-title")` = `"_#(js:Highlight)"` and `text(".rich-title-scope-note")` = `"_#(js:this run)"`.
  - `nestsTheSelectedRule`: with a rule selected, the element after `.rich-title-rule-buttons` is `.rich-title-kids`, and it contains the colour field and `#rich-title-rule-font-mode`.
  - `aBadgeShowsStateWordHere`:
    - Check `#rich-title-state-word` → `run.showStateWord` is `true`, and `changed` is emitted.
    - The hover hint is the string moved from run pane spec line 614.
    - A STATE_WORD finding (`{ kind: "FONT", field: "STATE_WORD", … }`) shows under it.
    - A text run has no box.
  - In the run pane spec, `onlyABadgeHasPolarityAndStateWord` becomes `onlyABadgeHasPolarity`: `#rich-title-state-word` is null for all three types. Delete the moved hover assertion.
- [ ] **Step 2: Run them and confirm they fail.** Run the two specs.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run and confirm they pass.** Run all dialog specs, the TL run pane spec, and eslint. The TL "keeps a text rule's Colour group" must still pass.
- [ ] **Step 5: Commit** with the message `Feature #83691, rich title Highlight pane holds the selected rule's settings and Show state word`.

### Task 6: Bands, nesting and the Wrap reason in the cell, row and title panes

**Files:**
- Modify:
  - `rich-title-cell-pane.component.html` and `.ts`: `styleUrls`, and the `header` getter replaced by `scopeNote`;
  - `rich-title-row-pane.component.html` and `.ts`: `styleUrls`;
  - `rich-title-title-pane.component.html` and `.ts`: `styleUrls`.
- Test:
  - `rich-title-cell-pane.component.spec.ts`;
  - a new `rich-title-row-pane.component.spec.ts`, set up the same way as the cell pane spec;
  - `rich-title-title-pane.component.spec.ts`.

**Interfaces:**
- Produces `RichTitleCellPane.scopeNote: string`, which is `` `_#(js:row) ${row + 1}, _#(js:column) ${col + 1} · _#(js:every run in this cell)` ``.

The bands and nesting (spec §4.0, §4.5, §4.7 and §4.8):
- Cell band: the title `_#(js:Cell)`, with the note `scopeNote`.
  - The Box settings (Background, Text colour, Radius, Padding, Fill the cell) are nested under the Box `.form-check`.
  - When `!canWrap`, add `<div class="rich-title-why small" id="rich-title-wrap-why">{{wrapTitle}}</div>`. The tooltip stays.
- Row band: the title `_#(js:Row) {{row + 1}}`, with the note `_#(js:every cell in this row)`. Height is nested under the Auto height `.form-check`.
- Title band: the title `_#(js:Whole title)`, then Screen reader text, unchanged.

- [ ] **Step 1: Write the failing tests.**
  - The cell band text for cell (0,0): title `"_#(js:Cell)"` and note `"_#(js:row) 1, _#(js:column) 1 · _#(js:every run in this cell)"`.
  - With the Box on: the element after the Box `.form-check` is `.rich-title-kids`, and it contains `#rich-title-radius`.
  - Wrap:
    - On a cell outside a Fill column, `#rich-title-wrap-why` reads `"_#(js:Only cells in a fill column wrap)"`, and the box is disabled.
    - On a Fill cell, the reason is null.
  - Row: the band reads `"_#(js:Row) 1"` and `"_#(js:every cell in this row)"`. With Auto height off, `#rich-title-row-height` is inside the `.rich-title-kids` after the Auto height `.form-check`.
  - Title: the band title is `"_#(js:Whole title)"`.
- [ ] **Step 2: Run them and confirm they fail.**
- [ ] **Step 3: Implement.** Add `rich-title-groups.scss` to each component's `styleUrls`.
- [ ] **Step 4: Run and confirm they pass.** Run all dialog specs (the dialog spec included) and eslint.
- [ ] **Step 5: Commit** with the message `Feature #83691, rich title cell, row and title settings under scope bands`.

### Task 7: The colour fields nest their Custom and Series blocks

**Files:**
- Modify:
  - `rich-title-color-field.component.html` and `.ts` (`styleUrls`): wrap the `@if (isCustom)` block, and both the bound-series block and the series list, each in `.rich-title-kids`;
  - `rich-title-badge-color-field.component.html` and `.ts`: wrap the Custom block (Background and Text) in `.rich-title-kids`.
- Test:
  - `rich-title-color-field.component.spec.ts`;
  - `rich-title-badge-color-field.component.spec.ts`.

- [ ] **Step 1: Write the failing tests.**
  - With Custom chosen, `color-editor` is inside a `.rich-title-kids` that directly follows the chips `[role=group]`.
  - The same holds for the bound-series line.
  - On the badge field, the two inner colour fields sit inside the `.rich-title-kids` after its chips.
- [ ] **Step 2: Run them and confirm they fail.**
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run and confirm they pass.** Run all dialog specs, the TL run pane spec (the Colour group names must still match), and eslint.
- [ ] **Step 5: Commit** with the message `Feature #83691, rich title colour fields nest their Custom and Series settings`.

### Task 8: The strings in all four catalogs

**Files:**
- Modify: `community-examples/localize/srinter_en_US.properties`, `srinter_fr_FR.properties`, `srinter_ja_JP.properties` and `srinter_zh_CN.properties`.

These are the exact macros the tasks above introduce, in English:
- Group and band names: `This run`, `this run`, `Content`, `Data checks`, `Place in title`, `every run in this cell`, `every cell in this row`, `Whole title`.
- Field labels: `Follows`, `If the value is missing, show`.
- Placeholders: `Empty: the Driver`, `Empty: the value`.
- The Driver line: `Driver: the value`, `Use a different number`.
- Used by: `Used by:`, `Auto shape`, `Highlight rules`, `Hide when missing`, `Highlight rules, Hide when missing and Auto symbols read this number.`
- Hide labels: `Hide when the Driver is missing`, `Hide when the value is missing`, `Hide when its series isn't in the chart`, `Hide when its series isn't in the chart or the Driver is missing`.
- Notes: `Sets up the Better and Worse rules under Highlight.`, `Applies to every info symbol in this title.`, `Only works in a Fill column.`

These keys are reused and must already exist: `Shape`, `Symbol`, `Leading symbol`, `Colour`, `Highlight`, `Cell`, `Row`, `row`, `column`, `Export info text as footnote`, `Only cells in a fill column wrap`, and the Auto shape tooltip string.

- [ ] **Step 1: Write the scan** as a scratch script, outside the repo. Don't commit it.
  - Collect every `_#(js:…)` macro in `web/projects/portal/src/app/vsobjects/dialog/rich-title/*.{html,ts}`, excluding `*.spec.ts`.
  - Unescape each catalog's keys (`\ ` → space, `\:` → `:`, `\=` → `=`).
  - Print every macro missing from any of the four files.
- [ ] **Step 2: Run it and confirm it lists the new strings.** Expected: exactly the new list above, missing in all four files.
- [ ] **Step 3: Add the entries** in ASCII key order.
  - en_US maps each key to itself.
  - fr, ja and zh translate it, reusing the catalog's existing terms for Driver (the glossary), run, value, series, Highlight, Auto, Fill and Shape.
  - Values are `\uXXXX`-escaped like the neighbouring entries.
  - If an English key already exists in a different sense, use a `richTitle.*` id instead, update the macro in the code, and mention it in the commit message.
- [ ] **Step 4: Run the scan again.** Expected: nothing missing. Then run all dialog specs, because any macro renamed to a `richTitle.*` id changes the specs that assert it.
- [ ] **Step 5: Commit** with the message `Feature #83691, rich title grouping strings with French, Japanese and Chinese translations`.

### Task 9: Whole-branch verification and the live check

- [ ] **Step 1: Core.** Run `./mvnw -o test -pl core -Dtest="RichTitleDraftsTest,RichTitleDialogServiceTest,ChartRichTitleApplyTest,ChartPropertyDialogRichTitleTest"`. Expected: all pass.
- [ ] **Step 2: Web.**
  - Run all dialog specs, `rich-title-dialog.component.source.spec.ts` and `rich-title-groups.source.spec.ts`, and the TL run pane spec through `portal:test-tl`.
  - Run eslint on every changed `.ts` file.
  - Run the full portal suite with `CI=true npx ng test portal --watch=false`. Expected: 0 failures except the known Windows-only CRLF failure in `file-format-pane.component.source.spec.ts`, which this branch doesn't touch.
- [ ] **Step 3: Server gate.**
  - Run `netstat -ano | findstr LISTENING` for 8080, 8081, 5005, 18380, 18381 and 47683.
  - As of this plan, :18380 is held by PID 25464, which another session started at `487dce702c`. Stop it only after the owner says so. Never stop a process this session didn't start.
- [ ] **Step 4: Build and start** following the slice 8 recipe in `E:/Temp/rich-title-s8-2026-12-14/handcheck/handcheck-brief.md` §3:
  - delete `web/target/generated-resources/ng`;
  - `install -pl core,utils/inetsoft-xml-formats,web,server` with the private m2 and `-Dmaven.repo.local.tail=E:/StyleBI`;
  - check that the yaml keeps the private paths, `singleNode: false`, Ignite 47683 and multicast `224.2.2.83:54383`;
  - `spring-boot:run` with `SERVER_PORT=18380`;
  - `jcmd` to confirm the classpath.
  - Confirm the bundle contains `Use a different number`.
- [ ] **Step 5: Live check.** Work in the composer on the private home's `Rich Title S1`-`S8` fixtures, in light and dark. Cover the six mock scenarios:
  - a badge with an Auto leading symbol;
  - a badge after picking a Polarity;
  - a text run after ticking Hide, and after adding a rule;
  - a symbol with Auto shape;
  - an info symbol;
  - a cell box with Wrap in an Auto column, then in a Fill column.

  For each scenario, record:
  - a screenshot of the right pane;
  - that each revealed setting appears directly under its trigger, and that Tab reaches it next;
  - that no setting appears above the control that was changed;
  - that the detail pane has no horizontal scrollbar with the font pane and the formatting pane open (Review Focus 5).

  Then:
  - Press OK untouched on three existing rich titles and compare the saved XML before and after: they must be byte-identical.
  - Type a Driver on an Up symbol with no rules, then OK and reopen: the Driver is still there (§4.10).
  - Write the report to `E:/Temp/feature-83691/work/dialog-groups/handcheck/report.md`.
- [ ] **Step 6: Fix-wave gate.** Every finding goes to the controller, and fixes are committed the same way as the tasks. Re-run Steps 1-2 and the affected live checks.
