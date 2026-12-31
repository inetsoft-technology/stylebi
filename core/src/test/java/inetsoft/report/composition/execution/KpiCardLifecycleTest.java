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
package inetsoft.report.composition.execution;

import inetsoft.report.composition.ChangedAssemblyList;
import inetsoft.report.composition.WorksheetService;
import inetsoft.uql.XCondition;
import inetsoft.uql.asset.AbstractSheet;
import inetsoft.uql.asset.ExpressionValue;
import inetsoft.uql.erm.DataRef;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.uql.viewsheet.internal.kpicard.*;
import inetsoft.uql.viewsheet.internal.kpicard.KpiCard.*;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import inetsoft.util.CancelledException;
import inetsoft.util.ThreadContext;
import org.junit.jupiter.api.*;
import org.mockito.Mockito;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * When a KPI card reads its data and runs its target and date, and what a card being edited reads.
 */
@Tag("core")
class KpiCardLifecycleTest extends KpiCardFixture {
   private TextInputVSAssembly input(String name, String type, Object value) {
      TextInputVSAssembly input = new TextInputVSAssembly(vs, name);
      input.setDataType(type);
      input.setSelectedObject(value);
      vs.addAssembly(input);
      return input;
   }

   private void submit(TextInputVSAssembly input, Object value) throws Exception {
      box.lockWrite();

      try {
         input.setSelectedObject(value);
         box.processChange(input.getName(), VSAssembly.OUTPUT_DATA_CHANGED,
                           new ChangedAssemblyList(true));
      }
      finally {
         box.unlockWrite();
      }
   }

   @Test
   void anInputChangesTheTargetAndTheDate() throws Exception {
      for(boolean variable : new boolean[] { true, false }) {
         sheet();
         KpiCard settings = months();
         settings.setThisPeriod(ThisPeriod.DATE);
         settings.setTargetValue(variable ? "$(goal)" : "=goal.value * 1");
         settings.setDateValue(variable ? "$(asof)" : "=asof.value");
         TextVSAssembly card = card("Card", "orders", settings);
         TextInputVSAssembly goal = input("goal", XSchema.DOUBLE, 8064.0);
         TextInputVSAssembly asof =
            input("asof", XSchema.DATE, java.sql.Date.valueOf("2024-05-15"));
         open();
         KpiCardData data = data(card);
         assertValues(4032, 48, data);
         assertEquals(0.5, data.targetPercent());

         submit(goal, 4032.0);
         // as a refresh does; it reads again only if the input dropped the data
         box.executeOutput(card.getAssemblyEntry());
         assertEquals(1.0, data(card).targetPercent());
         assertValues(4032, 48, data(card));

         submit(asof, java.sql.Date.valueOf("2024-04-15"));
         box.executeOutput(card.getAssemblyEntry());
         assertValues(48, 8, data(card));
         box.executeView("Card", true);
         assertTrue(info(card).getText().contains("48"), info(card).getText());
         box.dispose();
      }
   }

   /** The target and the date run once for each read, before it, and never with the view. */
   @Test
   void theTargetAndTheDateRunOnce() throws Exception {
      sheet();
      KpiCard settings = withTrend(months());
      settings.setThisPeriod(ThisPeriod.DATE);
      settings.setTargetValue("=100 + 1");
      settings.setDateValue("='2024-06-15'");
      TextVSAssembly card = card("Card", "orders", settings);
      open();
      ViewsheetSandbox spy = Mockito.spy(box);
      spy.resetDataMap("Card");
      spy.executeOutput(card.getAssemblyEntry());
      spy.executeView("Card", true);
      spy.executeViewDynamicValues("Card", card);
      spy.executeOutput(card.getAssemblyEntry());

      for(DynamicValue value : settings.getDataValues()) {
         verify(spy, times(1)).executeDynamicValue(same(value), eq("Card"), isNull());
      }

      assertEquals(2, settings.getDataValues().size());

      // the date has no effect while the dashboard is followed
      settings.setThisPeriod(ThisPeriod.FOLLOW);
      clearInvocations(spy);
      spy.resetDataMap("Card");
      spy.executeOutput(card.getAssemblyEntry());
      verify(spy, never()).executeDynamicValue(same(settings.getDate()), any(), any());
   }

