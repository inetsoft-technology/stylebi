# Chart Rich Title, Slice 4 (Highlights and Drivers) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Every run of a rich title can carry highlight rules tested against its driver. A badge's polarity writes its Better / Worse rules, and the matching rule's name can show as a state word. A run can hide when its data is missing, and empty lines, cells and rows stop taking space. The dialog edits all of it.

**Architecture:** The model comes first. A run holds a `RunHighlightGroup` of `RunHighlight` rules (a `TextHighlight` whose colours can be tones), plus `hideWhenEmpty`; a badge also holds polarity, the state word flag and a leading driver. One match step (`RichTitleMatch`) tests each run's rules on a working copy and keeps the first match's name on the run as runtime state. Every path that works out the title's values then runs the match step. Layout, the resolver, the one-line text and every output read the kept match. Layout collapses what has nothing to show. Last come the draft (rules in the condition dialog's model form) and the dialog: run pane fields, a new Highlight region, the colour-alone hint, and pure TS ops for polarity, rules and the hint's inserts.

**Tech Stack:** Java 21 (core), JUnit 5 with Spring test context, Jackson, Java2D; Angular 21 standalone components, Vitest.

**Spec:** `docs/superpowers/specs/lookfeel/2026-12-11-chart-rich-title-s4-highlights-drivers-design.md` (the slice 4 design; Q1-Q7 and C1-C12 below refer to it). It builds on the Phase 1, slice 2 and slice 3 designs in the same folder. Implementers read the slice 4 design in full and the sections it names.

## Global Constraints

- **Workspace:** only `E:/StyleBI/git-worktree/feature-83691` (community repo, branch `feature-83691`, slice 4 base `54845d78f9`). No push, no PR, no Redmine or GitHub posts.
- **Commits:** implementers never run `git add`, `git commit` or `git stash`. The controller commits each task after its review.
  - Messages start with `Feature #83691, ` and end with `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`.
  - Use separate `git -C <path>` commands, never `&&`.
- **Gate:** the chart's own mark. On the server `VizContext.of(info).modern`; in the browser `model.vizModern`.
- **Anti-goals (design §2):**
  - A chart without a rich title changes in no byte: XML, model JSON, exports, its plain title and its own chart highlights.
  - A plain Text (or any other) highlight behaves exactly as at `54845d78f9`. That includes its unset-variable results and the stored condition types it changes (C12).
  - Evaluating a rule never changes the stored rules.
  - The slice 1-3 "text-only rich title stays byte-identical" anti-goal is dropped. Layout and XML of rich titles may change where the design says so.
- **XML names.**
  - On any run: `hideWhenEmpty="true"` after `breakBefore`, only when true. The run's rules go in a `<HighlightGroup>` child, written last and only when a rule has a condition.
  - On a badge: `polarity="higherBetter|higherWorse"` and `stateWord="true"`, after `bg`, only when set. A `<leadingDriver><![CDATA[…]]></leadingDriver>` child follows `<driver>`, only when set.
  - On a rule (`<HighlightAttr type="TEXT" …>`): `fgTone="<tone>"` / `bgTone="<tone>"`, only for a tone. A fixed colour stays in TextHighlight's `foreground` / `background` attributes (RGB int).
  - A rule's condition field is `new ColumnRef(new AttributeRef(null, "Driver"))` with the rule's data type.
- **Drafts.** Polarity uses the enum names `HIGHER_BETTER` and `HIGHER_WORSE`. Rule colours are `RunColor.toAttribute()` strings (`#rrggbb`, `tone:<name>`). Rule conditions use the condition dialog's model form (`jsonType` `"condition"` / `"junction"`).
- **Style.** No comments in `.html` templates. Code comments are short clauses. No ticket, design-doc or mockup references in code comments. Non-ASCII characters (`…`, `·`, `−`) stay outside `_#(js:…)` macros.
- **Java tests.** Every new Java test class has `@Tag("core")`. A class that reaches `Common`, `SreeEnv`, `VizContext`, `VSCompositeFormat`, `Catalog`, `Condition` evaluation or `VSObjectChromeDefaults` uses the Spring header of `RichTitleTextTest`, or `RichTitleResolverToneTest`'s if it needs `LibManagerTestConfiguration`. Run each new class on its own.
- **Layout tests** use `FakeTextMeasurer`: `F10` is 5 px per char, height 14, ascent 10, cap height 7; `F20` is 10 px per char, height 24, ascent 20.
- **Commands,** from the worktree root:
  - Core: `./mvnw -o test -pl core -Dtest=<Class>`.
  - xml-formats needs this branch's core in the private repo: `./mvnw -o install -pl core -DskipTests -Dmaven.repo.local=E:/StyleBI/git-worktree/_scratch/83691/m2 -Dmaven.repo.local.tail=E:/StyleBI`, then `./mvnw -o test -pl utils/inetsoft-xml-formats -Dtest=<Class>` with the same two flags.
  - Web, from `web/`: `npx ng test portal --include="**/<file>.spec.ts" --watch=false`.
  - Never `npx vitest` directly. Never run the full TL suite. Never install into `E:/StyleBI`. Never run two Maven builds in the worktree at once.
- **UI strings** use `_#(js:<English text>)`. Specs compare against the macro text as written.
- **Caps.** The dialog caps (D15) stay: 6 rows, 4 columns, 12 runs per cell. New: at most 8 rules per run in the dialog (C10). Loading is not capped.

## Review Focus

1. **A browser left open from slice 3 sends a draft without the new keys** (`highlights`, `hideWhenEmpty`, `polarity`, `showStateWord`, `leadingDriver`). It converts exactly as before (Task 7 test `aSlice3DraftConvertsAsBefore`).
2. **Undo, copy and paste of a chart with rules** clone its runs. The clone's rules are its own, and the kept match survives the clone (Task 2 test `aCloneKeepsItsOwnRulesAndMatch`).
3. **A rule the condition dialog allows but a single driver can't evaluate** (Top N, a field value, a malformed list). It matches nothing, throws nothing, and the rules after it are still tested (Task 3 test `aRuleThatCannotEvaluateIsSkipped`).
4. **A driver expression that fails in the viewer** (`=missingThing.x`) on a run with rules and "Hide when empty". The run hides, nothing matches, and the refresh finishes (Task 8 test `aFailingDriverHidesItsRunAndMatchesNothing`).
5. **Hand-edited XML with an unknown polarity or rule tone** (`polarity="sideways"`, `fgTone="pink"`). It loads without error as no polarity and no colour (Task 1 test `anUnknownRuleToneLoadsAsNone`, Task 2 test `anUnknownPolarityLoadsAsNone`).

---

## Order

Task 1 (rule storage, C12 pin) → 2 (run settings, XML, variables) → 3 (match step) → 4 (layout collapse) → 5 (resolver) → 6 (one-line text) → 7 (draft) → 8 (evaluation hooks, preview) → 9 (browser rule ops) → 10 (Highlight region) → 11 (run pane and dialog wiring) → 12 (verification and hand check).

### Task 1: Rule storage and the plain-highlight pin

**Files:**
- Create in `core/src/main/java/inetsoft/uql/viewsheet/internal/richtitle/`: `RunHighlight.java`, `RunHighlightGroup.java`
- Modify: `core/src/main/java/inetsoft/report/filter/HighlightGroup.java` (two protected hooks, nothing else)
- Test: create `core/src/test/java/inetsoft/report/filter/TextHighlightUnsetVariableTest.java` (Spring header of `RichTitleTextTest`); create `core/src/test/java/inetsoft/uql/viewsheet/internal/richtitle/RunHighlightTest.java` (same header); create `core/src/test/java/inetsoft/uql/viewsheet/internal/richtitle/RichTitleRuleFixtures.java`

**Interfaces:**
- `HighlightGroup` gains two hooks:
  - `protected Highlight createHighlight(String type)`: today's choice (`ColumnHighlight` for `Highlight.TABLE`, else `TextHighlight`), now called by `parseHighlightsXML`.
  - `protected HighlightGroup newGroup()`: returns `new HighlightGroup()`. `clone()` calls it in place of `new HighlightGroup()`.
