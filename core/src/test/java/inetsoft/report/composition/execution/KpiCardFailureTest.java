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

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import inetsoft.report.composition.ChangedAssemblyList;
import inetsoft.report.composition.WorksheetService;
import inetsoft.report.io.viewsheet.KpiCardExportFixture;
import inetsoft.sree.SreeEnv;
import inetsoft.uql.asset.AssemblyEntry;
import inetsoft.uql.asset.ColumnRef;
import inetsoft.uql.asset.ConfirmException;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.util.QueryManager;
import inetsoft.uql.util.TableLoadException;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.kpicard.KpiCard;
import inetsoft.uql.viewsheet.internal.kpicard.KpiCardData;
import inetsoft.util.*;
import inetsoft.util.script.ScriptException;
import inetsoft.util.stall.LockStallException;
import inetsoft.util.swap.SwapFileReadException;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mockito;
import org.slf4j.LoggerFactory;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.File;
import java.io.IOException;
import java.sql.Connection;
import java.sql.Statement;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * A KPI card whose reads fail, are cancelled or stopped.
 */
@Tag("core")
class KpiCardFailureTest extends KpiCardFixture {
   @BeforeEach
   void collectLogs() {
      logs.start();
      LOG.addAppender(logs);
   }

   @AfterEach
   void clear() {
      LOG.detachAppender(logs);
      WorksheetService.ASSET_EXCEPTIONS.remove();
   }

   private long warnings() {
      return logs.list.stream().filter(e -> e.getLevel().isGreaterOrEqual(Level.WARN)).count();
   }

   /** Runs the hook before the n-th statement from now on. */
   private static void before(int n, Runnable hook) {
      int from = SQL.size();
      onStatement = () -> {
         if(SQL.size() - from == n) {
            hook.run();
         }
      };
   }

   private static void fail(int n) {
      before(n, () -> {
         throw new IllegalStateException("broken " + n);
      });
   }

   private TextVSAssembly open(String what) throws Exception {
      sheet();
      TextVSAssembly card = card("Card", "orders", withTrend(months()));
      SelectionListVSAssembly region = list("Regions", col("Region"), "orders");

      if(what.equals("dates")) {
         calendar("Cal", "orders", col("Odate"), "m2024-5");
      }

      open();
      click(region, "East"::equals);
      return card;
   }

   /** Each read fails once: its part is missing, never wrong, and is there after a refresh. */
   @Test
   void oneReadFails() throws Exception {
      Object[][] cases = {
         // plan, read that fails, value, earlier value, points
         { "dates", 1, null, null, 0 }, { "dates", 2, 53248, null, 12 },
         { "dates", 3, 53248, null, 12 }, { "dates", 4, 53248, 576, 0 },
         { "none", 1, null, null, 0 }, { "none", 2, 53248, null, 12 },
         { "none", 3, null, null, 0 }, { "none", 4, 53248, 576, 0 } };

      for(Object[] test : cases) {
         TextVSAssembly card = open((String) test[0]);
         String name = Arrays.toString(test);
         logs.list.clear();
         List<Exception> messages = new ArrayList<>();
         WorksheetService.ASSET_EXCEPTIONS.set(messages);
         fail((int) test[1]);
         KpiCardData data = read(card);
         onStatement = null;
         assertEquals(test[2] + " " + test[3], num(data.value()) + " " + num(data.previous()), name);
         assertEquals(test[4], data.trend().size(), name);
         assertNull(test[3] == null ? data.compareLabel() : null, name);
         assertNotNull(data.error(), name);
         assertEquals(1, warnings(), name + logs.list);
         // the viewer hears of the value only, as for a text
         assertSame(messages, WorksheetService.ASSET_EXCEPTIONS.get());
         assertEquals(test[2] == null ? 1 : 0, messages.size(), name);
         // not run again on the next look
         int from = SQL.size();
         box.executeOutput(card.getAssemblyEntry());
         assertEquals(from, SQL.size());
         WorksheetService.ASSET_EXCEPTIONS.remove();

         data = read(card);
         assertValues(53248, 576, data);
         assertEquals(12, data.trend().size());
         assertNull(data.error());
         box.dispose();
      }
   }

