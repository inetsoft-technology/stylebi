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
package inetsoft.uql.tabular;

import inetsoft.uql.VariableTable;
import inetsoft.uql.XTableNode;
import inetsoft.uql.asset.ConfirmException;
import inetsoft.util.CancelledException;
import inetsoft.util.CoreTool;
import inetsoft.util.UserMessage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.net.UnknownHostException;
import java.util.concurrent.CancellationException;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

/**
 * Bug #78494: {@link TabularRuntime#handleError} must fail a scheduled run whether
 * {@code __is_scheduler__} is {@code Boolean.TRUE} (export time) or the String {@code "true"}
 * (open time), and must return the connector's value otherwise. The full query path through
 * {@code XSessionManager} and {@code TabularHandler} is covered by the slow
 * {@link TabularRuntimeSchedulerFlagTest}. Bug #83656: outside a scheduled run, a null value (a failed
 * query) must throw the connector's recorded message instead of returning an empty result.
 */
@Tag("core")
class TabularRuntimeHandleErrorTest {
   @Test
   void exportTimeBooleanFlagThrowsWithTheConnectorError() {
      assertFails(Boolean.TRUE);
   }

   @Test
   void openTimeStringFlagThrowsWithTheConnectorError() {
      assertFails("true");
   }

   @Test
   void noFlagReturnsTheSupplierValue() {
      assertSame(fallback, runtime.handleError(new VariableTable(), error, () -> fallback));
   }

   @Test
   void nullVarsReturnTheSupplierValue() {
      assertSame(fallback, runtime.handleError(null, error, () -> fallback));
   }

   @ParameterizedTest
   @ValueSource(strings = { "false", "TRUE", "" })
   void otherStringValuesReturnTheSupplierValue(String flag) {
      VariableTable vars = new VariableTable();
      vars.put("__is_scheduler__", flag);
      assertSame(fallback, runtime.handleError(vars, error, () -> fallback));
   }

   @Test
   void booleanFalseReturnsTheSupplierValue() {
      VariableTable vars = new VariableTable();
      vars.put("__is_scheduler__", Boolean.FALSE);
      assertSame(fallback, runtime.handleError(vars, error, () -> fallback));
   }

   // Bug #83656: a query that failed at run time must not come back as an empty table.

   @Test
   void noFlagNullSupplierThrowsTheConnectorMessage() {
      CoreTool.addUserMessage("an earlier message");
      CoreTool.addUserMessage("The data.gov request failed:\n  HTTP 503 Service Unavailable");

      RuntimeException ex = assertThrows(RuntimeException.class,
         () -> runtime.handleError(new VariableTable(), error, () -> null));
      assertEquals("The data.gov request failed: HTTP 503 Service Unavailable", ex.getMessage());
      assertNull(ex.getCause(), "a cause would replace this text at chart time");
      assertNotNull(CoreTool.getUserMessage(), "the connector message must stay pending");
   }

   @Test
   void noFlagNullSupplierWithoutMessageThrowsTheError() {
      Exception wrapped = new RuntimeException("wrapper", new IOException("socket\nclosed"));

      RuntimeException ex = assertThrows(RuntimeException.class,
         () -> runtime.handleError(null, wrapped, () -> null));
      assertEquals("Query failed: socket closed", ex.getMessage());
      assertNull(ex.getCause());
   }

   // Bug #86230
   @Test
   void noFlagNullSupplierNamesAnUnknownHost() {
      Exception wrapped = new RuntimeException("wrapper", new UnknownHostException("db-host"));

      RuntimeException ex = assertThrows(RuntimeException.class,
         () -> runtime.handleError(null, wrapped, () -> null));
      assertEquals("Query failed: Unknown host: db-host", ex.getMessage());
   }

   @Test
   void noFlagNullSupplierBlankMessagesAreSkipped() {
      CoreTool.addUserMessage("the real cause");
      CoreTool.addUserMessage(new UserMessage("  ", ConfirmException.INFO));

      RuntimeException ex = assertThrows(RuntimeException.class,
         () -> runtime.handleError(null, error, () -> null));
      assertEquals("the real cause", ex.getMessage());
   }

   @ParameterizedTest
   @ValueSource(strings = { "interrupted", "cancellation", "cancelled", "wrappedCancelled" })
   void cancelIsNotReportedAsFailure(String kind) {
      CoreTool.addUserMessage("a load failure message");
      Exception cancel = switch(kind) {
         case "interrupted" -> new InterruptedException();
         case "cancellation" -> new RuntimeException(new CancellationException());
         case "cancelled" -> new CancelledException();
         default -> new IOException("wrapped", new CancelledException("stopped"));
      };

      assertThrows(CancelledException.class,
         () -> runtime.handleError(new VariableTable(), cancel, () -> null));
   }

   @Test
   void noFlagNonNullSupplierIsStillReturnedWithAMessagePending() {
      CoreTool.addUserMessage("partial result");
      assertSame(fallback, runtime.handleError(new VariableTable(), error, () -> fallback));
   }

   @Test
   void noFlagThrowingSupplierPropagatesItsException() {
      IllegalStateException own = new IllegalStateException("connector's own failure");

      assertSame(own, assertThrows(IllegalStateException.class,
         () -> runtime.handleError(new VariableTable(), error, () -> { throw own; })));
   }