   /** The values of an assembly that runs its own stay marked as running. */
   @Test
   void aTargetThatReadsAnotherCard() throws Exception {
      sheet();
      KpiCard settings = months();
      settings.setTargetValue("=Card2.value * 2");
      TextVSAssembly card = card("Card", "orders", settings);
      card("Card2", "orders", months());
      open();
      KpiCardData data = read(card);
      assertEquals(253952, num(data.target()));
      assertEquals(0.5, data.targetPercent());
   }

   @Test
   void theValuesAroundATargetGoOn() throws Exception {
      sheet();
      TextVSAssembly card = card("Card", "orders", months());
      open();
      @SuppressWarnings("unchecked")
      ThreadLocal<Boolean> executing =
         (ThreadLocal<Boolean>) ReflectionTestUtils.getField(ViewsheetSandbox.class, "execDValues");
      executing.set(true);

      try {
         box.executeCardValue(new DynamicValue("=1 + 1"), card, false);
         assertTrue(executing.get());
      }
      finally {
         executing.remove();
      }

      box.executeCardValue(new DynamicValue("=1 + 1"), card, false);
      assertNull(executing.get());
   }

   @Test
   @Timeout(60)
   void aTargetThatReadsItsOwnCard() throws Exception {
      sheet();
      KpiCard settings = months();
      settings.setTargetValue("=typeof Card.value == 'number' ? Card.value : 5");
      TextVSAssembly card = card("Card", "orders", settings);
      KpiCard other = months();
      other.setTargetValue("=Card.value");
      TextVSAssembly second = card("Card2", "orders", other);
      open();
      // the value of the read before
      assertEquals(126976, num(read(card).target()));
      info(card).setCardData(null);
      card.setValue(null);
      assertEquals(5, num(read(card).target()));
      assertEquals(126976, num(read(second).target()));
      box.executeView("Card", true);
      assertTrue(info(card).getText().contains("126976"), info(card).getText());
   }

   @Test
   @Timeout(60)
   void cardsWhoseTargetsReadEachOther() throws Exception {
      sheet();
      KpiCard settings = months();
      settings.setTargetValue("=Card2.value");
      TextVSAssembly card = card("Card", "orders", settings);
      KpiCard other = months();
      other.setTargetValue("=Card.value");
      TextVSAssembly second = card("Card2", "orders", other);
      SelectionListVSAssembly region = list("Regions", col("Region"), "orders");
      open();
      click(region, "East"::equals);
      box.executeOutput(card.getAssemblyEntry());
      box.executeOutput(second.getAssemblyEntry());
      assertValues(53248, 576, data(card));
      assertValues(53248, 576, data(second));
   }

   /** A restored viewsheet has a new sandbox and no card data, and nothing may run the output. */
   @Test
   void aViewReadsTheData() throws Exception {
      sheet();
      TextVSAssembly card = card("Card", "orders", withTrend(months()));
      open();
      box.resetDataMap("Card");
      info(card).setCardData(null);
      AssetDataCache.getCache().clearCache();
      int from = SQL.size();
      box.executeView("Card", true);
      assertValues(126976, 4032, data(card));
      assertTrue(info(card).getText().contains("3,049.2%"), info(card).getText());
      assertEquals(3, SQL.size() - from);
      box.executeView("Card", true);
      assertEquals(3, SQL.size() - from);
   }

   @Test
   void openingReadsOnce() throws Exception {
      sheet();
      card("Card", "orders", withTrend(months()));
      open();
      AssetDataCache.getCache().clearCache();
      int from = SQL.size();
      reset();
      assertEquals(3, SQL.size() - from);
   }

   @Test
   void aCopyOfTheDataHasTheCard() throws Exception {
      sheet();
      TextVSAssembly card = card("Card", "orders", months());
      open();
      KpiCardData data = read(card);
      DataMap map = (DataMap) ReflectionTestUtils.getField(box, "dmap");
      assertEquals(data, map.copyData().get("Card", DataMap.CARD));
      map.rename("Card", "Card9");
      assertEquals(data, map.get("Card9", DataMap.CARD));
      map.removeAll("Card9");
      assertNull(map.get("Card9", DataMap.CARD));
   }

   // ------------------------------------------------------------------ dependencies