   @Test
   void theOthersLoadBesideAFailingCard() throws Exception {
      createTable("dropped", ORDERS);
      sheet("dropped");
      sql(ws, "orders");
      KpiCard settings = withTrend(months());
      settings.setTargetValue("100");
      TextVSAssembly card = card("Card", "dropped", settings);
      TextVSAssembly other = text("Other", "orders");
      TextVSAssembly second = card("Card2", "orders", months());

      try(Connection c = derby().getConnection(); Statement s = c.createStatement()) {
         s.executeUpdate("drop table dropped");
      }

      open();
      logs.list.clear();
      read(card);
      assertEquals(1, warnings(), logs.list.toString());
      KpiCardData data = data(card);
      assertNull(data.value());
      assertNull(data.target(), "no number stands for the card");
      assertNotNull(data.error());
      assertEquals("\u2014", info(card).getText().trim());
      assertEquals(524287, num(other.getValue()));
      assertValues(126976, 4032, data(second));
   }

   /** A refresh reads a card twice: once before the selections count, once for its model. */
   @Test
   void oneWarningARefresh() throws Exception {
      TextVSAssembly card = open("dates");
      logs.list.clear();
      onStatement = () -> {
         throw new IllegalStateException("broken");
      };

      for(int refresh = 1; refresh <= 2; refresh++) {
         WorksheetService.ASSET_EXCEPTIONS.set(new ArrayList<>());
         read(card);
         read(card);
         assertNull(data(card).value());
         assertEquals(refresh, warnings(), logs.list.toString());
      }

      // outside of a request each one counts
      WorksheetService.ASSET_EXCEPTIONS.remove();
      read(card);
      read(card);
      assertEquals(4, warnings());
   }

   /** The form shows what the database says, not the name of an internal table. */
   @Test
   void theErrorIsThatOfTheDatabase() throws Exception {
      createTable("dropped", ORDERS);
      createTable("dropped2", ORDERS);
      sheet("dropped");
      sql(ws, "dropped2");
      TextVSAssembly card = card("Card", "dropped", withTrend(months()));
      TextVSAssembly other = card("Other", "dropped2", new KpiCard());
      TextVSAssembly row = turn(text("Row", "dropped", "Amount", "None"), new KpiCard());
      info(row).getKpiCard().setMode(KpiCard.Mode.ROW);

      try(Connection c = derby().getConnection(); Statement s = c.createStatement()) {
         s.executeUpdate("drop table dropped");
         s.executeUpdate("drop table dropped2");
      }

      open();
      List<Exception> messages = new ArrayList<>();
      WorksheetService.ASSET_EXCEPTIONS.set(messages);

      // also when the same message is pending
      for(TextVSAssembly each : List.of(card, other, row)) {
         CoreTool.clearUserMessage();
         String table = each == other ? "DROPPED2" : "DROPPED";

         for(int i = 0; i < 2; i++) {
            KpiCardData data = read(each);
            assertNull(data.value());
            assertFalse(data.error().contains("V_M"), data.error());
            assertTrue(data.error().contains("'" + table + "'"), data.error());
            assertFalse(data.error().contains("Exception"), data.error());
         }

         // a preview tells only the form
         messages.clear();
         AssetDataCache.getCache().clearCache();
         String error = box.readCard((TextVSAssembly) each.clone()).error();
         assertTrue(error.contains("'" + table + "'"), error);
         assertFalse(error.contains("Exception"), error);
         assertEquals(List.of(), messages);
      }
   }

   // ------------------------------------------------------------------ cancel

