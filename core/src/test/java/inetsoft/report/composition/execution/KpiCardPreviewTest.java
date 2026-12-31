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

import com.fasterxml.jackson.databind.ObjectMapper;
import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.report.LibManagerProvider;
import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.report.composition.VSModelTrapContext;
import inetsoft.sree.SreeEnv;
import inetsoft.sree.security.SecurityEngine;
import inetsoft.uql.asset.AbstractSheet;
import inetsoft.uql.asset.AssetEntry;
import inetsoft.uql.asset.SourceInfo;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.service.DataSourceRegistry;
import inetsoft.uql.util.QueryManager;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.internal.TextVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.kpicard.KpiCard;
import inetsoft.uql.viewsheet.internal.kpicard.KpiCard.*;
import inetsoft.uql.viewsheet.internal.kpicard.KpiCardData;
import inetsoft.uql.viewsheet.internal.kpicard.KpiCardLayouts;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import inetsoft.util.CancelledException;
import inetsoft.util.Catalog;
import inetsoft.util.ThreadContext;
import inetsoft.web.composer.model.vs.DataOutputPaneModel;
import inetsoft.web.composer.vs.kpicard.*;
import inetsoft.web.composer.vs.kpicard.KpiCardPreviewModel.TrendRoom;
import inetsoft.web.composer.vs.richtitle.*;
import inetsoft.web.portal.controller.database.QueryManagerService;
import inetsoft.web.viewsheet.model.VSTextModel;
import inetsoft.web.viewsheet.service.VSDialogService;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.context.ContextConfiguration;

import java.awt.*;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.security.Principal;
import java.util.List;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * The preview of a card's form reads the database with the unsaved settings, and leaves nothing of
 * them in the open dashboard.
 */
@ContextConfiguration(classes = KpiCardPreviewTest.EngineConfiguration.class)
@Tag("core")
class KpiCardPreviewTest extends KpiCardFixture {
   @Configuration
   static class EngineConfiguration {
      @Bean
      public ViewsheetService viewsheetService() {
         return mock(ViewsheetService.class);
      }
   }

   // ------------------------------------------------------------------ what it reads

   /** What the viewer filters and brushes counts as for the card itself. */
   @Test
   void theFiltersOfTheDashboardCount() throws Exception {
      sheet();
      TextVSAssembly card = card("Card", "orders", new KpiCard());
      calendar("Cal", "orders", col("Odate"), "m2024-4");
      SelectionListVSAssembly region = list("Regions", col("Region"), "orders");
      ChartVSAssembly chart = chart();
      open();
      KpiCard edited = withTrend(months());

      assertShows("4032", preview(card, edited));
      click(region, "East"::equals);
      KpiCardPreviewModel model = preview(card, edited);
      assertShows(num(plain("sum(amount)", "orders", MAY + " and region = 'East'")).toString(), model);
      brush(chart, "C1");
      box.updateAssembly("Chart");
      model = preview(card, edited);
      assertShows(num(plain("sum(amount)", "orders",
                             MAY + " and region = 'East' and customer = 'C1'")).toString(), model);

      assertSavedAlike(card, edited, model);
   }

   /** The rows that the author may see, and no others. */
   @Test
   void onlyTheRowsTheAuthorMaySee() throws Exception {
      sheet("secured");
      TextVSAssembly card = card("Card", "secured", new KpiCard());
      calendar("Cal", "secured", col("Odate"), "m2024-4");
      open();
      KpiCard edited = withTrend(months());
      String all = num(plain("sum(amount)", "secured", MAY)).toString();
      assertShows(all, preview(card, edited));

      secure("region <> 'South'");
      AssetDataCache.getCache().clearCache();
      KpiCardPreviewModel model = preview(card, edited);
      assertShows("4032", model);
      assertSavedAlike(card, edited, model);
   }

   /** The value of another table, column and aggregate, that the open card isn't bound to. */
   @Test
   void theBindingOfTheFormCounts() throws Exception {
      sheet();
      sql(ws, "visits");
      TextVSAssembly card = card("Card", "orders", new KpiCard());
      open();
      KpiCardData open = data(card);
      String xml = xml(card);

      assertShows("3", preview(card, request(new KpiCard(), "visits", "Amount", "Sum")));
      assertShows("2", preview(card, request(new KpiCard(), "visits", "Amount", "Max")));

      assertSame(open, data(card));
      assertEquals(xml, xml(card));
   }

   @Test
   void theRowOfTheTable() throws Exception {
      sheet();
      TextVSAssembly card = card("Card", "orders", new KpiCard());
      open();
      KpiCard edited = new KpiCard();
      edited.setMode(Mode.ROW);
      edited.setLabel("=field['Region']");
      KpiCardPreviewModel model = preview(card, edited);
      assertTrue(model.isMoreRows());
      assertShows("1", model);
      assertShows("East", model);
      assertFalse(preview(card, new KpiCard()).isMoreRows());
   }

