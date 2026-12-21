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
package inetsoft.uql.viewsheet.internal.richtitle;

import inetsoft.report.composition.execution.AssetQuerySandbox;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.Condition;
import inetsoft.uql.ConditionItem;
import inetsoft.uql.ConditionList;
import inetsoft.uql.JunctionOperator;
import inetsoft.uql.VariableTable;
import inetsoft.uql.XCondition;
import inetsoft.uql.asset.ExpressionValue;
import inetsoft.uql.asset.RankingCondition;
import inetsoft.uql.asset.Worksheet;
import inetsoft.uql.schema.UserVariable;
import inetsoft.uql.schema.XSchema;
import inetsoft.util.script.graal.pool.WorksheetScriptEnv;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.ArrayList;
import java.util.List;

import static inetsoft.uql.viewsheet.internal.richtitle.RichTitleRuleFixtures.pair;
import static inetsoft.uql.viewsheet.internal.richtitle.RichTitleRuleFixtures.rule;
import static org.junit.jupiter.api.Assertions.*;

@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class RichTitleMatchTest {
   @AfterEach
   void retireSandboxes() {
      for(AssetQuerySandbox box : boxes) {
         if(box.peekScriptEnv() instanceof WorksheetScriptEnv env) {
            env.retire();
         }
      }

      boxes.clear();
   }

   @Test
   void theSeededPairFollowsTheTable() {
      RunHighlightGroup group = pair(Polarity.HIGHER_BETTER);
      Object[] drivers = { 5, -5, 0, null, Double.NaN, Double.POSITIVE_INFINITY,
                           Double.NEGATIVE_INFINITY, "12.4", "-3", "12.4%", "0.0%", "N/A" };
      String[] names = { "Better", "Worse", null, null, null, null, null, "Better", "Worse",
                         null, null, null };

      for(int i = 0; i < drivers.length; i++) {
         assertEquals(names[i], name(group, drivers[i]), "driver " + drivers[i]);
      }
   }

   @Test
   void higherIsWorseSwapsTheNames() {
      RunHighlightGroup group = pair(Polarity.HIGHER_WORSE);

      assertEquals("Worse", name(group, 5));
      assertEquals("Better", name(group, -5));
   }

   @Test
   void aDateRuleReadsADateOrADateString() {
      RunHighlightGroup group = group(rule("d", XSchema.DATE, XCondition.GREATER_THAN,
                                           java.sql.Date.valueOf("2026-11-01")));

      assertEquals("d", name(group, java.sql.Date.valueOf("2026-12-01")));
      assertEquals("d", name(group, "2026-12-01"));
      assertNull(name(group, java.sql.Date.valueOf("2026-10-01")));
      assertNull(name(group, "soon"));
   }

   @Test
   void aTextRuleComparesText() {
      RunHighlightGroup group = group(rule("t", XSchema.STRING, XCondition.EQUAL_TO, "5"));

      assertEquals("t", name(group, "5"));
      assertEquals("t", name(group, Integer.valueOf(5)));
      assertNull(name(group, "6"));
   }

   @Test
   void theFirstMatchWins() {
      RunHighlightGroup group = group(rule("a", XSchema.DOUBLE, XCondition.GREATER_THAN, 0.0),
                                      rule("b", XSchema.DOUBLE, XCondition.GREATER_THAN, 1.0));

      assertEquals("a", name(group, 5));
   }

   @Test
   void anUnsetVariableIsNoMatch() {
      RunHighlightGroup group = group(rule("v", XSchema.DOUBLE, XCondition.GREATER_THAN, limit()));

      assertNull(name(group, 5, new VariableTable(), null));
      assertEquals("v", name(group, 5, limit(3), null));
      assertNull(name(group, 5, limit(9), null));
   }

   @Test
   void anUnsetVariableDoesNotStopTheNextRule() {
      RunHighlightGroup group = group(rule("a", XSchema.DOUBLE, XCondition.GREATER_THAN, limit()),
                                      rule("b", XSchema.DOUBLE, XCondition.GREATER_THAN, 0.0));

      assertEquals("b", name(group, 5, new VariableTable(), null));
   }

   @Test
   void theStoredRulesAreUntouched() {
      RunHighlightGroup group = group(rule("v", XSchema.DOUBLE, XCondition.GREATER_THAN, limit()));

      assertEquals("v", name(group, 5, limit(3), null));

      Condition stored = (Condition) group.getRules().get(0).getConditionGroup().getXCondition(0);
      assertInstanceOf(UserVariable.class, stored.getValue(0));
      assertEquals("limit", ((UserVariable) stored.getValue(0)).getName());
      assertEquals(XSchema.DOUBLE, stored.getType());
   }

   @Test
   void aRuleThatCannotEvaluateIsSkipped() {
      RankingCondition top = new RankingCondition();
      top.setOperation(XCondition.TOP_N);
      top.setN(3);
      RunHighlight ranking = ruleOf("top", conditionList(top));

      RunHighlight field = rule("field", XSchema.DOUBLE, XCondition.LESS_THAN,
                                RunHighlightGroup.driverRef(XSchema.DOUBLE));

      ConditionList junctionOnly = new ConditionList();
      junctionOnly.append(new JunctionOperator(JunctionOperator.AND, 0));
      RunHighlight malformed = ruleOf("malformed", junctionOnly);

      for(RunHighlight bad : new RunHighlight[] { ranking, field, malformed }) {
         RunHighlightGroup group = group(bad, rule("b", XSchema.DOUBLE, XCondition.GREATER_THAN,
                                                   0.0));
         assertEquals("b", assertDoesNotThrow(() -> name(group, 5)), bad.getName());
      }
   }

   @Test
   void aFailingThresholdExpressionIsNoMatch() {
      // "is not" would hold against the unrun expression
      RunHighlightGroup group = group(rule("x", XSchema.DOUBLE, XCondition.GREATER_THAN,
                                           expression("missingThing.x")),
                                      notEqual("y", expression("missingThing.x")));

      assertNull(name(group, 5, new VariableTable(), sandbox()));
   }

   @Test
   void aNullThresholdExpressionIsNoMatch() {
      RunHighlightGroup group = group(rule("x", XSchema.DOUBLE, XCondition.GREATER_THAN,
                                           expression("null")),
                                      notEqual("y", expression("null")));

      assertNull(name(group, 5, new VariableTable(), sandbox()));
   }

   @Test
   void anExpressionThresholdMatches() {
      RunHighlightGroup group = group(rule("x", XSchema.DOUBLE, XCondition.GREATER_THAN,
                                           expression("1+1")));

      assertEquals("x", name(group, 5, new VariableTable(), sandbox()));
      assertNull(name(group, 1, new VariableTable(), sandbox()));
   }

   @Test
   void anExpressionWithoutAQuerySandboxIsNoMatch() {
      RunHighlightGroup group = group(notEqual("y", expression("2")));

      assertEquals("y", name(group, 5, new VariableTable(), sandbox()));
      assertNull(name(group, 5, new VariableTable(), null));
   }

   @Test
   void anUnsetParameterInAnExpressionIsNoMatch() {
      RunHighlightGroup group = group(notEqual("y", expression("parameter.limit")));
      AssetQuerySandbox box = sandbox();

      assertNull(name(group, 5, new VariableTable(), box));

      box.getVariableTable().put("limit", 9);
      assertEquals("y", name(group, 5, new VariableTable(), box));
   }

   @Test
   void matchKeepsTheNameOnEachRun() {
      TextRun ruled = new TextRun("r1", "a");
      ruled.setDriver("-3");
      ruled.setHighlightGroup(pair(Polarity.HIGHER_BETTER));
      TextRun plain = new TextRun("r2", "b");
      plain.setMatchName("stale");

      RichTitle title = new RichTitle();
      title.getColumns().add(new TitleColumn(TitleColumn.Width.AUTO, TitleColumn.Align.START));
      title.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
      TitleCell cell = new TitleCell(0, 0);
      cell.getRuns().add(ruled);
      cell.getRuns().add(plain);
      title.getCells().add(cell);

      RichTitleMatch.match(title, new VariableTable(), null);

      assertEquals("Worse", ruled.getMatchName());
      assertNull(plain.getMatchName());
   }

   @Test
   void driverTypeAndText() {
      for(Object driver : new Object[] { 5, "12.4", null, "", Double.NaN }) {
         assertEquals(XSchema.DOUBLE, RichTitleMatch.driverType(driver), "driver " + driver);
      }

      assertEquals(XSchema.STRING, RichTitleMatch.driverType("N/A"));
      assertEquals(XSchema.TIME_INSTANT, RichTitleMatch.driverType(new java.util.Date()));
      assertEquals("-3.2", RichTitleMatch.driverText(-3.2));
      assertNull(RichTitleMatch.driverText(Double.NaN));
   }

   @Test
   void aNegativeZeroDriverReadsAsZero() {
      Object[] zeros = { -0.0, -0.0f, "-0.0" };

      for(Object zero : zeros) {
         assertNull(name(group(rule("Below", XSchema.DOUBLE, XCondition.LESS_THAN, 0.0)), zero),
                    "< 0 for " + zero);
         assertEquals("AtLeast",
                      name(group(atLeastZero()), zero), ">= 0 for " + zero);
         assertEquals("Zero",
                      name(group(rule("Zero", XSchema.DOUBLE, XCondition.EQUAL_TO, 0.0)), zero),
                      "== 0 for " + zero);
      }

      assertNull(name(group(rule("Below", XSchema.DOUBLE, XCondition.LESS_THAN, 0.0)), 0.0));
      assertEquals("Below",
                   name(group(rule("Below", XSchema.DOUBLE, XCondition.LESS_THAN, 0.0)), -0.5));
   }

   private static RunHighlight atLeastZero() {
      RunHighlight rule = rule("AtLeast", XSchema.DOUBLE, XCondition.GREATER_THAN, 0.0);
      rule.getConditionGroup().getXCondition(0).setEqual(true);
      return rule;
   }

   private static String name(RunHighlightGroup group, Object driver) {
      return name(group, driver, new VariableTable(), null);
   }

   private static String name(RunHighlightGroup group, Object driver, VariableTable vars,
                              Object box)
   {
      RunHighlight rule = RichTitleMatch.firstMatch(group, driver, vars, box);
      return rule == null ? null : rule.getName();
   }

   private static RunHighlightGroup group(RunHighlight... rules) {
      RunHighlightGroup group = new RunHighlightGroup();

      for(RunHighlight rule : rules) {
         group.addHighlight(rule.getName(), rule);
      }

      return group;
   }

   private static RunHighlight ruleOf(String name, ConditionList list) {
      RunHighlight rule = new RunHighlight();
      rule.setName(name);
      rule.setConditionGroup(list);
      return rule;
   }

   private static RunHighlight notEqual(String name, Object value) {
      RunHighlight rule = rule(name, XSchema.DOUBLE, XCondition.EQUAL_TO, value);
      ((Condition) rule.getConditionGroup().getXCondition(0)).setNegated(true);
      return rule;
   }

   private static ConditionList conditionList(XCondition condition) {
      ConditionList list = new ConditionList();
      list.append(new ConditionItem(RunHighlightGroup.driverRef(XSchema.DOUBLE), condition, 0));
      return list;
   }

   private static UserVariable limit() {
      UserVariable var = new UserVariable("limit");
      var.setTypeNode(XSchema.createPrimitiveType(XSchema.DOUBLE));
      return var;
   }

   private static VariableTable limit(Object value) {
      VariableTable vars = new VariableTable();
      vars.put("limit", value);
      return vars;
   }

   private static ExpressionValue expression(String script) {
      ExpressionValue value = new ExpressionValue();
      value.setType(ExpressionValue.JAVASCRIPT);
      value.setExpression(script);
      return value;
   }

   private AssetQuerySandbox sandbox() {
      AssetQuerySandbox box = new AssetQuerySandbox(new Worksheet());
      boxes.add(box);
      return box;
   }

   private final List<AssetQuerySandbox> boxes = new ArrayList<>();
}