   /** Newer work cancels a read: the card reads again, and nothing is taken for missing. */
   @Test
   void aNewerQueryCancelsARead() throws Exception {
      for(int n = 1; n <= 4; n++) {
         TextVSAssembly card = open("dates");
         QueryManager manager = box.getQueryManager("Card");
         before(n, manager::cancelForQuery);
         KpiCardData data = read(card);
         onStatement = null;
         assertValues(53248, 576, data);
         assertEquals(12, data.trend().size());
         assertNull(data.error());
         // what was read before the cancel can come from the cache
         assertTrue(reads > 4 && reads <= 4 + n, n + ": " + reads);
         assertNull(VSAQuery.Q_CANCEL.get());
         box.dispose();
      }
   }

   /** A cancel that stays goes up. Only if newer work reads the card do the numbers before stay. */
   @Test
   void aReadThatStaysCancelled() throws Exception {
      for(int n = 1; n <= 4; n++) {
         for(boolean change : new boolean[] { false, true }) {
            TextVSAssembly card = open("dates");
            KpiCardData before = read(card);
            QueryManager manager = box.getQueryManager("Card");
            Runnable cancel = () -> {
               if(change) {
                  manager.cancelForChange();
                  // the newer change resets the card
                  ((Map<String, Long>) ReflectionTestUtils.getField(box, "tmap"))
                     .put("Card", System.currentTimeMillis() + 60000);
               }
               else {
                  manager.cancel();
               }
            };
            before(n, cancel);

            if(change) {
               assertSame(before, read(card), "read " + n);
               assertEquals(53248, num(card.getValue()));
            }
            else {
               assertThrows(CancelledException.class, () -> read(card));
               assertNull(data(card), "read " + n);
               assertNull(info(card).getCardValue("value"));
            }

            // no numbers yet
            info(card).setCardData(null);
            before(n, cancel);
            Exception ex = assertThrows(CancelledException.class, () -> read(card));
            assertEquals(change, ex instanceof ChangeCancelledException);
            assertNull(data(card));

            // nothing of it is kept
            onStatement = null;
            assertValues(53248, 576, read(card));
            box.dispose();
         }
      }
   }

   /** The numbers of the filter before don't stay under the new one. */
   @Test
   void aUsersCancelAfterAChange() throws Exception {
      sheet();
      TextVSAssembly card = card("Card", "orders", months());
      TextVSAssembly twin = text("Twin", "orders");
      TextVSAssembly other = text("Zother", "orders");
      info(other).setScriptEnabled(true);
      info(other).setScript("value = 'seen'");
      CalendarVSAssembly calendar = calendar("Cal", "orders", col("Odate"), "m2024-5");
      open();
      assertValues(126976, 4032, read(card));
      box.executeView("Card", true);
      assertTrue(info(card).getText().contains("126976"), info(card).getText());
      AssetDataCache.getCache().clearCache();
      onStatement = () -> {
         box.getQueryManager("Card").cancel();
         box.getQueryManager("Twin").cancel();
      };
      pickDates(calendar, "m2024-4");
      assertNull(data(card));
      assertNull(info(card).getCardValue("value"));
      assertNotEquals(126976, info(twin).getValue());

      // its view shows it, and goes on to the script
      info(card).setScriptEnabled(true);
      info(card).setScript("background = 'yellow'");
      box.executeView("Card", true);
      assertEquals("\u2014", info(card).getText());
      assertNotNull(info(card).getFormat().getBackground());
      onStatement = null;

      // not marked as done
      box.executeView("Card", false);
      assertValues(4032, 48, data(card));
      assertTrue(info(card).getText().contains("4032"), info(card).getText());
   }

