# Chart Rich Title, Slice 8 (Authoring Aids: Font and Glyph Warnings, the ▲/▼ Pointer, Expression Help) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** The rich-title dialog tells the author what exports will get wrong, and helps them write a better title:
- a font the server lacks;
- a character the server's font can't draw;
- a typed ▲/▼ that should be a symbol;
- an expression that fails or falls into a known trap.

It also offers the dashboard's one-aggregate outputs in one click. Alongside, it fixes the font picker list, the formula editor's chart context, underline on screen and the accessibility Shift+Tab step.

**Architecture:**
- **Server checks.** A pure RT class `RichTitleChecks` reads the evaluated title through the font seam `FontProbe` (Java2D in production, a fake in tests). It returns per-run findings plus a missing title font.
  - `RichTitleDialogService.preview0` runs it after the existing evaluation and adds the script errors that `RichTitleEvaluation` now reports.
  - The findings ride on the existing preview reply (`RichTitleRunPreview.findings`, `RichTitlePreviewModel.missingTitleFont`/`altTextError`).
  - Nothing outside the preview calls it.
- **Browser checks.** A pure TS module `rich-title-checks.ts` detects typed triangles, quoted strings, literal values and the two traps. It also formats every warning line. `rich-title-draft-ops.ts` gains the one-click fix.
  - The run pane shows the notes under their fields; the highlight pane and title pane show theirs. The dialog adds the structure-pane "!" mark and the title-font note.
  - It fetches the Text-value list from a new GET once on open.
- **Fonts.** A new `FontFamilies` helper owns the stand-in rule (C1/C9). `Gop2D.getAllFonts` returns only resolvable families and sees later registrations.
- **Viewer.** `ResolvedRun.decoration` carries underline/strike-through to `vs-rich-title`. `vs-chart.focusInfoButton` hands DOM focus to the viewer root instead of `blur()`.

**Tech Stack:** Java 21 (core), JUnit 5 with Spring test context, Mockito; Angular 21 standalone components, Vitest.

**Spec:** `docs/superpowers/specs/lookfeel/2026-12-14-chart-rich-title-s8-authoring-aids-design.md` (the slice 8 design; Q1-Q10 and C1-C12 below refer to it). It builds on the Phase 1 and slice 2-7 designs in the same folder. Implementers read the slice 8 design in full.

## Global Constraints

- **Workspace:** only `E:/StyleBI/git-worktree/feature-83691` (community repo, branch `feature-83691`, slice 8 base = the commit of this plan). No push, no PR, no Redmine or GitHub posts.
- **Commits:** implementers never run `git add`, `git commit` or `git stash`. The controller commits each task after its review.
  - Messages start with `Feature #83691, ` and end with `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`.
  - Use separate `git -C <path>` commands, never `&&`.
- **Anti-goals (design §2).** The slice fails if any of these happen:
  - A chart without a rich title changes in any byte: XML, model JSON (chart-areas reply included), title height, plot, exports, print, bookmarks. The same holds for the plain Title field of the chart property dialog.
  - The font picker list is the one product-wide change; it changes no stored or drawn byte.
  - A rich title's stored XML gains anything.
  - A warning blocks OK or Convert, or a check makes the preview fail. A throwing check is logged at debug and dropped; the preview stands.
  - A warning says the opposite of what exports do, e.g. a glyph warning under a font the server lacks.
  - The pointer's fix changes what a run says (beyond the triangle becoming a symbol), or loses the run's colour, rules or font.
