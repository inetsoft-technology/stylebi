/*
 * This file is part of StyleBI.
 * Copyright (C) 2026  InetSoft Technology
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
package inetsoft.web.wiz.script;

import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.uql.asset.Assembly;
import inetsoft.uql.asset.SourceInfo;
import inetsoft.uql.erm.ExpressionRef;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.TextInputVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.TextVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.web.wiz.pairing.EditorContext;
import inetsoft.web.wiz.pairing.JoinSession;
import inetsoft.web.wiz.pairing.PairingException;
import inetsoft.web.wiz.pairing.SheetType;
import inetsoft.web.wiz.pairing.WizAgentTestSupport;
import inetsoft.web.wiz.script.model.ScriptTargetInfo;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@WizAgentTestSupport
class ScriptReadServiceTest {
   private final ScriptReadService service = new ScriptReadService();

   private static ScriptTargetInfo find(List<ScriptTargetInfo> all, String kind, String assembly) {
      return all.stream()
         .filter(t -> t.kind().equals(kind))
         .filter(t -> assembly == null ? t.assembly() == null : assembly.equals(t.assembly()))
         .findFirst()
         .orElseThrow(() -> new AssertionError(
            "no target for kind=" + kind + " assembly=" + assembly + " in " + all));
   }

   /** A viewsheet with init/load text, a chart (main script only) and a text (main + onClick). */
   private static RuntimeViewsheet runtime() {
      ViewsheetInfo vsInfo = new ViewsheetInfo();
      vsInfo.setOnInit("a = 1");
      vsInfo.setOnLoad("");
      vsInfo.setScriptEnabled(true);

      ChartVSAssembly chart = mock(ChartVSAssembly.class);
      ChartVSAssemblyInfo chartInfo = new ChartVSAssemblyInfo();
      chartInfo.setScript("chart()");
      chartInfo.setScriptEnabled(true);
      when(chart.getName()).thenReturn("Chart1");
      when(chart.getVSAssemblyInfo()).thenReturn(chartInfo);

      TextVSAssembly text = mock(TextVSAssembly.class);
      TextVSAssemblyInfo textInfo = new TextVSAssemblyInfo();
      textInfo.setScript("");
      textInfo.setOnClick("go()");
      textInfo.setScriptEnabled(false);
      when(text.getName()).thenReturn("Text1");
      when(text.getVSAssemblyInfo()).thenReturn(textInfo);

      Viewsheet vs = mock(Viewsheet.class);
      when(vs.getViewsheetInfo()).thenReturn(vsInfo);
      when(vs.getAssemblies()).thenReturn(new Assembly[]{ chart, text });

      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.getViewsheet()).thenReturn(vs);
      return rvs;
   }

   @Test
   void everyTargetCarriesAnIdThatDecodesBackToItself() throws Exception {
      for(ScriptTargetInfo info : service.list(runtime())) {
         ScriptTarget back = ScriptTarget.fromId(info.id());
         assertEquals(info.kind(), back.kind().wireName(), info.toString());
         assertEquals(info.assembly(), back.assemblyName(), info.toString());
      }
   }

   @Test
   void namesTheKindsRatherThanTheDelimitedString() {
      List<ScriptTargetInfo> all = service.list(runtime());

      assertEquals("viewsheetOnInit", find(all, "viewsheetOnInit", null).kind());
      assertEquals("assembly:Chart1", find(all, "assemblyMain", "Chart1").target(),
                   "the v1 string stays, so an old plugin still reads what it expects");
   }

   @Test
   void reportsRunsWhenSoTheCallerNeedNotGuess() {
      List<ScriptTargetInfo> all = service.list(runtime());

      assertEquals("once, at viewsheet initialization",
                   find(all, "viewsheetOnInit", null).runsWhen());
      assertEquals("on every refresh", find(all, "viewsheetOnLoad", null).runsWhen());
      assertEquals("each time the assembly renders",
                   find(all, "assemblyMain", "Chart1").runsWhen());
      assertEquals("on user click", find(all, "assemblyOnClick", "Text1").runsWhen());
   }

   /**
    * The shared-enable-flag footgun, made explicit. onInit and onLoad share one viewsheet flag;
    * an assembly's main and onClick scripts share one assembly flag. Disabling "the onClick"
    * silently disables the assembly's main script too.
    */
   @Test
   void reportsWhichEnableFlagEachTargetShares() {
      List<ScriptTargetInfo> all = service.list(runtime());

      assertEquals("viewsheet", find(all, "viewsheetOnInit", null).enableScope());
      assertEquals("viewsheet", find(all, "viewsheetOnLoad", null).enableScope());
      assertEquals("assembly:Text1", find(all, "assemblyOnClick", "Text1").enableScope());
      assertEquals("assembly:Text1", find(all, "assemblyMain", "Text1").enableScope());
   }

   @Test
   void distinguishesHasScriptFromEnabled() {
      List<ScriptTargetInfo> all = service.list(runtime());

      assertTrue(find(all, "viewsheetOnInit", null).hasScript());
      assertFalse(find(all, "viewsheetOnLoad", null).hasScript(), "onLoad text is empty");
      assertTrue(find(all, "assemblyOnClick", "Text1").hasScript());
      assertFalse(find(all, "assemblyOnClick", "Text1").enabled(), "Text1's flag is off");
   }

   @Test
   void omitsOnClickForAssembliesThatCannotHaveOne() {
      List<ScriptTargetInfo> all = service.list(runtime());

      assertTrue(all.stream().noneMatch(
                    t -> "assemblyOnClick".equals(t.kind()) && "Chart1".equals(t.assembly())),
                 "charts have no onClick: " + all);
   }

   @Test
   void everyTargetIsHostedOnTheViewsheet() {
      assertTrue(service.list(runtime()).stream().allMatch(t -> "viewsheet".equals(t.hostSheet())));
   }

   @Test
   void advertisesOnlyTheKindsThisServerCanActuallyServe() {
      assertEquals(2, ScriptGrammar.VERSION);
      // G2 Task 8 gave worksheetExpression/worksheetCondition real Locations (served by
      // WorksheetScriptService), so they now belong in this list alongside calcField.
      // worksheetConditionValue (stylebi#4654's second review, finding 1) is the same story.
      // vsConditionValue and dynamicValue (Bug #80459) are served by the draft-push path of the
      // viewsheet script API. worksheetVariableDefault, vsHyperlinkExpression and
      // worksheetSqlQuery are the three draft-only dialog kinds added last in that bug.
      assertEquals(List.of("viewsheetOnInit", "viewsheetOnLoad", "assemblyMain", "assemblyOnClick",
                           "calcField", "worksheetExpression", "worksheetCondition",
                           "worksheetConditionValue", "vsConditionValue", "dynamicValue",
                           "worksheetVariableDefault", "vsHyperlinkExpression",
                           "worksheetSqlQuery"),
                   ScriptGrammar.supportedKinds());
   }

   private static CalculateRef calc(String name, String expression, boolean sql,
                                    boolean baseOnDetail)
   {
      ExpressionRef inner = new ExpressionRef();
      inner.setName(name);
      inner.setExpression(expression);
      // baseOnDetail is constructor-only; CalculateRef exposes no setter for it.
      CalculateRef ref = new CalculateRef(baseOnDetail);
      ref.setDataRef(inner);
      ref.setSQL(sql);
      return ref;
   }

   /** A viewsheet whose Query1 carries one JS calc field. */
   private static RuntimeViewsheet runtimeWithCalcField() {
      CalculateRef calc = calc("Margin", "field['PRICE'] - field['COST']", false, true);

      ChartVSAssemblyInfo info = new ChartVSAssemblyInfo();
      info.setSourceInfo(new SourceInfo(SourceInfo.ASSET, null, "Query1"));
      info.setScript("");
      ChartVSAssembly chart = mock(ChartVSAssembly.class);
      when(chart.getName()).thenReturn("Chart1");
      when(chart.getVSAssemblyInfo()).thenReturn(info);

      ViewsheetInfo vsInfo = new ViewsheetInfo();
      vsInfo.setScriptEnabled(true);
      Viewsheet vs = mock(Viewsheet.class);
      when(vs.getViewsheetInfo()).thenReturn(vsInfo);
      when(vs.getAssemblies()).thenReturn(new Assembly[]{ chart });
      when(vs.getCalcFields("Query1")).thenReturn(new CalculateRef[]{ calc });

      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.getViewsheet()).thenReturn(vs);
      return rvs;
   }

   @Test
   void listsCalcFieldsAlongsideTheScriptTargets() {
      ScriptTargetInfo calc = service.list(runtimeWithCalcField()).stream()
         .filter(t -> "calcField".equals(t.kind()))
         .findFirst()
         .orElseThrow(() -> new AssertionError("no calcField target emitted"));

      assertEquals("Query1", calc.assembly(), "the TABLE, for this kind");
      assertEquals("Margin", calc.name());
      assertEquals("per row, when the field is evaluated", calc.runsWhen());
      assertTrue(calc.hasScript());
      assertNull(calc.target(), "a calc field has no legacy string form");
   }

   @Test
   void aCalcFieldsLabelSaysItIsAFieldOnATableNotAnAssemblyScript() {
      ScriptTargetInfo calc = service.list(runtimeWithCalcField()).stream()
         .filter(t -> "calcField".equals(t.kind())).findFirst().orElseThrow();

      assertTrue(calc.label().contains("Margin") && calc.label().contains("Query1"),
                 "label should name both: " + calc.label());
   }

   @Test
   void everyNonCalcTargetStillReportsANullName() {
      assertTrue(service.list(runtimeWithCalcField()).stream()
                    .filter(t -> !"calcField".equals(t.kind()))
                    .allMatch(t -> t.name() == null));
   }

   @Test
   void calcFieldIsAdvertisedAsServableWithoutEditingScriptGrammar() {
      assertTrue(ScriptGrammar.supportedKinds().contains("calcField"));
      assertTrue(ScriptGrammar.supportedKinds().contains("worksheetExpression"),
                 "worksheetExpression is servable (via WorksheetScriptService) since G2 Task 8");
   }

   /**
    * {@link ScriptReadService#read} is scoped to a {@code RuntimeViewsheet} — a worksheet
    * expression/condition column has no such representation, so this must fail loud (naming
    * where to go instead) rather than silently matching nothing, the same hazard CALC_FIELD's
    * addition hit in this package before.
    */
   @Test
   void readRefusesAWorksheetExpressionTargetWithARedirect() {
      PairingException ex = assertThrows(PairingException.class,
         () -> service.read(runtime(), ScriptTarget.of(
            ScriptTarget.Kind.WORKSHEET_EXPRESSION, "Query1", "Margin")));
      assertTrue(ex.getMessage().contains("worksheet-level"), ex.getMessage());
   }

   /**
    * Two calc fields on one table that differ in BOTH reported flags: Margin is JavaScript over
    * detail rows, TaxRate is SQL over aggregated rows. A fixture where both fields agree could not
    * tell "reported correctly" from "hardcoded".
    */
   private static RuntimeViewsheet runtimeWithSqlAndJsCalcFields() {
      ChartVSAssemblyInfo info = new ChartVSAssemblyInfo();
      info.setSourceInfo(new SourceInfo(SourceInfo.ASSET, null, "Query1"));
      info.setScript("");
      ChartVSAssembly chart = mock(ChartVSAssembly.class);
      when(chart.getName()).thenReturn("Chart1");
      when(chart.getVSAssemblyInfo()).thenReturn(info);

      ViewsheetInfo vsInfo = new ViewsheetInfo();
      vsInfo.setScriptEnabled(true);
      Viewsheet vs = mock(Viewsheet.class);
      when(vs.getViewsheetInfo()).thenReturn(vsInfo);
      when(vs.getAssemblies()).thenReturn(new Assembly[]{ chart });
      when(vs.getCalcFields("Query1")).thenReturn(new CalculateRef[]{
         calc("Margin", "field['PRICE'] - field['COST']", false, true),
         calc("TaxRate", "PRICE * 0.2", true, false),
      });

      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.getViewsheet()).thenReturn(vs);
      return rvs;
   }

   private static ScriptTargetInfo calcNamed(List<ScriptTargetInfo> all, String name) {
      return all.stream()
         .filter(t -> "calcField".equals(t.kind()) && name.equals(t.name()))
         .findFirst()
         .orElseThrow(() -> new AssertionError("no calcField named " + name + " in " + all));
   }

   /**
    * The flag that stops an agent rewriting a SQL expression as JavaScript. {@code PRICE * 0.2}
    * and {@code field['PRICE'] - field['COST']} are told apart by this field, not by reading the
    * text — and {@code update_script} writes whatever it is handed, verbatim.
    */
   @Test
   void reportsWhetherACalcFieldIsSqlOrJavaScript() {
      List<ScriptTargetInfo> all = service.list(runtimeWithSqlAndJsCalcFields());

      assertEquals(Boolean.FALSE, calcNamed(all, "Margin").sql(), "Margin is JavaScript");
      assertEquals(Boolean.TRUE, calcNamed(all, "TaxRate").sql(), "TaxRate is SQL");
   }

   @Test
   void reportsWhetherACalcFieldEvaluatesOverDetailRows() {
      List<ScriptTargetInfo> all = service.list(runtimeWithSqlAndJsCalcFields());

      assertEquals(Boolean.TRUE, calcNamed(all, "Margin").baseOnDetail(), "Margin is per-detail");
      assertEquals(Boolean.FALSE, calcNamed(all, "TaxRate").baseOnDetail(),
                   "TaxRate evaluates over aggregated rows");
   }

   /**
    * An ordinary session cannot read_script a calc field, so its current expression has to ride on
    * the list entry -- edit_calc_field replaces the whole formula and the caller must see it first.
    */
   @Test
   void aCalcFieldTargetCarriesItsExpression() {
      List<ScriptTargetInfo> all = service.list(runtimeWithSqlAndJsCalcFields());

      assertEquals("field['PRICE'] - field['COST']", calcNamed(all, "Margin").expression());
      assertEquals("PRICE * 0.2", calcNamed(all, "TaxRate").expression());
   }

   @Test
   void everyNonCalcTargetReportsNoExpression() {
      List<ScriptTargetInfo> others = service.list(runtimeWithSqlAndJsCalcFields()).stream()
         .filter(t -> !"calcField".equals(t.kind()))
         .toList();

      assertFalse(others.isEmpty(), "the fixture must carry non-calc targets to discriminate");
      assertTrue(others.stream().allMatch(t -> t.expression() == null),
                 "expression must be absent: " + others);
   }

   /**
    * Neither flag is meaningful off a calc field, so the other four kinds report null rather than
    * a default that reads as an answer — {@code sql=false} on an onInit script would claim the
    * viewsheet's initializer is "JavaScript, not SQL", which is not a distinction it has.
    */
   @Test
   void everyNonCalcTargetReportsNeitherFlag() {
      List<ScriptTargetInfo> others = service.list(runtimeWithSqlAndJsCalcFields()).stream()
         .filter(t -> !"calcField".equals(t.kind()))
         .toList();

      assertFalse(others.isEmpty(), "the fixture must carry non-calc targets to discriminate");
      assertTrue(others.stream().allMatch(t -> t.sql() == null), "sql must be absent: " + others);
      assertTrue(others.stream().allMatch(t -> t.baseOnDetail() == null),
                 "baseOnDetail must be absent: " + others);
   }

   // -----------------------------------------------------------------------------------------
   // Task 7 — list_script_targets must not roam for a pane-scoped session.
   // -----------------------------------------------------------------------------------------

   private static JoinSession paneSession(EditorContext ctx) {
      return new JoinSession("TOK", "Viewsheet/foo", "alice~;~host-org", SheetType.VIEWSHEET, 0L,
         Long.MAX_VALUE, JoinSession.ConnectionMode.PAIRED, null, null, ctx);
   }

   /**
    * {@code runtime()} carries onInit, onLoad, Chart1's main script (no onClick — charts can't
    * have one), and Text1's main + onClick scripts: five targets in the unscoped list. A session
    * paired to Chart1's own script must see exactly that one, not the other four.
    */
   @Test
   void listDoesNotRoamForAPaneScopedSession() {
      RuntimeViewsheet rvs = runtime();
      List<ScriptTargetInfo> all = service.list(rvs);
      assertTrue(all.size() > 1, "fixture must have more than one target to discriminate: " + all);

      JoinSession pane = paneSession(new EditorContext("assemblyMain", "Chart1", null, null));
      List<ScriptTargetInfo> scoped = service.list(rvs, pane);

      assertEquals(1, scoped.size(), scoped.toString());
      assertEquals("assemblyMain", scoped.get(0).kind());
      assertEquals("Chart1", scoped.get(0).assembly());
   }

   /**
    * The dialog-sibling ruling, visible through the listing: a session paired to Text1's
    * {@code assemblyMain} also lists Text1's {@code assemblyOnClick} (same dialog, same
    * assembly) — but nothing belonging to any other assembly or to the viewsheet itself.
    */
   @Test
   void listIncludesTheDialogSiblingScriptKind() {
      RuntimeViewsheet rvs = runtime();
      JoinSession pane = paneSession(new EditorContext("assemblyMain", "Text1", null, null));
      List<ScriptTargetInfo> scoped = service.list(rvs, pane);

      assertEquals(2, scoped.size(), scoped.toString());
      assertTrue(scoped.stream().allMatch(t -> "Text1".equals(t.assembly())), scoped.toString());
      assertTrue(scoped.stream().anyMatch(t -> "assemblyMain".equals(t.kind())), scoped.toString());
      assertTrue(scoped.stream().anyMatch(t -> "assemblyOnClick".equals(t.kind())),
                 scoped.toString());
   }

   /** A whole-sheet ("Connect to Claude" toolbar) session keeps today's enumerate-everything. */
   @Test
   void listReturnsEverythingForAWholeSheetSession() {
      RuntimeViewsheet rvs = runtime();
      JoinSession wholeSheet = paneSession(null);

      assertEquals(service.list(rvs).size(), service.list(rvs, wholeSheet).size());
   }

   /** Bug #83617: a TextInput's onClick script is the Script tab's onEnter, and says so. */
   @Test
   void textInputOnClickTargetIsNamedAfterItsOnEnterScript() {
      TextInputVSAssembly input = mock(TextInputVSAssembly.class);
      TextInputVSAssemblyInfo inputInfo = new TextInputVSAssemblyInfo();
      inputInfo.setOnClick("go()");
      when(input.getName()).thenReturn("TextInput1");
      when(input.getVSAssemblyInfo()).thenReturn(inputInfo);

      Viewsheet vs = mock(Viewsheet.class);
      when(vs.getViewsheetInfo()).thenReturn(new ViewsheetInfo());
      when(vs.getAssemblies()).thenReturn(new Assembly[]{ input });
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.getViewsheet()).thenReturn(vs);

      ScriptTargetInfo target = find(service.list(rvs), "assemblyOnClick", "TextInput1");

      assertTrue(target.label().contains("onEnter"), target.label());
      assertTrue(target.runsWhen().contains("onEnter"), target.runsWhen());
      assertEquals("TextInput1 onClick", find(service.list(runtime()), "assemblyOnClick", "Text1")
         .label().replace("Text1", "TextInput1"), "a plain Text keeps the onClick wording");
   }
}