- `RunHighlight extends TextHighlight`:
  - `RunColor getRunForeground()`, `setRunForeground(RunColor)`, `RunColor getRunBackground()`, `setRunBackground(RunColor)`.
  - A fixed colour is also set through `setForeground(Color)` / `setBackground(Color)`, so the inherited attributes carry it. A tone sets those to null.
  - `writeXML` writes TextHighlight's form plus `fgTone` / `bgTone` for tones. It still skips a rule without conditions. `parseXML` reads them; an unknown tone name gives no colour.
  - `clone()` returns a `RunHighlight` with its tones. `equals` / `hashCode` include the tones.
- `RunHighlightGroup extends HighlightGroup`:
  - It overrides `createHighlight` (always `RunHighlight`) and `newGroup` (`new RunHighlightGroup()`).
  - `static final String DRIVER = "Driver"`.
  - `static ColumnRef driverRef(String type)`: `new ColumnRef(new AttributeRef(null, DRIVER))` with `setDataType(type)`.
  - `List<RunHighlight> getRules()`: the default level, in order.
  - `boolean hasRules()`: at least one rule has a condition.
- `RichTitleRuleFixtures` (test): `static RunHighlight rule(String name, String type, int op, Object... values)`, one `AssetCondition` on `driverRef(type)`. Values that are `UserVariable`, `ExpressionValue` or plain objects go in as given.

- [ ] **Step 1: Pin today's plain-highlight behaviour on the unchanged base** (C12). Write `TextHighlightUnsetVariableTest` before any other change.
  - `todaysUnsetVariableResultsAreKept`. For each operator of `EQUAL_TO, LESS_THAN, GREATER_THAN, BETWEEN, ONE_OF, STARTING_WITH, CONTAINS, LIKE`:
    - set up a `TextHighlight` "h" in a `HighlightGroup`, with one `AssetCondition` on `new ColumnRef(new AttributeRef(null, "value"))` typed `XSchema.INTEGER`. Its values are `UserVariable`s named `missing` (two for `BETWEEN`);
    - call `group.replaceVariables(new VariableTable())`;
    - record `group.findGroup(5) != null`.
  - Run it once and copy each operator's actual result into the test's expected map. It must pass on the base as written.
  - `aStoredConditionTypeStillFollowsTheValue`:
    - a `TextVSAssemblyInfo` holds the value `Integer 5` and a highlight whose condition is typed `XSchema.STRING`;
    - call `updateHighlight(new VariableTable(), null)`;
    - assert the stored condition's type is the value the base produces (record it the same way).
  - `./mvnw -o test -pl core -Dtest=TextHighlightUnsetVariableTest`. Expected: PASS on the base. From here on it must keep passing unchanged.
- [ ] **Step 2: Pin the plain group's XML on the base.** In `RunHighlightTest`, write `aPlainGroupWritesTheSameXml`:
  - a `HighlightGroup` holds a `TextHighlight` "h" with foreground `Color.RED`, font `Roboto-BOLD-12` and the condition `value > 3`;
  - its `writeXML` output equals a literal copied from the base run;
  - parsing that literal back gives a `HighlightGroup` whose "h" has class exactly `TextHighlight`, and whose clone has class exactly `HighlightGroup`.

  Run it. Expected: PASS on the base.
- [ ] **Step 3: Write the failing tests** in `RunHighlightTest`:
  - `toneAndFixedColoursRoundTrip`:
    - rule "Better" has foreground `tone:good`, background `#19766d`, font `Roboto-BOLD-12` and condition `Driver > 0` (double);
    - write the group, then parse it into a new `RunHighlightGroup`; the rule is equal to the original;
    - the XML contains `fgTone="good"` and `background="`, and has no `bgTone`.
  - `anUnknownRuleToneLoadsAsNone` (Review Focus 5): XML with `fgTone="pink"` parses to `getRunForeground()` null, without error.
  - `aCloneKeepsTypeAndTones`:
    - a clone's "Better" is a `RunHighlight` with `tone:good`, and the cloned group is a `RunHighlightGroup`;
    - setting the clone's foreground to `tone:bad` leaves the original `tone:good`.
  - `aRuleWithoutAConditionIsNotWritten`: a group of one condition-less rule writes no `HighlightAttr`, and `hasRules()` is false.
  - `driverRefIsTypedAndNamedDriver`: `driverRef("date")` has name `"Driver"` and data type `"date"`.
- [ ] **Step 4: Run, expect FAIL.** `./mvnw -o test -pl core -Dtest="RunHighlightTest,TextHighlightUnsetVariableTest"`.
- [ ] **Step 5: Implement** per Interfaces.
- [ ] **Step 6: Run, expect PASS.** The same two classes, plus `RichTitleXmlTest` unchanged.
- [ ] **Step 7: Commit** (controller): `Feature #83691, rich title run rules with tone colours; pin plain highlight behaviour`.

### Task 2: Run settings, XML and variables

**Files:**
- Create: `core/src/main/java/inetsoft/uql/viewsheet/internal/richtitle/Polarity.java`
- Modify in the same package: `TitleRun.java`, `TextRun.java`, `BadgeRun.java`, `RichTitle.java`
- Modify: `core/src/main/java/inetsoft/uql/viewsheet/ChartVSAssembly.java` (`getAllVariables`)
- Test: `RichTitleXmlTest`, `RichTitleRuleFixtures` (add `pair`), `core/src/test/java/inetsoft/uql/viewsheet/internal/ChartRichTitleInfoTest.java`

**Interfaces:**
- `enum Polarity { HIGHER_BETTER, HIGHER_WORSE }`:
  - `String getName()`: `"higherBetter"` or `"higherWorse"`;
  - `static Polarity of(String name)`: case-insensitive; null for an unknown name.
- `TitleRun`:
  - `RunHighlightGroup getHighlightGroup()`, `setHighlightGroup(RunHighlightGroup)`: null = none.
  - `boolean isHideWhenEmpty()`, `setHideWhenEmpty(boolean)`.
  - `Object getDriverValue()`: the driver's `getRuntimeValue(true)` when a driver is set. `TextRun` overrides it to return its value's `getRuntimeValue(true)` when there is no driver. A symbol without a driver gives null.
  - `static boolean isEmptyValue(Object v)`: true for null, and for a `Number` whose `doubleValue()` is NaN or infinite.
  - `boolean isHidden()`: `hideWhenEmpty && isEmptyValue(getDriverValue())`.
  - Runtime match:
    - `String getMatchName()`, `setMatchName(String)`;
    - `RunHighlight getMatch()`: the group's rule of that name, or null;
    - `resetRuntimeValues()` clears the match name;
    - `clone()` copies the match name and clones the group deeply;
    - neither is written to XML. `equals` / `hashCode` include `hideWhenEmpty` and the group, and ignore the match.
- `BadgeRun`:
  - `Polarity getPolarity()`, `setPolarity(Polarity)`: null = none. `boolean isShowStateWord()`, `setShowStateWord(boolean)`.
  - `DynamicValue2 getLeadingDriver()`, `setLeadingDriver(String)`: null or empty clears it, as `setDriver` does.
  - `leadingDirection()`: `leading.resolve(v)`, where `v` is the leading driver's runtime value when one is set, else as today (Q7).
  - `String stateWord()`: the match's name when `showStateWord` is on and `getMatch()` is not null; otherwise null.
  - `getDynamicValues()`: value, driver, then the leading driver when set. `resetRuntimeValues`, `clone`, `equals` and `hashCode` cover the new fields.
- `RichTitle`:
  - `boolean hasRules()`: true if any run's group `hasRules()`.
  - `UserVariable[] getAllVariables()`: every run's `getHighlightGroup().getAllVariables()`, merged in run order with `Viewsheet.mergeVariables`.
- `ChartVSAssembly.getAllVariables()` also merges `getChartInfo().getRichTitle().getAllVariables()` when the rich title is set. Nothing else changes there.
- XML per Global Constraints. An unknown `polarity` parses as none.
- `RichTitleRuleFixtures.pair(Polarity p)`: the seeded pair of Q2. The first rule is always `Driver > 0` and the second `Driver < 0`, both `XSchema.DOUBLE`, value `0`.
  - `HIGHER_BETTER`: "Better" (`tone:good` as both foreground and background), then "Worse" (`tone:bad` as both).
  - `HIGHER_WORSE`: "Worse" (bad), then "Better" (good).

