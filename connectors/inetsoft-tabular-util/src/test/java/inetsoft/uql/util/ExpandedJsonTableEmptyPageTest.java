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
import inetsoft.uql.XTable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * An empty page, such as the one a Relay cursor API returns after its last data page, must
 * not add a row to the expanded table (Bug #82603). A null selection, such as a REST API's
 * {"data": null} answer for an empty list, carries no records either (Bug #82914).
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class }, initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
class ExpandedJsonTableEmptyPageTest {
   @Test
   void anEmptyPageAfterDataPagesAddsNoRow() {
      ExpandedJsonTable table = new ExpandedJsonTable((String) null);
      table.beginStreamedLoading();
      table.loadStreamed(new ArrayList<>(List.of(row(1), row(2))));
      table.loadStreamed(new ArrayList<>(List.of(row(3), row(4))));
      table.loadStreamed(new ArrayList<>());
      table.finishStreamedLoading();

      assertEquals(4, table.size());
      XNodeTable xtable = new XNodeTable(table);
      assertEquals(5, rowCount(xtable));

      for(int r = 1; r < 5; r++) {
         assertEquals((double) r, ((Number) xtable.getObject(r, 0)).doubleValue());
      }
   }

   @Test
   void anEmptyPageBetweenDataPagesAddsNoRow() {
      ExpandedJsonTable table = new ExpandedJsonTable((String) null);
      table.beginStreamedLoading();
      table.loadStreamed(new ArrayList<>(List.of(row(1))));
      table.loadStreamed(new ArrayList<>());
      table.loadStreamed(new ArrayList<>(List.of(row(2))));
      table.finishStreamedLoading();

      assertEquals(2, table.size());
   }

   @Test
   void onlyAnEmptyPageGivesNoRows() {
      ExpandedJsonTable table = new ExpandedJsonTable((String) null);
      table.beginStreamedLoading();
      table.loadStreamed(new ArrayList<>());
      table.finishStreamedLoading();

      assertEquals(0, table.size());
   }

   @Test
   void aSingleObjectStillGivesOneRow() {
      ExpandedJsonTable table = new ExpandedJsonTable((String) null);
      table.beginStreamedLoading();
      table.loadStreamed(row(7));
      table.finishStreamedLoading();

      assertEquals(1, table.size());
   }

   @Test
   void aNullSelectionAfterDataPagesAddsNoRow() {
      ExpandedJsonTable table = new ExpandedJsonTable((String) null);
      table.beginStreamedLoading();
      table.loadStreamed(new ArrayList<>(List.of(row(1), row(2))));
      table.loadStreamed(null);
      table.finishStreamedLoading();

      assertEquals(2, table.size());
   }

   @Test
   void onlyANullSelectionGivesNoRowsAndNoColumns() {
      ExpandedJsonTable table = new ExpandedJsonTable((String) null);
      table.beginStreamedLoading();
      table.loadStreamed(null);
      table.finishStreamedLoading();

      assertEquals(0, table.size());
      assertEquals(0, new XNodeTable(table).getColCount());
   }

   @Test
   void aNullElementInsideAListStillGivesARow() {
      ExpandedJsonTable table = new ExpandedJsonTable((String) null);
      table.beginStreamedLoading();
      table.loadStreamed(new ArrayList<>(Collections.singletonList(null)));
      table.finishStreamedLoading();

      assertEquals(1, table.size());
   }

   private static int rowCount(XTable table) {
      table.moreRows(XTable.EOT);
      return table.getRowCount();
   }

   private static Map<String, Object> row(int id) {
      Map<String, Object> row = new LinkedHashMap<>();
      row.put("id", (double) id);
      return row;
   }
}
