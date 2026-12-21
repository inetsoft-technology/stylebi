# Chart rich title, Phase 2 item 2: cell-box highlights Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A rich-title cell box can carry highlight rules tested against its own driver (by default a run it follows in
the same cell), and the first matching rule tints the box and the runs in it that have no colour of their own.

**Architecture:** `CellBox` gains an ID, a follow link, an own driver, a `RunHighlightGroup` and a runtime match name.
`RichTitleMatch` tests boxes after runs in the existing pass; `RichTitleResolver` turns a match into the inherited ink
and a fill carried in the content map (so the resolved-title cache keys on it); `RichTitleLayout` paints that fill
where the box's own background paints today. Speech, localization, renames and the dialog (a new box highlight pane
inside the Cell pane) follow. Browser drawing, the painter, exports and print are unchanged.

**Tech Stack:** Java 21 (core, JUnit 5, Spring test context), Angular 21 standalone components (Vitest via
`ng test portal`), StyleBI catalogs (`srinter.properties` + fr/ja/zh).

**Spec:** `docs/superpowers/specs/lookfeel/2026-12-21-chart-rich-title-p2-cell-box-highlights-design.md`
(decisions log `E:/Temp/rich-title-p2-cellbox-2026-12-21/notes.md`).

## Global Constraints

- Community worktree `E:/StyleBI/git-worktree/feature-84495`, branch `feature-84495` off `origin/epic-74519`
  (`4afe24e4d2`). One PR into `epic-74519`. Never commit to the epic directly.
- A chart without a rich title, or a rich title whose boxes have no rule with a condition, changes in no byte: XML,
  client model JSON, title height, export output.
- A rule counts only once it has a condition (s4 R18): `RunHighlightGroup.hasRules()`.
- A match changes colours only, never geometry or title height.
- No driver, an empty driver (`TitleRun.isEmptyValue`) or an unset threshold variable never matches.
- Only text runs and badges whose value is not literal (`RichTitleLocalization.isLiteral` false) or that have a
  Driver, and symbols with a Driver, can be followed. Never key runs, info symbols or captions.
- Everything new in the model, matching, resolving, layout, speech and localization stays in
  `inetsoft.uql.viewsheet.internal.richtitle` and imports no chart or graph class.
- Tones are stored by name and resolved per look: background `RunColor.Role.FILL`, text `RunColor.Role.INK`.
- New core test classes: `@Tag("core")`; Spring context header copied from `RichTitleMatchTest` /
  `RichTitleResolverMatchTest` when they reach `Catalog`, `SreeEnv` or `Common`; layout via `FakeTextMeasurer`. Run
  each new or changed class alone.
- Commands from the worktree root: core `./mvnw -o test -pl core -Dtest=<Class>`; web from `web/`:
  `npx ng test portal --include="**/<file>.spec.ts" --watch=false`. Never `npx vitest`, never the full TL suite.
- No comments in Angular `.html` templates; code comments are a short clause; no ticket or design references in
  source comments.
- Subagents never `git add`/`commit`; the controller commits after review, with `git -C <worktree>`. Commit messages
  end with `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`.
- New UI strings go in `core/src/main/resources/inetsoft/util/srinter.properties` and
  `community-examples/localize/srinter_{fr_FR,ja_JP,zh_CN}.properties` (glossary: run = segment / 要素 / 片段,
  box = Boîte / ボックス / 方框, driver = Valeur pilote / 判定値 / 判定值).

## Plan-level calls (where the plan settles what the spec left open)

- The dialog does not clear a box's `follow` when its run is deleted, moved or turned into a caption; the server
  ignores a `follow` that names no followable run in the cell (no driver, no match), and the dialog shows the
  spec's note from the draft (`followNote`). Same behaviour as spec §4.7's "the draft clears follow", without hooks
  in every run operation. No `RichTitleChecks` finding is added: the dialog has everything the note needs.
- Box IDs are assigned on the server (`repairRunIds` during `toRichTitle`), not by the dialog; the draft carries
  the ID once saved.
- Box previews are keyed by the cell's row and column (`RichTitleBoxPreview`), because a new box has no ID until
  saved.
- The matched fill travels as a `RunContent.boxFill` entry under the box ID in the resolver's content map: the cache
  keys on it, and titles without box rules put nothing new there.
- The box Highlight section is a new standalone component that reuses the rule operations (widened to a rule owner)
  and the badge colour field, not a generalized run Highlight pane.

## Review Focus

- A box following a run whose value is a formatted string ("$4.82M") or a percent text: the rule reads it as the
  driver type does today (`RichTitleMatch.readDriver`); "12.4%" does not match a numeric rule. Task 2 pins it.
- Two cells each with a matched box, one hugging, one filling: each keeps its own fill; the cache keys both
  (Task 3, `twoBoxesKeepTheirOwnFills`).
- A box whose followed run is moved to another cell or turned into a caption in the dialog: no driver on the server,
  the dialog shows the note (Task 2 `aMissingOrUnfollowableRunGivesNoDriver`, Task 6 `followNote`).
