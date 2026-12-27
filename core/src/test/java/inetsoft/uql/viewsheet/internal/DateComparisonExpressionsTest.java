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
package inetsoft.uql.viewsheet.internal;

import inetsoft.test.*;
import inetsoft.uql.XCondition;
import inetsoft.uql.asset.ExpressionValue;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.DynamicValue2;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import org.graalvm.polyglot.Context;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.*;
import java.util.function.Consumer;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class DateComparisonExpressionsTest {
   @ParameterizedTest
   @CsvSource(delimiter = '|', quoteCharacter = '^', value = {
      "=this.dateComparison.label()             | true",
      "=dateComparison.change('a')              | true",
      "=Chart1.dateComparison.label()           | true",
      "=Other.dateComparison.label()            | false",
      "=Other.dateComparison.label() + this.dateComparison.label() | true",
      "='dateComparison'                        | false",
      "dateComparison                           | false"
   })
   void aValueUsesTheComparisonOfItsOwnChart(String value, boolean own) {
      assertEquals(own, DateComparisonExpressions.uses(new DynamicValue2(value, XSchema.STRING),
                                                       "Chart1"));
   }

   @Test
   void buildsTheThreeValues() {
      assertEquals("=this.dateComparison.label()", DateComparisonExpressions.labelValue());
      assertEquals("=this.dateComparison.change('Sum(Sales)')",
                   DateComparisonExpressions.changeValue("Sum(Sales)"));
      assertEquals("=this.dateComparison.percentChange('Sum(Sales)')",
                   DateComparisonExpressions.percentChangeValue("Sum(Sales)"));
   }

   static Stream<String> oddNames() {
      return Stream.of(
         "Sum(Sales)", "Sum(Bob's \"best\")", "Sum(a\\b)", "Sum(ends\\)", "Sum(a]b['c'])",
         "Sum(売上高)", "Sum(Umsätze €)", "Sum($(Price) $1)", "Sum(a\nb\r\nc\td)",
         "Sum(a\u2028b\u2029c\u0001)", "Sum(// not a comment)", "Sum(/* x */)", "Sum(`${x}`)",
         "Sum(😀)", "'", "\\", "\\u0041", "Sum(]]>)", "Sum(</script>)");
   }

   @ParameterizedTest
   @MethodSource("oddNames")
   void theEngineReadsTheNameBack(String name) {
      assertEquals(name, argument(DateComparisonExpressions.changeValue(name)));
      assertEquals(name, argument(DateComparisonExpressions.percentChangeValue(name)));
   }

   @ParameterizedTest
   @MethodSource("oddNames")
   void anOddNameIsFoundAndReplaced(String name) {
      for(String next : List.of("Average(x)", "It's\\a\n\"new\" one")) {
         assertEquals(DateComparisonExpressions.changeValue(next),
                      DateComparisonExpressions.renameMeasures(
                         DateComparisonExpressions.changeValue(name), null, Map.of(name, next)));
      }

      assertEquals(DateComparisonExpressions.changeValue(name),
                   DateComparisonExpressions.renameMeasures(
                      DateComparisonExpressions.changeValue("Average(x)"), null,
                      Map.of("Average(x)", name)));
   }

   static Stream<Consumer<RichTitle>> places() {
      return Stream.of(
         title -> add(title, new TextRun("r1", USE)),
         title -> add(title, new BadgeRun("r1", USE)),
         title -> {
            TextRun run = new TextRun("r1", "x");
            run.setDriver(USE);
            add(title, run);
         },
         title -> {
            BadgeRun run = new BadgeRun("r1", "x");
            run.setLeadingDriver(USE);
            add(title, run);
         },
         title -> {
            SymbolRun run = new SymbolRun("r1", SymbolShape.AUTO);
            run.setDriver(USE);
            add(title, run);
         },
         title -> {
            SymbolRun run = new SymbolRun("r1", SymbolShape.INFO);
            run.setTooltipValue(USE);
            add(title, run);
         },
         title -> add(title, new ProgressRun("r1", USE, "10")),
         title -> add(title, new ProgressRun("r1", "10", USE)),
         title -> {
            ProgressRun run = new ProgressRun("r1", "10", "20");
            run.setDriver(USE);
            add(title, run);
         },
         title -> {
            TextRun run = new TextRun("r1", "x");
            run.setHighlightGroup(rules(USE.substring(1)));
            add(title, run);
         },
         title -> {
            CellBox box = new CellBox();
            box.setDriver(USE);
            // the driver is saved only with rules
            box.setHighlightGroup(rules("1"));
            title.getCells().get(0).setBox(box);
         },
         title -> {
            CellBox box = new CellBox();
            box.setHighlightGroup(rules(USE.substring(1)));
            title.getCells().get(0).setBox(box);
         },
         title -> title.setAltTextValue(USE));
   }

   @ParameterizedTest
   @MethodSource("places")
   void everyPlaceIsFoundRenamedAndKept(Consumer<RichTitle> place) throws Exception {
      RichTitle title = title();
      assertFalse(DateComparisonExpressions.uses(title));
      place.accept(title);
      assertTrue(DateComparisonExpressions.uses(title));

      // an assembly's name inside every part of the call
      for(String name : List.of("date", "change", "this", "Sales", "Sum", "e")) {
         String before = xml(title);
         DateComparisonExpressions.keepCalls(
            title, () -> title.renameDepended(name, "Other", new Viewsheet()));
         assertEquals(before, xml(title), name);
      }

      assertTrue(DateComparisonExpressions.renameColumn(title, "Chart1", "Sales", "Amount"));
      assertTrue(xml(title).contains("change('Sum(Amount)')"));
      assertFalse(xml(title).contains("Sales"));
      assertFalse(DateComparisonExpressions.renameColumn(title, "Chart1", "Sales", "Amount"));

      assertTrue(DateComparisonExpressions.renameMeasures(
         title, "Chart1", Map.of("Sum(Amount)", "Average(Amount)")));
      assertTrue(xml(title).contains("change('Average(Amount)')"));
   }

   @Test
   void aRunIsAskedAlone() {
      SymbolRun symbol = new SymbolRun("r1", SymbolShape.INFO);
      symbol.setTooltipValue(USE);
      assertTrue(DateComparisonExpressions.uses(symbol));
      assertFalse(DateComparisonExpressions.uses(new TextRun("r2", "=Text1.value")));
      assertFalse(DateComparisonExpressions.uses((TitleRun) null));
      assertFalse(DateComparisonExpressions.uses((RichTitle) null));
      assertTrue(DateComparisonExpressions.uses(new DynamicValue2(USE, XSchema.STRING)));
      assertFalse(DateComparisonExpressions.uses(new DynamicValue2(null, XSchema.STRING)));
   }

   @ParameterizedTest
   @ValueSource(strings = {
      "=dateComparison.label()", "=Chart2.dateComparison.label()", "=this['dateComparison'].label()",
      "=this[\"dateComparison\"].label()", "=var d = this.dateComparison; d.label()",
      "=`Sales ${this.dateComparison.label()}`", "=with(this) { dateComparison.label() }",
      "=viewsheet['Chart1'].dateComparison.change('Sum(Sales)')" })
   void everyWayToWriteItCounts(String value) {
      assertTrue(DateComparisonExpressions.uses(new DynamicValue2(value, XSchema.STRING)));
   }

   @ParameterizedTest
   @ValueSource(strings = {
      "dateComparison", "this.dateComparison.label()", "$(dateComparison)",
      "=this.dateComparisonEnabled", "=mydateComparison.label()", "=$dateComparison", "=1", "" })
   void otherValuesDoNotCount(String value) {
      assertFalse(DateComparisonExpressions.uses(new DynamicValue2(value, XSchema.STRING)));
   }

   @Test
   void aValueWrittenByAScriptIsNotAnExpression() {
      RichTitle title = title();
      add(title, new TextRun("r1", USE));
      add(title, new TextRun("r2", "x"));
      title.overrideRun("r1", TitleProperty.VALUE, 1.0);
      title.overrideRun("r2", TitleProperty.VALUE, USE);

      assertTrue(DateComparisonExpressions.uses(title), "the stored title keeps its design");
      assertTrue(DateComparisonExpressions.uses(title.getRun("r1")));
      assertFalse(DateComparisonExpressions.uses(title.getRun("r2")));
      assertFalse(DateComparisonExpressions.uses(title.runtimeTitle()));
      assertEquals(USE, ((TextRun) title.runtimeTitle().getRun("r2")).getValue()
         .getRuntimeValue(true));
   }

   @Test
   void onlyTheNamedArgumentIsRenamed() {
      String script = "=// change('Sum(Sales)')\n" +
         "var s = \"dateComparison.change('Sum(Sales)')\"; /['\"]/.test(s);\n" +
         "`${ { a: this . dateComparison /* x */ . change( 'Sum(Sales)' ) }.a } 'Sum(Sales)'` + " +
         "dateComparison['percentChange'](\"Sum(Sales)\", 1) + data['Sum(Sales)'] + " +
         "this.dateComparison.change('Sum(Sales Tax)') + this.dateComparison.change('Sum(' + x)";
      String expected = "=// change('Sum(Sales)')\n" +
         "var s = \"dateComparison.change('Sum(Sales)')\"; /['\"]/.test(s);\n" +
         "`${ { a: this . dateComparison /* x */ . change( 'Sum(It\\'s)' ) }.a } 'Sum(Sales)'` + " +
         "dateComparison['percentChange'](\"Sum(It's)\", 1) + data['Sum(Sales)'] + " +
         "this.dateComparison.change('Sum(Sales Tax)') + this.dateComparison.change('Sum(' + x)";

      assertEquals(expected,
                   DateComparisonExpressions.renameColumn(script, null, "Sales", "It's"));
   }

   @Test
   void columnsAreRenamedInsideAnyAggregate() {
      assertEquals("=this.dateComparison.change('WeightedAverage(Price, Qty)')",
                   DateComparisonExpressions.renameColumn(
                      "=this.dateComparison.change('WeightedAverage(Price, Quantity)')", null,
                      "Quantity", "Qty"));
      assertEquals("=this.dateComparison.change('Margin 2')",
                   DateComparisonExpressions.renameColumn(
                      "=this.dateComparison.change('Margin')", null, "Margin", "Margin 2"));
      assertEquals("this.dateComparison.change('Sum(b)')",
                   DateComparisonExpressions.renameColumn(
                      "this.dateComparison.change('Sum(a)')", null, "a", "b"));
      assertNull(DateComparisonExpressions.renameColumn((String) null, null, "a", "b"));
   }

   @ParameterizedTest
   @CsvSource(delimiter = '|', quoteCharacter = '^', value = {
      "$(Agg)(Sales)            | $(Agg)(Total)",
      "$(Agg)($(Sales))         | $(Agg)($(Sales))",
      "$(Sales)(Cost, Sales)    | $(Sales)(Cost, Total)",
      "Sum($(Sales))            | Sum($(Sales))",
      "First($(Pick), Sales)    | First($(Pick), Total)",
      "=a ? b : c(Sales)        | =a ? b : c(Total)",
      "$(Sales)                 | $(Sales)"
   })
   void aColumnIsRenamedNextToAnInput(String name, String renamed) {
      assertEquals(DateComparisonExpressions.changeValue(renamed),
                   DateComparisonExpressions.renameColumn(
                      DateComparisonExpressions.changeValue(name), null, "Sales", "Total"));
   }

   @Test
   void oneExpressionKeepsItsCalls() {
      assertEquals("New.a + New.dateComparison.change('x Old', New)",
                   DateComparisonExpressions.keepCalls(
                      "Old.a + Old.dateComparison.change('x Old', Old)",
                      text -> text.replace("Old", "New")));
      assertEquals("New", DateComparisonExpressions.keepCalls("Old", text -> "New"));
      assertNull(DateComparisonExpressions.keepCalls((String) null, text -> text));
   }

   @Test
   void measuresSwapNames() {
      assertEquals("=this.dateComparison.change('B') - this.dateComparison.change('A')",
                   DateComparisonExpressions.renameMeasures(
                      "=this.dateComparison.change('A') - this.dateComparison.change('B')", null,
                      Map.of("A", "B", "B", "A")));
   }

   @Test
   void anotherChartsCallsKeepTheirMeasure() {
      String script = "=Chart1.dateComparison.change('A') + Chart2.dateComparison.change('A') + " +
         "x.this.dateComparison.change('A') + f().dateComparison.change('A')";
      Map<String, String> renames = Map.of("A", "B");

      assertEquals(script, DateComparisonExpressions.renameMeasures(script, null, renames));
      assertEquals(script.replace("Chart1.dateComparison.change('A')",
                                  "Chart1.dateComparison.change('B')"),
                   DateComparisonExpressions.renameMeasures(script, "Chart1", renames));
   }

   @Test
   void anAssemblyRenameReachesWhatIsAroundTheCalls() {
      RichTitle title = title();
      add(title, new TextRun("r1", "=Sales.value + Sales.dateComparison.change('Sum(Sales)') + " +
         "this.dateComparison.change(Sales.selectedObject)"));
      add(title, new TextRun("r2", "=Sales.value"));

      DateComparisonExpressions.keepCalls(
         title, () -> title.renameDepended("Sales", "Revenue", new Viewsheet()));

      assertEquals("=Revenue.value + Revenue.dateComparison.change('Sum(Sales)') + " +
                      "this.dateComparison.change(Revenue.selectedObject)",
                   ((TextRun) title.getRun("r1")).getValue().getDValue());
      assertEquals("=Revenue.value", ((TextRun) title.getRun("r2")).getValue().getDValue());
   }

   @Test
   void theScriptRenameAloneLeavesTheMeasureOfACall() {
      RichTitle title = title();
      add(title, new TextRun("r1", USE));
      title.renameDepended("Sales", "Revenue", new Viewsheet());
      // the component renamer leaves a string that names no component (#85073)
      assertEquals(USE, ((TextRun) title.getRun("r1")).getValue().getDValue());
   }

   @Test
   void aFailedRenameKeepsTheExpressions() {
      RichTitle title = title();
      add(title, new TextRun("r1", USE));

      assertThrows(IllegalStateException.class,
                   () -> DateComparisonExpressions.keepCalls(title, () -> {
                      throw new IllegalStateException();
                   }));
      assertEquals(USE, ((TextRun) title.getRun("r1")).getValue().getDValue());

      List<String> ran = new ArrayList<>();
      DateComparisonExpressions.keepCalls(null, () -> ran.add("x"));
      assertEquals(1, ran.size());
   }

   @ParameterizedTest
   @ValueSource(strings = {
      "='dateComparison", "=this.dateComparison.change('Sum(", "=`${this.dateComparison.change('A'",
      "=dateComparison[", "=dateComparison['change'", "=dateComparison.", "=/dateComparison",
      "=/*dateComparison", "=dateComparison.change('a\\", "=['dateComparison']", "=}dateComparison{" })
   void brokenScriptsAreLeftAlone(String script) {
      assertEquals(script, DateComparisonExpressions.renameColumn(script, "Chart1", "x", "y"));
      RichTitle title = title();
      add(title, new TextRun("r1", script));
      DateComparisonExpressions.keepCalls(title, () -> { });
      assertEquals(script, ((TextRun) title.getRun("r1")).getValue().getDValue());
   }

   // what the script engine passes to the function
   private static Object argument(String value) {
      try(Context context = Context.newBuilder("js").option("engine.WarnInterpreterOnly", "false")
         .build())
      {
         String stub = "this.dateComparison = { change: m => m, percentChange: m => m }; ";
         return context.eval("js", stub + value.substring(1)).asString();
      }
   }

   private static RichTitle title() {
      RichTitle title = new RichTitle();
      title.getColumns().add(new TitleColumn(TitleColumn.Width.FILL, TitleColumn.Align.START));
      title.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
      title.getCells().add(new TitleCell(0, 0));
      return title;
   }

   private static void add(RichTitle title, TitleRun run) {
      title.getCells().get(0).getRuns().add(run);
   }

   private static RunHighlightGroup rules(String threshold) {
      ExpressionValue value = new ExpressionValue();
      value.setType(ExpressionValue.JAVASCRIPT);
      value.setExpression(threshold);
      RunHighlightGroup group = new RunHighlightGroup();
      group.addHighlight("Hot", RichTitleRuleFixtures.rule("Hot", XSchema.DOUBLE,
                                                           XCondition.GREATER_THAN, value));
      return group;
   }

   private static String xml(RichTitle title) {
      java.io.StringWriter text = new java.io.StringWriter();
      java.io.PrintWriter writer = new java.io.PrintWriter(text);
      title.writeXML(writer);
      writer.flush();
      return text.toString();
   }

   private static final String USE = "=this.dateComparison.change('Sum(Sales)')";
}