   /** An aggregate that a row doesn't use comes back with "Calculate". */
   @Test
   void readingARowKeepsTheAggregate() throws Exception {
      sheet();
      KpiCard settings = new KpiCard();
      settings.setMode(Mode.ROW);
      TextVSAssembly card = card("Card", "orders", settings);
      card.getScalarBindingInfo().setScale(2);
      open();
      String xml = xml(card);
      assertEquals(0.5, ((Number) read(card).value()).doubleValue(), "the scale counts");
      assertEquals("Sum", card.getScalarBindingInfo().getAggregateValue());
      assertEquals(xml, xml(card));

      KpiCardPreviewRequest request = KpiCardPreviewRequest.builder()
         .from(request(settings, "orders", "Amount", "Sum")).data(null).build();
      preview(card, request);
      assertEquals(xml, xml(card));
   }

   // ------------------------------------------------------------------ how often it reads

   /** A change of the look is drawn with the data that is there. */
   @Test
   void aChangeOfTheLookReadsNothing() throws Exception {
      sheet();
      TextVSAssembly card = card("Card", "orders", new KpiCard());
      calendar("Cal", "orders", col("Odate"), "m2024-4");
      open();
      KpiCard edited = withTrend(months());
      edited.setTargetValue("5000");
      int from = SQL.size();
      KpiCardPreviewModel model = preview(card, edited);
      assertTrue(SQL.size() > from, "premise: the first one reads");
      from = SQL.size();

      edited.setAccent(Color.MAGENTA);
      edited.setTinted(true);
      edited.setStripes(List.of(Side.LEFT));
      edited.setLabel("May");
      edited.setTrend(Trend.BARS);
      edited.setTargetDisplay(TargetDisplay.DIFFERENCE);

      for(Layout layout : Layout.values()) {
         edited.setLayout(layout);
         KpiCardPreviewModel changed = preview(card, edited);
         assertShows("4032", changed);
         assertShows("May", changed);
      }

      assertEquals(from, SQL.size());
      edited.setComparison(Comparison.LAST_YEAR);
      preview(card, edited);
      assertTrue(SQL.size() > from, "another comparison reads");
   }

   /** Of ten quick changes only the last keeps its query, and only the last answers. */
   @Test
   @Timeout(60)
   void aNewerPreviewCancelsTheOneBefore() throws Exception {
      sheet();
      TextVSAssembly card = card("Card", "orders", new KpiCard());
      open();
      KpiCardData open = data(card);
      long cancels = box.getQueryManager("Card").getCancelCount();
      Semaphore started = new Semaphore(0);
      CountDownLatch release = new CountDownLatch(1);
      List<Long> cancelled = Collections.synchronizedList(new ArrayList<>());
      onStatement = () -> {
         QueryManager manager = box.getQueryManager("Card^draft");
         long count = manager.getCancelCount();
         cancelled.add(count);
         started.release();

         while(manager.getCancelCount() == count && !await(release, 5)) {
            // a slow statement
         }
      };
      Principal user = ThreadContext.getPrincipal();
      ExecutorService pool = Executors.newCachedThreadPool();

      try {
         List<Future<KpiCardPreviewModel>> answers = new ArrayList<>();

         for(int i = 0; i < 10; i++) {
            KpiCard edited = months();
            edited.setCount(i + 2);
            edited.setComparison(Comparison.LAST_N);
            edited.setThisPeriod(ThisPeriod.DATE);
            edited.setDateValue("2024-06-30");
            answers.add(pool.submit(() -> {
               ThreadContext.setPrincipal(user);
               return preview(card, edited);
            }));
            assertTrue(started.tryAcquire(20, TimeUnit.SECONDS), "preview " + i + " reads");
         }

         release.countDown();
         assertNull(answers.get(9).get(20, TimeUnit.SECONDS).getError());
         KpiCard last = months();
         last.setCount(11);
         last.setComparison(Comparison.LAST_N);
         last.setThisPeriod(ThisPeriod.DATE);
         last.setDateValue("2024-06-30");
         assertEquals(json(preview(card, last).getTitle()), json(answers.get(9).get().getTitle()));
         assertTrue(texts(answers.get(9).get().getTitle()).size() > 1);

         for(int i = 0; i < 9; i++) {
            Future<KpiCardPreviewModel> answer = answers.get(i);
            ExecutionException ex = assertThrows(
               ExecutionException.class, () -> answer.get(20, TimeUnit.SECONDS), "preview " + i);
            assertInstanceOf(CancelledException.class, ex.getCause());
         }

         for(int i = 1; i < 10; i++) {
            assertTrue(cancelled.get(i) > cancelled.get(i - 1),
                       "the one before is cancelled when the next reads: " + cancelled);
         }
      }
      finally {
         release.countDown();
         pool.shutdown();
         assertTrue(pool.awaitTermination(20, TimeUnit.SECONDS));
      }

      assertSame(open, data(card));
      assertEquals(cancels, box.getQueryManager("Card").getCancelCount());
   }