- Dark look on the default tinted card: a matched tone box uses the dark fill and dark ink (Task 3
  `aMatchedBoxTakesTheRuleFillAndInk`, both looks).
- A title saved with box rules, reopened: the draft keeps the box ID, so the Localization row for its rule names
  survives (Task 5 `aBoxKeepsItsIdThroughTheDraft`).

---

### Task 1: Box rule fields, XML and IDs

**Files:**
- Modify: `core/src/main/java/inetsoft/uql/viewsheet/internal/richtitle/CellBox.java`
- Modify: `core/src/main/java/inetsoft/uql/viewsheet/internal/richtitle/RichTitle.java` (`writeCell`, `parseCell`,
  `highestRunId` callers, `nextRunId`, `repairRunIds`)
- Test: `core/src/test/java/inetsoft/uql/viewsheet/internal/richtitle/RichTitleBoxXmlTest.java` (create)

**Interfaces:**
- Produces on `CellBox`: `String getId()`, `void setId(String)`; `String getFollow()`, `void setFollow(String)`;
  `DynamicValue2 getDriver()`, `void setDriver(String value)` (null or empty sets null; `XSchema.STRING`, as
  `TitleRun.setDriver`); `RunHighlightGroup getHighlightGroup()`, `void setHighlightGroup(RunHighlightGroup)`;
  `boolean hasRules()` (group non-null and `group.hasRules()`); runtime `String getMatchName()`,
  `void setMatchName(String)`, `RunHighlight getMatch()` (as `TitleRun.getMatch`); `void resetRuntimeValues()`
  (driver rvalue null, match name null).
- XML: when `hasRules()`, `<box` + today's attributes in today's order + ` id="…"` (if set) + ` follow="…"` (if set)
  + `>` + `<driver><![CDATA[…]]></driver>` (if the own driver's design value is non-empty) + the group's
  `writeXML` + `</box>`; otherwise exactly today's self-closing `<box …/>`. Parse reads `id`, `follow`, the `driver`
  child and a `HighlightGroup` child into a `RunHighlightGroup`.
- `equals`/`hashCode` compare id, follow, the driver's design value and the group only when `hasRules()` (as
  `TitleRun.ruleGroup()` does); never the match name. `clone` deep-copies driver and group.
- `RichTitle`: box IDs (of boxes with rules) join the `rN` sequence: `getEffectiveRunIdMark` counts them, the
  exhausted-mark branch of `nextRunId` treats them as used, and `repairRunIds` gives a box with rules a fresh ID when
  its ID is missing, invalid or already used by a run or an earlier box (runs keep theirs).

- [ ] **Step 1: Write the failing tests** in `RichTitleBoxXmlTest` (helpers `write`/`parse`/`findCell` as in
  `RichTitleXmlTest`; a rule via `RichTitleRuleFixtures.rule`):
  - `aBoxWithoutRulesWritesTodaysBytes`: a box with `bg #0f766e`, radius 18, fill, plus `setId("r5")`,
    `setFollow("r2")`, `setDriver("=x")` and no rules → the XML holds `<box bg="#0f766e" radius="18" fill="true"/>`
    and no `follow=`, no ` id="r5"`, no `<driver>`; and `write(pattern("C"))` is unchanged against the fixture text.
  - `aBoxRuleRoundTrips`: box id `r5`, follow `r2`, rule `Warning` (`XSchema.DOUBLE`, `LESS_THAN`, 99.5) with
    `RunColor.tone(Tone.WARNING)` foreground and background → `parse(write(t))` equals `t`; parsed box `getId()` is
    `"r5"`, `getFollow()` is `"r2"`, `getHighlightGroup().getRules().get(0).getRunBackground()` is the warning
    tone; a second write is identical.
  - `anOwnDriverRoundTrips`: `setDriver("=Text1.value")` with a rule → parsed `getDriver().getDValue()` is
    `"=Text1.value"`.
  - `oldBoxXmlLoadsWithoutRules`: `pattern("C")` cell (0,0) box → `hasRules()` false, `getId()`, `getFollow()`,
    `getDriver()` null.
  - `equalsSeesRuleFieldsOnlyWithRules`: two boxes with rules differing only in follow are not equal (and hash
    differently); the same two without rules are equal.
  - `matchNameIsRuntimeOnly`: `setMatchName("Warning")` → not in the XML, `equals` ignores it,
    `resetRuntimeValues()` clears it and the driver's runtime value.
  - `cloneIsDeep`: renaming a rule or changing the driver on the clone leaves the original unchanged.
  - `boxIdsShareTheRunIdSequence`: runs `r1`, `r2` and a ruled box `r5` → `getEffectiveRunIdMark()` is 5,
    `nextRunId()` is `"r6"`.
  - `aBoxIdThatRepeatsARunIdIsRepaired`: XML whose ruled box has `id="r1"` beside run `r1` → after parse the run
    keeps `r1` and the box has another `rN` ID.

