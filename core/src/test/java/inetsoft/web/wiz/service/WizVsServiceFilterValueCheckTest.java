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
package inetsoft.web.wiz.service;

import inetsoft.report.composition.execution.VSAQuery;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.ColumnSelection;
import inetsoft.uql.asset.ColumnRef;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.schema.XSchema;
import inetsoft.web.wiz.model.ApplyWarning;
import inetsoft.web.wiz.model.VisualizationConditionModel.*;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mockito;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A base filter leaf whose VALUE cannot be a value of the column's type, or whose EXPRESSION cannot
 * be evaluated, used to be applied with the call reporting "Filter applied" while the chart went
 * empty or kept every row. The checks refuse what can never work, and disclose what was adjusted
 * or may not evaluate, naming the column and the value or expression.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class }, initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class WizVsServiceFilterValueCheckTest {
   private static ColumnSelection cols() {
      ColumnSelection sel = new ColumnSelection();
      add(sel, "ORDER_DATE", XSchema.DATE);
      add(sel, "SHIPPED", XSchema.TIME_INSTANT);
      add(sel, "PRODUCT_NAME", XSchema.STRING);
      add(sel, "PRICE", XSchema.DOUBLE);
      add(sel, "ACTIVE", XSchema.BOOLEAN);
      return sel;
   }

   private static void add(ColumnSelection sel, String name, String type) {
      ColumnRef col = new ColumnRef(new AttributeRef(null, name));
      col.setDataType(type);
      sel.addAttribute(col);
   }

   private static ConditionNode leaf(String field, String operation, Object... values) {
      return typedLeaf(field, operation, "VALUE", values);
   }

   private static ConditionNode typedLeaf(String field, String operation, String valueType,
                                     Object... values)
   {
      List<ValueSpec> specs = new ArrayList<>();

      for(Object value : values) {
         specs.add(new ValueSpec(valueType, value, null));
      }

      return new ConditionLeaf(null, new ConditionSpec(field, null, null, null, null, false,
         operation, null, specs));
   }

   private static List<ConditionNode> check(List<ApplyWarning> warnings, ConditionNode... nodes) {
      return WizVsService.checkBaseConditionValues(List.of(nodes), cols(), warnings);
   }

   private static IllegalArgumentException refused(ConditionNode node) {
      return assertThrows(IllegalArgumentException.class,
         () -> check(new ArrayList<>(), node));
   }

   private static Object valueOf(ConditionNode node) {
      return ((ConditionLeaf) node).getCondition().getValues().get(0).getValue();
   }

   @Test
   void nonDateLiteralOnDateColumnIsRefusedForEqualAndLessThan() {
      for(String op : new String[] { "EQUAL_TO", "LESS_THAN", "BETWEEN" }) {
         IllegalArgumentException e = refused(leaf("ORDER_DATE", op, "not a date"));

         assertTrue(e.getMessage().contains("ORDER_DATE"));
         assertTrue(e.getMessage().contains("not a date"));
      }
   }

   @Test
   void impossibleCalendarDateIsRefused() {
      IllegalArgumentException e = refused(leaf("ORDER_DATE", "EQUAL_TO", "2026-02-30"));

      assertTrue(e.getMessage().contains("ORDER_DATE"));
      assertTrue(e.getMessage().contains("2026-02-30"));
      refused(leaf("ORDER_DATE", "LESS_THAN", "2026-02-30"));
   }

   @Test
   void numberOnDateColumnIsRefused() {
      assertTrue(refused(leaf("ORDER_DATE", "EQUAL_TO", 5)).getMessage().contains("ORDER_DATE"));
   }

   @Test
   void validDateShapesAreAccepted() {
      List<ApplyWarning> warnings = new ArrayList<>();
      List<ConditionNode> nodes = new ArrayList<>();

      for(String field : new String[] { "ORDER_DATE", "SHIPPED" }) {
         for(String value : new String[] {
            "2026-01-01", "2026-01-01 00:00:00", "2026-01-01T00:00:00", "$(p)", "", "{d '2026-01-01'}" })
         {
            nodes.add(leaf(field, "GREATER_THAN", value));
         }
      }

      nodes.add(leaf("SHIPPED", "GREATER_THAN", "{ts '2026-01-01 00:00:00'}"));
      List<ConditionNode> out = WizVsService.checkBaseConditionValues(nodes, cols(), warnings);

      assertSame(nodes, out);
      assertTrue(warnings.isEmpty());
   }

   @Test
   void dateInOnStringColumnIsRefusedAndOnDateColumnAccepted() {
      IllegalArgumentException e = refused(leaf("PRODUCT_NAME", "DATE_IN", "Last month"));

      assertTrue(e.getMessage().contains("PRODUCT_NAME"));
      assertTrue(e.getMessage().contains("DATE_IN"));

      List<ConditionNode> nodes = List.of(leaf("ORDER_DATE", "DATE_IN", "Last month"));
      assertSame(nodes, WizVsService.checkBaseConditionValues(nodes, cols(), new ArrayList<>()));
   }

   @Test
   void numberOnStringColumnIsSentAsTextWithWarning() {
      List<ApplyWarning> warnings = new ArrayList<>();
      List<ConditionNode> out = check(warnings, leaf("PRODUCT_NAME", "EQUAL_TO", 5));

      assertEquals("5", valueOf(out.get(0)));
      assertEquals(1, warnings.size());
      assertTrue(warnings.get(0).getOption().contains("PRODUCT_NAME"));
      assertTrue(warnings.get(0).getReason().contains("PRODUCT_NAME"));
      assertTrue(warnings.get(0).getReason().contains("5"));
   }

   @Test
   void booleanOnNumericColumnAndNumberOnBooleanColumnAreRefused() {
      assertTrue(refused(leaf("PRICE", "EQUAL_TO", true)).getMessage().contains("PRICE"));
      assertTrue(refused(leaf("ACTIVE", "EQUAL_TO", 1)).getMessage().contains("ACTIVE"));
   }

   @Test
   void matchingTypesAndStringsAreLeftAlone() {
      List<ConditionNode> nodes = List.of(
         leaf("PRICE", "GREATER_THAN", 1000), leaf("PRICE", "GREATER_THAN", "1000"),
         leaf("PRODUCT_NAME", "EQUAL_TO", "Widget"), leaf("ACTIVE", "EQUAL_TO", true),
         leaf("PRICE", "GREATER_THAN", "$(min)"));
      List<ApplyWarning> warnings = new ArrayList<>();

      assertSame(nodes, WizVsService.checkBaseConditionValues(nodes, cols(), warnings));
      assertTrue(warnings.isEmpty());
   }

   @Test
   void leafInsideGroupIsChecked() {
      ConditionNode group = new ConditionGroup(null,
         List.of(leaf("ORDER_DATE", "EQUAL_TO", "not a date")));

      assertTrue(refused(group).getMessage().contains("ORDER_DATE"));
   }

   @Test
   void aggregateAndBucketedLeavesAndMissingTypesAreNotJudged() {
      ConditionNode aggregate = new ConditionLeaf(null, new ConditionSpec("ORDER_DATE", "Max", null,
         null, null, false, "EQUAL_TO", null, List.of(new ValueSpec("VALUE", "x", null))));
      ConditionNode bucketed = new ConditionLeaf(null, new ConditionSpec("ORDER_DATE", null, null,
         null, "YEAR", false, "EQUAL_TO", null, List.of(new ValueSpec("VALUE", "2026", null))));
      List<ConditionNode> nodes = List.of(aggregate, bucketed, leaf("UNKNOWN_COL", "EQUAL_TO", 5));

      assertSame(nodes, WizVsService.checkBaseConditionValues(nodes, cols(), new ArrayList<>()));
      assertSame(nodes, WizVsService.checkBaseConditionValues(nodes, new ColumnSelection(), null));
   }

   private static ViewsheetSandbox box() {
      return Mockito.mock(ViewsheetSandbox.class, Mockito.RETURNS_DEEP_STUBS);
   }

   private static void checkExpression(String exp, WizVsService.ConditionExpressionEvaluator ev,
                                       List<ApplyWarning> warnings)
   {
      WizVsService.checkConditionExpressions(
         List.of(typedLeaf("PRICE", "GREATER_THAN", "EXPRESSION", exp)), box(), ev, warnings);
   }

   @Test
   void expressionThatDoesNotCompileIsRefusedNamingFieldAndExpression() {
      IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
         () -> checkExpression("1 +* 2", (exp, b) -> {
            throw new Exception("Script error: unexpected token");
         }, new ArrayList<>()));

      assertTrue(e.getMessage().contains("PRICE"));
      assertTrue(e.getMessage().contains("1 +* 2"));
      assertTrue(e.getMessage().contains("does not compile"));
   }

   @Test
   void expressionThatThrowsIsAWarning() {
      List<ApplyWarning> warnings = new ArrayList<>();
      checkExpression("throw new Error('boom')",
         (exp, b) -> new VSAQuery.ExpressionResult("Error: boom", null), warnings);

      assertEquals(1, warnings.size());
      assertTrue(warnings.get(0).getReason().contains("PRICE"));
      assertTrue(warnings.get(0).getReason().contains("throw new Error('boom')"));
      assertTrue(warnings.get(0).getReason().contains("boom"));
   }

   @Test
   void expressionThatEvaluatesToNaNIsAWarning() {
      List<ApplyWarning> warnings = new ArrayList<>();
      checkExpression("NaN", (exp, b) -> new VSAQuery.ExpressionResult(null, null), warnings);

      assertEquals(1, warnings.size());
      assertTrue(warnings.get(0).getReason().contains("PRICE"));
      assertTrue(warnings.get(0).getReason().contains("NaN"));
      assertTrue(warnings.get(0).getReason().contains("no value"));
   }

   @Test
   void expressionThatEvaluatesToANumberHasNoWarning() {
      List<ApplyWarning> warnings = new ArrayList<>();
      checkExpression("1000", (exp, b) -> new VSAQuery.ExpressionResult(null, 1000), warnings);

      assertTrue(warnings.isEmpty());
   }

   @Test
   void expressionReadingAnUnsetParameterHasNoNullWarning() {
      List<ApplyWarning> warnings = new ArrayList<>();
      checkExpression("parameter.minPrice",
         (exp, b) -> new VSAQuery.ExpressionResult(null, null), warnings);

      assertTrue(warnings.isEmpty());
   }

   @Test
   void expressionInsideGroupIsCheckedAndNoSandboxSkips() {
      ConditionNode group = new ConditionGroup(null,
         List.of(typedLeaf("PRICE", "GREATER_THAN", "EXPRESSION", "bad")));

      assertThrows(IllegalArgumentException.class, () -> WizVsService.checkConditionExpressions(
         List.of(group), box(), (exp, b) -> {
            throw new Exception("syntax");
         }, new ArrayList<>()));
      WizVsService.checkConditionExpressions(List.of(group), null, (exp, b) -> {
         throw new Exception("syntax");
      }, new ArrayList<>());
   }
}