   @Test
   void theColumnsOfTheSettingsAreBound() throws Exception {
      sheet();
      sql(ws, "visits");
      TextVSAssembly card = card("Card", "orders", months());
      assertEquals(List.of("Amount", "Odate"), names(card.getBindingRefs()));

      KpiCard settings = withTrend(months());
      settings.setMode(Mode.ROW);
      settings.setPreviousColumn("Customer");
      settings.setTargetColumn("Region");
      settings.setTrendTable("visits");
      settings.setTrendDateField("Odate");
      settings.setTrendMeasure("Amount");
      turn(card, settings);
      assertTrue(names(card.getBindingRefs()).containsAll(
         List.of("Amount", "Customer", "Region", "Odate")));
      assertEquals(names(card.getBindingRefs()), names(card.getAllBindingRefs()));

      info(card).setKpiCard(null);
      assertEquals(List.of("Amount"), names(card.getBindingRefs()));
   }

   private static List<String> names(DataRef[] refs) {
      return Arrays.stream(refs).map(DataRef::getAttribute).toList();
   }

   // ------------------------------------------------------------------ script

   /** What a script gives the card as its value is what the card shows. */
   @Test
   void aScriptWritesTheValue() throws Exception {
      sheet();
      TextVSAssembly card = card("Card", "orders", new KpiCard());
      VSFormat format = info(card).getFormat().getUserDefinedFormat();
      format.setFormatValue("DecimalFormat");
      format.setFormatExtentValue("$#,##0");
      open();
      assertEquals("$524,287", info(card).getText());
      String[][] cases = { { "value = 7", "$7" }, { "this.value = 7", "$7" },
                           { "value = 'none'", "none" }, { "value = 7; value = null", "$524,287" },
                           { "text = 'x'; value = 7", "$7" }, { "value = 7; text = 'x'", "x" } };

      for(String[] test : cases) {
         info(card).setScript(test[0]);
         info(card).setScriptEnabled(true);
         box.executeView("Card", true);
         assertEquals(test[1], info(card).getText(), test[0]);
      }

      info(card).setScript("");
      box.executeView("Card", true);
      assertEquals("$524,287", info(card).getText());
   }

   // ------------------------------------------------------------------ thresholds

   /** A rule's threshold reads the card's values and its row, of the same refresh. */
   @Test
   void aThresholdReadsTheCard() throws Exception {
      sheet();
      KpiCard settings = months();
      settings.setTargetValue("200000");
      TextVSAssembly card = card("Card", "orders", settings);
      CalendarVSAssembly calendar = calendar("Cal", "orders", col("Odate"), "m2024-5");
      input("card", XSchema.DOUBLE, 9e9);
      open();
      TitleRun value = info(card).getRichTitle().getRun("value");
      Object[][] cases = {
         { "card.target", false }, { "card.target - 100000", true }, { "card.previous", true },
         { "card.previous * 100", false }, { "parameter.card", false }, { "card.nothing", false },
         { "viewsheet['card'].value", false }, { "viewsheet['card'].value - 9e9", true },
         { "Card.card.previous", true } };

      for(Object[] test : cases) {
         value.setHighlightGroup(rule((String) test[0]));
         box.executeView("Card", true);
         assertEquals(test[1], value.getMatchName() != null, (String) test[0]);
      }

      // May against April
      value.setHighlightGroup(rule("card.previous * 50"));
      box.executeView("Card", true);
      assertNull(value.getMatchName());
      pickDates(calendar, "m2024-4");
      box.executeView("Card", true);
      assertEquals("Hot", info(card).getRichTitle().getRun("value").getMatchName());

      TitleCell cell = info(card).getRichTitle().getCells().get(0);
      CellBox box1 = new CellBox();
      box1.setHighlightGroup(rule("card.previous"));
      box1.setDriver("=card.value");
      cell.setBox(box1);
      box.executeView("Card", true);
      assertEquals("Hot", box1.getMatchName());
   }

   @Test
   void aThresholdReadsTheRow() throws Exception {
      sheet();
      KpiCard settings = new KpiCard();
      settings.setMode(Mode.ROW);
      TextVSAssembly card = turn(text("Card", "orders", "Amount", "None"), settings);
      card.setPreConditionList(is(col("Region"), "North"));
      open();
      TitleRun value = info(card).getRichTitle().getRun("value");
      value.setHighlightGroup(rule("field['Amount'] - 1"));
      box.executeView("Card", true);
      assertEquals("Hot", value.getMatchName());
      value.setHighlightGroup(rule("field['Amount'] + 1"));
      box.executeView("Card", true);
      assertNull(value.getMatchName());
   }