- [ ] **Step 2: Run** `./mvnw -o test -pl core -Dtest=RichTitleBoxXmlTest` — expect compile failure (no `setFollow`).

- [ ] **Step 3: Implement** the `CellBox` members and the `RichTitle` XML and ID changes listed in Interfaces.

- [ ] **Step 4: Run** `RichTitleBoxXmlTest`, then `RichTitleXmlTest,RichTitleKeyXmlTest,TitleInfoRichTitleTest` —
  expect all pass (`Tests run: N, Failures: 0, Errors: 0`, N > 0).

- [ ] **Step 5: Commit** `feat: rich title cell box carries highlight rules, a follow link and its own driver`.

### Task 2: The box driver, matching and the title's aggregates

**Files:**
- Modify: `CellBox.java`, `RichTitle.java` (`getDynamicValues`, `hasRules`, `getAllVariables`, `renameDepended`,
  `resetRuntimeValues`), `RichTitleMatch.java` (`match`), all in `core/.../internal/richtitle/`
- Modify: `core/src/main/java/inetsoft/uql/viewsheet/ChartVSAssembly.java` (`getRichTitleDependeds`)
- Test: `core/src/test/java/inetsoft/uql/viewsheet/internal/richtitle/RichTitleBoxMatchTest.java` (create, header of
  `RichTitleMatchTest`); add to `RichTitleRenameTest`, `core/src/test/java/inetsoft/uql/asset/sync/AssetWSDependencyTransformerRichTitleTest.java`,
  `core/src/test/java/inetsoft/web/viewsheet/service/RichTitleInputSubmitTest.java`

**Interfaces:**
- Consumes: Task 1's `CellBox` members.
- Produces on `CellBox`: `static boolean isFollowable(TitleRun run)` (a `TextRun`, badges included, with a non-empty
  Driver or a value whose design value is not literal; a `SymbolRun` whose shape is not `INFO` with a non-empty
  Driver; nothing else); `TitleRun followed(TitleCell cell)` (the run in `cell` whose ID equals `follow` when it is
  followable, else null); `Object getDriverValue(TitleCell cell)` (the own driver's `getRuntimeValue(true)` when its
  design value is non-empty, else `followed(cell).getDriverValue()`, else null); `List<DynamicValue>
  getDynamicValues()` (the own driver when `hasRules()` and the design value is non-empty, else empty).
- `RichTitle.getDynamicValues()` adds each box's after the runs'; `hasRules()` is also true for a box with rules;
  `getAllVariables()` merges box rule variables; `renameDepended` renames the box driver
  (`VSUtil.renameDynamicValueDepended`) and rules (`VSUtil.renameHighlightDependeds`); `resetRuntimeValues()` resets
  boxes.