- **Stand-in rule** (C1, C9, one implementation in `FontFamilies.isStandIn(String name)`): a name is a stand-in when it is not a logical family (`Dialog`, `DialogInput`, `Serif`, `SansSerif`, `Monospaced`, case-insensitive) and `new Font(name, Font.PLAIN, 12).getFamily()` equals `Dialog`, case-insensitive. A font is missing when `isStandIn(font.getName())`.
- **Ignored characters** (C3): `Character.isWhitespace`, `Character.isSpaceChar`, `Character.isISOControl`, `getType == FORMAT`, and variation selectors U+FE00-U+FE0F and U+E0100-U+E01EF. Everything is checked per code point.
- **Pointer characters** (Q4), up: U+25B2 ▲, U+25B3 △, U+25B4 ▴, U+25B5 ▵, U+23F6 ⏶, U+1F53A 🔺, U+1F53C 🔼; down: U+25BC ▼, U+25BD ▽, U+25BE ▾, U+25BF ▿, U+23F7 ⏷, U+1F53B 🔻, U+1F53D 🔽. Java and TS each hold the same list.
- **Literal** (C5, browser copy of slice 7's `RichTitleLocalization.isLiteral`): a value that doesn't start with `=` and contains no `$(`.
- **Findings JSON:** `{kind, field, rule?, family?, chars?, message?}`.
  - `kind` is `FONT` | `GLYPH` | `SCRIPT`.
  - `field` is `FONT` | `VALUE` | `NULL_TEXT` | `STATE_WORD` | `TOOLTIP` | `DRIVER` | `LEADING_DRIVER` | `RULE`.
  - `chars` holds the distinct characters in first-seen order, as a string.
  - Every new JSON field is `@JsonInclude(NON_NULL)` and null when empty.
- **Browser strings** (exact pieces). Rules for the pieces:
  - A macro never contains `(`, `)`, `"` or non-ASCII (no existing macro does; checked by grep).
  - Characters, family names, messages and code examples are joined outside the macros, each piece separated by one space.
  - The pieces:
  - Font: `_#(js:This server doesn't have the font)` {family}`.` `_#(js:Exports use a fallback font, so widths, ellipsis and height may differ from the screen.)`
  - Title font: `_#(js:This server doesn't have the title font)` {family}`.` + the same second sentence.
  - Glyph, one: {chars} `_#(js:draws as an empty box in exports: the server's font)` {family} `_#(js:can't draw it. The screen may still show it.)`
  - Glyph, several (more than one code point): {chars} `_#(js:draw as empty boxes in exports: the server's font)` {family} `_#(js:can't draw them. The screen may still show them.)`
  - Pointer: {chars} `_#(js:is a text character: some server fonts draw it as an empty box in exports, and screen readers read out its character name.)`, then for up `_#(js:The Up symbol draws everywhere, can take a tone, and is read as)` `"` `_#(js:up)` `".` and for down `_#(js:The Down symbol draws everywhere, can take a tone, and is read as)` `"` `_#(js:down)` `".`
  - Pointer second line: `_#(js:For a direction that follows the data, use an Auto symbol.)`
  - Buttons: `_#(js:Use the Up symbol)`, `_#(js:Use the Down symbol)`, `_#(js:Use as leading symbol)`, `+ _#(js:Auto symbol before it)`.
  - Badge, no action: `_#(js:A badge's leading symbol always comes first.)`
  - Expression note: `_#(js:This expression writes up/down triangles as text. An Auto symbol driven by the same value draws in every output and is read as up or down.)`
  - Links: `_#(js:Use a Text value)` ▾, `_#(js:Expression tips)`, `_#(js:Hide tips)`.
  - Menu: header `_#(js:Outputs bound to one aggregate)`, empty `_#(js:No output is bound to one aggregate value.)`, item {name} `·` {label}, plus ` (` `_#(js:hidden)` `)` when hidden.
  - Tips:
    - `_#(js:Best for a figure: a Text bound to one aggregate, used as)` `=Text3.value.` `_#(js:The aggregate runs in the query, can use the materialized view, and follows its own conditions, selections and brushing. The run's Format formats it.)`
    - `_#(js:Small tables only:)` `count(Orders['Status?field["Status"] == "open"'])` `_#(js:reads every row, about 30 ms per 4,000 rows, with no materialized view.)`
    - `_#(js:Traps:)` `sum(table, 'col', 'cond')` `_#(js:returns 0 in dashboards;)` `sumif` `_#(js:skips text in the criteria range.)`
  - Trap, aggregate form: `_#(js:In dashboards, this form ignores the column and condition, so sum gives 0. Use)` `sum(Orders['Amount?field["Status"] == "open"'])` `_#(js:or a Text bound to one aggregate.)`
  - Trap, sumif: `_#(js:sumif only matches numbers in its criteria range; text criteria never match. For a sum by a text field use)` `sum(Table['col?field["Field"] == "value"']).`
  - Script error: `_#(js:This expression failed:)` {message}, or `_#(js:The expression failed.)` when there is no message.
  - Structure mark: visually hidden text `_#(js:has warnings)`; title `_#(js:Font, character or expression warnings: select the run.)`
  - The cap note reuses `capMessage("runs")`.
- **Style:**
  - No comments in `.html` templates. Code comments are short clauses. No ticket, design-doc or mockup references in code comments.
  - Warning lines are small text with an amber warning glyph that reads in light and dark. Their buttons are `btn btn-link btn-sm`, as in `.rich-title-hint`.
- **Java tests:**
  - Every new class has `@Tag("core")`.
  - A class reaching `StyleFont("Default")`, `Common`, `SreeEnv`, `VSCompositeFormat` or `Catalog` uses the Spring header of `RichTitleTextTest`.
  - Sandbox-backed tests extend `RichTitleDialogServiceTest` (its header, `id()`, `request(...)`, `draftWith(...)`).
  - No test registers a font in the JVM.
  - Run each new class on its own.
- **Commands,** from the worktree root:
  - Core: `./mvnw -o test -pl core -Dtest=<Class>`.
  - Web, from `web/`: `npx ng test portal --include="**/<file>.spec.ts" --watch=false`; `npx eslint <changed .ts files>`.
  - Never `npx vitest` directly. Never the full TL suite. Never install into `E:/StyleBI`. Never two Maven builds in the worktree at once.

## Pre-check findings (2026-12-14, read-only at `5d55f7cd74`)

- **Text helpers:** slice 7's `RichTitleText.runText(run, fmt, tr)` gives the drawn text (translated while literal and unwritten). `RichTitleLocalization.nullText`, `ruleWord`, `stateWord` and `tooltipText(…, tr)` give the other drawn words. `copy.getRunTranslator()` is the preview's translator; `preview0` builds it three times today.
- **Effective font:** `RichTitleResolver.font(run, fmt, useRule)` (private, 252-273) uses the rule font, else the run font scaled, else the title format font, else `StyleFont("Default", BOLD, 11)`. The footnote font is the title format font, else the same default (CVAI `getFootnote` 3516-3517).
- **Script errors:** `ViewsheetScope.execute` (1037-1076) throws a `ScriptException` with the message `Script execution error in assembly: <name>[\nTo fix: <suggestion>]\nScript failed:\n<cause message>`, whose cause is the original. It returns null (no error) when `IGNORE_EXCEPTION` is set or the run was cancelled. `RichTitleEvaluation.execute` (60-77) runs each value alone and catches it.
- **Characters:** U+FE0F is a non-spacing mark, not `FORMAT` (probe), so the ignore rule names variation selectors. NBSP is `isSpaceChar` only.
- **Font list:** `GuiTool.getAllFonts` = `Default`, then the EM labels, then `Common.getAllFonts()` → `Gop2D.getAllFonts()` (cached once in `fonts`, 752-759, 1016). Its only callers are `FormatController.getFonts` and `EmailPaneModel.fonts`. Every JDK family name resolves to itself in en_US, zh_CN and ja (probe: 271 names, 0 stand-ins), so the filter drops no localized name.
- **Text values:**
  - `VSUtil.getBindingDescription(info, rvs)` gives `Sum(Amount)`.
  - Design hidden = `getVisibleValue()` is `false` or `hide`. Aggregate None = an empty or `none` design aggregate.
  - Aggregate calc field: `VSUtil.isAggregateCalc(vs.getCalcField(table, column))`.
  - `Viewsheet.getAssemblies()` is not recursive.
- **Browser:**
  - The Value and Driver combos emit `valueChange` only on commit (blur/Enter). The tooltip textarea and the spoken sentence commit on each input, as today.
  - `RichTitleRunPane.focusValue()` focuses a symbol's Driver box.
  - The run pane has no scss file.
  - The viewer's keydown host is `.viewer-root` (`viewer-app.component.html:398-420`, `tabindex="0"`).
  - `vs-chart.component.spec.ts:227-300` covers `focusInfoButton`.
- **Where this plan settles the design's open points:**
  - The split's "head keeps the id" is read as "the first text piece keeps the run". A text run that starts with a triangle (`▲ 12%`) keeps its id and text ID on `12%`; the new symbol before it takes the run's `breakBefore`.
  - Wording: no macro holds a parenthesis (grep). So the aggregate trap reads "…ignores the column and condition, so sum gives 0. Use … or a Text bound to one aggregate." in place of the design's "(sum gives 0)" and "Sum(Amount)". The design allows tightened wording (§6).
  - Design §11 lists "a registered labelled TTF" as a font-list test. Task 1 uses a supplier fake instead: the core fork is shared, and no font is registered in the JVM without the owner. The labelled EM font is in the hand check (Task 11).
  - `VSUtil.getBindingDescription` doesn't read its `rvs` argument, so tests may pass null.

## Review Focus

1. **A value with both directions and no spaces,** `Rev▲12%▼3`. The fix gives text `Rev`, Up, text `12%`, Down, text `3`, in order, with new ids, and the cap note appears instead when the cell would pass 12 runs (Task 6 test `mixedDirectionsSplitInOrder`).
2. **Emoji triangles with U+FE0F** (`🔺️`), typed or produced by an expression. The browser counts one triangle and replaces both code points. The server never names U+FE0F and names `🔺` once (Task 5 `emojiCountsOnce`, Task 6 `emojiFixReplacesBothCodePoints`, Task 2 `ignoredCharacters`).
3. **A failing expression with no message, a multi-line message or a very long one.** The dialog shows `The expression failed.`, the first line, or the first 200 characters plus `…`, and the line `To fix: …` when the engine gave one (Task 3 `scriptMessages`).
4. **A run whose own font is missing and that shows ▲.** Only the font warning appears (no glyph finding under a stand-in), and a missing title font gives one note, not one per run (Task 2 `missingFontSkipsGlyphs`, `titleFontMissingOnce`).
5. **Font names in another case** (`ARIAL`, `dialog`): never missing, and kept in the picker list (Task 1 `caseNeverMakesAStandIn`).

---

## Order

Task 1 (font rule and picker list) → 2 (RT checks) → 3 (preview carries findings and script errors) → 4 (text-values GET) → 5 (browser checks) → 6 (pointer fix op) → 7 (run pane) → 8 (dialog, highlight and title panes) → 9 (underline on screen) → 10 (Shift+Tab) → 11 (verification, hand check). Tasks 9 and 10 are independent and may run any time after Task 1.

### Task 1: The stand-in rule, and font pickers that list only resolvable families (C1, C9, C10, Q9b)

**Files:**
- Create: `core/src/main/java/inetsoft/report/internal/j2d/FontFamilies.java`
- Modify: `core/src/main/java/inetsoft/report/internal/j2d/Gop2D.java` (`getAllFonts` 752-759, field `fonts` 1016)
- Test: create `core/src/test/java/inetsoft/report/internal/j2d/FontFamiliesTest.java` (`@Tag("core")`, no Spring)

**Interfaces (produces):**
- `public final class FontFamilies`:
  - `public static boolean isStandIn(String name)`: the Global Constraints rule. Null or blank is true.
  - `public static String[] resolvable(String[] families, Predicate<String> standIn)`: the names for which `standIn` is false, in order.
  - `public FontFamilies(Supplier<String[]> raw, Predicate<String> standIn)` and `public synchronized String[] get()`. `get()` returns `resolvable(raw.get(), standIn)`. It recomputes only when `raw.get()` differs from the last list (`Arrays.equals`), else it returns the same array.
- `Gop2D.getAllFonts()` returns `families.get()`, where `families` is `new FontFamilies(() -> GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames(), FontFamilies::isStandIn)`. The `fonts` field goes.

- [ ] **Step 1: Write the failing tests**
- `resolvableKeepsOrderAndDropsStandIns`: `["Arial", "Lato", "SansSerif", "Dialog", "Brand Sans"]` with stand-in `{"Lato"}` gives `["Arial", "SansSerif", "Dialog", "Brand Sans"]`.
- `java2dStandIns`: `isStandIn("NoSuchFontXyz")` is true; `Dialog`, `DialogInput`, `Serif`, `SansSerif`, `Monospaced` are false.
- `caseNeverMakesAStandIn` (Review Focus 5): `isStandIn("dialog")` and `isStandIn(first.toUpperCase())` are false, where `first` is the first name of `getAvailableFontFamilyNames()` that `isStandIn` rejects.
- `aLaterRegistrationIsSeen`: a supplier returns list A, then A + `"NewFamily"`. The second `get()` contains `NewFamily`. Two calls with an unchanged list return the same array (`assertSame`).

- [ ] **Step 2: Run to verify they fail:** `./mvnw -o test -pl core -Dtest=FontFamiliesTest`. Expected: compilation failure.
- [ ] **Step 3: Implement** the interfaces above.
- [ ] **Step 4: Run to verify they pass.** Same command. Then `-Dtest="FormatControllerTest*,*Gop2D*Test"` if such classes exist (list them first; record "none" if none).
- [ ] **Step 5: Commit:** `Feature #83691, font pickers list only families the server resolves, and see fonts registered later`

### Task 2: `FontProbe`, `RichTitleFinding` and `RichTitleChecks` (C1-C4, C6, §5.1.1-5.1.3)

**Files:**
- Create in RT: `FontProbe.java`, `RichTitleFinding.java`, `RichTitleChecks.java`
- Modify: RT `RichTitleResolver.java` (`font(run, fmt, useRule)` becomes package-private `static`)
- Test: create RT tests `RichTitleChecksTest.java` (Spring header of `RichTitleTextTest`) and `FontProbeTest.java` (`@Tag("core")`, no Spring)

**Interfaces:**
- Consumes: Task 1 `FontFamilies.isStandIn`; slice 7 text helpers (Pre-check findings).
- Produces:
  - `public interface FontProbe`:
    - `boolean isMissing(Font font)`;
    - `int[] undrawable(Font font, String text)`: the code points with `!font.canDisplay(cp)`, distinct, in first-seen order; empty for null text;
    - `static FontProbe java2d()`, whose `isMissing` is `FontFamilies.isStandIn(font.getName())`.
  - `public final class RichTitleFinding implements Serializable`, annotated `@JsonInclude(NON_NULL)`:
    - nested enums `Kind { FONT, GLYPH, SCRIPT }` and `Field { FONT, VALUE, NULL_TEXT, STATE_WORD, TOOLTIP, DRIVER, LEADING_DRIVER, RULE }`;
    - getters `getKind()`, `getField()`, `getRule()`, `getFamily()`, `getChars()`, `getMessage()`, plus `equals`/`hashCode`;
    - factories `font(Field field, String rule, String family)`, `glyph(Field field, String rule, String family, String chars)`, `script(Field field, String message)`.
  - `public final class RichTitleChecks` (static only):
    - `public static final int[] POINTER_CHARS` (Global Constraints);
    - `public record Result(Map<String, List<RichTitleFinding>> runs, String missingTitleFont)`;
    - `public static Result check(RichTitle rt, VSCompositeFormat titleFormat, RunTranslator tr, FontProbe probe)`. Map keys are run ids; runs without findings are absent. `missingTitleFont` is null unless missing.

**Rules for `check`:**
- The inherited font is `RichTitleResolver.font(run, fmt, false)` for a run with no own font. It is checked once: when missing, `missingTitleFont` is `font.getName()`.
- **Runs** are `rt.getRuns()`, hidden ones included. Text and badge runs are checked as below. INFO symbols are checked only for TOOLTIP. Other symbols are never checked.
- **Font findings,** in this order:
  - the run's own font (`getFont()` non-null) when missing → `font(FONT, null, name)`;
  - each rule of `getHighlightGroup().getRules()` with a non-null font that is missing → `font(RULE, ruleName, name)`.
- **Glyph texts by field:**
  - `VALUE`: `RichTitleText.runText(run, fmt, tr)`, plus, when the design value (`getValue().getDValue()`) starts with `=`, every quoted string literal in it. Quotes are `'…'` and `"…"`, a backslash escapes the next character, and an unclosed string runs to the end.
  - `NULL_TEXT`: `RichTitleLocalization.nullText(run, tr)`.
  - `STATE_WORD`: badges with `isShowStateWord()` only; `ruleWord(run, name, tr)` for each rule name.
  - `TOOLTIP`: INFO symbols, and only with `rt.isInfoFootnote()`; `tooltipText(symbol, tr)`.
- **Fonts for glyph texts:**
  - the run's effective font `RichTitleResolver.font(run, fmt, false)` → findings with `rule == null`;
  - each rule's own non-null font → findings with `rule` set;
  - for TOOLTIP, the footnote font (title format font, else `new StyleFont(StyleFont.DEFAULT_FONT_FAMILY, Font.BOLD, 11)`).
  - A missing font is skipped.
- **Chars:** for each (font, field) pair, one finding holding the distinct undrawable code points of all its texts, in order, without the ignored characters.
  - A VALUE finding also leaves out pointer characters that appear in the design value when it doesn't start with `=`, or in its quoted strings when it does (C4 as refined in the design).
  - No finding for empty chars.

- [ ] **Step 1: Write the failing tests.** Use a fake probe: `missing` = a set of names; `cannot` = a map from name to a set of code points.

`RichTitleChecksTest`:
- `ownFontMissing`: run font `Lato` is missing → `[font(FONT, null, "Lato")]` for that run.
- `missingFontSkipsGlyphs` (Review Focus 4): the same run shows `Revenue ▲ ★`, and the fake also says Lato can't draw ▲ ★ → only the font finding.
- `titleFontMissingOnce`: the title format font `Roboto` is missing; three runs have no own font and Roboto "can't draw" `★`, one run showing `★`. Result: `missingTitleFont` is `Roboto`, and no run has a finding.
- `ruleFontMissing`: rule `Behind` with font `Lato` missing → `font(RULE, "Behind", "Lato")`.
- `valueGlyphs`: literal `Revenue → 12% ★` under Roboto, which can't draw → ★ → `glyph(VALUE, null, "Roboto", "→★")`.
- `pointerCharsLeftOut`:
  - literal `Revenue ▲ 12% ★` → chars `★`;
  - `$(v) ▲` → no finding;
  - `=Text1.value` whose runtime value (`setRValue`) is `▲ 5%` → chars `▲`;
  - `=x > 0 ? '▲' : '★'` with runtime `▲` → chars `★`.
- `nullTextStateWordsAndTooltip`:
  - null text `★ none` → NULL_TEXT;
  - a badge with state word on and rules `Better`, `★ Top` → STATE_WORD chars `★`; with state word off → none;
  - an INFO tooltip `★ note` with `infoFootnote` true → TOOLTIP, under the footnote font's family; with it false → none.
- `ruleFontGlyphs`: run font `Arial` draws all; rule `Behind` font `Roboto` can't draw ★; text `★` → `glyph(VALUE, "Behind", "Roboto", "★")`.
- `ignoredCharacters` (Review Focus 2): text `a\u200Db\uFE0F c\u00A0d\nx\t` with a probe that can't draw any of those characters → no finding. `=Text1.value` with runtime `🔺\uFE0F` under a font that can't draw both → chars `🔺` (one code point).
- `hiddenRunsAndSymbols`: a run hidden by "hide when empty" (null value) is still checked; an UP symbol with a missing font gives nothing.

`FontProbeTest` (`java2d()`; the font is `Font.createFont(TRUETYPE_FONT, …)` from the classpath resource `inetsoft/web/resources/css/font/lato-regular-webfont.ttf`, not registered):
- `isMissing(lato)` is false;
- `isMissing(new Font("NoSuchFontXyz", PLAIN, 12))` is true;
- `SansSerif` is false;
- `undrawable(lato, "Revenue ▲ 12% ★ •")` is `[0x25B2, 0x2605]`.

- [ ] **Step 2: Run to verify they fail:** `./mvnw -o test -pl core -Dtest="RichTitleChecksTest,FontProbeTest"`. Expected: compilation failure.
- [ ] **Step 3: Implement** the interfaces and rules above.
- [ ] **Step 4: Run to verify they pass**, each class alone, then `-Dtest="RichTitle*Test"`.
- [ ] **Step 5: Commit:** `Feature #83691, rich title checks find missing fonts and characters exports can't draw`

### Task 3: The preview carries findings, script errors and the missing title font (C11, §5.1.4, §5.1.5, §5.2)

**Files:**
- Modify in DR:
  - `RichTitleEvaluation.java`;
  - `RichTitleDialogService.java` (`preview0` 113-176, `runPreviews` 358-369);
  - `RichTitleRunPreview.java` (add `findings`);
  - `RichTitlePreviewModel.java` (add `missingTitleFont`, `altTextError`).
- Modify: `web/projects/portal/src/app/vsobjects/dialog/rich-title/rich-title-draft.ts`. Add `RichTitleFinding` (Global Constraints shape) and `findings?: RichTitleFinding[]` on `RichTitleRunPreview`. Add `missingTitleFont?: string` and `altTextError?: string` on `RichTitlePreviewModel`.
- Test: `RichTitleDialogServiceTest`; create DR `RichTitleEvaluationMessageTest.java` (`@Tag("core")`, no Spring).

**Interfaces:**
- Consumes: Task 2 `RichTitleChecks.check`, `FontProbe`, `RichTitleFinding`.
- Produces:
  - `RichTitleEvaluation.evaluate(ViewsheetSandbox box, VSAssembly assembly, List<DynamicValue> values, RichTitle rt, Map<DynamicValue, String> failures)`. A failing value puts `scriptMessage(ex)` into `failures` (identity map; `""` when there is no message). A null map is allowed. The existing 4-argument `evaluate` delegates with null.
  - `static String scriptMessage(Throwable ex)`:
    - Read the message of `ex.getCause()` when `ex`'s message starts with `Script execution error` and there is a cause; otherwise read `ex`'s own message.
    - Take its first non-blank line, trimmed. Over 200 characters, cut to 200 and add `…`.
    - When `ex`'s message holds a line starting with `To fix: `, add a space and that line.
    - With no message at all, return null.
  - `RichTitleRunPreview.getFindings()`: `List<RichTitleFinding>`, `@JsonInclude(NON_NULL)`, null when empty.
  - `RichTitlePreviewModel.getMissingTitleFont()` and `getAltTextError()`, both `@JsonInclude(NON_NULL)`. `altTextError` is `""` for a failure without a message.
  - `RichTitleDialogService`: package-private `void setFontProbe(FontProbe probe)`; the field defaults to `FontProbe.java2d()`.
  - `preview0`:
    - build `RunTranslator tr = copy.getRunTranslator()` once and pass it to `flatten`, `sentence` and the checks;
    - evaluate with a failures map;
    - after `setRuns`, attach findings: `check(rich, titleFormat, tr, probe)` per run id, then one `script(field, message)` per failure (`message` null for `""`).
    - The failure's field comes from identity with the run's objects: `TextRun.getValue()` → VALUE, `TitleRun.getDriver()` → DRIVER, `BadgeRun.getLeadingDriver()` → LEADING_DRIVER, `SymbolRun.getTooltip()` → TOOLTIP. `rich.getAltText()` → `altTextError`. Other values (rule thresholds) are not reported.
    - The whole step sits in one `try`/`catch(Exception)` that logs at debug, so the preview stands without findings.

- [ ] **Step 1: Write the failing tests**

`RichTitleEvaluationMessageTest.scriptMessages` (Review Focus 3, using `new Exception(wrapperText, new Exception(causeText))`):
- the wrapper `Script execution error in assembly: Chart1\nTo fix: Define it.\nScript failed:\nReferenceError: "x" is not defined.` with that cause gives `ReferenceError: "x" is not defined. To fix: Define it.`;
- a cause with `line1\nline2` gives `line1`;
- a 300-character message gives 200 characters plus `…`;
- no message anywhere gives null;
- a plain exception `boom` gives `boom`.

`RichTitleDialogServiceTest`:
- `aFailingExpressionReportsItsError` (fixture of `aFailingExpressionShowsItsNullText`):
  - a text run `=nosuch.value` → one `SCRIPT`/`VALUE` finding whose message contains `nosuch` and not `Script execution error`;
  - a symbol whose driver is `=nosuch2.value` → `SCRIPT`/`DRIVER`;
  - `altText` `=nosuch3.value` → `altTextError` non-null;
  - a working run → no findings.
- `aMissingTitleFontIsNoted`: give the chart's title format the font `NoSuchFontXyz` (as `theTitleBackgroundComesFirst` sets the title format) → `missingTitleFont` is `NoSuchFontXyz`. With a run font `NoSuchFontXyz` → that run has `font(FONT, null, "NoSuchFontXyz")`.
- `aThrowingCheckLeavesThePreview`: `setFontProbe` with a probe whose methods throw → the preview has its title and runs, no findings and a null `missingTitleFont`.
- `aCleanTitleHasNoFindingsInItsJson`: a one-run literal title in `SansSerif` → the preview JSON (`new ObjectMapper().writeValueAsString`) has no `findings`, `missingTitleFont` or `altTextError` key.

- [ ] **Step 2: Run to verify they fail:** `./mvnw -o test -pl core -Dtest=RichTitleEvaluationMessageTest`, then `-Dtest=RichTitleDialogServiceTest`. Expected: compilation failure.
- [ ] **Step 3: Implement** the interfaces above and the TS types.
- [ ] **Step 4: Run to verify they pass**, plus `-Dtest="RichTitle*Test,ChartRichTitle*Test"`.
- [ ] **Step 5: Commit:** `Feature #83691, rich title preview carries font, character and script findings`

### Task 4: The Text-value list (C7, §5.2)

**Files:**
- Create in DR: `RichTitleTextValue.java` (`name`, `label`, `hidden`; Serializable, getters and setters)
- Modify in DR: `RichTitleDialogService.java` (new method), `RichTitleDialogController.java` (new GET)
- Modify: `rich-title-draft.ts` (add `RichTitleTextValue { name: string; label: string; hidden: boolean }`)
- Test: `RichTitleDialogServiceTest`

**Interfaces (produces):**
- `@ClusterProxyMethod(WorksheetEngine.CACHE_NAME) public List<RichTitleTextValue> getTextValues(@ClusterProxyKey String runtimeId, String objectId, Principal principal)`. It returns an empty list unless the assembly is a marked chart (`getMarkedChart`). Otherwise it returns `textValues(chart's own viewsheet, rvs)`.
- `static List<RichTitleTextValue> textValues(Viewsheet vs, RuntimeViewsheet rvs)` takes every `OutputVSAssembly` of `vs.getAssemblies()` (not recursive) whose `ScalarBindingInfo` has:
  - a non-empty table and column;
  - and either an aggregate other than None (an `=` or `$(…)` aggregate counts), or a column that is an aggregate calc field.

  Each entry has `name` = assembly name, `label` = `VSUtil.getBindingDescription(info, rvs)` and `hidden` = design visibility `false`/`hide`. Entries are sorted by name, case-insensitive.
- `@GetMapping("/api/composer/vs/rich-title/text-values/{objectId}/**")` with `@RemainingPath String runtimeId`, as `getModel` does.

- [ ] **Step 1: Write the failing tests.** Call `textValues(vs, null)` on a `Viewsheet` built in the test. Add assemblies with `vs.addAssembly`. Bind with `setTableName`, `setColumnValue` and `setAggregateValue`, and hide with `setVisibleValue`.
- `textValuesListOneAggregateOutputs`:
  - Text3 with `Sum(Amount)` gives `Text3`/`Sum(Amount)`/false;
  - Gauge1 with `Average(Qty)`, hidden (`setVisibleValue("hide")`) gives hidden true;
  - Text4 with aggregate `none` is absent;
  - Text5 with no binding is absent;
  - Text6 with aggregate `$(agg)` is listed;
  - the order is by name.
- `aCalcFieldOutputIsListed`: Text7 bound to an aggregate calc field (`vs.addCalcField(table, ref)` with `setBaseOnDetail(false)`) and aggregate `none` is listed.
- `outputsInsideAnEmbeddedViewsheetAreNot`: a Text inside an embedded viewsheet assembly is absent.
- `anUnmarkedChartHasNoTextValues`: `getTextValues` on the unmarked fixture chart is empty.

- [ ] **Step 2: Run to verify they fail:** `./mvnw -o test -pl core -Dtest=RichTitleDialogServiceTest`. Expected: compilation failure.
- [ ] **Step 3: Implement.** The generated `RichTitleDialogServiceProxy` picks up the new method on build.
- [ ] **Step 4: Run to verify they pass.**
- [ ] **Step 5: Commit:** `Feature #83691, rich title dialog lists the outputs bound to one aggregate`

### Task 5: Browser checks: triangles, literals, quoted strings, traps and warning text (Q4, Q5, Q8, C4, C5, C8)

**Files:**
- Create: `web/projects/portal/src/app/vsobjects/dialog/rich-title/rich-title-checks.ts` and `rich-title-checks.spec.ts`

**Interfaces (produces):**
- `POINTER_UP: ReadonlySet<number>` and `POINTER_DOWN: ReadonlySet<number>` (code points).
- `isLiteralValue(value: string | null): boolean` (Global Constraints).
- `quotedStrings(expression: string): string[]`: the contents of `'…'` and `"…"` literals, honouring backslash escapes and skipping `//` and `/* */` comments outside strings.
- `type PointerAction = "convert" | "split" | "leading" | "auto" | null`.
- `interface PointerNote { kind: "pointer" | "expression"; up: boolean; chars: string; action: PointerAction; capped: boolean; badgeNote: boolean }`.
- `pointerNote(cell: RichTitleCellDraft, run: RichTitleRunDraft): PointerNote | null`:
  - text and badge runs only, else null;
  - `chars` holds the distinct triangles in order; `up` is the first triangle's direction;
  - a value starting with `=` whose quoted strings hold a triangle → kind `expression`, action `auto`, `capped` when the cell already has 12 runs;
  - a value with `$(` → kind `pointer`, action null;
  - a literal text run that is only triangles and whitespace → `convert`; else `split`. `capped` when the cell's run count after the fix (Task 6 rule) would pass 12;
  - a literal badge whose first non-whitespace code point is a triangle and whose `shape` is empty → `leading`. Any other badge with a triangle → action null and `badgeNote` true.
  - No triangle → null.
- `type TrapKind = "aggregate" | "sumif"`; `trapNotes(expression: string | null): TrapKind[]`:
  - Only for text starting with `=`. Calls are searched outside strings and comments; a name counts only as a whole identifier not preceded by `.`.
  - `aggregate`: a call of `average count countDistinct first last max median min mode nthLargest nthMostFrequent nthSmallest product pthPercentile sum` with a quoted string among its arguments after the first.
  - `sumif`: any `sumif(` call. Each kind at most once.
- `hasClientNotes(run: RichTitleRunDraft): boolean`: true when a pointer note exists or any of `value`, `driver`, `leadingDriver`, `tooltip` has trap notes. A cell is not needed: the cap doesn't matter.
- `findingText(finding: RichTitleFinding): string`: the Global Constraints font, glyph (one or several by code-point count) or script line.
- `pointerText(note: PointerNote): string`; `trapText(kind: TrapKind): string`.

- [ ] **Step 1: Write the failing tests** in `rich-title-checks.spec.ts`:
- `detectsEveryTriangle`: each of the 14 code points is found, with its direction.
- `emojiCountsOnce` (Review Focus 2): `"🔺\uFE0F 5%"` gives `chars` `🔺` and action `split`.
- `casesAndActions`, one row per spec §5.3 case:
  - `▲` → `convert`; `▲ ▼` → `convert`; `Revenue ▲ 12%` → `split`;
  - a badge `▲ 12%` with no shape → `leading`; with a shape → null + `badgeNote`; a badge `12% ▲` → null + `badgeNote`;
  - `='▲'` → `expression`/`auto`; `$(v) ▲` → `pointer`/null; `Revenue` → null.
- `capped`: a split needing 3 new runs in a cell of 10 runs is `capped`; in a cell of 9 it is not.
- `quotedStringsSkipCommentsAndEscapes`: `='a\'b' + "c" // 'd'` gives `["a'b", "c"]`.
- `traps`:
  - `=sum(Orders, 'Amount', 'x > 1')` → `["aggregate"]`;
  - `=sum(Orders['Amount'])` → `[]`;
  - `=Math.max(a, 'b')` → `[]`;
  - `=CALC.sum(a, 'b')` → `[]`;
  - `='sum(a, "b")'` → `[]`;
  - `=sumif(a, 'x', b)` → `["sumif"]`;
  - `sum(a, 'b')` (no `=`) → `[]`.
- `findingTexts`: one glyph char, several chars, a missing font, a script message, and a script finding without a message, each giving its exact Global Constraints text.

- [ ] **Step 2: Run to verify they fail:** `npx ng test portal --include="**/rich-title-checks.spec.ts" --watch=false`. Expected: FAIL (module missing).
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run to verify they pass**; eslint the new file.
- [ ] **Step 5: Commit:** `Feature #83691, rich title dialog spots typed triangles and expression traps`

### Task 6: The one-click pointer fix (Q5, §5.3)

**Files:**
- Modify: `web/projects/portal/src/app/vsobjects/dialog/rich-title/rich-title-draft-ops.ts`
- Test: `rich-title-draft-ops.spec.ts`

**Interfaces:**
- Consumes: Task 5 `pointerNote`, `POINTER_UP`, `POINTER_DOWN`; existing `newRunId`, `convertRun`, `RICH_TITLE_CAPS`; `insertDirectionSymbol` (rule-ops).
- Produces: `useDirectionSymbol(draft: RichTitleDraft, cell: RichTitleCellDraft, run: RichTitleRunDraft): RichTitleRunDraft | null`. It returns the run to select after the fix, or null when nothing changed (no action, or capped).
  - **`convert` and `split`.** Cut the value into pieces in order: text, then triangle (a U+FE0F right after a triangle belongs to it). Whitespace touching a triangle is dropped, and empty text pieces are dropped.
    - The original run object becomes the first text piece. With no text piece it becomes the first triangle: `convertRun(run, "symbol")`, `shape` UP/DOWN, `value` `""`, `nullText`/`format` null; its font, foreground, rules, driver and id stay.
    - Each other triangle is a new symbol: `newRunId`, `shape` UP/DOWN, the run's foreground and driver, `font` a copy of the run's (null stays null), rules copied with `background` and `font` null.
    - Each other text piece is a JSON copy of the original run with a new id, its own value and `breakBefore` false.
    - Only the first piece keeps the run's `breakBefore`; every later piece gets false.
    - "Hide when empty" stays on, for the converted run and the new symbols, only when the run has its own non-blank `driver`.
    - The result replaces the run in place in `cell.runs`. The return value is the first symbol.
  - **`leading`.** Remove the first triangle (and its U+FE0F) and the whitespace after it from `value`, set `shape` to UP/DOWN, and return the run.
  - **`auto`.** Return `insertDirectionSymbol(draft, cell, run)` (null when the cell is full).

- [ ] **Step 1: Write the failing tests:**
- `onlyATriangleConverts`: `▲` with font, foreground `tone:good`, one rule and driver `=d` becomes, in the same object and id, a symbol UP keeping font, foreground, rule and driver; `hideWhenEmpty` is kept.
- `aConvertedRunWithoutADriverDropsHideWhenEmpty`: the same run with no driver has `hideWhenEmpty` false afterwards.
- `splitKeepsTheHeadAndCopiesTheTail`: `Revenue ▲ 12%` with `breakBefore` true, `valueRun` true and a format gives three runs:
  - the original (`Revenue`, `breakBefore` true);
  - a symbol UP (new id, `breakBefore` false, font copied, rules without background or font);
  - text `12%` (new id, same format, `valueRun` true, `breakBefore` false).
  The return value is the symbol.
- `aTextRunStartingWithATriangle`: `▲ 12%` with `breakBefore` true gives a new UP symbol (`breakBefore` true), then the original object (`12%`, same id, `breakBefore` false).
- `mixedDirectionsSplitInOrder` (Review Focus 1): `Rev▲12%▼3` gives text `Rev`, UP, `12%`, DOWN, `3`, all with distinct ids. With 9 other runs in the cell, the result is null and the cell is unchanged.
- `aLeadingTriangleBecomesTheLeadingSymbol`: the badge `▼ 3 pts` becomes `3 pts` with `shape` DOWN.
- `emojiFixReplacesBothCodePoints`: `🔺\uFE0F 5%` leaves `5%` and one UP symbol, with no stray U+FE0F.
- `anExpressionGetsAnAutoSymbolBefore`: `='▲'` gives an AUTO symbol before the run.

- [ ] **Step 2: Run to verify they fail:** `npx ng test portal --include="**/rich-title-draft-ops.spec.ts" --watch=false`.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run to verify they pass**, plus `--include="**/rich-title-*.spec.ts"`; eslint changed files.
- [ ] **Step 5: Commit:** `Feature #83691, rich title dialog turns typed triangles into up/down symbols`

### Task 7: The run pane shows the warnings and helps with expressions (Q6, Q7, Q8, C6, §5.4-5.6)

**Files:**
- Modify: `rich-title-run-pane.component.html`, `rich-title-run-pane.component.ts`
- Create: `rich-title-run-pane.component.scss` (add `styleUrls`)
- Test: `rich-title-run-pane.component.spec.ts`

**Interfaces:**
- Consumes: Tasks 3-6 (`RichTitleFinding`, `RichTitleTextValue`, `pointerNote`, `trapNotes`, `findingText`, `pointerText`, `trapText`, `useDirectionSymbol`).
- Produces, on `RichTitleRunPane`:
  - `@Input() findings: RichTitleFinding[] = []` (the selected run's preview findings);
  - `@Input() textValues: RichTitleTextValue[] = []`;
  - `@Input() objectId: string`;
  - `@Output() selectRun = new EventEmitter<{ run: RichTitleRunDraft, focus: boolean }>()`;
  - `fieldFindings(field: string): RichTitleFinding[]` returns findings with that field and no rule;
  - `fixPointer(): void` calls `useDirectionSymbol`, emits `changed`, then `selectRun` with the returned run, `focus` true for action `auto`;
  - `useTextValue(field: "value" | "driver" | "leadingDriver", name: string): void` sets `"=" + name + ".value"` through `setValue`/`setDriver`/`setLeadingDriver`.

**Placement (C6), each line in a `rich-title-field-note` under its field:**
- Value: VALUE findings, the pointer or expression note with its button (or cap note), the trap notes of `run.value`, and the link row.
- When empty: NULL_TEXT.
- Font: FONT.
- Driven by: LEADING_DRIVER findings, the trap notes and the link row.
- Driver: DRIVER findings, the trap notes and the link row.
- Show state word: STATE_WORD.
- Tooltip: TOOLTIP findings and its trap notes.
- The link row is "Use a Text value ▾" (an inline list of buttons under the link; picking closes it; the empty text when the list is empty) · "Expression tips" / "Hide tips". The tips block's open state is a pane field, so it survives run changes and is not stored.
- `[assemblyName]="objectId"` goes on the three `dynamic-combo-box`es, and `editTooltip` sets `dialog.assemblyName = this.objectId` (§5.6).
- `@for (owner of [run]; track owner)` becomes `track owner.id` (NG0956).

- [ ] **Step 1: Write the failing tests:**
- `findingsShowUnderTheirFields`: findings VALUE glyph, FONT, NULL_TEXT and DRIVER script each render under their field (query by the field's id, then its next `.rich-title-field-note`), with the `findingText` wording. A finding with `rule` doesn't show here.
- `thePointerButtonFixesAndSelects`: value `Revenue ▲ 12%`, click `Use the Up symbol` → the cell has three runs, `changed` emitted, `selectRun` emitted with the symbol and `focus` false. With a full cell the cap text shows instead of the button.
- `theExpressionButtonInsertsAnAutoSymbol`: `='▲'` → the button inserts AUTO and `selectRun` has `focus` true.
- `textValueMenu`: text values `Text3 · Sum(Amount)` and `Gauge1 · Average(Qty) (hidden)`; picking Text3 under Value sets `=Text3.value` and emits `changed`; with none, the empty text shows.
- `tipsToggle` and `trapNotes`: `=sum(Orders, 'Amount', 'x')` committed as the driver shows the aggregate trap under Driver.
- `formulaEditorGetsTheChart`: the value combo's `assemblyName` is the `objectId`; `editTooltip` sets `assemblyName`.

- [ ] **Step 2: Run to verify they fail:** `npx ng test portal --include="**/rich-title-run-pane.component.spec.ts" --watch=false`.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run to verify they pass**, plus `--include="**/rich-title-*.spec.ts"`; eslint.
- [ ] **Step 5: Commit:** `Feature #83691, rich title run pane shows its warnings and expression help`

### Task 8: The dialog: "!" marks, the title-font note, the Text-value fetch; highlight and title panes (Q6, C6, C12, §5.5, NG0956)

**Files:**
- Modify: `rich-title-dialog.component.{html,ts,scss}`, `rich-title-highlight-pane.component.{html,ts}`, `rich-title-title-pane.component.{html,ts}`
- Test: `rich-title-dialog.component.spec.ts`, `rich-title-highlight-pane.component.spec.ts`, `rich-title-title-pane.component.spec.ts`

**Interfaces:**
- Consumes: Tasks 3-7.
- Produces:
  - **Dialog.**
    - `textValues: RichTitleTextValue[] = []`, fetched in `ngOnInit` from `../api/composer/vs/rich-title/text-values/` + `Tool.encodeURIPath(objectId)` + `/` + `Tool.byteEncode(runtimeId)`, with the tones' headers and `catchError` → `[]`. Both entry paths open this component, so both fetch.
    - `hasWarnings(run): boolean` = the run's preview findings are non-empty, or `hasClientNotes(run)`.
    - Each structure entry with warnings shows `<span class="rich-title-run-mark" aria-hidden="true">!</span>` after its label, plus the visually hidden text, and its button gets the title (Global Constraints).
    - `preview?.missingTitleFont` → a `rich-title-preview-note` with the title-font text, placed after the `scriptNote` note.
    - The run pane gets `[findings]="previewOf(sel.run)?.findings || []"`, `[textValues]`, `[objectId]` and `(selectRun)`. On `selectRun` the dialog finds the cell holding the run, calls `selectRun(cell, run)`, and when `focus` is set focuses it as `addAndSelect` does (`runPane.focusValue()` after change detection).
  - **Highlight pane.** `@Input() findings: RichTitleFinding[] = []`, bound as `[findings]="previewOf(sel.run)?.findings || []"`. Under the selected rule's font row it shows `findingText` of each finding whose `rule === selected.name`. The `@for (owner of [rule]; track owner)` becomes `track ruleKey(owner)`, where `ruleKey` gives each rule object its own number from a `WeakMap` (unique per object), so the font pane is still re-created for another rule.
  - **Title pane.** `@Input() altTextError: string | null = null`, bound as `[altTextError]="preview?.altTextError ?? null"`. A non-null value shows the script line under Spoken sentence (`""` → `The expression failed.`).

- [ ] **Step 1: Write the failing tests:**
- Dialog:
  - `fetchesTextValuesOnOpen`: one GET to the text-values URI; the list reaches the run pane.
  - `marksRunsWithWarnings`: a preview finding on run `a` and a typed `▲` on run `b` mark both; a clean run `c` has no mark.
  - `notesAMissingTitleFont`: the title-font note text with family `Roboto`.
  - `selectRunFocuses`: an emitted `selectRun` with `focus` true selects that run and focuses its driver.
- Highlight pane: `ruleFindingsShowUnderTheRuleFont`: a rule `Behind` with a FONT/RULE finding shows the font text only while `Behind` is selected. `theFontPaneIsRecreatedPerRule` keeps the slice 2 R12 assertion.
- Title pane: `showsTheSpokenSentenceError`.

- [ ] **Step 2: Run to verify they fail:** `npx ng test portal --include="**/rich-title-{dialog,highlight-pane,title-pane}.component.spec.ts" --watch=false`.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run to verify they pass**, plus `--include="**/rich-title-*.spec.ts"`; eslint.
- [ ] **Step 5: Commit:** `Feature #83691, rich title dialog marks runs with warnings and notes a missing title font`

### Task 9: Underline and strike-through on screen (Q10, s1 M6)

**Files:**
- Modify: RT `ResolvedRun.java`; `web/projects/portal/src/app/vsobjects/model/rich-title-model.ts` (`RichTitleRunModel.decoration?: string`); `web/projects/portal/src/app/vsobjects/objects/title/vs-rich-title.component.html` (the badge-text span ~67-74 and the text span ~79-85)
- Test: `ResolvedRunJsonTest`, `vs-rich-title.component.spec.ts`

**Interfaces (produces):**
- `@JsonInclude(NON_NULL) public String getDecoration()` on `ResolvedRun`. It is computed from the stored font as `Common.drawString` reads it: a `StyleFont` with `StyleFont.UNDERLINE` in `getStyle()` gives `underline`, with `STRIKETHROUGH` gives `line-through`, with both gives `underline line-through`. Otherwise it is null. No constructor changes.
- `[style.text-decoration]="run.decoration"` on both spans.

- [ ] **Step 1: Write the failing tests:**
- `ResolvedRunJsonTest.decoration`: a run built with `new StyleFont("SansSerif", Font.PLAIN | StyleFont.UNDERLINE, 12)` serializes `"decoration":"underline"`; with strike-through `"line-through"`; with both, both. A plain `Font` has no `decoration` key.
- `vs-rich-title`: a run model with `decoration: "underline"` renders `text-decoration: underline`; a badge likewise.

- [ ] **Step 2: Run to verify they fail:** `./mvnw -o test -pl core -Dtest=ResolvedRunJsonTest`; `npx ng test portal --include="**/vs-rich-title.component.spec.ts" --watch=false`.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run to verify they pass**, plus `-Dtest="VSChartModelRichTitleTest,SetChartAreasCommandJsonTest,VSChartModelTitleLaneTest"`.
- [ ] **Step 5: Commit:** `Feature #83691, rich title draws underline and strike-through on screen`

### Task 10: Accessibility Shift+Tab out of a chart stays in step (Q10, s6 F1)

**Files:**
- Modify: `web/projects/portal/src/app/vsobjects/objects/chart/vs-chart.component.ts` (`focusInfoButton` 1179-1203)
- Test: `vs-chart.component.spec.ts` (227-300)

**Interfaces (produces):** when focus leaves the chart and one of its info buttons holds DOM focus, focus moves to `chartContainer.nativeElement.closest(".viewer-root")` with `{ preventScroll: true }`. Without such an ancestor (composer, preview), the button is blurred as today.

- [ ] **Step 1: Write the failing test** `leavingTheChartHandsFocusToTheViewer`: the container sits inside `<div class="viewer-root" tabindex="0">`. With an info button focused, `SHIFT_TAB` with `focused` `List1` → `document.activeElement` is the viewer root. The existing blur test stays, without a viewer root.
- [ ] **Step 2: Run to verify it fails:** `npx ng test portal --include="**/vs-chart.component.spec.ts" --watch=false`.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run to verify it passes.**
- [ ] **Step 5: Commit:** `Feature #83691, accessibility Shift+Tab out of a chart leaves focus with the viewer`

### Task 11: Verification and the live hand check

**Files:** none changed unless a check fails (then a fix wave per the SDD protocol).

- [ ] **Step 1: Core.**
  - Run a clean `./mvnw -o clean test-compile -pl core` first.
  - Then one run of:
    - slice 7's Task 15 Step 1 list (`docs/superpowers/plans/2026-12-14-chart-rich-title-s7-lifecycle.md`: the slice 6 set, the byte checks and the guards);
    - slice 7's new classes `ViewsheetInfoLocalMapTest`, `ViewsheetCheckpointLocalMapTest`, `RichTitleResolverTranslationTest`, `VSAssemblyInfoHandlerRichTitleLocalizationTest`, `RichTitleRenameTest`, `AssetWSDependencyTransformerRichTitleTest`, `RichTitleSeriesSyncTest`, `RichTitleScriptScanTest`, `ChartVSAssemblyRichTitleStateTest`, plus `BookmarkChromeResolutionTest`;
    - this slice's new classes.
  - Run `RuntimeViewsheetDefaultBookmarkTest` with `-Dsurefire.groups=slow`.
  - Expected: 0 failures; record counts. Every class must report run > 0. A `GeneratedScriptDefinitionsTest`/`EditorNamesMatchRuntimeTest` failure from a stale tern-annotations jar is not slice related; say so with evidence.
- [ ] **Step 2: xml-formats.** Install core into the private repo, then run `RichTitleOfficeExportTest` (handoff §12 flags). Expected: 9/0.
- [ ] **Step 3: Web.** Full portal `CI=true npx ng test portal --watch=false`. Expected: slice 7's 3576 passed plus this slice's new tests, 0 failed. Eslint every changed `.ts` file.
- [ ] **Step 4: Hand check on :18380**, in parallel with the final whole-branch review.
  - Setup:
    - Follow the handoff §12 server procedure: ports, `jcmd`, `ListAgents`, private yaml, own PIDs only.
    - Template: `E:/Temp/rich-title-s7-2026-12-14/handcheck/handcheck-brief.md`. Fixtures go in a new `Rich Title S8/` folder.
    - Record and restore every setting changed on the private home: its `fonts/` folder and EM fonts.
    - Each check has a plain-title chart beside it, which must not change (0 px, byte-equal model JSON).
  - Fonts:
    - a run font the server lacks, then the same font present through the private home's `fonts/`;
    - the title font missing (no Roboto at JVM start);
    - the font picker with an EM font uploaded under a label that differs from its file family: the label is listed and works with no warning; the file family is not listed.
  - Characters: ▲ ▼ → ★ typed and produced by an expression. Every export (PNG, SVG, PDF, Excel, PPT, HTML, print) shows the box the warning names. Record the print layout's behaviour for the same glyph (Q1).
  - Pointer and expressions:
    - each pointer action (convert, split, badge leading, expression + Auto) and the cap;
    - "Use a Text value", including a hidden output, and the tips;
    - both traps typed, and a failing expression;
    - the formula editor's Tables node and `this` members, before and after.
  - Screen:
    - underline and strike-through on screen against an export;
    - the Shift+Tab fix;
    - light and dark, and the three densities.
  - Watch: whether any S8 fixture's PDF export shows an empty plot (slice 7 observation).
- [ ] **Step 5:** One fix wave if needed, then a scoped re-review and a live re-check. Archive the SDD workspace to `E:/Temp/rich-title-s8-2026-12-14/sdd-archive/`. Then the whole-feature review (`f4c812106a..HEAD`, most capable model) before any push (Q10).