- [ ] **Step 1: Write the failing tests.**
  - `RichTitleXmlTest`:
    - `everyNewSettingRoundTrips`: build a badge with:
      - `hideWhenEmpty`, polarity `HIGHER_WORSE` and `showStateWord`;
      - leading `AUTO` with leading driver `=vsLastQuarter`, and driver `=vsPlan`;
      - `RichTitleRuleFixtures.pair(HIGHER_WORSE)` as its group.
      
      It round-trips equal. The run XML contains `hideWhenEmpty="true"`, `polarity="higherWorse"`, `stateWord="true"`, `<leadingDriver>` after `<driver>`, and `<HighlightGroup>` last.
    - `defaultsWriteNothingNew`: a slice 3 badge and text run with none of the new settings write the same XML as before (compare to `gallery-s3.xml` pattern A's runs after a round trip).
    - `anUnknownPolarityLoadsAsNone` (Review Focus 5).
  - `RichTitleXmlTest.aCloneKeepsItsOwnRulesAndMatch` (Review Focus 2):
    - a run with a group and `setMatchName("Better")` is cloned;
    - the clone's `getMatch().getName()` is `"Better"`;
    - removing "Better" from the clone's group leaves the original's `getMatch()` not null.
  - `RichTitleXmlTest.resetClearsTheMatch`: after `resetRuntimeValues()`, `getMatch()` is null.
  - `RichTitleXmlTest.hiddenFollowsTheDriverOrTheValue`:
    - `isHidden()` is true for a hide-when-empty text run whose value runtime is null, and for a NaN or ±Infinity driver;
    - it is false for a driver of `0`, and false whenever the flag is off;
    - a hide-when-empty symbol without a driver is hidden.
  - `RichTitleXmlTest.theLeadingSymbolFollowsItsOwnDriver` (Q7): a badge with leading `AUTO`, driver runtime `5` and leading driver runtime `-1` gives `leadingDirection()` `DOWN`. With the leading driver cleared, it gives `UP`.
  - `RichTitleXmlTest.theStateWordIsTheMatchName`: with `showStateWord` on and match "Worse" it gives `"Worse"`. It gives null with the flag off or with no match.
  - `ChartRichTitleInfoTest.aRunRulesVariableJoinsTheChartsVariables`:
    - a chart whose text run has a rule `Driver > $(limit)` (a `UserVariable` named `limit`) lists `limit` in `getAllVariables()`;
    - a chart without a rich title lists the same variables as before (compare with the base's list for the same chart).
- [ ] **Step 2: Run, expect FAIL.** `./mvnw -o test -pl core -Dtest="RichTitleXmlTest,ChartRichTitleInfoTest"`.
- [ ] **Step 3: Implement** per Interfaces.
- [ ] **Step 4: Run, expect PASS.** The same, plus `TitleInfoRichTitleTest`, `RunHighlightTest`, `TextHighlightUnsetVariableTest` and `RichTitleTextTest`.
- [ ] **Step 5: Commit** (controller): `Feature #83691, rules, hide when empty, polarity, state word and leading driver on rich title runs`.

### Task 3: The match step

**Files:**
- Create: `core/src/main/java/inetsoft/uql/viewsheet/internal/richtitle/RichTitleMatch.java`
- Test: create `core/src/test/java/inetsoft/uql/viewsheet/internal/richtitle/RichTitleMatchTest.java` (Spring header of `RichTitleTextTest`)

**Interfaces:**
- `public static void match(RichTitle rt, VariableTable vars, Object querySandbox)`:
  - for every run, sets `setMatchName` to the name of `firstMatch(run.getHighlightGroup(), run.getDriverValue(), vars, querySandbox)`, or null;
  - a run without a group gets null.
- `public static RunHighlight firstMatch(RunHighlightGroup group, Object driver, VariableTable vars, Object querySandbox)`. It tests rules top to bottom and returns the first that holds. It never changes the group. Per rule:
  - **Empty driver.** `TitleRun.isEmptyValue(driver)` means no rule matches.
  - **Working copy.** Take a working copy: `rule.getConditionGroup().clone()`. A rule without conditions is skipped.
  - **Variables.** `copy.replaceVariables(vars)` (`ConditionList`'s own, not `TextHighlight`'s). If any condition is then `isIgnored()` (an unset variable), the rule does not match.
  - **The rule's type** is the type of its first condition item.
  - **Reading the driver as that type:**
    - numeric (`XSchema.isNumericType`): a `Number` as a `Double`; a `String` read by `Double.parseDouble(trim())`;
    - date (`XSchema.isDateType`): a `java.util.Date` as is; a `String` parsed as that date type;
    - any other type: `Tool.toString(driver)`.
    
    Anything that can't be read this way (a failed parse, NaN, ±Infinity, another kind) means the rule does not match.
  - **Evaluating.** Evaluate as `HighlightGroup.isMatched` does: `new ConditionGroup(0, copy, querySandbox)`, then `evaluate(value)`. A threshold expression that throws or gives null means the rule does not match (C11).
    - One way to see that: a private `ConditionGroup` subclass whose `execExpressionValues(AssetCondition, AssetQuerySandbox, DataRef, String)` override records the failure.
    - Its flag must have no field initializer, because the super constructor runs the override.
  - **Errors.** Any exception from a rule means that rule does not match, and the next rule is still tested.
- `public static String driverType(Object driver)`:
  - `XSchema.DOUBLE` for a `Number`, for a `String` that parses as a double, and for "nothing" (null, blank, NaN, ±Infinity);
  - `Tool.getDataType(driver.getClass())` for a `java.util.Date`;
  - `XSchema.STRING` otherwise.
- `public static String driverText(Object driver)`: null for nothing (as above); otherwise `Tool.toString(driver)`.

- [ ] **Step 1: Write the failing tests** (`querySandbox` null unless stated).
  - `theSeededPairFollowsTheTable`: with `pair(HIGHER_BETTER)`, the match name for each driver is:

    | `5` | `-5` | `0` | null | `Double.NaN` | `Double.POSITIVE_INFINITY` | `Double.NEGATIVE_INFINITY` | `"12.4"` | `"-3"` | `"12.4%"` | `"0.0%"` | `"N/A"` |
    |---|---|---|---|---|---|---|---|---|---|---|---|
    | Better | Worse | null | null | null | null | null | Better | Worse | null | null | null |

  - `higherIsWorseSwapsTheNames`: with `pair(HIGHER_WORSE)`, `5` gives "Worse" and `-5` gives "Better".
  - `aDateRuleReadsADateOrADateString`: a rule `Driver > 2026-11-01` (type `date`):
    - matches a `java.sql.Date` of 2026-12-01 and the string `"2026-12-01"`;
    - does not match `"soon"`.
  - `aTextRuleComparesText`: a rule `Driver = "5"` (type `string`) matches `"5"` and `Integer 5`, and does not match `"6"`.
  - `theFirstMatchWins`: rules "a" (`> 0`) and "b" (`> 1`) with `5` give "a".
  - `anUnsetVariableIsNoMatch`: a rule `Driver > $(limit)`:
    - with an empty `VariableTable`, `5` matches nothing;
    - with `limit = 3`, it matches;
    - with `limit = 9`, it doesn't.
  - `anUnsetVariableDoesNotStopTheNextRule`: rules "a" (`> $(limit)`) and "b" (`> 0`) with no `limit` and `5` give "b".
  - `theStoredRulesAreUntouched`: after matching with `limit = 3`, the stored rule's condition still holds a `UserVariable` named `limit`, and its type is unchanged.
  - `aRuleThatCannotEvaluateIsSkipped` (Review Focus 3): a rule holding a `RankingCondition` (Top 3) before rule "b" (`> 0`) gives "b" for `5`, without throwing.
  - `aFailingThresholdExpressionIsNoMatch`: a rule `Driver > =missingThing.x` with `querySandbox` set to `new AssetQuerySandbox(new Worksheet())` matches nothing for `5`.
  - `aNullThresholdExpressionIsNoMatch`: the same with `=null`.
  - `matchKeepsTheNameOnEachRun`: a title of two runs, one with the pair and driver `"-3"` and one without rules. After `match`, the first has `getMatchName()` "Worse" and the second null.
  - `driverTypeAndText`:
    - `driverType` gives `"double"` for `5`, `"12.4"`, null, `""` and `NaN`;
    - it gives `"string"` for `"N/A"` and `"timeInstant"` for a `java.util.Date`;
    - `driverText(-3.2)` is `"-3.2"` and `driverText(Double.NaN)` is null.
- [ ] **Step 2: Run, expect FAIL.** `./mvnw -o test -pl core -Dtest=RichTitleMatchTest`.
- [ ] **Step 3: Implement** per Interfaces.
- [ ] **Step 4: Run, expect PASS.** The same, plus `TextHighlightUnsetVariableTest` and `RunHighlightTest`.
- [ ] **Step 5: Commit** (controller): `Feature #83691, test rich title rules against each run's driver on a working copy`.

### Task 4: Layout collapse and one ellipsis rule (Q4, C6, C9)

**Files:**
- Modify: `core/src/main/java/inetsoft/uql/viewsheet/internal/richtitle/RichTitleLayout.java`
- Test: `RichTitleLayoutTest`

**Interfaces:**
- `measure(...)`:
  - **No segment for:** a run with no content entry (as today), a TEXT content whose text is null or empty, and a BADGE content whose text is empty and whose shape is null (Q5).
  - **Breaks.** Such a run's `isBreakBefore()` passes to the next run that does produce a segment (C6). A line is created only for a segment.
- `layout(...)`: an item with no lines is dropped before columns are sized. It draws nothing, its box included. An AUTO column that only such items fill gets width 0 and no gap. An AUTO row they leave empty gets height 0 and no row gap. A fixed row keeps its height.
- `Line.lastText()`: the last TEXT segment of the line, whatever else the line holds (C9).

- [ ] **Step 1: Write the failing tests and update the four that assert the old rules.**
  - `aRunWithoutContentPassesItsBreakOn`: a cell holds "a", a run with no content entry and `breakBefore`, then "b". Its lines are `["a"]` and `["b"]`.
  - `aBlankRunPassesItsBreakOn`: the same with a blank text run in the middle.
  - `aBlankTextRunTakesNoHeight`: an AUTO column and two AUTO rows. Row 0's cell holds only `""` and row 1's holds `"AB"` (F10). Then `getRowHeights()[0] == 0`, cell (1,0) has `y == 0`, and `getContentHeight() == 14`.
  - `aLineOfOnlyBlankRunsIsDropped`: `"AB"`, then `""` with `breakBefore`. One line; the cell is 14 tall.
  - `aCellWithNothingToShowDrawsNothingNotEvenItsBox` replaces `aBoxOnACellWithNoLinesTakesTheWholeCell`: in the same grid, the boxed cell holding only `""` is absent from `getCells()`.
  - `anAutoColumnOfEmptyCellsShrinksAwayWithItsGap`:
    - columns AUTO, FILL, AUTO, width 400; cell (0,0) is `"AB"` F10, cell (0,1) is `"x"`, and cell (0,2) is boxed and holds only `""`;
    - `getColumnWidths()[2] == 0`;
    - the FILL column is `400 - 10 - COLUMN_GAP` wide.
  - `aFixedRowKeepsItsHeightWhenEmpty`: `row(30, BASELINE)` holding only `""`. `getRowHeights()[0] == 30`.
  - `aBadgeWithNothingToShowTakesNoSpace`: `"AB"` then a badge whose content has text `""` and shape null. The line holds one run and is 10 wide.
  - `aBadgeWithOnlyALeadingSymbolStays`: a badge with text `""` and shape `FLAT` is drawn.
  - Update `anEmptyTextRunTakesNoSetOff`: the symbol is now `getRuns().get(0)`; `x` 0 and width 8 as before.
  - Update `anEmptyTextBetweenTwoSymbolsTakesNoGap`: the second symbol is now `get(1)`; `x` 11 and width 19 as before.
  - `aTextOnlyLineCutsItsLastNonEmptyRun` replaces `aTextOnlyLineEndingInAnEmptyRunClipsAsBefore`: `"ABCDEFGHIJ"` then `""` at width 30. One run, `"ABCDE\u2026"`, width 30.
  - `theEllipsisSkipsATrailingEmptyTextRun` keeps its assertions.
- [ ] **Step 2: Run, expect FAIL.** `./mvnw -o test -pl core -Dtest=RichTitleLayoutTest`.
- [ ] **Step 3: Implement** per Interfaces.
- [ ] **Step 4: Run, expect PASS.** `./mvnw -o test -pl core -Dtest="RichTitle*Test,ChartRichTitle*Test,TitleInfoRichTitleTest,VSChartModelRichTitleTest"`.
  - Another test that asserts a blank run's height (slice 1's M1) or the R15 split is updated to the new rule; list each in the report.
  - Any other failure is a bug.
- [ ] **Step 5: Commit** (controller): `Feature #83691, rich title lines, cells and rows with nothing to show take no space`.

### Task 5: Resolve colours, fonts and words from the match (C4, C5, Q7)

**Files:**
- Modify: `core/src/main/java/inetsoft/uql/viewsheet/internal/richtitle/RichTitleResolver.java`
- Test: create `core/src/test/java/inetsoft/uql/viewsheet/internal/richtitle/RichTitleResolverMatchTest.java` (header and helpers of `RichTitleResolverToneTest`)

**Interfaces:**
- A run with `isHidden()` gets no content entry.
- **Text:**
  - colour = the match's run foreground (resolved as INK for the look) if set, else today's chain;
  - font = the match's font if set, else the run's, scaled by `getRScaleFont()` as an explicit run font is.
- **Symbol:** colour as for text. Rule fonts and backgrounds are ignored.
- **Badge:**
  - the effective background is the match's run background if set, else the badge's; the effective foreground likewise;
  - then today's badge rules apply to those two;
  - font as for text;
  - text = `RichTitleText.runText(run, fmt)`, then a space and `stateWord()` when the word is not null; just the word when the text is empty.
- **Leading symbol:** `run.leadingDirection()` (which now reads the leading driver).

- [ ] **Step 1: Write the failing tests.** Set the match with `setHighlightGroup` and `setMatchName`.
  - `aTextRuleSetsColourAndFont`:
    - a text run with its own `fg #123456` and a matched rule (foreground `tone:bad`, font `Roboto-BOLD-20`) resolves to `Tone.BAD.ink(false)` with a bold 20 font;
    - with `dark`, to `Tone.BAD.ink(true)`.
  - `aFontOnlyRuleKeepsTheColour`: a matched rule with only a font keeps `#123456`.
  - `aSymbolRuleSetsOnlyColour`: a matched rule with foreground `#ff0000`, font size 30 and background `tone:good` gives a symbol coloured `#ff0000` with the run's own font size.
  - `aBadgeRuleBeatsThePickedPill`: a badge picked `tone:good`/`tone:good` with a matched `tone:bad`/`tone:bad` rule gets `Tone.BAD` fill and ink.
  - `aBadgeRuleBackgroundToneAloneTakesItsInk`: a badge with no colours and a matched rule with only background `tone:warning` gets the `WARNING` fill and ink.
  - `theLeadingSymbolTakesTheMatchedInk`: the pill's ink is `Tone.BAD.ink(false)`, and its leading shape follows the badge's driver.
  - `aLeadingDriverPointsItsOwnWay`: driver `5`, leading driver `-1` and a matched "Better" rule (good) give a `DOWN` shape in the good ink.
  - `theStateWordJoinsTheBadgeText`:
    - value `"8.3%"`, `showStateWord` and match "Worse" give text `"8.3% Worse"`;
    - value `""` gives `"Worse"`;
    - no match gives `"8.3%"`.
  - `aHiddenRunHasNoContent`: a hide-when-empty text run with a null value is absent from the resolved line, and the run after it is present.
  - `theLaneNeverGoesBelowTheMinimumWhenEverythingCollapses`: every run is hidden; `getLaneHeight()` equals `minLaneHeight`.
  - `aRuleToneFollowsTheLook`: the same match resolved light and dark gives the two tone inks.
- [ ] **Step 2: Run, expect FAIL.** `./mvnw -o test -pl core -Dtest=RichTitleResolverMatchTest`.
- [ ] **Step 3: Implement** per Interfaces.
- [ ] **Step 4: Run, expect PASS.** The same, plus `RichTitleResolverToneTest`, `RichTitleResolverScaleTest`, `RichTitleLayoutTest` and `RichTitlePainterTest`.
- [ ] **Step 5: Commit** (controller): `Feature #83691, rich title colours, fonts and state words follow the matching rule`.

### Task 6: One-line text (C5)

**Files:**
- Modify: `core/src/main/java/inetsoft/uql/viewsheet/internal/richtitle/RichTitleText.java` (`cellText`)
- Test: `RichTitleTextTest`

**Interfaces:**
- `cellText` skips a run with `isHidden()`. Its `breakBefore` passes on, as in Task 4.
- A badge's word is the leading word, its text and the state word when not null, joined by single spaces, empty parts left out.

- [ ] **Step 1: Write the failing tests.**
  - `theStateWordIsSpokenAfterTheBadgeText`: pattern A's row 1 (value `"$4.82M"`, an `UP` badge `"12.4%"` with `showStateWord` and match "Worse", then `"vs Q2"`) gives `"$4.82M up 12.4% Worse vs Q2"`.
  - `aHiddenRunIsLeftOut`: `"Revenue"`, a hidden `"vs Q2"`, then `"Q3"` give `"Revenue Q3"`.
  - `noMatchNoWord`.
- [ ] **Step 2: Run, expect FAIL.** `./mvnw -o test -pl core -Dtest=RichTitleTextTest`.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run, expect PASS.** The same.
- [ ] **Step 5: Commit** (controller): `Feature #83691, state words and hidden runs in the rich title's one-line text`.

### Task 7: The draft (server)

**Files:**
- Modify in `core/src/main/java/inetsoft/web/composer/vs/richtitle/`: `RichTitleDraft.java` (`Run`, new `Rule`), `RichTitleDrafts.java`
- Test: `RichTitleDraftsTest`, `core/src/test/java/inetsoft/web/composer/vs/dialog/ChartPropertyDialogRichTitleTest.java`
- Create: `core/src/test/resources/inetsoft/web/composer/vs/richtitle/seeded-pair.json` (content below)

**Interfaces:**
- `RichTitleDraft.Rule`:
  - `name: String`;
  - `conditions: Object[]`, annotated exactly as `VSConditionDialogModel.conditionList` (`@JsonTypeInfo` on `jsonType`, subtypes `condition` and `junction`);
  - `foreground: String`, `background: String` (attribute strings), `font: FontInfo`.
- `RichTitleDraft.Run` gains `highlights: List<Rule>`, `hideWhenEmpty: boolean`, `polarity: String`, `showStateWord: boolean` and `leadingDriver: String`.
- `RichTitleDrafts.fromRichTitle` writes them for every run kind. Polarity, state word and leading driver are written for a badge only.
  - Conditions go through `ConditionUtil.fromConditionListToModel(list, refs)`.
  - `refs` is a private static `DataRefModelFactoryService` built in `RichTitleDrafts` from `ColumnRefModel.ColumnRefModelFactory` and `AttributeRefModel.AttributeRefModelFactory`, with the wrapper factory's `setDataRefModelFactoryService(refs)` called once.
  - No Spring lookup and no signature change.
- `RichTitleDrafts.toRichTitle`:
  - **Rules:** each rule becomes a `RunHighlight`. Conditions come from `ConditionUtil.fromModelToConditionList(conditions, null, null, null)`, colours from `RunColor.parse`, the font from `FontInfo.toFont()`.
  - **Skipped rules:** a rule whose conditions are empty or fail to convert is left out, and so is a second rule with a name already used. A run with no rules left has no group.
  - **Drivers** follow the Q7 storage rule. "Has a rule" means a rule with a condition.
    - The driver is stored for a text run with a rule or `hideWhenEmpty`.
    - It is stored for a symbol whose shape is AUTO, or with a rule or `hideWhenEmpty`.
    - It is stored for a badge whose leading symbol is AUTO, or with a rule or `hideWhenEmpty`.
    - The leading driver is stored only while the leading symbol is AUTO.
  - **Badge-only settings:** `polarity` via `parseEnum(Polarity.class, s, null)`; `showStateWord`.
  - Every run kind keeps `hideWhenEmpty`.
- `seeded-pair.json` is the rule list the browser sends for `HIGHER_BETTER` (Task 9 produces the same JSON):

```json
[{"name":"Better","conditions":[{"jsonType":"condition","field":{"classType":"ColumnRef","name":"Driver","view":"Driver","dataType":"double","dataRefModel":{"classType":"AttributeRef","name":"Driver","attribute":"Driver","view":"Driver","dataType":"double"}},"operation":4,"values":[{"value":0,"type":"VALUE"}],"level":0,"equal":false,"negated":false}],"foreground":"tone:good","background":"tone:good","font":null},
 {"name":"Worse","conditions":[{"jsonType":"condition","field":{"classType":"ColumnRef","name":"Driver","view":"Driver","dataType":"double","dataRefModel":{"classType":"AttributeRef","name":"Driver","attribute":"Driver","view":"Driver","dataType":"double"}},"operation":3,"values":[{"value":0,"type":"VALUE"}],"level":0,"equal":false,"negated":false}],"foreground":"tone:bad","background":"tone:bad","font":null}]
```

  This test is the authority for the driver field's JSON. If the server reads a key differently, fix the JSON here and in Task 9's `driverField` together.

- [ ] **Step 1: Write the failing tests.**
  - `RichTitleDraftsTest`:
    - `aSeededPairFromTheBrowserEvaluates`:
      - a badge draft whose `highlights` is `seeded-pair.json` converts;
      - its group's first rule has type `double` and attribute name `"Driver"`;
      - `RichTitleMatch.firstMatch(group, 5, new VariableTable(), null).getName()` is `"Better"`, and `-5` gives `"Worse"`.
    - `rulesRoundTripThroughTheDraft`: a title whose runs hold `pair(HIGHER_WORSE)` plus a variable rule (`> $(limit)`) and an expression rule (`> =1+1`) survives `fromRichTitle` → JSON → `toRichTitle` equal. That includes tones, a fixed colour, a font, polarity, state word, hide when empty and the leading driver.
    - `aSlice3DraftConvertsAsBefore` (Review Focus 1): JSON of the four `gallery-s3.xml` patterns with every new key removed converts to titles equal to the patterns.
    - `aRuleWithoutConditionsIsNotKept`, `aDuplicateRuleNameKeepsTheFirst`.
    - `driversFollowTheStorageRule`: one case per row of the Q7 table, plus a text run with only `hideWhenEmpty` (driver kept) and with neither (driver dropped).
    - `aLeadingDriverNeedsAnAutoLeadingSymbol`.
    - `polarityIsABadgeSetting`: a text draft with polarity `HIGHER_BETTER` stores none.
  - `ChartPropertyDialogRichTitleTest.rulesSurviveThePropertyDialog`: `fillRichTitle` then `applyRichTitle` on a chart whose badge holds the pair keeps an equal rich title.
- [ ] **Step 2: Run, expect FAIL.** `./mvnw -o test -pl core -Dtest="RichTitleDraftsTest,ChartPropertyDialogRichTitleTest"`.
- [ ] **Step 3: Implement** per Interfaces.
- [ ] **Step 4: Run, expect PASS.** The same, plus `RichTitleDialogServiceTest`, `ChartRichTitleApplyTest` and `ComposerObjectServiceTest`.
- [ ] **Step 5: Commit** (controller): `Feature #83691, rich title draft carries rules and the new run settings`.

### Task 8: Every path that works out the title's values also matches (C1)

**Files:**
- Modify: `core/src/main/java/inetsoft/report/composition/execution/ViewsheetSandbox.java`
- Modify: `core/src/main/java/inetsoft/web/composer/vs/richtitle/RichTitleEvaluation.java`, `RichTitleDialogService.java`, `RichTitlePreviewModel.java`; create `RichTitleRunPreview.java` (same package)
- Modify: `core/src/main/java/inetsoft/web/composer/vs/objects/controller/ComposerObjectService.java`
- Test: `RichTitleSandboxTest`, `ChartRichTitleApplyTest`, `RichTitleDialogServiceTest`, `RichTitleEvaluationTest`

**Interfaces:**
- `ViewsheetSandbox`:
  - `public void matchRichTitle(VSAssembly assembly, RichTitle rt)`: nothing when `rt` is null or `!rt.hasRules()`; otherwise `RichTitleMatch.match(rt, getAllVariables(), getConditionAssetQuerySandbox(assembly.getViewsheet()))`.
  - It is called for a `ChartVSAssembly` with its rich title in two places:
    - in `executeView`, right after `executeViewDynamicValues(name, assembly)`;
    - in `updateAssembly(VSAssembly, boolean)`, right after its `executeDynamicValues(assembly.getName(), values)`.
- `RichTitleEvaluation`:
  - `public static void evaluate(ViewsheetSandbox box, VSAssembly assembly, List<DynamicValue> values, RichTitle rt)`: `execute(box, assembly.getAbsoluteName(), values)`, then `box.matchRichTitle(assembly, rt)` when `box` and `rt` are not null.
  - `plainValue(...)` takes the `VSAssembly` in place of the name and calls `evaluate`.
  - No rich-title caller calls `execute` directly any more.
- `ComposerObjectService.applyRichTitle` (line ~757) calls `evaluate(box, assembly, info.getTitleDynamicValues(), info.getRichTitle())`.
- `RichTitleDialogService.preview0`:
  - calls `evaluate(box, assembly, rich.getDynamicValues(), rich)`, where `assembly = rvs.getViewsheet().getAssembly(objectId)`;
  - fills `RichTitlePreviewModel.runs`: one `RichTitleRunPreview { id, match, driverType, driverText }` per run in `rich.getRuns()` order. `match` is `getMatchName()`; the other two come from `RichTitleMatch` on `getDriverValue()`.

- [ ] **Step 1: Write the failing tests** (sandbox-backed, the slice 2 C1 lesson).
  - **Setup.** Rules are built with `RichTitleRuleFixtures`. A run's driver is a constant string such as `"5"`; the rule colour is `#ff0000`. "Normal colour" means the colour the same run resolves to with no group.
  - **`RichTitleSandboxTest`** (viewer refresh). Refresh with `executeView` (force on).
    - `aVariableThresholdMatchesAfterTheRefresh`: a rule `Driver > $(limit)`. With `limit = 3` in the sandbox's variable table, the run resolves `#ff0000`. With `limit` removed, after another refresh, it resolves its normal colour.
    - `anExpressionThresholdReadsAnotherAssembly`:
      - add a `TextInputVSAssembly` named `goal` with selected object `3`;
      - a rule `Driver > =goal.selectedObject` matches (use the property `TextInputVSAScriptable` exposes for the selected value).
    - `aFailingThresholdExpressionIsNoMatch` (`=missingThing.x`) and `aNullThresholdExpressionIsNoMatch` (`=null`): normal colour, no exception.
    - `theDataPathAlsoMatches`: after `box.updateAssembly(CHART)` with `limit` changed from 3 to 9, the colour follows.
    - `theOpenTimePromptListsARunRulesVariable`: `rvs.getViewsheet().getAllVariables()` includes `limit`.
    - `aFailingDriverHidesItsRunAndMatchesNothing` (Review Focus 4): a hide-when-empty run with driver `=missingThing.x` and a rule `> 0` is absent from the resolved title after the refresh, and the refresh doesn't throw.
  - **`ChartRichTitleApplyTest`** (apply):
    - `anAppliedVariableRuleDrawsItsColour`: `limit = 3` is set in the sandbox. Apply a draft whose run has driver `"5"` and a rule `> $(limit)` (conditions in model form, as in `seeded-pair.json` with a VARIABLE value `$(limit)`). The chart resolves `#ff0000` with no other refresh.
    - `anAppliedExpressionRuleDrawsItsColour`: the same with `> =1+1`.
  - **`RichTitleDialogServiceTest`** (preview):
    - `thePreviewShowsTheMatchAndTheDriver`: a badge with driver `"-3.2"` and `seeded-pair.json`:
      - its `RichTitleRunPreview` has match `"Worse"`, driverType `"double"` and driverText `"-3.2"`;
      - the resolved pill's fill is `Tone.BAD.fill(false)`.
    - `aTextDriverPreviewsAsAString`: a driver of `=('West')` gives `"string"`.
    - `anEmptyDriverPreviewsAsANumber`: a symbol with no driver gives `"double"` and driverText null.
    - `aVariableRulePreviewsItsMatch`: `limit = 3` in the sandbox and a `> $(limit)` rule give match set and `#ff0000`.
  - **`RichTitleEvaluationTest.evaluateRunsThenMatches`:** a title whose driver is `=2` and whose rule is `> 1` has its match after `evaluate`.
- [ ] **Step 2: Run, expect FAIL.** `./mvnw -o test -pl core -Dtest="RichTitleSandboxTest,ChartRichTitleApplyTest,RichTitleDialogServiceTest,RichTitleEvaluationTest"`.
- [ ] **Step 3: Implement** per Interfaces.
- [ ] **Step 4: Check every path.** `grep -rn "getTitleDynamicValues\|RichTitleEvaluation.execute\|rich.getDynamicValues\|getRichTitle().getDynamicValues" core/src/main/java` must show no rich-title caller that runs values without `evaluate`, or outside `ViewsheetSandbox`. Report the list.
- [ ] **Step 5: Run, expect PASS.** The same classes, plus `ComposerObjectServiceTest`, `ChartPropertyDialogRichTitleTest`, `TextHighlightUnsetVariableTest`, `ChartRichTitleInfoTest`, `VSChartModelRichTitleTest`, and `TitleInfoTest`, `TitleLaneHeightRowTest` and `VSChartModelTitleLaneTest` unchanged.
- [ ] **Step 6: Commit** (controller): `Feature #83691, match rich title rules wherever the title's values are worked out`.

### Task 9: Browser draft types and rule operations

**Files:**
- Modify: `web/projects/portal/src/app/vsobjects/dialog/rich-title/rich-title-draft.ts`, `rich-title-draft-ops.ts`, `rich-title-draft-ops.spec.ts`
- Create: `rich-title-rule-ops.ts`, `rich-title-rule-ops.spec.ts` (same folder)

**Interfaces:**
- `rich-title-draft.ts`:
  - `RichTitlePolarity = "HIGHER_BETTER" | "HIGHER_WORSE"`;
  - `RichTitleRuleDraft { name: string; conditions: any[]; foreground: string | null; background: string | null; font: FontInfo | null }`;
  - `RichTitleRunDraft` gains the optional fields `highlights?: RichTitleRuleDraft[] | null`, `hideWhenEmpty?: boolean`, `polarity?: RichTitlePolarity | null`, `showStateWord?: boolean` and `leadingDriver?: string | null`;
  - `RichTitleRunPreview { id: string; match: string | null; driverType: string; driverText: string | null }`;
  - `RichTitlePreviewModel.runs: RichTitleRunPreview[]`.
- `rich-title-rule-ops.ts` (pure, no Angular):
  - `RICH_TITLE_RULE_CAP = 8`.
  - `driverField(type: string): DataRef`: the field object of `seeded-pair.json` with `dataType` set to `type`, on the field and on its `dataRefModel`.
  - `seedPair(polarity: RichTitlePolarity): RichTitleRuleDraft[]`: equal to `seeded-pair.json` for `HIGHER_BETTER`, with the names `"_#(js:Better)"` and `"_#(js:Worse)"`. For `HIGHER_WORSE`: "Worse" (`tone:bad`) on `> 0`, then "Better" (`tone:good`) on `< 0`.
  - `isUneditedPair(run): boolean`: the run has a polarity, and its rules are exactly `seedPair(run.polarity)` by name, operation, values, level, `equal`, `negated`, colours, a null font and order. The field's other keys are ignored.
  - `setPolarity(run, polarity: RichTitlePolarity | null): "done" | "ask"`:
    - null removes an unedited pair, keeps edited rules, and clears the polarity;
    - a direction seeds when there are no rules or the rules are an unedited pair, and stores the polarity;
    - otherwise it changes nothing and returns `"ask"`.
  - `replaceWithPair(run, polarity)`: what a yes to the question does. The no path is the caller setting `run.polarity` only.
  - `addRule(run, name): RichTitleRuleDraft | null`: appends `{ name, conditions: [], foreground: null, background: null, font: null }`. Null at the cap or for a name already used.
  - `renameRule(run, index, name): boolean`: false for a duplicate. `moveRule(run, index, dir: -1 | 1)`, `deleteRule(run, index)`.
  - `showsDriver(run): boolean` (Q7 table):
    - text: it has a rule or `hideWhenEmpty`;
    - symbol: shape AUTO, a rule or `hideWhenEmpty`;
    - badge: leading AUTO, a rule or `hideWhenEmpty`.
  - `showsLeadingDriver(run)`: a badge whose shape is `"AUTO"`.
  - `colourAloneHint(cell, run): "text" | "badge" | null` (Q5):
    - `"text"`: a rule sets a foreground, the run has a non-empty driver, and no symbol or badge in the cell has the same driver;
    - `"badge"`: a rule sets a foreground or background, and `showStateWord` is off;
    - never for a symbol.
  - `insertDirectionSymbol(draft, cell, run): RichTitleRunDraft | null`:
    - adds an AUTO symbol before the run, with the run's driver and a copy of its rules that keeps only foregrounds;
    - the symbol takes the run's `breakBefore`, and the run's becomes false;
    - returns null when the cell is at the 12-run cap.
  - `insertStateBadge(draft, cell, run): RichTitleRunDraft | null`:
    - adds a badge after the run, with value `""`, the run's driver and `showStateWord` true;
    - its rules copy the run's (C10): a `tone:` foreground becomes background and foreground; a custom foreground stays foreground only; fonts are kept;
    - returns null at the cap.
- `rich-title-draft-ops.ts`: `convertRun` keeps the five new fields when the type changes.

- [ ] **Step 1: Write the failing specs** in `rich-title-rule-ops.spec.ts`:
  - `seedPairMatchesTheServerFixture`: `seedPair("HIGHER_BETTER")` with the names replaced by `"Better"` / `"Worse"` deep-equals the `seeded-pair.json` literal (pasted into the spec).
  - `higherIsWorseSwapsTones`.
  - `aNewDirectionSeedsAndSwitchingReseeds`: `setPolarity(run, "HIGHER_BETTER")` returns `"done"` and the pair is seeded. `"HIGHER_WORSE"` returns `"done"` and re-seeds.
  - `editedRulesAsk`: after renaming "Better", `setPolarity(run, "HIGHER_WORSE")` returns `"ask"` and changes nothing. `replaceWithPair` then seeds.
  - `noneRemovesOnlyAnUneditedPair`: on an unedited pair, the rules become empty. On edited rules, they are kept and the polarity cleared.
  - `addRuleRefusesDuplicatesAndTheCap`: the 9th rule and a duplicate name give null.
  - `renameMoveDelete`.
  - `driverVisibilityFollowsTheTable`: one case per row of Q7, plus a symbol with shape `"UP"` and no rule (hidden).
  - `theHintAsksForASecondCue`:
    - a text run with driver `=delta` and a rule with foreground `tone:bad` gives `"text"`;
    - it gives null once an AUTO symbol with driver `=delta` is in the cell, and null for a run without a driver;
    - a badge with a coloured rule gives `"badge"`, and null with `showStateWord`;
    - a symbol gives null.
  - `insertDirectionSymbolKeepsTheLine`: the run had `breakBefore`; the symbol sits before it with `breakBefore` true and the run's is false. Its rules keep their foregrounds, with no background and no font.
  - `insertStateBadgeCopiesRules`:
    - `tone:bad` becomes background and foreground `tone:bad`; `#123456` becomes foreground `#123456` with no background;
    - the badge has value `""`, the run's driver and `showStateWord` true.
  - `insertsRespectTheCap`: a cell of 12 runs gives null and is unchanged.
  - `driverFieldIsTyped`: `driverField("date").dataType` is `"date"`, and so is its `dataRefModel.dataType`.
- [ ] **Step 2:** In `rich-title-draft-ops.spec.ts`, add `convertingKeepsTheRules`: text with rules → badge → text keeps `highlights` and `hideWhenEmpty`.
- [ ] **Step 3: Run, expect FAIL.** `npx ng test portal --include="**/vsobjects/dialog/rich-title/rich-title-*-ops.spec.ts" --watch=false`.
- [ ] **Step 4: Implement** per Interfaces.
- [ ] **Step 5: Run, expect PASS.** `--include="**/vsobjects/dialog/rich-title/*.spec.ts"`; eslint on the changed files.
- [ ] **Step 6: Commit** (controller): `Feature #83691, browser operations for rich title rules, polarity and the colour hint`.

### Task 10: The Highlight region (Q1, Q3, Q5, C10, C11)

**Files:**
- Create in `web/projects/portal/src/app/vsobjects/dialog/rich-title/`: `rich-title-highlight-pane.component.ts`, `.html`, `.scss`, `.spec.ts`
- Modify: `rich-title-badge-color-field.component.ts`, `.html`, `.spec.ts`

**Interfaces:**
- `RichTitleBadgeColorField` gains `@Input() noneLabel: string | null = null`. When set, the first chip reads it, has no neutral swatch, and still emits `{ background: null, foreground: null }`. Without it nothing changes.
- `RichTitleHighlightPane`, selector `rich-title-highlight-pane`:
  - inputs: `draft`, `cell`, `run`, `tones`, `dark`, `preview: RichTitleRunPreview | null`, `runtimeId`, `objectId`, `variableValues`;
  - output: `changed`.
- **Header:** `_#(js:Highlight)`, then `+ _#(js:Add)` and `_#(js:Edit conditions)…`.
  - Edit conditions is enabled when a rule is selected. Its title is C11's line: `_#(js:Thresholds can read parameters and other objects. To compare with this chart's data, put it in the Driver.)`.
  - At the cap, Add is disabled with the title `_#(js:A run can have at most 8 rules.)`.