- `RichTitleMatch.match` sets each box's match name after the runs: `firstMatch(box.getHighlightGroup(),
  box.getDriverValue(cell), vars, querySandbox)`; a box without a group gets null.
- `ChartVSAssembly.getRichTitleDependeds` adds `VSUtil.getHighlightDependeds(box.getHighlightGroup(), set, vs)`.

- [ ] **Step 1: Write the failing tests** in `RichTitleBoxMatchTest` (cell (0,0) of a one-column title; rules from
  `RichTitleRuleFixtures.rule`; a value via `run.getValue().setRValue(...)`):
  - `aBoxFollowingAValueRunMatchesItsValue`: runs `r1` "Open tickets", `r2` "=count" with rvalue 412; box follows
    `r2`, rule `Critical` DOUBLE `GREATER_THAN` 300 → after `RichTitleMatch.match(t, new VariableTable(), null)` the
    box's match name is `"Critical"`.
  - `aBoxFollowsABadgeDriverAndASymbolDriver`: a badge with driver `"99.3"` and rule `Warning` < 99.5 → `"Warning"`;
    a `DOT` symbol with driver `"-1"` and rule < 0 → matches.
  - `followability`: `isFollowable` is false for `new TextRun("r1", "Open tickets")`, a `KeyRun`, an `INFO` symbol
    with a driver, a `DOT` symbol without one, null; true for a text run `"=x"`, a literal text run with driver
    `"5"`, a badge `"$(v)"`, a `DOT` symbol with driver `"1"`.
  - `anOwnDriverWinsOverTheFollowedRun`: follow `r2` (412) plus own driver `"100"` → `Critical` (> 300) no match.
  - `aMissingOrUnfollowableRunGivesNoDriver`: follow `"r9"` → `getDriverValue(cell)` null, no match; follow the
    caption `r1` → null.
  - `emptyAndUnsetNeverMatch`: own driver `"$(x)"` with rvalue null → no match; rule threshold `$(limit)` with no
    `limit` in the table and driver 1 → no match.
  - `aFormattedTextDriverReadsAsToday`: follow a run whose rvalue is `"12.4%"`, rule DOUBLE > 0 → no match (same as
    `RichTitleMatchTest.theSeededPairFollowsTheTable`).
  - `theFirstMatchingRuleWins`: `Critical` < 99.0 then `Warning` < 99.5; driver 98.2 → `Critical`, 99.3 →
    `Warning`, 99.8 → null.
  - `boxesJoinTheTitleAggregates`: a title whose only rule is on a box → `hasRules()` true; with own driver
    `"=y"`, `getDynamicValues()` contains it, and not once the rules are removed; a rule threshold `$(limit)` puts
    `limit` in `getAllVariables()`; `resetRuntimeValues()` clears the box's match name.
  - `RichTitleRenameTest.renameReachesTheBoxDriverAndRules`: as `renameReachesEveryField`, with the old name in a
    box's own driver and in a box rule's expression threshold → both read the new name.
  - `AssetWSDependencyTransformerRichTitleTest.aTableRenameRewritesTheBoxDriver`: as
    `aTableRenameRewritesExpressionsOnce`, with the expression in a ruled box's `<driver>` → rewritten once.
  - `RichTitleInputSubmitTest.aRefreshOffTextInputRecoloursABoxThresholdOnSubmit`: `textInput("limit")`; the marked
    title's cell box with own driver `"5"` and rule `Hot` DOUBLE > `limit()` whose background is
    `RunColor.fixed(new Color(0xff0000))`; `box().executeView(CHART, true)`; the first cell's
    `getBackgroundColor()` in the last chart model is red after submitting 3, not red after 9, red after 4.

- [ ] **Step 2: Run** `./mvnw -o test -pl core -Dtest=RichTitleBoxMatchTest` — expect failures (no
  `isFollowable`).

- [ ] **Step 3: Implement** the Interfaces above.

- [ ] **Step 4: Run** `RichTitleBoxMatchTest,RichTitleMatchTest,RichTitleRenameTest,AssetWSDependencyTransformerRichTitleTest,RichTitleXmlTest`
  and, separately, `RichTitleInputSubmitTest` — expect all pass. (`./cell/*/driver` already covers `<box>`; if the
  transformer test fails, add `./cell/box/driver` to the path list at `AssetWSDependencyTransformer` ~line 468.)

- [ ] **Step 5: Commit** `feat: rich title box rules match on the followed run or their own driver`.

### Task 3: Resolving the matched colours, and the box fill in the layout

**Files:**
- Modify: `core/.../internal/richtitle/RunContent.java`, `RichTitleResolver.java` (`content`), `RichTitleLayout.java`
  (the `resolve(Item …)` that sets the cell background)
- Test: `core/src/test/java/inetsoft/uql/viewsheet/internal/richtitle/RichTitleBoxResolveTest.java` (create, header
  of `RichTitleResolverMatchTest`); add to `RichTitleLayoutTest`

**Interfaces:**
- Consumes: Task 1 `CellBox.getMatch()`, `getId()`.
- Produces: `static RunContent RunContent.boxFill(Color fill)` (only a fill; kind null; `equals`/`hashCode` as
  today). In `RichTitleResolver.content`, per cell: `RunHighlight match = box == null ? null : box.getMatch()`; the
  inherited ink is the match's resolved foreground (`Role.INK`, dark) when set, else the box's foreground, else
  `titleInk`; when the match sets a background and the box has an ID, `content.put(box.getId(),
  RunContent.boxFill(match.getRunBackground().resolve(Role.FILL, dark)))`. `RichTitleLayout` sets the cell
  background from that entry when present, else from `box.getBackground()` as today. Badges need no change: their
  automatic ink already reads the inherited colour.

- [ ] **Step 1: Write the failing tests** in `RichTitleBoxResolveTest` (box with ID `r9`, rules matched by
  `box.setMatchName(...)` directly, resolve as `RichTitleResolverMatchTest.resolve` does):
  - `aMatchedBoxTakesTheRuleFillAndInk`, for `dark` false and true, rule tone `WARNING` on foreground and background,
    a box with neutral background and an inheriting text run → the resolved cell's `getBackgroundColor()` is
    `Tone.WARNING.fill(dark)` and the run's colour is `Tone.WARNING.ink(dark)`.
  - `runsWithTheirOwnColourKeepIt`: a run with `RunColor.tone(Tone.MUTED)` keeps `Tone.MUTED.ink(false)`; a run
    whose own rule matched keeps that rule's colour.
  - `aCustomFillBadgeWithAutomaticTextTakesTheMatchedInk`: badge background `#334455`, no text colour → badge ink is
    the box rule's ink; a badge with `RunColor.tone(Tone.GOOD)` background keeps `Tone.GOOD.ink(false)`.
  - `anUnchangedBackgroundKeepsTheBoxFill`: rule sets only the text colour → background is the box's own.
  - `noMatchResolvesAsWithoutRules`: the same title with rules unmatched and with the group removed resolve to equal
    cells (colours, box rectangle, line positions) and lane height.
  - `aMatchChangesNoGeometry`: matched vs unmatched → same cell bounds, box rectangle, line x/top and lane height.
  - `twoBoxesKeepTheirOwnFills`: two cells, one hugging box matched `BAD`, one fill box matched `GOOD` → each cell's
    background is its own tone fill.
  - `theCacheKeepsMatchedAndUnmatchedApart`: `new ResolvedTitleCache().get(...)` twice with the same title and the
    contents from an unmatched and a matched resolve → the supplier runs twice.
  - `RichTitleLayoutTest.aMatchedHuggingBoxWhoseBadgesAllDroppedPaintsNothing`: the setup of
    `aHuggingBoxWhoseBadgesAllDroppedKeepsItsSpaceButPaintsNothing` with a box ID and a `boxFill` content entry → the
    same assertions (no paint).

- [ ] **Step 2: Run** `./mvnw -o test -pl core -Dtest=RichTitleBoxResolveTest` — expect failures.

- [ ] **Step 3: Implement** the Interfaces above.

- [ ] **Step 4: Run** `RichTitleBoxResolveTest,RichTitleLayoutTest,RichTitleResolverMatchTest,RichTitleResolverToneTest,RichTitlePainterTest,RichTitleFitTest,ChartRichTitleResolveTest`
  — expect all pass.

- [ ] **Step 5: Commit** `feat: a matched rich title box tints its fill and the runs that inherit its ink`.

### Task 4: Speech and localization

**Files:**
- Modify: `core/.../internal/richtitle/RichTitleLocalization.java`, `RichTitleText.java` (`cellTexts`)
- Test: `core/src/test/java/inetsoft/uql/viewsheet/internal/richtitle/RichTitleBoxSpeechTest.java` (create, header of
  `RichTitleSpeechTest`)

**Interfaces:**
- Consumes: Task 1 `CellBox.getId()`, `getMatchName()`, `getHighlightGroup()`.
- Produces: `static String RichTitleLocalization.ruleChild(String ownerId, String ruleName)` (the existing
  `"Rule." + ownerId + "." + ruleName` form and null rule; the run overload delegates);
  `static String RichTitleLocalization.boxRuleWord(CellBox box, String name, RunTranslator tr)` (as `ruleWord`:
  seeded names through the catalog, else the translation of `ruleChild(box.getId(), name)` or the name).
  `rows(rt)` adds, after a cell's run rows, one `Row(ruleChild(boxId, name), catalog "Title rule" + ": " + name,
  name)` per rule of a box with rules and an ID (seeded names skipped, as for badges); `children` and `prune` follow.
- `RichTitleText.cellTexts(..., spoken = true, ...)`: after adding a non-empty cell text, when the cell's box has a
  match, add the box rule word as its own entry, unless a shown badge in that cell has a spoken rule word
  (`isShowStateWord() || getPolarity() != null`, a match, `ruleWord` of it) equal to it ignoring case. Not for
  `spoken = false` (one-line text).

- [ ] **Step 1: Write the failing tests** in `RichTitleBoxSpeechTest` (cell (0,0): box ID `r9`, runs "99.3%" and
  "SLA" (`breakBefore`), box match `Warning`; cell (0,1): "Service uptime"):
  - `aMatchedBoxSaysItsRuleAfterItsCell`: `RichTitleSpeech.sentence(t, null)` is `"99.3% SLA, Warning, Service
    uptime"`.
  - `noMatchSaysNothingMore`: without the match → `"99.3% SLA, Service uptime"`.
  - `aBadgeSayingTheSameWordIsNotRepeated`: a badge in cell (0,0) with `setShowStateWord(true)`, rule `Warning`
    matched → `"Warning"` occurs once in the sentence.
  - `aDifferentBadgeWordIsStillSaid`: the badge matched `Worse` with polarity → both `Worse` and `Warning` occur.
  - `theRuleNameIsTranslated`: translator mapping `"Rule.r9.Warning"` to `"Avertissement"` → the sentence holds
    `"Avertissement"`, not `"Warning"`.
  - `altTextStillWins`: `setAltTextValue("Uptime card")` → `"Uptime card"`.
  - `aCellWithNothingToSayAddsNoWord`: box matched on a cell whose only run is hidden → no `Warning`.
  - `theOneLineTextLeavesTheRuleOut`: `RichTitleText.flatten(t, null)` and `RichTitleText.plainValue(t, null)` hold
    no `Warning`.
  - `everyBoxRuleGetsALocalizationRow`: `RichTitleLocalization.rows(t)` holds `Row("Rule.r9.Warning", "Title rule:
    Warning", "Warning")`; a box without rules adds none; `children(t)` contains `"Rule.r9.Warning"`.

- [ ] **Step 2: Run** `./mvnw -o test -pl core -Dtest=RichTitleBoxSpeechTest` — expect failures.

- [ ] **Step 3: Implement** the Interfaces above.

- [ ] **Step 4: Run** `RichTitleBoxSpeechTest,RichTitleSpeechTest,RichTitleLocalizationTest,RichTitleTextTest,ChartRichTitleTranslationTest,VSAssemblyInfoHandlerRichTitleLocalizationTest`
  — expect all pass.

- [ ] **Step 5: Commit** `feat: screen readers hear a rich title box's matched rule, translatable`.

### Task 5: Java drafts and dialog previews

**Files:**
- Modify: `core/src/main/java/inetsoft/web/composer/vs/richtitle/RichTitleDraft.java` (`Box`),
  `RichTitleDrafts.java` (`fromCell`, `toCell`), `RichTitlePreviewModel.java`, `RichTitleDialogService.java`
- Create: `core/src/main/java/inetsoft/web/composer/vs/richtitle/RichTitleBoxPreview.java`
- Test: `core/src/test/java/inetsoft/web/composer/vs/richtitle/RichTitleBoxDraftTest.java` (create, header of
  `RichTitleDraftsTest`)

**Interfaces:**
- Consumes: Tasks 1-2.
- Produces: `RichTitleDraft.Box` gains `String id`, `String follow`, `String driver`, `List<Rule> highlights` with
  getters and setters (JSON names `id`, `follow`, `driver`, `highlights`). `RichTitleDrafts` maps them both ways
  with the existing `fromRules` / `toRules` and `TitleRun`-style empty-driver handling; `toRichTitle` already calls
  `repairRunIds`, which gives a new ruled box its ID.
- `RichTitleBoxPreview` (Serializable bean): `int row`, `int col`, `String match`, `String driverType`,
  `String driverText`. `RichTitlePreviewModel` gains `List<RichTitleBoxPreview> boxes` (JSON `boxes`).
  `RichTitleDialogService` fills it beside `runPreviews` with a package-private `static List<RichTitleBoxPreview>
  boxPreviews(RichTitle rich)`: one per cell whose box has rules, `RichTitleMatch.driverType/driverText` of
  `box.getDriverValue(cell)`.

- [ ] **Step 1: Write the failing tests** in `RichTitleBoxDraftTest`:
  - `aBoxRuleRoundTripsThroughTheDraft`: a title with a ruled box (id `r5`, follow `r2`, rule `Warning`) →
    `toRichTitle(fromRichTitle(t))` equals `t`.
  - `anOwnDriverRoundTripsThroughTheDraft`: driver `"=Text1.value"`.
  - `aNewRuledBoxGetsAnId`: a draft box with one rule with a condition and no `id` → the converted box has an `rN`
    ID different from every run ID.
  - `aBoxKeepsItsIdThroughTheDraft`: `fromRichTitle` of a title with box `r5` → `draft.getCells().get(0).getBox()
    .getId()` is `"r5"`.
  - `aRuleWithoutAConditionSavesAsTodaysBox`: a draft box whose only rule has no condition → the XML of the
    converted title holds the self-closing `<box …/>`.
  - `boxPreviewsCarryTheMatchAndDriver`: a ruled box following a run with rvalue 99.3, match `Warning` →
    `boxPreviews(t)` is one preview with row 0, col 0, match `"Warning"`, driverType `"double"`, driverText `"99.3"`.

- [ ] **Step 2: Run** `./mvnw -o test -pl core -Dtest=RichTitleBoxDraftTest` — expect failures.

- [ ] **Step 3: Implement** the Interfaces above.

- [ ] **Step 4: Run** `RichTitleBoxDraftTest,RichTitleDraftsTest,RichTitleDialogServiceTest,RichTitleEvaluationTest,ChartRichTitleApplyTest`
  — expect all pass.

- [ ] **Step 5: Commit** `feat: rich title drafts and previews carry box rules`.

### Task 6: TypeScript draft and box operations

**Files:**
- Modify: `web/projects/portal/src/app/vsobjects/dialog/rich-title/rich-title-draft.ts`,
  `rich-title-rule-ops.ts`
- Create: `web/projects/portal/src/app/vsobjects/dialog/rich-title/rich-title-box-ops.ts`,
  `rich-title-box-ops.spec.ts`

**Interfaces:**
- Consumes: Task 5's JSON names.
- Produces in `rich-title-draft.ts`: `RichTitleBoxDraft` gains `id?: string | null`, `follow?: string | null`,
  `driver?: string | null`, `highlights?: RichTitleRuleDraft[] | null`; `export interface RichTitleBoxPreview { row:
  number; col: number; match: string | null; driverType: string; driverText: string | null; }`;
  `RichTitlePreviewModel.boxes?: RichTitleBoxPreview[]`.
- In `rich-title-rule-ops.ts`: `export interface RichTitleRuleOwner { highlights?: RichTitleRuleDraft[] | null; }`;
  `addRule`, `renameRule`, `moveRule`, `deleteRule` take `RichTitleRuleOwner` (runs still fit).
- In `rich-title-box-ops.ts`:
  - `isFollowable(run: RichTitleRunDraft): boolean`: the Java rule (`isLiteralValue` from `rich-title-checks.ts`,
    `isInfoSymbol`, a non-blank `driver`).
  - `followableRuns(cell: RichTitleCellDraft): RichTitleRunDraft[]`, in cell order.
  - `followedRun(cell): RichTitleRunDraft | null`.
  - `followNote(cell): "deleted" | "unfollowable" | null`: `follow` set and no run with that ID → `"deleted"`; a run
    with that ID that is not followable → `"unfollowable"`.
  - `startBoxRules(box: RichTitleBoxDraft, cell): void`: when `follow` and `driver` are both empty, `follow` = the
    first followable run's ID (none → stays null).
  - `followRun(box, cell, id?: string): void` (driver null, follow = `id` or the first followable);
    `useOwnDriver(box): void` (follow null, driver `""`).
  - `boxDriverExpression(box, cell): string | null`: the own driver if non-blank; else the followed run's driver if
    non-blank; else its value.
  - `boxColourAloneHint(cell): boolean`: a box rule sets a foreground or background, and no badge in the cell has
    `showStateWord` and `driver === boxDriverExpression(box, cell)`.
  - `insertBoxStateBadge(draft, cell): RichTitleRunDraft | null`: null at `RICH_TITLE_CAPS.runsPerCell`; else
    appends `{ type: "badge", id: newRunId(draft), value: "", driver: boxDriverExpression(...), showStateWord: true,
    highlights: copies }` with each copy's background = its foreground when that is a `tone:` colour, else null (as
    `insertStateBadge`), other fields as `newRun` sets them.

- [ ] **Step 1: Write the failing tests** in `rich-title-box-ops.spec.ts`: one `describe` per function, with the
  "Open tickets" cell (`r1` literal caption, `r2` `"=count"`, `r3` literal muted text) and the SLA pill cell; key
  cases: `followableRuns` of the tickets cell is `[r2]`; `startBoxRules` sets follow `r2`; `followNote` is
  `"deleted"` after `deleteRun` of `r2` and `"unfollowable"` after `r2.value = "412"`; `boxDriverExpression` is
  `"=count"`, then the own driver after `useOwnDriver` + `driver = "=x"`; `boxColourAloneHint` true with a toned
  rule, false after `insertBoxStateBadge`; the inserted badge has `driver "=count"`, `showStateWord true`, a
  `tone:bad` rule copied with background `tone:bad`; at the run cap it returns null and adds nothing.

- [ ] **Step 2: Run** `npx ng test portal --include="**/rich-title-box-ops.spec.ts" --watch=false` (from `web/`) —
  expect failures.

