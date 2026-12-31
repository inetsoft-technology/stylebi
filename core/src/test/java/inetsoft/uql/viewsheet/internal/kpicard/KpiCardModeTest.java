/*
 * This file is part of StyleBI.
 * Copyright (C) 2024  InetSoft Technology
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
package inetsoft.uql.viewsheet.internal.kpicard;

import inetsoft.report.filter.HighlightGroup;
import inetsoft.report.filter.TextHighlight;
import inetsoft.test.*;
import inetsoft.uql.*;
import inetsoft.uql.asset.*;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.schema.UserVariable;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.uql.viewsheet.internal.kpicard.KpiCard.*;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.*;
import java.util.*;
import java.util.List;

import static inetsoft.uql.viewsheet.internal.kpicard.KpiCardFixtures.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * A text that becomes a card and a text again: its look, its highlights, its mark, and what it
 * depends on.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class KpiCardModeTest {
   @ParameterizedTest
   @EnumSource(value = VizMark.class)
   void aTextComesBackAsItWas(VizMark mark) throws Exception {
      TextVSAssembly text = text(mark);
      TextVSAssemblyInfo info = info(text);
      ScalarBindingInfo binding = new ScalarBindingInfo();
      binding.setTableName("Query1");
      binding.setColumnValue("Amount");
      info.setScalarBindingInfo(binding);
      info.setHighlightGroup(highlight());
      info.setValue(5);
      info.updateHighlight(new VariableTable(), null);
      assertEquals(Color.RED, info.getHighlightForeground(), "premise");
      assertTrue(info.isHighlighted(new VariableTable(), null));
      String before = write(info);

      turn(info, compared(Layout.TREND_BESIDE));
      info.updateHighlight(new VariableTable(), null);
      assertNull(info.getHighlightForeground());
      assertNull(info.getHighlightBackground());
      assertTrue(info.isHighlighted(new VariableTable(), null), "for an alert");
      assertTrue(write(info).contains("<highlightGroup>"), "kept");
      assertNotEquals(before, write(info));
      assertEquals("Amount", readInfo(write(info)).getScalarBindingInfo().getColumnValue());

      back(info);
      info.updateHighlight(new VariableTable(), null);
      assertEquals(before, write(info));
   }

   @Test
   void aCardGetsTheModernCardsLook() {
      TextVSAssemblyInfo info = info(text(VizMark.MODERN_LIGHT));
      assertNull(info.getFormat().getBackground(), "premise: a text is transparent");
      turn(info, new KpiCard());
      assertEquals(Color.WHITE, info.getFormat().getBackground());
      assertEquals(6, info.getFormat().getRoundCorner());
      assertEquals(new Insets(12, 12, 12, 12), info.getPadding());
      assertEquals(new Insets(13, 13, 13, 13), info.getRichTitleInsets(), "with the border");

      info = info(text(VizMark.MODERN_DARK));
      turn(info, new KpiCard());
      assertTrue(info.getFormat().getBackground().getAlpha() < 255);
      assertEquals(new Insets(12, 12, 12, 12), info.getRichTitleInsets(), "no border");
   }

   @Test
   void theAuthorsLookStays() {
      TextVSAssemblyInfo info = info(text(VizMark.MODERN_LIGHT));
      VSFormat user = info.getFormat().getUserDefinedFormat();
      user.setBackgroundValue("#102030");
      user.setRoundCornerValue(20);
      info.setPadding(new Insets(1, 2, 3, 4));
      turn(info, new KpiCard());
      assertEquals(new Color(0x102030), info.getFormat().getBackground());
      assertEquals(20, info.getFormat().getRoundCorner());
      assertEquals(new Insets(1, 2, 3, 4), info.getPadding());
      back(info);
      assertEquals(new Color(0x102030), info.getFormat().getBackground());
      assertEquals(new Insets(1, 2, 3, 4), info.getPadding());
   }

   @Test
   void theLookComesAndGoesWithTheMark() {
      Viewsheet vs = new Viewsheet();
      TextVSAssembly text = new TextVSAssembly(vs, "Text1");
      TextVSAssemblyInfo info = info(text);
      info.setVizMark(VizMark.MODERN_LIGHT);
      info.initDefaultFormat();
      vs.addAssembly(text);
      turn(info, compared(Layout.CENTRED));
      run(info, data().build());
      Dimension size = info.getPixelSize();
      String xml = write(info);

      VizModernizeUtil.reseedAfterRestore(info);
      assertEquals(xml, write(info), "the seed can run again");

      VizModernizeUtil.revert(vs);
      assertNull(info.getFormat().getBackground());
      assertEquals(0, info.getFormat().getRoundCorner());
      assertFalse(info.isRichTitleActive());
      assertTrue(info.getText().startsWith("New MRR\n41200 h\n"));
      assertEquals(compared(Layout.CENTRED), info.getKpiCard());
      assertEquals(size, info.getPixelSize());

      VizModernizeUtil.applyMark(vs, VizMark.MODERN_LIGHT);
      assertEquals(xml, write(info));

      VizModernizeUtil.applyMark(vs, VizMark.MODERN_DARK);
      assertNotEquals(xml, write(info));
      VizModernizeUtil.applyMark(vs, VizMark.MODERN_LIGHT);
      assertEquals(xml, write(info));

      info.getFormat().getUserDefinedFormat().setBackgroundValue("#102030");
      VizModernizeUtil.resetToModern(vs);
      assertEquals(Color.WHITE, info.getFormat().getBackground(), "the card's, not a text's");
      assertEquals(new Insets(12, 12, 12, 12), info.getPadding());
      assertTrue(info.isCard());
      assertEquals(size, info.getPixelSize());
   }

   @Test
   void aRestoredClassicCardKeepsWhatItStored() {
      TextVSAssemblyInfo info = KpiCardFixtures.info(new KpiCard(), null);
      info.getFormat().getDefaultFormat().setBackgroundValue("#112233");
      info.getFormat().getDefaultFormat().setRoundCornerValue(3);
      VizModernizeUtil.reseedAfterRestore(info);
      assertEquals(new Color(0x112233), info.getFormat().getBackground());
      assertEquals(3, info.getFormat().getRoundCorner());
   }

   @Test
   void theSavedTextIsNotTheData() {
      TextVSAssemblyInfo info = KpiCardFixtures.info(new KpiCard(), VizMark.MODERN_LIGHT);
      run(info, data().build());
      String xml = write(info);
      assertTrue(xml.contains("<text><![CDATA[text]]></text>"), xml);
      run(info, data().value(7).build());
      assertEquals(xml, write(info));
   }

   @Test
   void theValuesRunWithTheViewOnly() {
      TextVSAssembly text = text(VizMark.MODERN_LIGHT);
      TextVSAssemblyInfo info = info(text);
      List<DynamicValue> data = info.getDynamicValues();
      int view = info.getViewDynamicValues(true).size();
      turn(info, compared(Layout.CENTRED));
      assertEquals(data.size(), info.getDynamicValues().size());
      List<DynamicValue> values = info.getViewDynamicValues(true);
      Set<DynamicValue> own = Collections.newSetFromMap(new IdentityHashMap<>());
      own.addAll(info.getRichTitle().getDynamicValues());
      own.add(info.getKpiCard().getTarget());
      assertEquals(view + own.size(), values.size());
      assertEquals(own.size(), values.stream().filter(own::contains).count());
      assertTrue(info.getDynamicValues().stream().noneMatch(own::contains));

      values.forEach(value -> value.setRValue("run"));
      info.resetRuntimeValues();
      assertTrue(own.stream().filter(VSUtil::isDynamic).allMatch(v -> v.getRValue() == null));
   }

   @Test
   void aCardDependsOnWhatItsPiecesRead() {
      Worksheet ws = new Worksheet();

      for(String name : List.of("Query1", "Trend1")) {
         ws.addAssembly(new EmbeddedTableAssembly(ws, name));
      }

      Viewsheet vs = new Viewsheet() {
         @Override
         public Worksheet getBaseWorksheet() {
            return ws;
         }
      };
      vs.addAssembly(new TextInputVSAssembly(vs, "goal"));
      vs.addAssembly(new TextInputVSAssembly(vs, "limit"));
      TextVSAssembly text = new TextVSAssembly(vs, "Text1");
      vs.addAssembly(text);
      TextVSAssemblyInfo info = info(text);
      KpiCard card = compared(Layout.CENTRED);
      card.setTargetValue("$(goal)");
      card.setTrendTable("Trend1");
      card.setDateField("Day");
      turn(info, card);
      ScalarBindingInfo binding = new ScalarBindingInfo();
      binding.setTableName("Query1");
      binding.setColumnValue("Amount");
      info.setScalarBindingInfo(binding);
      ExpressionValue threshold = new ExpressionValue();
      threshold.setType(ExpressionValue.JAVASCRIPT);
      threshold.setExpression("limit.value");
      RunHighlight rule =
         RichTitleRuleFixtures.rule("Hot", XSchema.DOUBLE, XCondition.GREATER_THAN, threshold);
      RunHighlightGroup group = new RunHighlightGroup();
      group.addHighlight("Hot", rule);
      info.getRichTitle().getRun("value").setHighlightGroup(group);

      Set<AssemblyRef> set = new HashSet<>();
      text.getViewDependeds(set, false);
      List<String> names = set.stream().map(ref -> ref.getEntry().getName()).toList();
      assertTrue(names.containsAll(List.of("goal", "limit")), names.toString());
      assertEquals(Set.of("Query1"), names(text.getDependedWSAssemblies()),
                   "a calculated card has no table for its trend");
      card.setMode(Mode.ROW);
      card.setTrend(Trend.LINE);
      assertEquals(Set.of("Query1", "Trend1"), names(text.getDependedWSAssemblies()));
      card.setTrend(Trend.NONE);
      assertEquals(Set.of("Query1"), names(text.getDependedWSAssemblies()));
      card.setMode(Mode.CALCULATE);

      text.renameBindingCol("Day", "Date");
      assertEquals("Date", card.getDateField());
      text.removeBindingCol("Date");
      assertNull(card.getDateField());

      info.renameDepended("goal", "aim", vs);
      info.renameDepended("limit", "cap", vs);
      assertEquals("$(aim)", card.getTargetValue());
      assertEquals("cap.value", threshold(info));

      info.renameDepended("card", "x", vs);
      assertEquals("=card.value", ((TextRun) info.getRichTitle().getRun("value")).getValue()
         .getDValue());
      ((TextRun) info.getRichTitle().getRun("label")).setValue("$(card)");
      info.renameDepended("card", "x", vs);
      assertEquals("$(x)", ((TextRun) info.getRichTitle().getRun("label")).getValue().getDValue());
   }

   @Test
   void theVariablesAreOfTheConditionsTheHighlightsAndTheRules() {
      TextVSAssembly text = text(VizMark.MODERN_LIGHT);
      TextVSAssemblyInfo info = info(text);
      HighlightGroup highlights = new HighlightGroup();
      TextHighlight highlight = new TextHighlight();
      highlight.setName("a");
      highlight.setConditionGroup(condition("ofHighlight"));
      highlights.addHighlight("a", highlight);
      info.setHighlightGroup(highlights);
      info.setPreConditionList(condition("ofCondition"));
      assertEquals(Set.of("ofHighlight", "ofCondition"), names(text.getAllVariables()));
      turn(info, new KpiCard());
      RunHighlight rule = new RunHighlight();
      rule.setName("r");
      rule.setConditionGroup(condition("ofRule"));
      RunHighlightGroup group = new RunHighlightGroup();
      group.addHighlight("r", rule);
      info.getRichTitle().getRun("value").setHighlightGroup(group);
      assertEquals(Set.of("ofHighlight", "ofCondition", "ofRule"), names(text.getAllVariables()));
   }

   @Test
   void aRemovedColumnTakesItsPiecesWithIt() {
      TextVSAssembly text = text(VizMark.MODERN_LIGHT);
      TextVSAssemblyInfo info = info(text);
      KpiCard card = new KpiCard();
      card.setMode(Mode.ROW);
      card.setPreviousColumn("Prev");
      card.setTargetColumn("Goal");
      turn(info, card);
      text.removeBindingCol("Prev");
      assertNull(info.getRichTitle().getRun("change"));
      assertNotNull(info.getRichTitle().getRun("target"));
      assertFalse(KpiCardLayouts.isEdited(info.getRichTitle(), card), "still untouched");

      TextRun mine = new TextRun("r1", "mine");
      info.getRichTitle().getCells().get(0).getRuns().add(mine);
      text.removeBindingCol("Goal");
      assertNull(info.getRichTitle().getRun("target"));
      assertNull(info.getRichTitle().getRun("targetLabel"));
      assertSame(mine, info.getRichTitle().getRun("r1"));
   }

   @Test
   void theCardsScriptMeansItsOwnObjects() {
      TextVSAssemblyInfo info = info(text(VizMark.MODERN_LIGHT));
      Viewsheet vs = new Viewsheet();
      String script = "var a = card.value + field['x'] + goal.value;";
      info.setScript(script);
      turn(info, new KpiCard());
      info.renameDepended("card", "Quota", vs);
      info.renameDepended("field", "Quota", vs);
      assertEquals(script, info.getScript());
      info.renameDepended("goal", "aim", vs);
      assertTrue(info.getScript().contains("aim.value"), info.getScript());
      back(info);
      info.renameDepended("card", "Quota", vs);
      assertTrue(info.getScript().contains("Quota.value"), "a normal text's");
   }

   @ParameterizedTest
   @ValueSource(strings = { "card", "field" })
   void aRuleFollowsTheInputCalledAsAnObjectOfTheCard(String name) {
      TextVSAssembly text = text(VizMark.MODERN_LIGHT);
      TextVSAssemblyInfo info = info(text);
      Viewsheet vs = new Viewsheet();
      vs.addAssembly(new TextInputVSAssembly(vs, name));
      turn(info, new KpiCard());
      RunHighlight rule = new RunHighlight();
      rule.setName("r");
      rule.setConditionGroup(condition(name));
      RunHighlightGroup group = new RunHighlightGroup();
      group.addHighlight("r", rule);
      info.getRichTitle().getRun("value").setHighlightGroup(group);
      info.setScript("viewsheet['" + name + "'].visible = " + name + ".x > 1;");

      info.renameDepended(name, "Quota", vs);

      assertAll(
         () -> assertEquals(Set.of("Quota"), names(text.getAllVariables())),
         () -> assertEquals("viewsheet['Quota'].visible = " + name + ".x > 1;",
                            info.getScript()));
      assertEquals("=card.value",
                   ((TextRun) info.getRichTitle().getRun("value")).getValue().getDValue());
   }

   // everything that runs where the bare name is the card's object, also a rule's threshold
   @ParameterizedTest
   @CsvSource({ "goal, card", "goal, field", "field, card", "card, field" })
   void anInputThatGetsTheNameOfAnObjectOfTheCardIsNamedInFull(String oname, String nname) {
      boolean own = KpiCardNames.isOwnObject(oname);
      // what names the input before
      String old = own ? "viewsheet['" + oname + "']" : oname;
      String now = "viewsheet['" + nname + "']";
      TextVSAssembly text = text(VizMark.MODERN_LIGHT);
      TextVSAssemblyInfo info = info(text);
      Viewsheet vs = new Viewsheet();
      vs.addAssembly(new TextInputVSAssembly(vs, oname));
      vs.addAssembly(text);
      KpiCard card = compared(Layout.CENTRED);
      card.setTargetValue("=" + old + ".value * 2");
      card.setDateValue("$(" + oname + ")");
      card.setLabel("=" + old + ".value");
      turn(info, card);
      TextRun value = (TextRun) info.getRichTitle().getRun("value");
      value.setValue("=card.value + " + old + ".value");
      info.getRichTitle().getCells().get(0).setBox(new CellBox());
      info.getRichTitle().getCells().get(0).getBox().setHighlightGroup(over("card.target + " + old + ".value"));
      value.setHighlightGroup(over("card.target + " + old + ".value"));
      info.setVisibleValue("=" + old + ".value > 1");
      info.setTextValue("=" + old + ".value > 2");
      info.getFormat().getUserDefinedFormat().setBackgroundValue("=" + old + ".label");
      info.setScript("var a = " + old + ".value + card.value + field['x'];");

      assertTrue(vs.renameAssembly(oname, nname));

      assertAll(
         () -> assertEquals("=" + now + ".value * 2", card.getTargetValue()),
         () -> assertEquals("$(" + nname + ")", card.getDateValue()),
         () -> assertEquals("=" + now + ".value", card.getLabel()),
         () -> assertEquals("=card.value + " + now + ".value", value.getValue().getDValue()),
         () -> assertEquals("card.target + " + now + ".value", threshold(info)),
         () -> assertEquals("card.target + " + now + ".value", threshold(
            info.getRichTitle().getCells().get(0).getBox().getHighlightGroup())),
         () -> assertEquals("=" + now + ".value > 1", info.getVisibleValue()),
         () -> assertEquals("=" + now + ".value > 2", info.getTextValue()),
         () -> assertEquals("=" + now + ".label",
                            info.getFormat().getUserDefinedFormat().getBackgroundValue()),
         () -> assertEquals("var a = " + now + ".value + card.value + field['x'];",
                            info.getScript()));
   }

   @Test
   void aNormalTextGetsTheBareName() {
      TextVSAssemblyInfo info = info(text(VizMark.MODERN_LIGHT));
      info.setTextValue("=goal.value");
      info.setVisibleValue("=goal.value > 1");
      info.setScript("text = goal.value;");
      info.renameDepended("goal", "field", new Viewsheet());
      assertEquals("=field.value", info.getTextValue());
      assertEquals("=field.value > 1", info.getVisibleValue());
      assertEquals("text = field.value;", info.getScript());
   }

   @Test
   void aColumnReachesTheTrendOfTheSameTable() {
      TextVSAssembly text = text(VizMark.MODERN_LIGHT);
      TextVSAssemblyInfo info = info(text);
      ScalarBindingInfo binding = new ScalarBindingInfo();
      binding.setTableName("Query1");
      binding.setColumnValue("Amount");
      info.setScalarBindingInfo(binding);
      KpiCard card = new KpiCard();
      card.setMode(Mode.ROW);
      card.setPreviousColumn("Calc");
      card.setTrendMeasure("Calc");
      card.setTrendTable("Other");
      turn(info, card);
      text.renameBindingCol("Calc", "Calc2");
      assertEquals("Calc2", card.getPreviousColumn());
      assertEquals("Calc", card.getTrendMeasure(), "another table's");
      card.setTrendTable("Query1");
      card.setPreviousColumn("Calc");
      text.renameBindingCol("Calc", "Calc2");
      assertEquals("Calc2", card.getTrendMeasure());
   }

   private static ConditionList condition(String variable) {
      Condition condition = new Condition(XSchema.STRING);
      condition.setOperation(XCondition.EQUAL_TO);
      condition.addValue(new UserVariable(variable));
      ConditionList list = new ConditionList();
      list.append(new ConditionItem(new AttributeRef(null, "a"), condition, 0));
      return list;
   }

   private static Set<String> names(UserVariable[] variables) {
      Set<String> names = new HashSet<>();
      Arrays.stream(variables).forEach(variable -> names.add(variable.getName()));
      return names;
   }

   private static Set<String> names(AssemblyRef[] refs) {
      Set<String> names = new HashSet<>();
      Arrays.stream(refs).forEach(ref -> names.add(ref.getEntry().getName()));
      return names;
   }

   private static RunHighlightGroup over(String expression) {
      ExpressionValue threshold = new ExpressionValue();
      threshold.setType(ExpressionValue.JAVASCRIPT);
      threshold.setExpression(expression);
      RunHighlightGroup group = new RunHighlightGroup();
      group.addHighlight("Hot", RichTitleRuleFixtures.rule(
         "Hot", XSchema.DOUBLE, XCondition.GREATER_THAN, threshold));
      return group;
   }

   private static String threshold(TextVSAssemblyInfo info) {
      return threshold(info.getRichTitle().getRun("value").getHighlightGroup());
   }

   private static String threshold(RunHighlightGroup group) {
      Condition condition = (Condition) group
         .getHighlight("Hot").getConditionGroup().getConditionItem(0).getXCondition();
      return ((ExpressionValue) condition.getValue(0)).getExpression();
   }

   private static HighlightGroup highlight() {
      Condition condition = new Condition(XSchema.DOUBLE);
      condition.setOperation(XCondition.GREATER_THAN);
      condition.addValue(-1d);
      ConditionList list = new ConditionList();
      list.append(new ConditionItem(new AttributeRef(null, "value"), condition, 0));
      TextHighlight highlight = new TextHighlight();
      highlight.setName("Hot");
      highlight.setForeground(Color.RED);
      highlight.setBackground(Color.YELLOW);
      highlight.setConditionGroup(list);
      HighlightGroup group = new HighlightGroup();
      group.addHighlight("Hot", highlight);
      return group;
   }

   // what the composer does
   private static void turn(TextVSAssemblyInfo info, KpiCard card) {
      info.setKpiCard(card);
      info.setRichTitle(KpiCardLayouts.build(card));
      info.seedCardChrome();
   }

   private static void back(TextVSAssemblyInfo info) {
      info.setKpiCard(null);
      info.setRichTitle(null);
      info.clearCardChrome();
   }

   private static TextVSAssembly text(VizMark mark) {
      TextVSAssembly text = new TextVSAssembly(new Viewsheet(), "Text1");
      info(text).setVizMark(mark);
      info(text).initDefaultFormat();
      return text;
   }

   private static TextVSAssemblyInfo info(TextVSAssembly text) {
      return (TextVSAssemblyInfo) text.getVSAssemblyInfo();
   }
}