- **Rows:** one per rule (`.rich-title-rule`).
  - Each shows the name and the condition text: `conditionToString` of each condition; `_#(js:(no condition))` when empty.
  - A chip shows the rule's look: a pill for a badge, coloured text otherwise, with tones resolved for `dark` from `tones`.
  - The row whose name equals `preview.match` carries `.rich-title-rule-now` with `_#(js:now)`.
- **Driver line:** `_#(js:Driver now:) <driverText>`, or `_#(js:Driver is empty)` when it is null or there is no preview.
- **Selected rule's fields (Q3):**
  - text: `rich-title-color-field` (`nullLabel="_#(js:Unchanged)"`) and Font;
  - symbol: the colour field only;
  - badge: `rich-title-badge-color-field` with `noneLabel="_#(js:Unchanged)"`, and Font.
  - Font is a select of `_#(js:Unchanged)` / `_#(js:Custom font)` plus `font-pane`, as the run pane does.
  - Buttons: `_#(js:Rename)`, `_#(js:Up)`, `_#(js:Down)`, `_#(js:Delete)`.
- **Add:** opens `add-highlight-dialog` for a name (pass the rules as `{ name }` objects). If the name is new, it then opens the condition dialog. Cancelling the condition dialog keeps the rule without a condition.
- **The condition dialog** opens as `highlight-dialog` opens it: an `NgbModal` of an `ng-template` holding `vs-condition-dialog`.
  - Inputs: `[model]` `{ tableName: null, fields: [driverField(preview?.driverType ?? "double")], conditionList: Tool.clone(rule.conditions) }`, `runtimeId`, `assemblyName = objectId`, `variableValues`, `[supportApply]="false"`, `[isHighlight]="true"`, `[nonSupportBrowseFields]` holding the Driver field.
  - The trap check is not passed. Commit stores `result.conditionList`.