- [ ] **Step 3: Implement** the Interfaces above.

- [ ] **Step 4: Run** the spec, then `--include="**/rich-title-rule-ops.spec.ts"` and
  `--include="**/rich-title-highlight-pane.component.spec.ts"` — expect all pass.

- [ ] **Step 5: Commit** `feat: rich title dialog operations for box rules`.

### Task 7: The box Highlight section in the Cell pane

**Files:**
- Create: `web/projects/portal/src/app/vsobjects/dialog/rich-title/rich-title-box-highlight-pane.component.ts`,
  `.html`, `.spec.ts`
- Modify: `rich-title-cell-pane.component.ts` / `.html`, `rich-title-dialog.component.ts` / `.html`
- Modify: `core/src/main/resources/inetsoft/util/srinter.properties`,
  `community-examples/localize/srinter_fr_FR.properties`, `srinter_ja_JP.properties`, `srinter_zh_CN.properties`

**Interfaces:**
- Consumes: Task 6 ops and types; `rich-title-badge-color-field`, `AddHighlightDialog`, the condition dialog
  template and `driverField` as `rich-title-highlight-pane` uses them; `dynamic-combo-box` as the run pane's Driver.
- Produces: standalone `RichTitleBoxHighlightPane`, selector `rich-title-box-highlight`, inputs `draft`, `cell`,
  `tones`, `dark`, `preview: RichTitleBoxPreview | null`, `vsId`, `objectId`, `variableValues`,
  `scriptTreeModel`; output `changed`. `RichTitleCellPane` gains the same pass-through inputs plus `boxPreview` and
  hosts it under Box after "Fill the cell". The dialog passes `boxPreviewOf(cell)` (the `preview.boxes` entry with
  the cell's row and col).
- Behaviour and copy (fixed by the spec §4.8): band "Highlight" + note "this box"; Driver: a select labelled
  "Follows" whose options are the followable runs' one-line texts (`runLabel`), plus the link "Use a different
  number"; in own-driver mode the run pane's Driver field (label `richTitle.driver`) and the link "Follow a run";
  the notes "The run this box followed was deleted. Pick a run or use a different number." and "The run this box
  followed can no longer be followed. Pick a run or use a different number." from `followNote`; "+ Add" (calls
  `startBoxRules` before the first rule), "Edit conditions…", the rule list with the "now" mark, Rename, Up, Down,
  Delete; cap title "A box can have at most 8 rules."; the selected rule's "Colour" as
  `rich-title-badge-color-field` with `noneLabel` "Unchanged"; "Driver now: X" / "Driver is empty" from the preview;
  the hint "Only colour shows the state." with "+ State badge" when `boxColourAloneHint`. No font control, no
  polarity, no state-word checkbox. Turning Box off removes the box as today.