   /** The names mean the card in its rules only. */
   @Test
   void otherConditionsDoNotSeeTheCard() throws Exception {
      sheet();
      card("Card", "orders", months());
      open();
      var env = box.getConditionAssetQuerySandbox(vs);
      assertFalse(env.createAssetQueryScope().hasMember("card"));
      assertFalse(env.createAssetQueryScope().hasMember("field"));
   }

   private static RunHighlightGroup rule(String threshold) {
      ExpressionValue value = new ExpressionValue();
      value.setType(ExpressionValue.JAVASCRIPT);
      value.setExpression(threshold);
      RunHighlightGroup group = new RunHighlightGroup();
      group.addHighlight("Hot", RichTitleRuleFixtures.rule(
         "Hot", XSchema.DOUBLE, XCondition.GREATER_THAN, value));
      return group;
   }

   // ------------------------------------------------------------------ a card being edited

   @Test
   void aDraftIsReadWithItsOwnSettings() throws Exception {
      sheet();
      sql(ws, "visits");
      KpiCard settings = months();
      settings.setTargetValue("=5 * 5");
      TextVSAssembly card = card("Card", "orders", settings);
      card.setPreConditionList(is(col("Region"), "East"));
      calendar("Cal", "orders", col("Odate"), "m2024-5");
      open();
      KpiCardData open = data(card);
      assertValues(53248, 576, open);
      Map<String, String> before = tables(true);
      String xml = xml(card);
      Object value = card.getValue();
      Object format = info(card).getDefaultFormat();
      List<Exception> messages = new ArrayList<>();
      WorksheetService.ASSET_EXCEPTIONS.set(messages);

      try {
         // conditions, settings, target
         TextVSAssembly draft = (TextVSAssembly) card.clone();
         KpiCard edited = info(draft).getKpiCard();
         draft.setPreConditionList(is(col("Region"), "West"));
         edited.setLikeWithLike(false);
         edited.setTargetValue("=value == null ? 1 : 2");
         edited.setTrend(Trend.BARS);
         KpiCardData data = box.readCard(draft);
         assertValues(73728, 2176, data);
         assertEquals(12, data.trend().size());
         assertNull(data.error());

         // another table and column
         draft = (TextVSAssembly) card.clone();
         draft.setPreConditionList(null);
         draft.setScalarBindingInfo(binding("visits", "Amount", "Sum"));
         assertValues(1, 2, box.readCard(draft));

         // a plain text turned into a card
         draft = (TextVSAssembly) card.clone();
         info(draft).setKpiCard(new KpiCard());
         assertEquals(53248, num(box.readCard(draft).value()));

         // failures are told, and only here
         draft = (TextVSAssembly) card.clone();
         info(draft).getKpiCard().setTargetValue("=nosuch.thing");
         data = box.readCard(draft);
         assertValues(53248, 576, data);
         assertTrue(data.error().contains("nosuch"), data.error());
         info(draft).getKpiCard().setDateField("Nowhere");
         info(draft).getKpiCard().setTargetValue(null);
         assertEquals("The card cannot use the column Nowhere.", box.readCard(draft).error());
         assertEquals(List.of(), messages);
         assertSame(messages, WorksheetService.ASSET_EXCEPTIONS.get());
      }
      finally {
         WorksheetService.ASSET_EXCEPTIONS.remove();
      }

      // the open dashboard is as before
      assertSame(open, data(card));
      assertEquals(value, card.getValue());
      assertEquals(format, info(card).getDefaultFormat());
      assertEquals(xml, xml(card));
      assertEquals(before, tables(true));
      assertFalse(vs.getViewsheetInfo().isMetadata());
      int from = SQL.size();
      box.executeOutput(card.getAssemblyEntry());
      assertEquals(from, SQL.size());
   }

   private static String xml(TextVSAssembly card) {
      StringWriter buffer = new StringWriter();
      card.writeXML(new PrintWriter(buffer, true));
      return buffer.toString();
   }