- **Hint (Q5), under the list:**
  - for `"text"`: `_#(js:Only colour shows what this rule means.)` with `+ _#(js:Up/down symbol)` and `+ _#(js:State badge)`;
  - for `"badge"`: `_#(js:Only colour shows the state.)` with `_#(js:Show state word)`.
  - When an insert returns null, show `capMessage("runs")`.

- [ ] **Step 1: Write the failing specs** (TestBed, `NgbModal` stubbed to resolve set values):
  - `rich-title-highlight-pane.component.spec.ts`:
    - `listsRulesWithTheirConditionText`; `aRuleWithoutAConditionSaysSo`.
    - `theMatchingRuleIsMarkedNow`; `theDriverLineReadsThePreview` (`-3.2`, then empty).
    - `addAsksForANameThenConditions`: the stub resolves `"High"`, then a condition model. The run gains "High" with those conditions, and `changed` fires.
    - `cancellingConditionsKeepsTheNamedRule`.
    - `addStopsAtEightRules`, and `aRunLoadedWithNineRulesShowsAll` (9 rows, Add disabled).
    - `editConditionsSendsOneDriverField`:
      - the model's `fields` has one entry, named `"Driver"`, typed `preview.driverType`, or `"double"` without a preview;
      - editing the passed `conditionList` before commit leaves the rule unchanged.
    - `theConditionsButtonSaysWhereThresholdsRun`.
    - `fieldsFollowTheRunKind`: text has the colour field and Font; symbol has the colour field only; badge has the badge field (with `noneLabel`) and Font.
    - `hintInsertsASymbolAndABadge`: clicking each button adds the run the ops produce.
    - `hintShowsTheCapMessageWhenFull`.
    - `aBadgeHintTurnsOnTheStateWord`.
  - `rich-title-badge-color-field.component.spec.ts`: `aNoneLabelReplacesNeutral`, and `withoutANoneLabelNothingChanges` (the existing neutral expectations).
