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
package inetsoft.uql.util;

import inetsoft.test.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A null selection, such as a REST API's {"data": null} answer for an empty list, carries no
 * records and must not become a row with a synthetic column in the flat table (Bug #82914).
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class }, initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
class JsonTableNullSelectionTest {
   @Test
   void onlyANullSelectionGivesNoRowsAndNoColumns() {
      JsonTable table = new JsonTable();
      table.beginStreamedLoading();
      table.loadStreamed(null);
      table.finishStreamedLoading();

      assertEquals(0, table.size());
      assertEquals(0, new XNodeTable(table).getColCount());
   }

   @Test
   void aNullSelectionAfterDataPagesAddsNoRow() {
      JsonTable table = new JsonTable();
      table.beginStreamedLoading();
      table.loadStreamed(new ArrayList<>(List.of(row(1), row(2))));
      table.loadStreamed(null);
      table.finishStreamedLoading();

      assertEquals(2, table.size());
   }

   @Test
   void aNullSelectionDoesNotChangeTheRowLimit() {
      JsonTable table = new JsonTable(null, 2);
      table.beginStreamedLoading();
      table.loadStreamed(null);
      table.loadStreamed(new ArrayList<>(List.of(row(1), row(2))));
      table.finishStreamedLoading();

      assertEquals(2, table.size());
      assertFalse(table.isTruncated());
   }

   @Test
   void anEmptyListStillGivesNoRows() {
      JsonTable table = new JsonTable();
      table.beginStreamedLoading();
      table.loadStreamed(new ArrayList<>());
      table.finishStreamedLoading();

      assertEquals(0, table.size());
   }

   @Test
   void aNullElementInsideAListStillGivesARow() {
      JsonTable table = new JsonTable();
      table.beginStreamedLoading();
      table.loadStreamed(new ArrayList<>(Collections.singletonList(null)));
      table.finishStreamedLoading();

      assertEquals(1, table.size());
   }

   @Test
   void aSingleObjectStillGivesOneRow() {
      JsonTable table = new JsonTable();
      table.beginStreamedLoading();
      table.loadStreamed(row(7));
      table.finishStreamedLoading();

      assertEquals(1, table.size());
   }

   private static Map<String, Object> row(int id) {
      Map<String, Object> row = new LinkedHashMap<>();
      row.put("id", (double) id);
      return row;
   }
}
