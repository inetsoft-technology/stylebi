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
package inetsoft.uql.rest.json;

import inetsoft.test.*;
import inetsoft.uql.VariableTable;
import inetsoft.uql.XTableNode;
import inetsoft.uql.rest.AbstractRestQuery;
import inetsoft.uql.rest.QueryRunner;
import inetsoft.uql.tabular.TabularQuery;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #83292: Twilio, Mixpanel and 42matters clone the query again inside {@code runQuery}, so the
 * runner wrote the response shape and sample rows onto that second copy and the caller saw null.
 * {@link EndpointJsonRuntime#runQueryCopy} must hand them back to the query the runtime was called
 * with, including when the run fails.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class, CredentialTestConfig.class }, initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
public class EndpointJsonRuntimeCopyBackTest {
   @Test
   void shapeSampleAndFlagsReachTheQueryTheRuntimeWasCalledWith() {
      final RestJsonQuery original = new RestJsonQuery();
      final Map<String, Object> shape = Map.of("accounts", "array");
      final List<Object> rows = List.of(Map.of("sid", "AC1"));

      final XTableNode result = new CloningRuntime(q -> {
         q.setResponseShape(shape, true);
         q.setSampleRows(rows, true);
         q.setTimedOutSeconds(7);
         q.setRowLimitReached(true);
         q.setRunCompleted(true);
         return null;
      }).runQuery(original, new VariableTable());

      assertNull(result);
      assertSame(shape, original.getResponseShape());
      assertTrue(original.isResponseShapeTruncated());
      assertSame(rows, original.getSampleRows());
      assertTrue(original.isSampleRowsTruncated());
      assertEquals(7, original.getTimedOutSeconds());
      assertTrue(original.isRowLimitReached());
      assertTrue(original.isRunCompleted());
   }

   @Test
   void aRunThatReportsNothingLeavesTheQueryEmpty() {
      final RestJsonQuery original = new RestJsonQuery();

      new CloningRuntime(q -> {
         q.setRunCompleted(true);
         return null;
      }).runQuery(original, new VariableTable());

      assertNull(original.getResponseShape());
      assertNull(original.getSampleRows());
   }

   @Test
   void aFailedRunStillCopiesBackWhatWasRecorded() {
      final RestJsonQuery original = new RestJsonQuery();
      final List<Object> rows = List.of(Map.of("sid", "AC1"));

      assertThrows(RuntimeException.class, () ->
         new CloningRuntime(q -> {
            q.setSampleRows(rows, false);
            throw new IllegalStateException("HTTP 500");
         }).runQuery(original, new VariableTable()));

      assertSame(rows, original.getSampleRows());
   }

   private interface Body {
      XTableNode run(TabularQuery q);
   }

   /** Mirrors TwilioRuntime: clones the query again, then runs the copy. */
   private static final class CloningRuntime extends EndpointJsonRuntime {
      CloningRuntime(Body body) {
         this.body = body;
      }

      @Override
      public XTableNode runQuery(TabularQuery tabularQuery, VariableTable params) {
         return runQueryCopy(tabularQuery, tabularQuery.clone(), params);
      }

      @Override
      protected QueryRunner getQueryRunner(AbstractRestQuery q) {
         return new QueryRunner() {
            @Override
            public XTableNode runStream() {
               return body.run(q);
            }

            @Override
            public XTableNode run() {
               return runStream();
            }

            public void cancel() {
            }

            @Override
            public boolean isCancelled() {
               return false;
            }

            @Override
            public boolean isLiveMode() {
               return false;
            }

            @Override
            public long getTouchTimestamp() {
               return 0;
            }
         };
      }

      private final Body body;
   }
}