   /** What is wrong with the binding of a draft is told as any other failure. */
   @Test
   void aDraftWhoseBindingFails() throws Exception {
      sheet();
      TextVSAssembly card = card("Card", "orders", months());
      open();
      List<Exception> messages = new ArrayList<>();
      WorksheetService.ASSET_EXCEPTIONS.set(messages);

      try {
         TextVSAssembly draft = (TextVSAssembly) card.clone();
         draft.setScalarBindingInfo(binding("gone", "Amount", "Sum"));
         // the table is the first failure
         info(draft).getKpiCard().setTargetValue("=nosuch.thing");
         KpiCardData data = box.readCard(draft);
         assertNull(data.value());
         assertTrue(data.error().contains("\"gone\""), data.error());

         draft = (TextVSAssembly) card.clone();
         draft.setScalarBindingInfo(binding("orders", "=nosuch.thing", "Sum"));
         data = box.readCard(draft);
         assertTrue(data.error().contains("nosuch"), data.error());
         assertEquals(List.of(), messages);
      }
      finally {
         WorksheetService.ASSET_EXCEPTIONS.remove();
      }

      // not a failure of the draft
      ViewsheetSandbox spy = Mockito.spy(box);
      TextVSAssembly draft = (TextVSAssembly) card.clone();
      doThrow(new CancelledException("a")).when(spy).executeDynamicValues(same(draft), any());
      assertThrows(CancelledException.class, () -> spy.readCard(draft));
      assertValues(126976, 4032, read(card));
   }

   /** The conditions of a draft count under any name. */
   @Test
   void aDraftOfAnotherName() throws Exception {
      sheet();
      card("Card", "orders", months());
      calendar("Cal", "orders", col("Odate"), "m2024-5");
      open();

      // of the card, of nothing, and of an object without conditions
      for(String name : new String[] { "Card", "New", "Cal" }) {
         TextVSAssembly draft = new TextVSAssembly(vs, name);
         draft.setScalarBindingInfo(binding("orders", "Amount", "Sum"));
         turn(draft, months());
         draft.setPreConditionList(is(col("Region"), "East"));
         assertValues(53248, 576, box.readCard(draft));
      }
   }

   /** A clone shares the values of its binding with the open card. */
   @Test
   void theBindingOfADraftIsItsOwn() throws Exception {
      sheet();
      TextVSAssembly card = card("Card", "orders", months());
      card.getScalarBindingInfo().setAggregateValue("=card.value == 7 ? 'Max' : 'Sum'");
      open();
      assertEquals(126976, num(read(card).value()));
      assertEquals("Sum", card.getScalarBindingInfo().getRuntimeAggregateValue());
      TextVSAssembly draft = (TextVSAssembly) card.clone();
      info(draft).setCardData(data(card).toBuilder().value(7).build());
      assertEquals(65536, num(box.readCard(draft).value()));
      assertEquals("Max", draft.getScalarBindingInfo().getRuntimeAggregateValue());
      assertEquals("Sum", card.getScalarBindingInfo().getRuntimeAggregateValue());
   }

   /** The expressions of a draft find what those of the open card find. */
   @Test
   void theExpressionsOfADraft() throws Exception {
      sheet();
      TextVSAssembly card = card("Card", "orders", months());
      text("Twin", "orders");
      card("Card2", "orders", months());
      input("goal", XSchema.DOUBLE, 5.0);
      open();
      Map<String, Object> found = new LinkedHashMap<>();
      Map<String, Object> read = new LinkedHashMap<>();

      for(String expression : List.of(
         "Twin.value", "viewsheet['Twin'].value", "goal.value", "parameter.goal", "card.value",
         "value", "this.value", "Card2.card.previous", "Card.value",
         "viewsheet['Card'].card.change", "Card.card.previous", "'l' + field['Region']",
         "CALC.abs(-2)"))
      {
         DynamicValue value = new DynamicValue("=" + expression);
         box.executeDynamicValue(value, "Card", null);
         found.put(expression, String.valueOf(value.getRValue()));
         TextVSAssembly draft = (TextVSAssembly) card.clone();
         value = new DynamicValue("=" + expression);
         box.executeDynamicValues(draft, List.of(value));
         read.put(expression, String.valueOf(value.getRValue()));
      }

      assertEquals(found, read);
      assertFalse(found.containsValue("null"), found.toString());

      // its own value, not that of the open card
      TextVSAssembly other = (TextVSAssembly) card.clone();
      other.setScalarBindingInfo(binding("orders", "Amount", "Max"));
      info(other).setCardData(box.readCard(other));

      for(String expression : List.of("value", "this.value", "card.value")) {
         DynamicValue value = new DynamicValue("=" + expression);
         box.executeDynamicValues(other, List.of(value));
         assertEquals(65536, num(value.getRValue()), expression);
      }

      info(other).setCardData(null);
      DynamicValue none = new DynamicValue("=value == null ? 'none' : value");
      box.executeDynamicValues(other, List.of(none));
      assertEquals("none", none.getRValue());
      TextVSAssembly draft = (TextVSAssembly) card.clone();
      info(draft).getKpiCard().setTargetValue("=goal.value * 2");
      KpiCardData data = box.readCard(draft);
      assertNull(data.error());
      assertEquals(10, num(data.target()));
   }