- [ ] **Step 1: Write the failing tests** in `rich-title-box-highlight-pane.component.spec.ts` (TestBed, as
  `rich-title-highlight-pane.component.spec.ts`): the section is absent without a box and present with one; the
  Follows select lists only `r2` for the tickets cell; "Use a different number" shows the Driver field and clears
  `follow`; "Follow a run" restores `follow`; Add then a name runs `startBoxRules` and selects the rule; Up, Down,
  Delete and Rename change `box.highlights`; choosing the Warning chip sets both colours to `tone:warning`; the "now"
  mark sits on the preview's match; "Driver now: 99.3" from the preview; the deleted-run note shows after
  `deleteRun`; "+ State badge" adds the badge and the hint disappears; the cap disables Add at 8 rules; every
  change emits `changed`.

- [ ] **Step 2: Run** `npx ng test portal --include="**/rich-title-box-highlight-pane.component.spec.ts"
  --watch=false` — expect failures.

- [ ] **Step 3: Implement** the component, wire the Cell pane and the dialog, and add the new strings to the four
  catalogs: `this box`, `Follow a run`, `A box can have at most 8 rules.`, the two followed-run notes. fr: `cette
  boîte`, `Suivre un segment`, `Une boîte peut avoir au plus 8 règles.`, `Le segment que suivait cette boîte a été
  supprimé. Choisissez un segment ou utilisez un autre nombre.`, `Le segment que suivait cette boîte ne peut plus
  être suivi. Choisissez un segment ou utilisez un autre nombre.`; ja: `このボックス`, `要素に追従`,
  `ボックスのルールは最大 8 個です。`, `このボックスが追従していた要素は削除されました。要素を選ぶか、別の数値を使用してください。`,
  `このボックスが追従していた要素は追従できなくなりました。要素を選ぶか、別の数値を使用してください。`; zh: `此方框`, `跟随片段`,
  `一个方框最多可有 8 条规则。`, `此方框跟随的片段已被删除。请选择一个片段或使用其他数值。`,
  `此方框跟随的片段已无法跟随。请选择一个片段或使用其他数值。` (escape non-ASCII as `\uXXXX`, as the files do).