   /** The card on the canvas reads at the same time, each with its own settings. */
   @Test
   @Timeout(60)
   void aPreviewDuringTheReadOfTheCard() throws Exception {
      sheet();
      TextVSAssembly card = card("Card", "orders", months());
      calendar("Cal", "orders", col("Odate"), "m2024-4");
      open();
      box.resetDataMap("Card");
      AssetDataCache.getCache().clearCache();
      CountDownLatch reading = new CountDownLatch(1);
      CountDownLatch release = new CountDownLatch(1);
      Thread[] reader = new Thread[1];
      Principal user = ThreadContext.getPrincipal();
      ExecutorService pool = Executors.newSingleThreadExecutor();
      AtomicInteger statements = new AtomicInteger();
      onStatement = () -> {
         if(statements.getAndIncrement() == 0) {
            reading.countDown();
            await(release, 20000);
         }
      };

      try {
         Future<?> refresh = pool.submit(() -> {
            ThreadContext.setPrincipal(user);
            box.executeOutput(card.getAssemblyEntry());
            return null;
         });
         assertTrue(reading.await(20, TimeUnit.SECONDS));
         KpiCard edited = months();
         edited.setComparison(Comparison.LAST_YEAR);
         edited.setTargetValue("8064");
         KpiCardPreviewModel model = preview(card, edited);
         assertShows("4032", model);
         assertEquals(List.of("4032", "50% of target 8064"), written(model));
         assertNull(model.getError());
         assertFalse(refresh.isDone(), "the card still reads");
         release.countDown();
         refresh.get(20, TimeUnit.SECONDS);
      }
      finally {
         release.countDown();
         pool.shutdown();
         assertTrue(pool.awaitTermination(20, TimeUnit.SECONDS));
      }

      assertValues(4032, 48, data(card));
      assertNull(data(card).target());
      assertNull(data(card).error());
   }

   // ------------------------------------------------------------------ nothing to read

   @Test
   void withoutAnythingToShow() throws Exception {
      createTable("nothing", new Object[0][]);
      sheet();
      sql(ws, "nothing");
      TextVSAssembly card = card("Card", "orders", new KpiCard());
      open();
      KpiCard edited = withTrend(months());
      edited.setTargetValue("50000");

      for(Mode mode : Mode.values()) {
         edited.setMode(mode);
         int from = SQL.size();

         for(String[] data : new String[][] { { "nothing", "Amount", "Sum" }, { null, null, null },
                                              { "orders", null, null } })
         {
            String name = mode + " " + Arrays.toString(data);
            KpiCardPreviewModel model =
               preview(card, request(edited, data[0], data[1], data[2]));
            assertEquals(List.of("\u2014"), written(model), name);
            assertEquals(List.of(), kinds(model), name);
            String all = mapper.writeValueAsString(model.getTitle()) + model.getSpoken();
            assertFalse(all.contains("NaN") || all.contains("\"null\"") ||
                           all.contains("undefined"), all);

            if(data[0] == null) {
               assertEquals(from, SQL.size(), "no query without a table");
            }

            from = SQL.size();
         }
      }
   }

   // ------------------------------------------------------------------ failures

   @Test
   void aFailedReadIsToldInThePreviewOnly() throws Exception {
      sheet();
      TextVSAssembly card = card("Card", "orders", new KpiCard());
      compose();
      KpiCardData open = data(card);
      String xml = xml(card);
      onStatement = () -> {
         throw new IllegalStateException("table is broken");
      };
      KpiCard edited = months();
      KpiCardPreviewModel model = preview(card, edited);
      assertShows("\u2014", model);
      assertTrue(model.getError().contains("table is broken"), model.getError());
      assertFalse(model.getError().contains("\n") || model.getError().contains("<"));
      assertFalse(vs.getViewsheetInfo().isMetadata());
      assertSame(open, data(card));
      assertEquals(xml, xml(card));

      onStatement = null;
      model = preview(card, edited);
      assertNull(model.getError());
      assertShows("126976", model);
   }

   /** A target that is a script doesn't run a query again that failed. */
   @ParameterizedTest
   @ValueSource(strings = { "5", "=card.previous * 1.1", "=card.previous.toFixed(0)" })
   void aFailedValueIsReadOnce(String target) throws Exception {
      sheet();
      TextVSAssembly card = card("Card", "orders", months());
      compose();
      AtomicInteger statements = new AtomicInteger();
      onStatement = () -> {
         statements.incrementAndGet();
         throw new IllegalStateException("table is broken");
      };
      KpiCard edited = months();
      edited.setTargetValue(target);
      AssetDataCache.getCache().clearCache();
      KpiCardPreviewModel model = preview(card, edited);
      assertEquals(1, statements.get());
      assertTrue(model.getError().contains("table is broken"), model.getError());
      assertShows("\u2014", model);
   }