- [ ] **Step 2: Run, expect FAIL.** `npx ng test portal --include="**/vsobjects/dialog/rich-title/rich-title-{highlight-pane,badge-color-field}.component.spec.ts" --watch=false`.
- [ ] **Step 3: Implement** per Interfaces.
- [ ] **Step 4: Run, expect PASS.** `--include="**/vsobjects/dialog/rich-title/*.spec.ts"`; eslint on the changed files.
- [ ] **Step 5: Commit** (controller): `Feature #83691, rich title Highlight region with rules, live match and the colour hint`.

### Task 11: Run pane fields and dialog wiring

**Files:**
- Modify in `web/projects/portal/src/app/vsobjects/dialog/rich-title/`: `rich-title-run-pane.component.ts`, `.html`, `.spec.ts`; `rich-title-dialog.component.ts`, `.html`, `.spec.ts`

**Interfaces:**
- **Run pane:**
  - **Hide when empty:** a checkbox `#rich-title-hide-empty`, `_#(js:Hide when empty)`, on every kind.
  - **Driver:** the field shows when `showsDriver(run)` is true. Its help is `_#(js:Empty means no change.)` for a symbol and `_#(js:Empty means the value.)` otherwise.
  - **Badge fields:**
    - **Polarity:** `#rich-title-polarity` with `_#(js:None)`, `_#(js:Higher is better)` and `_#(js:Higher is worse)`.
      - It calls `setPolarity`.
      - On `"ask"` it shows `ComponentTool.showConfirmDialog` with title `_#(js:Polarity)` and message `_#(js:Replace this badge's rules with the Better / Worse pair?)`.
      - Yes calls `replaceWithPair`; no stores only the polarity.
    - **Show state word:** a checkbox `#rich-title-state-word`, `_#(js:Show state word)`.
    - **Driven by:** a `dynamic-combo-box` `#rich-title-leading-driver`, labelled `_#(js:Driven by)` with help `_#(js:Empty means the badge's driver.)`, beside Leading symbol while `showsLeadingDriver(run)`.