- [ ] **Step 4: Run** the new spec, then `--include="**/rich-title-cell-pane.component.spec.ts"`,
  `--include="**/rich-title-dialog.component.spec.ts"`, `--include="**/rich-title-groups.source.spec.ts"`, and
  `npx ng run portal:test-tl --include="**/rich-title-*.tl.spec.ts"` and `npx eslint
  projects/portal/src/app/vsobjects/dialog/rich-title` — expect all pass, 0 lint errors.

- [ ] **Step 5: Commit** `feat: Highlight section for a rich title cell box`.

### Task 8: Whole-branch verification

**Files:** none new.

- [ ] **Step 1: Run the core sets** from the worktree root: `./mvnw -o test -pl core
  -Dtest='RichTitle*Test,ChartRichTitle*Test,RunHighlightTest,TitleInfoTest,VisibleDesignValueRoundTripTest,TitleLaneHeightRowTest,VSChartModelTitleLaneTest,ChartAutoTitleTest,ExporterDarkOptOutTest,CardTintExportTest,TitleInfoRichTitleTest,RichTitleExportTest,VsToReportConverterRichTitleTest,AssetWSDependencyTransformerRichTitleTest,VSChartModelRichTitleTest,SetChartAreasCommandJsonTest'`
  — expect 0 failures beyond the known `LegendAlignmentTest` family (not in this set).
- [ ] **Step 2: Run the web sets** from `web/`: `CI=true npx ng test portal --include="**/rich-title/**/*.spec.ts"
  --watch=false` and the rich-title TL specs — expect all pass (the Windows-only
  `file-format-pane.component.source.spec.ts` CRLF failure is outside this set).
- [ ] **Step 3: Live hand check** on a private server (handoff §8 of
  `E:/Temp/rich-title-phase2-2026-12-17/handoff.md`; never :8080 or the shared mapdb), the scenarios of spec §7:
  the SLA pill (Warning < 99.5, Critical < 99.0) and the "Open tickets" fill cell (Critical > 300); a Refresh-off
  input threshold; a box following each run kind and one with its own expression; light and dark, three densities;
  viewer, composer, dialog preview; every export format and print; a plain-title chart and a rich title without box
  rules beside them, unchanged; the screen reader sentence in the accessibility tree. Report in
  `E:/Temp/rich-title-p2-cellbox-2026-12-21/handcheck/report.md`.