   /** An empty period has no value, and yet numbers that a target can use. */
   @Test
   void aMissingValueIsNoFailedOne() throws Exception {
      sheet();
      TextVSAssembly card = card("Card", "orders", new KpiCard());
      open();
      assertNull(data(card).previous(), "premise: the open card has no earlier value");
      KpiCard edited = months();
      edited.setThisPeriod(ThisPeriod.DATE);
      edited.setDateValue("2024-07-15");
      edited.setLikeWithLike(false);
      edited.setTargetValue("=card.previous.toFixed(0)");
      edited.setLabel("='target ' + card.target");
      KpiCardPreviewModel model = preview(card, edited);
      assertNull(model.getError());
      assertShows("\u2014", model);
      assertShows("target 126976", model);
   }

   /** Only the trend is missing. */
   @Test
   void aFailedTrendLeavesTheNumbers() throws Exception {
      sheet();
      TextVSAssembly card = card("Card", "orders", new KpiCard());
      calendar("Cal", "orders", col("Odate"), "m2024-4");
      compose();
      KpiCard edited = withTrend(months());
      KpiCardPreviewModel whole = preview(card, edited);
      assertTrue(kinds(whole).contains("trend"));
      AssetDataCache.getCache().clearCache();
      int from = SQL.size();
      preview(card, edited);
      int last = SQL.size() - from;
      AssetDataCache.getCache().clearCache();
      AtomicInteger statements = new AtomicInteger();
      onStatement = () -> {
         if(statements.incrementAndGet() == last) {
            throw new IllegalStateException("no trend");
         }
      };
      KpiCardPreviewModel model = preview(card, edited);
      assertTrue(model.getError().contains("no trend"), model.getError());
      assertEquals(written(whole), written(model));
      assertEquals(3, written(model).size(), written(model).toString());
      assertFalse(kinds(model).contains("trend"));
   }

   /** The form tells what the card has too little of, and nothing where the trend is drawn. */
   @Test
   void aTrendWithoutRoomIsTold() throws Exception {
      sheet();
      TextVSAssembly card = card("Card", "orders", new KpiCard());
      calendar("Cal", "orders", col("Odate"), "m2024-4");
      // as the toolbox makes one
      card.setPixelSize(new Dimension(280, 100));
      open();
      KpiCard edited = withTrend(months());
      Set<TrendRoom> told = new HashSet<>();

      for(int width = 400; width >= 100; width -= 20) {
         KpiCardPreviewModel model = sized(card, edited, width, 100, true);
         assertEquals(kinds(model).contains("trend") ? null : TrendRoom.WIDTH,
                      model.getTrendRoom(), "width " + width);
         told.add(model.getTrendRoom());
      }

      assertEquals(new HashSet<>(Arrays.asList(null, TrendRoom.WIDTH)), told);
      int narrow = 200;
      assertEquals(TrendRoom.WIDTH, sized(card, edited, narrow, 100, true).getTrendRoom());
      edited.setLayout(Layout.TREND_BELOW);
      assertNull(sized(card, edited, narrow, 100, true).getTrendRoom(), "another layout");
      int whole = 0;

      for(int height = 200; height >= 20; height--) {
         KpiCardPreviewModel model = sized(card, edited, narrow, height, false);
         int bottom = bottomOfTrend(model);
         assertEquals(bottom <= height ? null : TrendRoom.HEIGHT, model.getTrendRoom(),
                      "height " + height);
         whole += bottom <= height ? 1 : 0;
      }

      assertTrue(whole > 0 && whole < 180, "premise: " + whole);

      // none of these is about the room
      edited.setTrend(Trend.NONE);
      assertNull(sized(card, edited, narrow, 40, false).getTrendRoom());
      edited.setLayout(Layout.TREND_BESIDE);
      withTrend(edited).setDateField(null);
      assertNull(sized(card, edited, narrow, 100, true).getTrendRoom(), "no date");
      KpiCard deleted = withTrend(months());
      KpiCardPreviewRequest request = request(deleted, "orders", "Amount", "Sum");
      RichTitle title = KpiCardLayouts.build(deleted);
      KpiCardLayouts.removePiece(title, "trend");
      request = KpiCardPreviewRequest.builder().from(request).width(narrow)
         .pane(KpiCardPaneModel.builder().from(request.pane())
                  .title(RichTitleDrafts.fromRichTitle(title)).build()).build();
      assertNull(preview(card, request).getTrendRoom(), "deleted in Advanced");
   }

   // the card has neither a border nor a padding
   private static int bottomOfTrend(KpiCardPreviewModel model) {
      for(ResolvedCell cell : model.getTitle().getCells()) {
         for(ResolvedLine line : cell.getLines()) {
            for(ResolvedRun run : line.getRuns()) {
               if("trend".equals(run.getKind())) {
                  return cell.getY() + line.getTop() + run.getTop() + run.getHeight();
               }
            }
         }
      }

      throw new AssertionError("no trend");
   }

   private KpiCardPreviewModel sized(TextVSAssembly card, KpiCard settings, int width,
                                     int height, boolean follow) throws Exception
   {
      return preview(card, KpiCardPreviewRequest.builder()
         .from(request(settings, "orders", "Amount", "Sum")).width(width).height(height)
         .followContent(follow).build());
   }