   @Test
   void freshWarningWinsOverAnEarlierQuerysMessage() {
      CoreTool.addUserMessage(new UserMessage("stale failure", ConfirmException.INFO));
      Runnable endScope = TabularRuntime.beginQueryMessageScope();

      try {
         CoreTool.addUserMessage(new UserMessage("fresh warning", ConfirmException.WARNING));

         RuntimeException ex = assertThrows(RuntimeException.class,
            () -> runtime.handleError(null, error, () -> null));
         assertEquals("fresh warning", ex.getMessage());
      }
      finally {
         endScope.run();
      }
   }

   @Test
   void repeatedEarlierMessageIsNotReportedAsThisQuerysFailure() {
      // the earlier query left the failure and a warning pending; this query fails with the same
      // failure again, which CoreTool deduplicates, so nothing new was recorded
      CoreTool.addUserMessage(new UserMessage("data.gov request failed", ConfirmException.INFO));
      CoreTool.addUserMessage(new UserMessage("row limit reached", ConfirmException.WARNING));
      Runnable endScope = TabularRuntime.beginQueryMessageScope();

      try {
         CoreTool.addUserMessage(new UserMessage("data.gov request failed", ConfirmException.INFO));

         RuntimeException ex = assertThrows(RuntimeException.class,
            () -> runtime.handleError(null, error, () -> null));
         assertEquals("Query failed: connector failure", ex.getMessage());
      }
      finally {
         endScope.run();
      }
   }

   @Test
   void freshInfoWinsOverAnEarlierQuerysErrorLevelMessage() {
      CoreTool.addUserMessage(new UserMessage("stale error", ConfirmException.ERROR));
      Runnable endScope = TabularRuntime.beginQueryMessageScope();

      try {
         CoreTool.addUserMessage(new UserMessage("fresh info", ConfirmException.INFO));

         RuntimeException ex = assertThrows(RuntimeException.class,
            () -> runtime.handleError(null, error, () -> null));
         assertEquals("fresh info", ex.getMessage());
      }
      finally {
         endScope.run();
      }
   }

   @Test
   void endingANestedScopeRestoresTheOuterScope() {
      CoreTool.addUserMessage(new UserMessage("data.gov request failed", ConfirmException.INFO));
      Runnable outer = TabularRuntime.beginQueryMessageScope();

      try {
         TabularRuntime.beginQueryMessageScope().run();
         CoreTool.addUserMessage(new UserMessage("data.gov request failed", ConfirmException.INFO));

         // still the outer query's scope, so the repeat is not new
         RuntimeException ex = assertThrows(RuntimeException.class,
            () -> runtime.handleError(null, error, () -> null));
         assertEquals("Query failed: connector failure", ex.getMessage());
      }
      finally {
         outer.run();
      }
   }

   @Test
   void newestPendingMessageIsUsedOutsideAQueryScope() {
      CoreTool.addUserMessage(new UserMessage("first error", ConfirmException.ERROR));
      CoreTool.addUserMessage(new UserMessage("second warning", ConfirmException.WARNING));

      RuntimeException ex = assertThrows(RuntimeException.class,
         () -> runtime.handleError(null, error, () -> null));
      assertEquals("second warning", ex.getMessage());
   }

   @Test
   void warningIsUsedWhenNoErrorMessageIsPending() {
      CoreTool.addUserMessage(new UserMessage("row limit reached", ConfirmException.WARNING));

      RuntimeException ex = assertThrows(RuntimeException.class,
         () -> runtime.handleError(null, error, () -> null));
      assertEquals("row limit reached", ex.getMessage());
   }

   @Test
   void longConnectorMessageIsBounded() {
      String statement = "SELECT " + "c, ".repeat(1666) + "c FROM t";
      CoreTool.addUserMessage(new UserMessage("Failed to execute query: " + statement,
                                              ConfirmException.ERROR));

      RuntimeException ex = assertThrows(RuntimeException.class,
         () -> runtime.handleError(null, error, () -> null));
      assertTrue(ex.getMessage().length() <= 503, "bounded, was " + ex.getMessage().length());
      assertTrue(ex.getMessage().endsWith("..."));
      assertTrue(ex.getMessage().startsWith("Failed to execute query: SELECT c, c,"));
   }

   @Test
   void interruptedCancelRestoresTheInterruptFlag() {
      try {
         assertThrows(CancelledException.class,
            () -> runtime.handleError(null, new InterruptedException(), () -> null));
         assertTrue(Thread.currentThread().isInterrupted(), "the interrupt must be kept");
      }
      finally {
         Thread.interrupted();
      }
   }

   @BeforeEach
   @AfterEach
   void clearMessages() {
      CoreTool.clearUserMessage();
   }

   private void assertFails(Object flag) {
      VariableTable vars = new VariableTable();
      vars.put("__is_scheduler__", flag);

      RuntimeException ex = assertThrows(RuntimeException.class,
         () -> runtime.handleError(vars, error, () -> fallback));
      assertSame(error, ex.getCause());
   }

   private final XTableNode fallback = mock(XTableNode.class);
   private final Exception error = new IOException("connector failure");
   private final TabularRuntime runtime = new TabularRuntime() {
      @Override
      public XTableNode runQuery(TabularQuery query, VariableTable params) {
         return null;
      }

      @Override
      public void testDataSource(TabularDataSource<?> ds, VariableTable params) {
      }
   };
}