   /** An equal draft runs no statement again, and a draft cancels no query of the open card. */
   @Test
   void aDraftHasQueriesOfItsOwn() throws Exception {
      sheet();
      TextVSAssembly card = card("Card", "orders", withTrend(months()));
      open();
      long cancels = box.getQueryManager("Card").getCancelCount();
      TextVSAssembly draft = (TextVSAssembly) card.clone();
      info(draft).getKpiCard().setTrendPoints(5);
      box.readCard(draft);
      int from = SQL.size();
      info(draft).getKpiCard().setTinted(true);
      assertEquals(5, box.readCard(draft).trend().size());
      assertEquals(from, SQL.size());
      assertEquals(cancels, box.getQueryManager("Card").getCancelCount());

      AssetDataCache.getCache().clearCache();
      onStatement = () -> box.getQueryManager("Card^draft").cancel();
      assertThrows(CancelledException.class, () -> box.readCard(draft));
   }

   /** The values of a draft's pieces read the draft. */
   @Test
   void theValuesOfADraft() throws Exception {
      sheet();
      TextVSAssembly card = card("Card", "orders", months());
      open();
      TextVSAssembly draft = (TextVSAssembly) card.clone();
      info(draft).setCardData(KpiCardData.builder().value(7).fields(Map.of("A", 8)).build());
      DynamicValue value = new DynamicValue("=card.value + field['A']");
      box.executeDynamicValues(draft, List.of(value));
      assertEquals(15, num(value.getRValue()));
      TitleRun run = info(draft).getRichTitle().getRun("value");
      run.setHighlightGroup(rule("card.value - 1"));
      box.executeDynamicValues(draft, info(draft).getRichTitle().getDynamicValues());
      box.matchRichTitle(draft, info(draft).getRichTitle());
      assertEquals("Hot", run.getMatchName());
      assertEquals(126976, num(data(card).value()));
   }

   // ------------------------------------------------------------------ the composer

   @Test
   void theComposerReadsLiveData() throws Exception {
      sheet();
      TextVSAssembly card = card("Card", "orders", withTrend(months()));
      calendar("Cal", "orders", col("Odate"), "m2024-5");
      open();
      ViewsheetSandbox composer = new ViewsheetSandbox(
         vs, AbstractSheet.SHEET_DESIGN_MODE, ThreadContext.getPrincipal(), false,
         box.getAssetEntry());

      try {
         vs.getViewsheetInfo().setMetadata(false);
         composer.resetDataMap("Card");
         composer.executeOutput(card.getAssemblyEntry());
         assertValues(126976, 4032, data(card));

         // a failing query switches nothing to sample data for a card
         AssetDataCache.getCache().clearCache();
         onStatement = () -> {
            throw new IllegalStateException("broken");
         };
         composer.resetDataMap("Card");
         WorksheetService.ASSET_EXCEPTIONS.set(new ArrayList<>());
         composer.executeOutput(card.getAssemblyEntry());
         onStatement = null;
         assertNull(data(card).value());
         assertTrue(data(card).error().contains("broken"), data(card).error());
         assertFalse(vs.getViewsheetInfo().isMetadata());

         // sample data: every piece shows, and no date is read
         vs.getViewsheetInfo().setMetadata(true);
         info(card).getKpiCard().setTargetValue("5");
         composer.resetDataMap("Card");
         int from = SQL.size();
         composer.executeOutput(card.getAssemblyEntry());
         assertEquals(from, SQL.size());
         KpiCardData data = data(card);
         assertNotNull(data.value());
         assertNotNull(data.change());
         assertEquals("vs previous month", data.compareLabel());
         assertEquals(12, data.trend().size());
         assertEquals(5.0, data.target());
         assertTrue(data.targetLabel().endsWith("of target 5"), data.targetLabel());
         assertNull(data.error());
      }
      finally {
         WorksheetService.ASSET_EXCEPTIONS.remove();
         composer.dispose();
      }
   }
}