   /** A reset goes on after a user's cancel of a card, as after that of a text. */
   @ParameterizedTest
   @ValueSource(strings = { "plain", "onLoad", "failedSelections" })
   void aUsersCancelDuringAReset(String what) throws Exception {
      List<List<String>> steps = new ArrayList<>();

      for(boolean asCard : new boolean[] { false, true }) {
         sheet();
         TextVSAssembly first = text("Card", "orders");

         if(asCard) {
            turn(first, months());
         }

         text("Zother", "orders");
         open();

         if(what.equals("onLoad")) {
            vs.getViewsheetInfo().setScriptEnabled(true);
            vs.getViewsheetInfo().setOnLoad("parameter.changed = 'x'");
         }

         AssetDataCache.getCache().clearCache();
         ViewsheetSandbox spy = Mockito.spy(box);
         ReflectionTestUtils.setField(spy, "root", spy);
         Runnable cancel = () -> {
            // later than the start of the reset
            for(long now = System.currentTimeMillis(); now == System.currentTimeMillis();) {
               Thread.onSpinWait();
            }

            spy.cancelAllQueries();
         };
         ChangedAssemblyList changed = new ChangedAssemblyList() {
            @Override
            public boolean contains(AssemblyEntry entry) {
               return !failed && super.contains(entry);
            }

            @Override
            public List<AssemblyEntry> getSelectionList() {
               if(what.equals("failedSelections") && StackWalker.getInstance().walk(frames ->
                  frames.anyMatch(frame -> frame.getMethodName().equals("processSelections"))))
               {
                  failed = true;
                  AssetDataCache.getCache().clearCache();
                  onStatement = cancel;
                  throw new IllegalStateException("broken");
               }

               return super.getSelectionList();
            }

            private boolean failed;
         };

         if(!what.equals("failedSelections")) {
            onStatement = cancel;
         }

         List<String> ran = new ArrayList<>();
         doAnswer(call -> {
            ran.add("read " + ((AssemblyEntry) call.getArgument(0)).getName());
            return call.callRealMethod();
         }).when(spy).executeOutput(any());
         doAnswer(call -> {
            ran.add("view " + call.getArgument(0));
            return call.callRealMethod();
         }).when(spy).executeView(anyString(), anyBoolean(), anyBoolean());
         spy.lockWrite();

         try {
            spy.reset(null, vs.getAssemblies(), changed, true, true, null);
         }
         finally {
            spy.unlockWrite();
            onStatement = null;
         }

         assertTrue(ran.contains("view Zother"), ran.toString());
         steps.add(ran);
         box.dispose();
      }

      assertEquals(steps.get(0), steps.get(1));
   }

   /** What another request has read meanwhile stays, and so does a closed dashboard. */
   @Test
   void aCancelledReadKeepsWhatAnotherOneRead() throws Exception {
      for(boolean closed : new boolean[] { false, true }) {
         TextVSAssembly card = open("dates");
         KpiCardData before = read(card);
         ViewsheetSandbox spy = Mockito.spy(box);
         doAnswer(call -> {
            if(closed) {
               spy.dispose();
            }

            throw new CancelledException("a");
         }).when(spy).getData(eq("Card"), anyBoolean(), eq(DataMap.CARD), any());

         if(closed) {
            box.resetDataMap("Card");
         }

         assertThrows(CancelledException.class, () -> spy.executeOutput(card.getAssemblyEntry()));
         assertSame(before, data(card));
         box.dispose();
      }
   }

   @Test
   void aCancelBetweenTwoReads() throws Exception {
      TextVSAssembly card = open("dates");
      KpiCardVSAQuery query = new KpiCardVSAQuery(box, card);
      KpiTableQuery first = new KpiTableQuery(box, card, null);
      first.read();
      ReflectionTestUtils.setField(query, "lastRead", first);
      box.getQueryManager("Card").cancel();
      assertThrows(CancelledException.class, query::getData);
   }