   /** The rest of the card is drawn, so that it can still be worked on. */
   @Test
   void aBindingThatCannotBeUsedCostsTheNumbersOnly() throws Exception {
      sheet();
      TextVSAssembly card = card("Card", "orders", new KpiCard());
      open();
      KpiCard edited = months();
      edited.setLabel("Orders");
      // needs the numbers, and isn't what is wrong
      edited.setTargetValue("=card.previous.toFixed(0)");
      Map<List<String>, String> messages = new LinkedHashMap<>();
      messages.put(List.of("gone", "Amount", "Sum"), "gone");
      messages.put(List.of("orders", "=nosuch.x", "Sum"), "Value: ");
      messages.put(List.of("orders", "Amount", "=nosuch.x"), "Aggregate: ");

      for(Map.Entry<List<String>, String> entry : messages.entrySet()) {
         List<String> data = entry.getKey();
         KpiCardPreviewRequest request =
            request(edited, data.get(0), data.get(1), data.get(2));
         KpiCardPreviewModel model = preview(card, request);
         assertShows("Orders", model);
         assertShows("\u2014", model);
         assertTrue(entry.getValue().endsWith(" ") ?
                       model.getError().startsWith(entry.getValue()) :
                       model.getError().contains(entry.getValue()), model.getError());
         RichTitlePreviewModel advanced = service().previewAdvanced(
            "rid", "Card", KpiCardPreviewRequest.builder().from(request)
               .draft(RichTitleDrafts.fromRichTitle(KpiCardLayouts.build(edited))).build(), null);
         assertTrue(texts(advanced.getTitle()).contains("Orders"));
      }
   }

   /** The field whose expression failed is named, and one that isn't used isn't run. */
   @Test
   void aFailedFieldIsNamed() throws Exception {
      sheet();
      TextVSAssembly card = card("Card", "orders", new KpiCard());
      open();
      KpiCard edited = months();
      edited.setTargetValue("=nosuch.target");
      edited.setDateValue("=nosuch.date");
      KpiCardPreviewModel model = preview(card, edited);
      assertTrue(model.getError().startsWith("Target: "), model.getError());
      assertTrue(model.getError().contains("nosuch"), model.getError());
      assertShows("126976", model);

      edited.setTargetValue("5");
      assertNull(preview(card, edited).getError(), "the date isn't used");
      edited.setThisPeriod(ThisPeriod.DATE);
      model = preview(card, edited);
      assertTrue(model.getError().startsWith("Date: "), model.getError());

      // a column is no expression
      edited.setThisPeriod(ThisPeriod.FOLLOW);
      edited.setDateField("Nowhere");
      assertEquals("The card cannot use the column Nowhere.", preview(card, edited).getError());
   }

   /** A target that gives no number leaves the card without a word, so the preview tells. */
   @Test
   void aTargetWithoutANumberIsTold() throws Exception {
      sheet();
      TextVSAssembly card = card("Card", "orders", new KpiCard());
      compose();
      String told = Catalog.getCatalog().getString("composer.vs.kpiCard.hint.noTarget");

      for(String target : List.of("='x'", "=1/0", "=0/0", "=null", "=''", "$(goal)")) {
         KpiCard edited = months();
         edited.setTargetValue(target);
         KpiCardPreviewModel model = preview(card, edited);
         assertEquals(told, model.getError(), target);
         assertFalse(kinds(model).contains("progress"), target);
         assertShows("126976", model);
      }

      for(String target : Arrays.asList(null, "", "5", "0", "-5", "='5'", "=card.value * 1.1")) {
         KpiCard edited = months();
         edited.setTargetValue(target);
         assertNull(preview(card, edited).getError(), target);
      }

      // another failure is told first
      KpiCard edited = months();
      edited.setTargetValue("='x'");
      edited.setLabel("=nosuch.label");
      assertTrue(preview(card, edited).getError().startsWith("Label: "));

      // the column counts, not what was entered
      edited = new KpiCard();
      edited.setMode(Mode.ROW);
      edited.setTargetValue("='x'");
      edited.setTargetColumn("Amount");
      assertNull(preview(card, edited).getError());

      // without rows there is nothing to work a target out from
      createTable("nothing", new Object[0][]);
      sheet("nothing");
      card = card("Card", "nothing", new KpiCard());
      compose();
      edited = new KpiCard();
      edited.setTargetValue("=card.value");
      assertNull(preview(card, edited).getError());
      edited.setTargetValue("$(goal)");
      assertEquals(told, preview(card, edited).getError());
   }