- **Dialog:**
  - `.rich-title-detail` renders the run pane, then `rich-title-highlight-pane`, then the cell pane;
  - the region gets the selected run's `RichTitleRunPreview` from `preview.runs` by ID, or null;
  - the region's `(changed)` is bound to `paneChanged()`, like the other panes, so every rule edit refreshes the preview and with it the now marker.

- [ ] **Step 1: Write the failing specs.**
  - `rich-title-run-pane.component.spec.ts`:
    - `hideWhenEmptyOnEveryKind`;
    - `theDriverFieldFollowsTheTable`;
    - `onlyABadgeHasPolarityAndStateWord`;
    - `pickingADirectionSeedsThePair`;
    - `editedRulesAskAndNoKeepsThem` (the confirm is stubbed to no: rules kept, polarity stored);
    - `yesReplacesThem`;
    - `drivenByShowsOnlyForAnAutoLeadingSymbol`.
  - `rich-title-dialog.component.spec.ts`:
    - `theHighlightRegionSitsBetweenRunAndCellPanes` (DOM order inside `.rich-title-detail`);
    - `theRegionGetsTheSelectedRunsPreview`.
- [ ] **Step 2: Run, expect FAIL.** `npx ng test portal --include="**/vsobjects/dialog/rich-title/rich-title-{run-pane,dialog}.component.spec.ts" --watch=false`.
- [ ] **Step 3: Implement** per Interfaces.
- [ ] **Step 4: Run, expect PASS.** `--include="**/vsobjects/dialog/rich-title/*.spec.ts"`; eslint on the changed files.
- [ ] **Step 5: Commit** (controller): `Feature #83691, rich title run pane drivers, polarity, state word and hide when empty`.