   /** The view of a cancelled read isn't the one that the newer request runs. */
   @Test
   void theNewerRequestRunsTheView() throws Exception {
      for(boolean numbers : new boolean[] { false, true }) {
         TextVSAssembly card = open("dates");
         KpiCardData before = read(card);
         box.executeView("Card", true);
         info(card).setCardData(numbers ? before.toBuilder().value(7).build() : null);
         box.resetDataMap("Card");
         ((Set<?>) ReflectionTestUtils.getField(box, "vset")).remove("Card");
         ViewsheetSandbox spy = Mockito.spy(box);
         doThrow(new ChangeCancelledException(new CancelledException("a")))
            .when(spy).getData(eq("Card"), anyBoolean(), eq(DataMap.CARD), any());
         spy.executeView("Card", false);
         assertEquals(numbers ? 7 : null, data(card) == null ? null : num(data(card).value()));
         // no rule and no script runs on missing numbers
         verify(spy, times(numbers ? 1 : 0)).matchRichTitle(any(), any());

         box.executeView("Card", false);
         assertEquals(before, data(card));
         assertTrue(info(card).getText().contains("53248"), numbers + info(card).getText());
         // and that one counts
         assertTrue(((Set<?>) ReflectionTestUtils.getField(box, "vset")).contains("Card"));
         box.dispose();
      }
   }

   /** A reset goes on with the other objects when newer work cancels the card. */
   @Test
   void aResetSkipsACardThatNewerWorkLoads() throws Exception {
      TextVSAssembly card = open("dates");
      TextVSAssembly other = text("Zother", "orders");
      info(card).setCardData(null);
      ViewsheetSandbox spy = Mockito.spy(box);
      doThrow(new ChangeCancelledException(new CancelledException("a")))
         .when(spy).getData(eq("Card"), anyBoolean(), eq(DataMap.CARD), any());

      // when the selections fail, every output runs once more
      for(boolean failing : new boolean[] { false, true }) {
         IllegalStateException failure = new IllegalStateException("broken");

         if(failing) {
            doThrow(failure).when(spy).refreshRuntimeConditionList(any(), anyBoolean(), any());
         }

         List<Exception> messages = new ArrayList<>();
         WorksheetService.ASSET_EXCEPTIONS.set(messages);
         other.setValue(null);
         spy.lockWrite();

         try {
            spy.reset(null, vs.getAssemblies(), new ChangedAssemblyList(), true, true, null);
         }
         finally {
            spy.unlockWrite();
         }

         assertEquals(failing ? List.of(failure) : List.of(), messages);
         assertNotNull(other.getValue());
         assertNull(data(card));
      }
   }

   // ------------------------------------------------------------------ transient failures

   private static List<Exception> transients() {
      ScriptException stopped = new ScriptException("stopped");
      stopped.setStopped(true);
      return List.of(stopped, new LockStallException("a", "b", 1, null),
                     new SwapFileReadException(new File("a"), new IOException()),
                     new TableLoadException("a", new Exception()), new ConfirmException("a"),
                     new LockRestoreException("a"));
   }

   /** What says nothing about the data goes up from the target, the date and every read. */
   @Test
   void transientFailuresGoUp() throws Exception {
      sheet();
      KpiCard settings = withTrend(months());
      settings.setTargetValue("=1 + 1");
      settings.setDateValue("='2024-06-15'");
      TextVSAssembly card = card("Card", "orders", settings);
      calendar("Cal", "orders", col("Odate"), "m2024-5");
      open();
      // a view hands the failures of its reads on as they are
      materialize();
      reset();

      for(Exception failure : transients()) {
         for(String where : new String[] { "target", "date", "1", "2", "3", "4" }) {
            settings.setThisPeriod(where.equals("date") ? KpiCard.ThisPeriod.DATE :
                                      KpiCard.ThisPeriod.FOLLOW);
            info(card).setCardData(null);
            box.resetDataMap("Card");
            AssetDataCache.getCache().clearCache();
            ViewsheetSandbox spy = Mockito.spy(box);
            int statements = SQL.size();

            if(where.length() > 1) {
               doThrow(failure).when(spy).executeDynamicValue(
                  same(where.equals("date") ? settings.getDate() : settings.getTarget()),
                  eq("Card"), isNull());
            }
            else {
               int last = hits.get() + Integer.parseInt(where);
               onStatement = () -> {
                  if(hits.get() == last) {
                     throw (RuntimeException) failure;
                  }
               };
            }

            String name = failure + " in " + where;
            Exception thrown = assertThrows(
               Exception.class, () -> spy.executeOutput(card.getAssemblyEntry()), name);
            assertTrue(hasCause(thrown, failure), name + ": " + thrown);
            assertNull(data(card), name);
            assertEquals(statements, SQL.size(), "the table doesn't answer for the view");
            onStatement = null;
            assertNotNull(read(card).value(), name);
         }
      }
   }