   /** An expression finds in the preview whatever it finds on the open card. */
   @Test
   void anExpressionReadsTheSameAsOnTheCard() throws Exception {
      sheet();
      KpiCard settings = months();
      TextVSAssembly card = card("Card", "orders", settings);
      text("Twin", "orders");
      card("Card2", "orders", months());
      TextInputVSAssembly goal = new TextInputVSAssembly(vs, "goal");
      goal.setDataType(XSchema.DOUBLE);
      goal.setSelectedObject(5.0);
      vs.addAssembly(goal);
      open();
      Map<String, String> found = new LinkedHashMap<>();
      Map<String, String> drawn = new LinkedHashMap<>();

      for(String expression : List.of(
         "'a' + Twin.value", "'b' + viewsheet['Twin'].value", "'c' + goal.value",
         "'d' + parameter.goal", "'e' + card.value", "'f' + value", "'g' + this.value",
         "'h' + Card2.card.previous", "'i' + Card.value", "'j' + viewsheet['Card'].card.change",
         "'k' + Card.card.previous", "'l' + field['Region']", "'m' + CALC.abs(-2)"))
      {
         KpiCard edited = months();
         edited.setLabel("=" + expression);
         drawn.put(expression, texts(preview(card, edited).getTitle()).get(0));
         turn(card, edited.clone());
         box.executeView("Card", true);
         found.put(expression, texts(new VSTextModel(card, rvs()).getRichTitle()).get(0));
      }

      assertEquals(found, drawn);
      KpiCard edited = months();
      edited.setTargetValue("=goal.value * 2");
      KpiCardPreviewModel model = preview(card, edited);
      assertNull(model.getError());
      assertTrue(written(model).stream().anyMatch(text -> text.endsWith("of target 10")),
                 written(model).toString());
   }

   /** The card's own numbers are those of the form's binding, not of the open card. */
   @ParameterizedTest
   @ValueSource(strings = { "Max", "Count" })
   void anExpressionReadsTheNumbersOfTheForm(String aggregate) throws Exception {
      sheet();
      TextVSAssembly card = card("Card", "orders", months());
      open();

      for(String label : List.of("value", "this.value", "card.value", "card.previous")) {
         for(String target : List.of("5", "=card.previous * 1.1", "=value * 2")) {
            card.setScalarBindingInfo(binding("orders", "Amount", "Sum"));
            turn(card, months());
            box.resetDataMap("Card");
            box.executeOutput(card.getAssemblyEntry());
            box.executeView("Card", true);
            KpiCard edited = months();
            edited.setLabel("='n ' + " + label);
            edited.setTargetValue(target);
            AssetDataCache.getCache().clearCache();
            int from = SQL.size();
            KpiCardPreviewModel model =
               preview(card, request(edited, "orders", "Amount", aggregate));
            int read = SQL.size() - from;
            assertNull(model.getError());

            // as after OK, which reads the card more than once
            card.setScalarBindingInfo(binding("orders", "Amount", aggregate));
            turn(card, edited.clone());
            reset();
            assertSavedAlike(card, edited, model);

            // the second read of a target like that comes from the cache
            edited.setTargetValue("5");
            AssetDataCache.getCache().clearCache();
            from = SQL.size();
            preview(card, request(edited, "orders", "Amount", aggregate));
            assertTrue(read > 0, "premise: it reads");
            assertEquals(SQL.size() - from, read, target);
         }
      }
   }

   /** A piece that fails now doesn't keep the text it has on the open card. */
   @Test
   void aFailedPieceKeepsNoOldText() throws Exception {
      createTable("nothing", new Object[0][]);
      sheet();
      sql(ws, "nothing");
      KpiCard settings = new KpiCard();
      settings.setLabel("='was ' + card.value.toFixed(0)");
      TextVSAssembly card = card("Card", "orders", settings);
      open();
      box.executeView("Card", true);
      assertTrue(texts(new VSTextModel(card, rvs()).getRichTitle()).contains("was 524287"));
      KpiCardPreviewRequest request = request(settings, "nothing", "Amount", "Sum");
      request = KpiCardPreviewRequest.builder().from(request).pane(
         KpiCardPaneModel.builder().from(request.pane()).title(null).build()).build();
      KpiCardPreviewModel model = preview(card, request);
      assertTrue(model.getError().startsWith("Label: "), model.getError());
      assertEquals(List.of("\u2014", "\u2014"), written(model));
   }

   /** A cancelled read is neither a missing value nor an error. */
   @Test
   void aCancelledReadHasNoAnswer() throws Exception {
      sheet();
      TextVSAssembly card = card("Card", "orders", new KpiCard());
      open();
      onStatement = () -> box.getQueryManager("Card^draft").cancel();
      assertThrows(CancelledException.class, () -> preview(card, months()));
      assertThrows(CancelledException.class, () -> advanced(card, withTrend(months())));
      onStatement = null;
      assertShows("126976", preview(card, months()));
   }

