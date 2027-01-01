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
package inetsoft.report.lens;

import inetsoft.report.internal.XNodeMetaTable;
import inetsoft.uql.jdbc.QueryTimeLimitException;
import inetsoft.util.MessageException;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.net.UnknownHostException;
import java.sql.SQLException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The failed-query error must surface the underlying data-source cause (the real JDBC/SQL error)
 * when the failed-query table carries one, instead of only the generic "query failed" text.
 * Regression for the swallowed-error bug (Redmine #75484).
 */
@Tag("core")
class FailedQueryInspectorTest {
   @Test
   void surfacesUnderlyingCauseFromProperty() {
      // The chart path replaces the failed meta table with generated sample data and carries the
      // real cause as the FAILED_QUERY_PROPERTY value (see ChartVSAQuery).
      DefaultTableLens lens = new DefaultTableLens(1, 1);
      lens.setProperty(XNodeMetaTable.FAILED_QUERY_PROPERTY,
                       "ERROR: column company_company.supplier_id does not exist");

      String cause = FailedQueryInspector.failedQueryCause(lens);
      assertTrue("ERROR: column company_company.supplier_id does not exist".equals(cause),
                 "should extract the cause from the property, was: " + cause);

      String message = FailedQueryInspector.failedQueryError(cause);
      // The original generic guidance is preserved...
      assertTrue(message.contains("Worksheet query failed"),
                 "should keep the generic guidance, was: " + message);
      // ...and the real cause is appended so the caller can act on it.
      assertTrue(message.contains("company_company.supplier_id does not exist"),
                 "should surface the underlying cause, was: " + message);
   }

   @Test
   void stillReportsFailureWithGenericWhenNoCause() {
      // Legacy bare "true" flag (no cause captured): still detected as failed, but no "(cause:".
      DefaultTableLens lens = new DefaultTableLens(1, 1);
      lens.setProperty(XNodeMetaTable.FAILED_QUERY_PROPERTY, "true");

      String cause = FailedQueryInspector.failedQueryCause(lens);
      assertTrue("".equals(cause), "failed-with-no-cause should be empty string, was: " + cause);

      String message = FailedQueryInspector.failedQueryError(cause);
      assertTrue(message.contains("Worksheet query failed"),
                 "should keep the generic guidance, was: " + message);
      assertFalse(message.contains("(cause:"),
                  "should not append an empty cause, was: " + message);
   }

   // Bug #85469. A query stopped by the time limit was reported as an invalid expression or
   // filter, with only the driver's cancel message
   @Test
   void timedOutQueryIsReportedAsATimeout() {
      String cause = FailedQueryInspector.describeFailure(timeLimit(30), () -> 0, false);
      assertEquals("Query timed out after 30 seconds (Query Design Time Timeout)", cause);
      assertEquals("Worksheet query failed — the query timed out. Increase the timeout in " +
         "Enterprise Manager > Settings > General > Performance, or use a smaller query. " +
         "(cause: Query timed out after 30 seconds (Query Design Time Timeout))",
         FailedQueryInspector.failedQueryError(cause));
   }

   @Test
   void timeoutNamesTheSettingThatApplies() {
      assertEquals("Query timed out after 5 seconds (Query Timeout)",
                   FailedQueryInspector.describeFailure(timeLimit(5), () -> 0, true));

      String cause = FailedQueryInspector.describeFailure(timeLimit(7), () -> 7, false);
      assertEquals("Query timed out after 7 seconds (the query's own timeout)", cause);
      String message = FailedQueryInspector.failedQueryError(cause);
      assertTrue(message.contains("Increase the timeout set on the query"), message);
      assertFalse(message.contains("Enterprise Manager"), message);
   }

   // the MySQL advice wraps the timeout in a second MessageException
   @Test
   void timeoutIsFoundUnderAWrapper() {
      Exception wrapped = new MessageException("MySQL advice", timeLimit(30));
      assertEquals("Query timed out after 30 seconds (Query Design Time Timeout)",
                   FailedQueryInspector.describeFailure(wrapped, () -> 0, false));
   }

   @Test
   void otherFailuresKeepTheRootCause() {
      Exception failure = new MessageException("Query failed", new RuntimeException(
         new SQLException(" ERROR: column a does not exist ", "42703")));
      String cause = FailedQueryInspector.describeFailure(failure, () -> 0, false);
      assertEquals("ERROR: column a does not exist", cause);
      assertTrue(FailedQueryInspector.failedQueryError(cause)
                    .contains("a computed-column expression or filter is invalid"), cause);
      assertNull(FailedQueryInspector.describeFailure(new RuntimeException(), () -> 0, false));
   }

   // Bug #86230: an UnknownHostException often carries only the host name
   @ParameterizedTest
   @CsvSource(value = {
      "db-host                                  | Unknown host: db-host",
      "' db-host: Name or service not known '   | Unknown host: db-host: Name or service not known",
      "NULL                                     | Unknown host",
      "'  '                                     | Unknown host"
   }, delimiter = '|', nullValues = "NULL")
   void unknownHostStatesTheKindOfFailure(String message, String expected) {
      Exception failure = new MessageException(
         "Query failed", new SQLException("The connection attempt failed.",
                                          new UnknownHostException(message)));
      assertEquals(expected, FailedQueryInspector.describeFailure(failure, () -> 0, false));
   }

   private static MessageException timeLimit(int seconds) {
      SQLException driver = new SQLException("canceling statement due to user request", "57014");
      return new MessageException("Query timeout: Chart1",
                                  new QueryTimeLimitException(driver, seconds));
   }

   @Test
   void returnsNullForCleanTable() {
      DefaultTableLens lens = new DefaultTableLens(1, 1);
      assertNull(FailedQueryInspector.failedQueryCause(lens),
                 "a table with no failed-query marker is not a failure");
   }
}