### Task 12: Verification and hand check

**Files:** none change unless a check fails. A failure goes back to its task's implementer.

- [ ] **Step 1: Core and exports.**
  - `./mvnw -o test -pl core -Dtest="RichTitle*Test,ChartRichTitle*Test,TitleInfoRichTitleTest,VSChartModelRichTitleTest,VsToReportConverterRichTitleTest,ComposerObjectServiceTest,ChartPropertyDialog*Test,ToneTest,SymbolShapeTest,ResolvedRunJsonTest,ExporterDarkOptOutTest,CardTintExportTest,RunHighlightTest,TextHighlightUnsetVariableTest"`. Expected: `Tests run: N, Failures: 0, Errors: 0`, with N > 0.
  - Then reinstall core in the private repo and run `RichTitleOfficeExportTest`.
- [ ] **Step 2: Byte check (anti-goals).**
  - `TitleInfoTest`, `VisibleDesignValueRoundTripTest`, `TitleLaneHeightRowTest`, `VSChartModelTitleLaneTest` and `ChartAutoTitleTest` pass unchanged.
  - `TextHighlightUnsetVariableTest` and `RunHighlightTest.aPlainGroupWritesTheSameXml` pass with their Task 1 literals.
- [ ] **Step 3: Web.**
  - From `web/`, `CI=true npx ng test portal`: all pass. Compare any failure with a run on `54845d78f9` before calling it pre-existing.
  - `npx eslint` on every changed `.ts` file.
- [ ] **Step 4: Hand check.** Follow slice 3's `E:/Temp/rich-title-s3-2026-12-10/handcheck/handcheck-brief.md`. Write this slice's brief and report in `E:/Temp/rich-title-s4-2026-12-11/handcheck/`.
  - **Before building:**
    - run `netstat -ano | grep -E ":(8080|8081|5005|18380|18381|47683) .*LISTEN"`, `jcmd <pid> VM.command_line` and `ListAgents`;
    - use a free port, and never stop a server this session did not start.
  - **Build and start:**
    - delete `web/target/generated-resources/ng`, then `./mvnw -o package -pl core,web,server`;
    - start `spring-boot:run` with `singleNode: false` and the private home `E:/StyleBI/git-worktree/_scratch/83691/home`;
    - import test dashboards only into a new folder `Rich Title S4/`.
  - **Check** in the composer and the viewer, light and dark, and save screenshots in the handcheck folder.
    - **Pattern A's delta badge** with Higher is worse:
      - ▲ red; Show state word gives "Worse" in the pill;
      - switching polarity re-seeds an unedited pair, and asks once the pair is edited.
    - **A sentence run** coloured by its own driver:
      - the hint shows;
      - `+ Up/down symbol` and `+ State badge` add runs on the same line;
      - the hint goes away.
    - **A `$(limit)` threshold:**
      - opening the viewer asks for `limit`;
      - with a value the colour shows; without one there is no colour.
    - **An expression threshold** reading another object.
    - **Hide when empty:** a "vs Q2" label with hide when empty and its delta both empty; the row collapses and the plot moves up.
    - **A blank expression run** collapses its line.
    - **The Highlight region:**
      - the now marker and "Driver now" follow the preview;
      - the condition dialog shows one field, "Driver";
      - the cap is 8 rules.
    - **Exports:** PDF, PNG, Excel and PowerPoint agree with the browser on colours, state words and collapsed rows.
    - **Plain highlights:** a plain chart and a Text object with a highlight are unchanged.
  - Stop the server this session started, by its PID.
- [ ] **Step 5: Final whole-branch review** (controller, most capable model) over `54845d78f9..HEAD`. Fix the issues it confirms through their tasks' implementers. The branch stays local.