   @Test
   void aRowLimitIsToldWhenItIsReached() throws Exception {
      sheet();
      TextVSAssembly card = card("Card", "orders", new KpiCard());
      open();
      assertFalse(preview(card, new KpiCard()).isLimited());
      assertFalse(advanced(card, new KpiCard()).isSample());

      // the composer's own limit is there for every table, and far away
      compose();
      AssetDataCache.getCache().clearCache();

      for(KpiCard edited : List.of(new KpiCard(), months(), withTrend(months()))) {
         assertFalse(preview(card, edited).isLimited());
         assertFalse(advanced(card, edited).isSample());
      }

      open();
      AssetDataCache.getCache().clearCache();
      SreeEnv.setProperty("query.runtime.maxrow", "7");

      try {
         // the database adds up the rows below the limit, and nobody knows how many there were
         assertFalse(preview(card, new KpiCard()).isLimited());
         // these rows are read, and there are as many as the limit lets through
         assertTrue(preview(card, request(new KpiCard(), "orders", "Amount", "Average"))
                       .isLimited());
         assertTrue(preview(card, withTrend(months())).isLimited());
         assertTrue(advanced(card, withTrend(months())).isSample());
      }
      finally {
         SreeEnv.remove("query.runtime.maxrow");
      }
   }

   /** Without live data every piece shows with sample numbers. */
   @Test
   void theSampleOfAComposerWithoutLiveData() throws Exception {
      sheet();
      TextVSAssembly card = card("Card", "orders", new KpiCard());
      compose();

      try {
         vs.getViewsheetInfo().setMetadata(true);
         KpiCard edited = withTrend(months());
         edited.setTargetValue("5");
         int from = SQL.size();
         KpiCardPreviewModel model = preview(card, edited);
         assertEquals(from, SQL.size());
         assertNull(model.getError());
         assertFalse(written(model).contains("\u2014"));
         assertEquals(4, written(model).size(), written(model).toString());
         assertTrue(kinds(model).containsAll(List.of("symbol", "progress", "trend")),
                    kinds(model).toString());
         assertTrue(advanced(card, edited).isSample());
      }
      finally {
         vs.getViewsheetInfo().setMetadata(false);
      }
   }

   // ------------------------------------------------------------------ the trap check

   /** While OK is being checked, the open card has its own settings and data. */
   @Test
   void theTrapCheckKeepsTheOpenCard() throws Exception {
      sheet();
      TextVSAssembly card = card("Card", "orders", months());
      calendar("Cal", "orders", col("Odate"), "m2024-4");
      open();
      TextVSAssemblyInfo old = info(card).clone(false);
      TextVSAssemblyInfo edited = info(card).clone(false);
      KpiCard settings = months();
      settings.setComparison(Comparison.LAST_YEAR);
      settings.setTargetValue("8064");
      edited.setKpiCard(settings);
      edited.setRichTitle(KpiCardLayouts.build(settings));

      for(String column : List.of("=Card.value == null ? 'Amount' : 'Amount'",
                                  "=value = 7; 'Amount'", "=nosuch.thing"))
      {
         ScalarBindingInfo binding = binding("orders", "Amount", "Max");
         binding.setColumnValue(column);
         // the form knows its name only
         binding.setColumn(null);
         edited.setScalarBindingInfo(binding);
         // as after a change that nothing has shown yet
         box.resetDataMap("Card");
         AssetDataCache.getCache().clearCache();
         KpiCardData data = data(card);
         String xml = xml(card);
         VSModelTrapContext context = new VSModelTrapContext(rvs(), mock(DataSourceRegistry.class));
         assertValues(4032, 48, data);
         Object value = card.getValue();
         context.checkTrap(old, edited);
         assertEquals(value, card.getValue(), column);

         if(column.contains("Amount")) {
            assertEquals("Amount", binding.getColumn().getAttribute(), "the check sees the column");
         }

         assertEquals(xml, xml(card), column);
         assertEquals(data, data(card), column);
         box.executeOutput(card.getAssemblyEntry());
         assertValues(4032, 48, data(card));
         assertNull(data(card).target(), column);
         box.executeView("Card", true);
         assertTrue(texts(new VSTextModel(card, rvs()).getRichTitle()).contains("4032"));
      }
   }

   /** A card whose value isn't chosen yet can be checked. */
   @Test
   void theTrapCheckOfACardWithoutAColumn() throws Exception {
      sheet();
      TextVSAssembly card = card("Card", "orders", months());
      open();
      TextVSAssemblyInfo edited = info(card).clone(false);
      ScalarBindingInfo binding = new ScalarBindingInfo();
      binding.setTableName("orders");
      edited.setScalarBindingInfo(binding);
      VSModelTrapContext context = new VSModelTrapContext(rvs(), mock(DataSourceRegistry.class));
      assertFalse(context.checkTrap(info(card).clone(false), edited).showWarning());
   }

   // ------------------------------------------------------------------ helpers

   private static boolean await(CountDownLatch latch, long millis) {
      try {
         return latch.await(millis, TimeUnit.MILLISECONDS);
      }
      catch(InterruptedException ex) {
         Thread.currentThread().interrupt();
         return true;
      }
   }

   // as the composer opens it, with live data
   private void compose() throws Exception {
      open();
      AssetEntry entry = box.getAssetEntry();
      box.dispose();
      vs.getViewsheetInfo().setMetadata(false);
      box = new ViewsheetSandbox(
         vs, AbstractSheet.SHEET_DESIGN_MODE, ThreadContext.getPrincipal(), false, entry);
      reset();
   }

