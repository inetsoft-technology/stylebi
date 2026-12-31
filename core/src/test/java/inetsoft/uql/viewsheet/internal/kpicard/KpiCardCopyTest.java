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

import inetsoft.test.*;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.uql.viewsheet.internal.kpicard.KpiCard.Side;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.*;
import java.util.*;
import java.util.List;
import java.util.function.Consumer;
import java.util.stream.Stream;

import static inetsoft.uql.viewsheet.internal.kpicard.KpiCardFixtures.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Copies of a card, the renames of its settings, and the values it holds.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class KpiCardCopyTest {
   @Test
   void aCloneIsEqualAndItsOwn() {
      KpiCard card = full();
      card.getDate().setRValue("run");
      KpiCard copy = card.clone();
      assertEquals(card, copy);
      assertEquals(card.hashCode(), copy.hashCode());
      copy.setStripes(List.of(Side.LEFT));
      copy.getTarget().setDValue("7");
      copy.getDate().setDValue("2026-01-01");
      assertEquals(EnumSet.of(Side.TOP, Side.RIGHT), card.getStripes());
      assertEquals("$(goal)", card.getTargetValue());
      assertEquals("=new Date()", card.getDateValue());
      assertNotEquals(card, copy);

      card.getStripes().clear();
      assertEquals(EnumSet.of(Side.TOP, Side.RIGHT), card.getStripes(), "the getter copies");
   }

   @Test
   void equalityIsOfTheDesignValues() {
      KpiCard card = full();
      KpiCard other = full();
      other.getDate().setRValue(5);
      other.getTarget().setRValue(5);
      assertEquals(card, other);
      other.resetRuntimeValues();
      assertNull(other.getTarget().getRValue());
      assertNull(other.getDate().getRValue());
   }

   @Test
   void onlyTheValuesOfTheSourceInUseRun() {
      KpiCard card = full();
      assertEquals(List.of(), card.getDataValues(), "the target is mapped, a row has no date");
      card.setTargetColumn(null);
      assertEquals(List.of(card.getTarget()), card.getDataValues());
      card.setMode(KpiCard.Mode.CALCULATE);
      card.setTargetColumn("Goal");
      assertEquals(List.of(card.getTarget(), card.getDate()), card.getDataValues());

      // a rename reaches what waits too
      card.setMode(KpiCard.Mode.ROW);
      card.renameDepended("goal", "aim", new Viewsheet());
      assertEquals("$(aim)", card.getTargetValue());
   }

   @Test
   void aTypedTargetIsReadBeforeTheFirstRun() {
      KpiCard card = new KpiCard();
      card.setMode(KpiCard.Mode.ROW);
      card.setTargetValue("50");
      TextVSAssemblyInfo info = info(card, VizMark.MODERN_LIGHT);
      assertEquals(50d, info.getCardValue("target"));
      card.setTargetColumn("Goal");
      assertNull(info.getCardValue("target"), "the column wins");
   }

   // setter, then whether it is data when calculated and when read from a row
   private static Stream<Arguments> settings() {
      return Stream.of(
         setting("date field", c -> c.setDateField("x"), true, false),
         setting("previous", c -> c.setPreviousColumn("x"), false, true),
         setting("target column", c -> c.setTargetColumn("x"), false, true),
         setting("comparison", c -> c.setComparison(KpiCard.Comparison.LAST_N), true, false),
         setting("unit of time", c -> c.setComparisonUnit(KpiCard.Period.DAY), true, false),
         setting("count", c -> c.setCount(5), true, false),
         setting("this period", c -> c.setThisPeriod(KpiCard.ThisPeriod.TODAY), true, false),
         setting("date", c -> c.setDateValue("x"), true, false),
         setting("like with like", c -> c.setLikeWithLike(false), true, false),
         setting("target", c -> c.setTargetValue("7"), true, true),
         setting("trend", c -> c.setTrend(KpiCard.Trend.NONE), true, true),
         setting("trend unit", c -> c.setTrendUnit(KpiCard.Period.DAY), true, true),
         setting("points", c -> c.setTrendPoints(5), true, true),
         setting("trend table", c -> c.setTrendTable("x"), false, true),
         setting("trend date", c -> c.setTrendDateField("x"), false, true),
         setting("trend measure", c -> c.setTrendMeasure("x"), false, true),
         setting("trend aggregate", c -> c.setTrendAggregate("Max"), false, true),
         setting("trend type", c -> c.setTrend(KpiCard.Trend.AREA), false, false),
         setting("end dot", c -> c.setTrendEndDot(false), false, false),
         setting("label", c -> c.setLabel("x"), false, false),
         setting("unit", c -> c.setUnit("x"), false, false),
         setting("compare label", c -> c.setCompareLabel("x"), false, false),
         setting("show as", c -> c.setChangeDisplay(KpiCard.ChangeDisplay.BOTH), false, false),
         setting("polarity", c -> c.setPolarity(Polarity.HIGHER_WORSE), false, false),
         setting("target as", c -> c.setTargetDisplay(KpiCard.TargetDisplay.DIFFERENCE), false,
                 false),
         setting("tint", c -> c.setTinted(true), false, false),
         setting("layout", c -> c.setLayout(KpiCard.Layout.CENTRED), false, false));
   }

   private static Arguments setting(String name, Consumer<KpiCard> set, boolean calculated,
                                    boolean row)
   {
      return Arguments.of(name, set, calculated, row);
   }

   @ParameterizedTest(name = "{0}: {2}, {3}")
   @MethodSource("settings")
   void aChangedDataSettingAsksForTheDataAgain(String name, Consumer<KpiCard> set,
                                               boolean calculated, boolean row)
   {
      for(KpiCard.Mode mode : KpiCard.Mode.values()) {
         KpiCard card = new KpiCard();
         card.setMode(mode);
         card.setTrend(KpiCard.Trend.LINE);
         TextVSAssemblyInfo info = info(card, VizMark.MODERN_LIGHT);
         info.setCardData(KpiCardData.EMPTY);
         TextVSAssemblyInfo edited = info.clone(false);
         set.accept(edited.getKpiCard());

         int hint = info.copyInfo(edited);

         int data = VSAssembly.INPUT_DATA_CHANGED | VSAssembly.BINDING_CHANGED;
         boolean changed = mode == KpiCard.Mode.ROW ? row : calculated;
         assertEquals(changed ? data : 0, hint & data, mode.name());
         assertNotEquals(0, hint & VSAssembly.VIEW_CHANGED);
         assertEquals(edited.getKpiCard(), info.getKpiCard());
         assertNotNull(info.getCardData());
         assertEquals(0, info.copyInfo(edited.clone(false)) & data, "no change");
      }
   }

   @Test
   void turningAsksForTheDataAgain() {
      TextVSAssemblyInfo text = new TextVSAssemblyInfo();
      TextVSAssemblyInfo card = text.clone(false);
      card.setKpiCard(new KpiCard());
      card.setRichTitle(KpiCardLayouts.build(new KpiCard()));
      TextVSAssemblyInfo back = text.clone(false);
      assertNotEquals(0, text.copyInfo(card) & VSAssembly.INPUT_DATA_CHANGED);
      assertNotEquals(0, text.copyInfo(back) & VSAssembly.INPUT_DATA_CHANGED);
      assertEquals(0, text.copyInfo(back.clone(false)), "a normal text");
      assertFalse(new KpiCard().hasSameData(null));
      KpiCard row = new KpiCard();
      row.setMode(KpiCard.Mode.ROW);
      assertFalse(new KpiCard().hasSameData(row));
   }

   @Test
   void anAccentHasNoAlpha() {
      KpiCard card = new KpiCard();
      card.setAccent(new Color(1, 2, 3, 40));
      assertEquals(new Color(1, 2, 3), card.getAccent());
   }

   @Test
   void bothClonesOfTheTextKeepTheCard() {
      TextVSAssemblyInfo info = info(full(), VizMark.MODERN_LIGHT);
      Viewsheet vs = new Viewsheet();
      info.setViewsheet(vs);
      info.setCardData(KpiCardData.builder().value(5).build());
      ResolvedTitleCache cache = info.getRichTitleCache();
      TextVSAssemblyInfo shallow = info.clone(true);
      TextVSAssemblyInfo deep = info.clone(false);
      assertSame(info.getKpiCard(), shallow.getKpiCard());
      assertSame(info.getRichTitle(), shallow.getRichTitle());
      assertNotSame(info.getKpiCard(), deep.getKpiCard());
      assertNotSame(info.getRichTitle(), deep.getRichTitle());

      for(TextVSAssemblyInfo copy : List.of(shallow, deep)) {
         assertEquals(info.getKpiCard(), copy.getKpiCard());
         assertEquals(info.getRichTitle(), copy.getRichTitle());
         assertSame(info.getCardData(), copy.getCardData());
         assertSame(vs, copy.getViewsheet());
         assertNotSame(cache, copy.getRichTitleCache());
      }

      assertNull(new TextVSAssemblyInfo().clone(false).getKpiCard());
   }

   @Test
   void aCardShowsNoShadowAndKeepsTheStoredOne() throws Exception {
      TextVSAssemblyInfo info = info(new KpiCard(), VizMark.MODERN_LIGHT);
      info.setShadowValue(true);
      assertFalse(info.isShadow());
      assertTrue(info.getShadowValue());
      info = readInfo(write(info));
      assertFalse(info.isShadow());
      info.setKpiCard(null);
      assertTrue(info.isShadow());
   }

   @Test
   void aDialogWritesTheCardAndItsEnd() {
      TextVSAssembly text = new TextVSAssembly(new Viewsheet(), "Text1");
      TextVSAssemblyInfo info = (TextVSAssemblyInfo) text.getVSAssemblyInfo();
      TextVSAssemblyInfo edited = info.clone(false);
      edited.setKpiCard(full());
      edited.setRichTitle(KpiCardLayouts.build(full()));

      assertNotEquals(0, info.copyInfo(edited) & VSAssembly.VIEW_CHANGED);
      assertEquals(full(), info.getKpiCard());
      assertEquals(edited.getRichTitle(), info.getRichTitle());
      assertEquals(0, info.copyInfo(edited.clone(false)) & VSAssembly.VIEW_CHANGED, "no change");

      info.setCardData(KpiCardData.EMPTY);
      edited = info.clone(false);
      edited.getRichTitle().getRun("value").setFont(new Font("Serif", Font.PLAIN, 30));
      assertNotEquals(0, info.copyInfo(edited) & VSAssembly.VIEW_CHANGED);
      assertEquals(30, info.getRichTitle().getRun("value").getFont().getSize());
      assertNotNull(info.getCardData(), "kept until the next run");

      edited = info.clone(false);
      edited.setKpiCard(null);
      edited.setRichTitle(null);
      assertNotEquals(0, info.copyInfo(edited) & VSAssembly.VIEW_CHANGED);
      assertFalse(info.isCard());
      assertNull(info.getRichTitle());
      assertNull(info.getCardData());
   }

   @Test
   void columnsAndTableAreRenamedApart() {
      KpiCard card = new KpiCard();
      card.setDateField("a");
      card.setPreviousColumn("b");
      card.setTargetColumn("a");
      card.setTrendTable("a");
      card.setTrendDateField("a");
      card.setTrendMeasure("m");
      assertTrue(card.renameColumn("a", "x"));
      assertFalse(card.renameColumn("a", "x"));
      assertEquals("x", card.getDateField());
      assertEquals("b", card.getPreviousColumn());
      assertEquals("x", card.getTargetColumn());
      assertEquals("a", card.getTrendDateField());
      assertTrue(card.renameTrendColumn("m", "n"));
      assertEquals("n", card.getTrendMeasure());
      assertEquals("a", card.getTrendTable());
   }

   @Test
   void anAssemblyIsRenamedInEveryText() {
      Viewsheet vs = new Viewsheet();
      KpiCard card = new KpiCard();
      card.setTargetValue("=Text1.value * card.value");
      card.setDateValue("$(Text1)");
      card.setLabel("$(Text1)");
      card.setUnit("=Text1.text");
      card.setCompareLabel("Text1");
      card.renameDepended("Text1", "x", vs);
      assertEquals("=x.value * card.value", card.getTargetValue());
      assertEquals("$(x)", card.getDateValue());
      assertEquals("$(x)", card.getLabel());
      assertEquals("=x.text", card.getUnit());
      assertEquals("Text1", card.getCompareLabel(), "plain text");

      card.setLabel("$(card)");
      card.renameDepended("card", "y", vs);
      assertEquals("=x.value * card.value", card.getTargetValue(), "the card inside it");
      assertEquals("$(y)", card.getLabel(), "an input called card");
   }

   // the bare name is the card's own object, the rest the input of the same name
   @ParameterizedTest
   @CsvSource(delimiter = '|', quoteCharacter = '~', value = {
      "field['x'] + 1                     | field['x'] + 1",
      "this.field['x']                    | this.field['x']",
      "var a = field;                     | var a = field;",
      "viewsheet['field'].visible = false | viewsheet['Quota'].visible = false",
      "viewsheet.field.visible = false    | viewsheet.Quota.visible = false",
      "parameter.field + field.y          | parameter.Quota + field.y",
      "[...field, ... field, ...this.field] | [...field, ... field, ...this.field]",
      "[...viewsheet.field, ...a.field]   | [...viewsheet.Quota, ...a.field]",
      "$(field) + myfield + fields        | $(Quota) + myfield + fields",
      "'field' + viewsheet . field.value  | 'field' + viewsheet . Quota.value" })
   void onlyTheNamesakeIsRenamed(String script, String expected) {
      Viewsheet vs = new Viewsheet();
      vs.addAssembly(new TextInputVSAssembly(vs, "field"));
      assertEquals(expected, KpiCardNames.renameNamesake("field", "Quota", script, vs));
      assertEquals(expected.replace("field", "card"), KpiCardNames.renameNamesake(
         "card", "Quota", script.replace("field", "card"), cards()));

      KpiCard card = new KpiCard();
      card.setTargetValue("=" + script);
      card.renameDepended("field", "Quota", vs);
      assertEquals("=" + expected, card.getTargetValue());
   }

   // the bare new name would be the card's own object
   @ParameterizedTest
   @CsvSource(delimiter = '|', quoteCharacter = '~', value = {
      "goal.value + card.value             | viewsheet['field'].value + card.value",
      "f(...goal) + goal?.value            | f(...viewsheet['field']) + viewsheet['field']?.value",
      "this.goal.value + this?.goal        | viewsheet['field'].value + viewsheet['field']",
      "this['goal'].value + this?.['goal'] | viewsheet['field'].value + viewsheet['field']",
      "viewsheet.goal + viewsheet['goal']  | viewsheet.field + viewsheet['field']",
      "parameter.goal + param['goal']      | parameter.field + param['field']",
      "$(goal) + $(goal2) + '$(goal)'      | $(field) + $(goal2) + '$(field)'",
      "tipView = 'goal'; a.goal = 'goal'   | tipView = 'field'; a.goal = 'goal'",
      "x = {goal: goal}; `${goal.value}`   | x = {goal: viewsheet['field']}; `${viewsheet['field'].value}`",
      "field['goal'] + field.goal          | field['goal'] + field.goal" })
   void whatGetsTheNameOfTheCardsObjectIsNamedInFull(String script, String expected) {
      Viewsheet vs = new Viewsheet();
      vs.addAssembly(new TextInputVSAssembly(vs, "goal"));
      assertEquals(expected, KpiCardNames.renameNamesake("goal", "field", script, vs));
      KpiCard card = new KpiCard();
      card.setTargetValue("=" + script);
      card.renameDepended("goal", "field", vs);
      assertEquals("=" + expected, card.getTargetValue());
   }

   @Test
   void aVariableOfSomethingElseStaysAVariable() {
      assertEquals("$(field) + viewsheet['field'].x", KpiCardNames.renameNamesake(
         "goal", "field", "$(goal) + goal.x", new Viewsheet()));
   }

   private static Viewsheet cards() {
      Viewsheet vs = new Viewsheet();
      vs.addAssembly(new TextInputVSAssembly(vs, "card"));
      return vs;
   }

   @Test
   void theNamesAreFixed() {
      assertEquals(Set.of("value", "previous", "change", "percentChange", "target",
                          "targetChange", "targetPercent", "period", "compareLabel",
                          "targetLabel"), Set.copyOf(KpiCardNames.VALUES));
      assertEquals(Set.of("label", "icon", "value", "unit", "direction", "change", "percent",
                          "compareLabel", "trend", "target", "targetLabel"),
                   Set.copyOf(KpiCardNames.RUN_IDS));
      assertEquals("=card.value", KpiCardNames.cardValue("value"));
      assertEquals("=field['it\\'s']", KpiCardNames.fieldValue("it's"));
   }

   @Test
   void aRenameKeepsTheCardsNames() {
      Map<String, String> cases = new LinkedHashMap<>();
      cases.put("=card.value + value", "=card.value + X");
      cases.put("=this.card.value+card['value']", "=this.card.value+card['value']");
      cases.put("card?.value ?? card . value", "card?.value ?? card . value");
      cases.put("=field['value']", "=field['X']");
      cases.put("=discard.value", "=discard.X");
      cases.put("=a.card.value", "=a.card.X");
      cases.put("='card.value'", "='card.X'");
      cases.put("=value", "=X");
      cases.put("card.value\uFDD0", "card.value\uFDD0");
      cases.forEach((script, expected) -> assertEquals(
         expected, KpiCardNames.keepNames(script, s -> s.replaceAll("\\bvalue\\b", "X"))));
      assertNull(KpiCardNames.keepNames(null, s -> s));
      assertNull(KpiCardNames.keepNames("=card.value", s -> null));
   }

   @Test
   void theDataHoldsWhatItGets() {
      List<Double> points = new ArrayList<>(Collections.nCopies(400, 1d));
      points.set(399, null);
      Map<String, Object> fields = new LinkedHashMap<>();
      fields.put("b", null);
      fields.put("a", 1);
      KpiCardData data = KpiCardData.builder().value("v").previous(1).change(2)
         .percentChange(0.5).target(3).targetChange(4).targetPercent(0.6).period("May")
         .compareLabel("c").targetLabel("t").fields(fields).trend(points).moreRows(true)
         .error("e").build();
      assertEquals(Arrays.asList("v", 1, 2, 0.5, 3, 4, 0.6, "May", "c", "t"),
                   KpiCardNames.VALUES.stream().map(data::get).toList());
      assertNull(data.get("other"));
      assertNull(data.get(null));
      assertEquals(366, data.trend().size());
      assertNull(data.trend().get(365), "the newest points stay, a gap too");
      assertEquals(List.of("b", "a"), List.copyOf(data.fields().keySet()));
      assertThrows(UnsupportedOperationException.class, () -> data.trend().clear());
      assertEquals(data, data.toBuilder().build());
      assertTrue(KpiCardNames.VALUES.stream().allMatch(n -> KpiCardData.EMPTY.get(n) == null));
      assertTrue(KpiCardData.EMPTY.trend().isEmpty() && KpiCardData.EMPTY.fields().isEmpty());
   }

   @Test
   void aCardReadsItsValues() {
      KpiCard card = new KpiCard();
      card.setTargetValue("50");
      TextVSAssemblyInfo info = info(card, VizMark.MODERN_LIGHT);
      info.setTextValue("static");
      info.setValue(7);
      assertNull(info.getCardValue("value"), "not bound");
      ScalarBindingInfo binding = new ScalarBindingInfo();
      binding.setTableName("Query1");
      binding.setColumnValue("Amount");
      info.setScalarBindingInfo(binding);
      assertEquals(7, info.getCardValue("value"));
      assertEquals(50d, info.getCardValue("target"));
      assertNull(info.getCardValue("change"));
      assertNull(info.getCardField("Amount"));
      info.setValue("");
      assertNull(info.getCardValue("value"));
      info.setValue(null);
      assertNull(info.getCardValue("value"), "not the static text");

      for(String missing : new String[] { "abc", "$(p)", "=x" }) {
         card.setTargetValue(missing);
         assertNull(info.getCardValue("target"), missing);
      }

      info.setCardData(KpiCardData.builder().value(1).fields(Map.of("Amount", 9)).build());
      assertEquals(1, info.getCardValue("value"));
      assertNull(info.getCardValue("target"));
      assertEquals(9, info.getCardField("Amount"));
      assertNull(info.getCardField("Other"));
   }
}