   /** A scheduled export ends with the database's failure, any other one goes on. */
   @Test
   void aFailedLoadEndsAScheduledExport() throws Exception {
      createTable("dropped", ORDERS);
      sheet("dropped");
      sql(ws, "orders");
      TextVSAssembly card = card("Card", "dropped", withTrend(months()));
      TextVSAssembly other = card("Other", "orders", months());
      open();
      KpiCardExportFixture.export(box);
      assertValues(126976, 4032, data(card));

      try(Connection c = derby().getConnection(); Statement s = c.createStatement()) {
         s.executeUpdate("drop table dropped");
      }

      AssetDataCache.getCache().clearCache();
      box.resetAll(new ChangedAssemblyList());
      KpiCardExportFixture.export(box);
      assertEquals("\u2014", info(card).getText().trim());
      assertValues(126976, 4032, data(other));

      // both forms that the scheduler gives it
      for(Object scheduled : new Object[] { true, "true" }) {
         AssetDataCache.getCache().clearCache();
         box.getVariableTable().put("__is_scheduler__", scheduled);
         box.resetAll(new ChangedAssemblyList());
         Throwable thrown = assertThrows(
            Throwable.class, () -> KpiCardExportFixture.export(box), scheduled + "");
         TableLoadException failure = TableLoadException.find(thrown);
         assertNotNull(failure, thrown + "");
         assertTrue(failure.getMessage().contains("DROPPED"), failure.getMessage());
      }
   }

   private static boolean hasCause(Throwable ex, Throwable cause) {
      for(; ex != null; ex = ex.getCause()) {
         if(ex == cause || ex.getClass() == cause.getClass()) {
            return true;
         }
      }

      return false;
   }

   // ------------------------------------------------------------------ limits

   @Test
   void aRowLimitIsTold() throws Exception {
      sheet();
      TextVSAssembly card = turn(text("Card", "orders", "Amount", "Average"), withTrend(months()));
      text("Twin", "orders", "Amount", "Average");
      CalendarVSAssembly calendar = calendar("Cal", "orders", col("Odate"), "m2024-5");
      open();
      assertFalse(read(card).limited());
      SreeEnv.setProperty("query.runtime.maxrow", "7");

      try {
         // the limit may have left out rows unseen, as in a text and a chart
         KpiCardData data = read(card);
         assertFalse(data.limited());
         assertEquals(num(box.getData("Twin")), num(data.value()));

         // known to be cut: a newer row may be left out, so the month isn't known
         calendar.setDates(new String[0]);
         // tested in memory, which hides no limit
         calc("orders", "All", true, XSchema.STRING, "field['Amount'] == 0 ? 'no' : 'yes'");
         ColumnRef all = new ColumnRef(new AttributeRef(null, "All"));
         all.setDataType(XSchema.STRING);
         card.setPreConditionList(is(all, "yes"));
         reset();
         SreeEnv.setProperty("query.runtime.maxrow", "5");
         data = read(card);
         assertTrue(data.limited());
         assertNull(data.value());
         assertNull(data.previous());
         assertTrue(data.trend().isEmpty());
         assertNull(data.error());
      }
      finally {
         SreeEnv.remove("query.runtime.maxrow");
      }
   }

   private final ListAppender<ILoggingEvent> logs = new ListAppender<>();
   private static final Logger LOG = (Logger) LoggerFactory.getLogger(KpiCardVSAQuery.class);
}