   // the preview is what the card shows once it has the settings
   private void assertSavedAlike(TextVSAssembly card, KpiCard settings,
                                 KpiCardPreviewModel model) throws Exception
   {
      turn(card, settings.clone());
      info(card).setPixelSize(new Dimension(model.getWidth(), model.getHeight()));
      box.resetDataMap("Card");
      box.executeOutput(card.getAssemblyEntry());
      box.executeView("Card", true);
      VSTextModel saved = new VSTextModel(card, rvs());
      assertEquals(json(saved.getRichTitle()), json(model.getTitle()));
      assertEquals(json(saved.getCardLook()), json(model.getLook()));
      assertEquals(saved.getRichTitleSpoken(), model.getSpoken());
   }

   private KpiCardPreviewModel preview(TextVSAssembly card, KpiCard settings) throws Exception {
      return preview(card, request(settings, card.getTableName(), "Amount", "Sum"));
   }

   private KpiCardPreviewModel preview(TextVSAssembly card, KpiCardPreviewRequest request)
      throws Exception
   {
      return service().preview("rid", card.getName(), request, null);
   }

   private RichTitlePreviewModel advanced(TextVSAssembly card, KpiCard settings) throws Exception {
      KpiCardPreviewRequest request = KpiCardPreviewRequest.builder()
         .from(request(settings, card.getTableName(), "Amount", "Sum"))
         .draft(RichTitleDrafts.fromRichTitle(KpiCardLayouts.build(settings))).build();
      return service().previewAdvanced("rid", card.getName(), request, null);
   }

   private KpiCardPreviewRequest request(KpiCard settings, String table, String column,
                                         String aggregate) throws Exception
   {
      DataOutputPaneModel data = new DataOutputPaneModel();
      data.setTable(table);
      data.setColumn(column);
      data.setAggregate(aggregate);
      data.setColumnType(XSchema.INTEGER);
      data.setMagnitude(1);
      KpiCardModel card = KpiCardModel.of(settings);
      KpiCardPaneModel pane = KpiCardPaneModel.builder().card(card).baseCard(card)
         .title(RichTitleDrafts.fromRichTitle(KpiCardLayouts.build(settings))).build();
      // as it comes from the browser
      return mapper.readValue(mapper.writeValueAsString(
         KpiCardPreviewRequest.builder().pane(pane).data(data).width(400).height(100)
            .followContent(true).build()), KpiCardPreviewRequest.class);
   }

   private KpiCardDialogService service() throws Exception {
      RuntimeViewsheet rvs = rvs();
      ViewsheetService engine = mock(ViewsheetService.class);
      when(engine.getViewsheet(any(), any())).thenReturn(rvs);
      return new KpiCardDialogService(
         engine, new VSDialogService(mock(SecurityEngine.class), mock(LibManagerProvider.class)),
         mock(QueryManagerService.class), new RichTitleDialogService(engine));
   }

   private RuntimeViewsheet rvs() {
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.getViewsheet()).thenReturn(vs);
      when(rvs.getViewsheetSandbox()).thenReturn(Optional.of(box));
      return rvs;
   }

   private static void assertShows(String text, KpiCardPreviewModel model) {
      assertTrue(texts(model.getTitle()).contains(text), text + " in " + texts(model.getTitle()));
   }

   private static List<String> texts(ResolvedRichTitle title) {
      return runs(title).map(ResolvedRun::getText).filter(Objects::nonNull).toList();
   }

   private static List<String> written(KpiCardPreviewModel model) {
      return texts(model.getTitle()).stream().filter(text -> !text.isBlank()).toList();
   }

   private static List<String> kinds(KpiCardPreviewModel model) {
      return runs(model.getTitle()).map(ResolvedRun::getKind).filter(Objects::nonNull).toList();
   }

   private static java.util.stream.Stream<ResolvedRun> runs(ResolvedRichTitle title) {
      return title.getCells().stream().flatMap(cell -> cell.getLines().stream())
         .flatMap(line -> line.getRuns().stream());
   }

   private static Object json(Object value) {
      return mapper.valueToTree(value);
   }

   private static String xml(TextVSAssembly card) {
      StringWriter buffer = new StringWriter();
      card.writeXML(new PrintWriter(buffer, true));
      return buffer.toString();
   }

   private ChartVSAssembly chart() {
      ChartVSAssembly chart = new ChartVSAssembly(vs, "Chart");
      chart.setSourceInfo(new SourceInfo(SourceInfo.ASSET, null, "orders"));
      VSChartDimensionRef dim = new VSChartDimensionRef(col("Customer"));
      dim.setGroupColumnValue("Customer");
      chart.getVSChartInfo().addXField(dim);
      vs.addAssembly(chart);
      return chart;
   }

   private static void brush(ChartVSAssembly chart, String customer) {
      VSPoint point = new VSPoint();
      point.addValue(new VSFieldValue("Customer", customer));
      VSSelection brush = new VSSelection();
      brush.addPoint(point);
      chart.setBrushSelection(brush);
   }

   private static final ObjectMapper mapper = new ObjectMapper();
}
