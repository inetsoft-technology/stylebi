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
package inetsoft.uql.rest;

import inetsoft.sree.SreeEnv;
import inetsoft.test.*;
import inetsoft.uql.rest.datasource.graphql.GraphQLQuery;
import inetsoft.uql.rest.json.JsonTransformer;
import inetsoft.uql.rest.json.RestJsonQuery;
import inetsoft.uql.rest.json.lookup.LookupService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The generic REST JSON runner samples the rows of the first page for a caller that asked, so an
 * endpoint draft (which runs on this runner) can report rows like a catalogue endpoint does.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class }, initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
class RestJsonQueryRunnerSampleRowsTest {
   @AfterEach
   void resetCeiling() {
      SreeEnv.remove(CEILING);
   }

   @Test
   void firstPageIsSampledUpToTheRequestedLimit() {
      RestJsonQuery query = query(3);

      run(query, new PagedStrategy(1, 10));

      assertEquals(3, query.getSampleRows().size());
      assertTrue(query.isSampleRowsTruncated());
   }

   @Test
   void nothingIsSampledUnlessTheCallerAsked() {
      RestJsonQuery query = query(0);

      run(query, new PagedStrategy(1, 10));

      assertNull(query.getSampleRows());
   }

   @Test
   void ceilingOfZeroTurnsSamplingOff() {
      SreeEnv.setProperty(CEILING, "0");
      RestJsonQuery query = query(3);

      run(query, new PagedStrategy(1, 10));

      assertNull(query.getSampleRows());
   }

   @Test
   void ceilingBelowTheRequestWins() {
      SreeEnv.setProperty(CEILING, "2");
      RestJsonQuery query = query(5);

      run(query, new PagedStrategy(1, 10));

      assertEquals(2, query.getSampleRows().size());
   }

   @Test
   void onlyTheFirstPageIsSampledAndTheTableKeepsEveryRow() {
      RestJsonQuery query = query(50);
      PagedStrategy strategy = new PagedStrategy(3, 4);

      inetsoft.uql.XTableNode table = run(query, strategy);

      assertEquals(4, query.getSampleRows().size());
      assertFalse(query.isSampleRowsTruncated());

      int rows = 0;

      while(table.next()) {
         rows++;
      }

      assertEquals(12, rows);
   }

   @Test
   void recordsUnderAWrapperObjectAreSampled() {
      RestJsonQuery query = query(3);

      runWrapped(query);

      assertEquals(1, query.getSampleRows().size());
   }

   @Test
   void aSandboxSampleableQueryLeavesWrappedRecordsToTheSandbox() {
      GraphQLQuery query = new GraphQLQuery();
      query.setJsonPath("$");
      query.setExpanded(true);
      query.setSampleRowLimit(3);

      runWrapped(query);

      assertTrue(query.getSampleRows().isEmpty());
   }

   private static void runWrapped(RestJsonQuery query) {
      new RestJsonQueryRunner(query, q -> new PagedStrategy(1, 1) {
         @Override
         public Object next() {
            Object rows = super.next();
            return rows == null ? null : Map.of("data", Map.of("x", rows));
         }
      }, new LookupService(), new JsonTransformer()).runStream();
   }

   private static RestJsonQuery query(int sampleLimit) {
      RestJsonQuery query = new RestJsonQuery();
      query.setExpanded(true);
      query.setSampleRowLimit(sampleLimit);
      return query;
   }

   private static inetsoft.uql.XTableNode run(RestJsonQuery query, PagedStrategy strategy) {
      return new RestJsonQueryRunner(query, q -> strategy, new LookupService(),
                                     new JsonTransformer()).runStream();
   }

   private static final String CEILING = "rest.sample.rows";

   private static class PagedStrategy implements RestDataIteratorStrategy<Object> {
      PagedStrategy(int pages, int rowsPerPage) {
         this.pages = pages;
         this.rowsPerPage = rowsPerPage;
      }

      @Override
      public boolean hasNext() {
         return served < pages;
      }

      @Override
      public Object next() {
         if(served >= pages) {
            return null;
         }

         List<Object> rows = new ArrayList<>();

         for(int i = 0; i < rowsPerPage; i++) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", served * rowsPerPage + i);
            rows.add(row);
         }

         served++;
         return rows;
      }

      @Override
      public void close() {
      }

      private final int pages;
      private final int rowsPerPage;
      private int served;
   }
}
