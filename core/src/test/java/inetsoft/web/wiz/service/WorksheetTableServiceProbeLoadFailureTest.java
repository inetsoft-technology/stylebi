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
package inetsoft.web.wiz.service;

import inetsoft.report.lens.xnode.XNodeTableLens;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.test.SwapperTestConfiguration;
import inetsoft.uql.XMetaInfo;
import inetsoft.uql.XTableNode;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #83813: the build-time execution probe of {@code WorksheetTableService} read one row and
 * never asked the lens whether its loader had recorded a failure, so a {@code sql:true}
 * expression that is valid SQL but fails when the database evaluates a row (a CAST of text to
 * INTEGER) built "successfully" and only failed later, in the export. The lens is a real
 * {@link XNodeTableLens} over a table node that fails on a chosen row, like JDBCTableNode does
 * when {@code ResultSet.next} throws.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class }, initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class WorksheetTableServiceProbeLoadFailureTest {
   private static final String CAUSE = "Invalid character string format for type INTEGER.";

   /** A one-column table node of {@code rows} rows whose row {@code failAt} (1-based) throws. */
   private static XNodeTableLens lens(int rows, int failAt) {
      XTableNode node = new XTableNode() {
         int row = 0;

         @Override
         public boolean next() {
            row++;

            if(row == failAt) {
               throw new RuntimeException("Database error while reading result",
                                          new IllegalStateException(CAUSE));
            }

            return row <= rows;
         }

         @Override public int getColCount() { return 1; }
         @Override public String getName(int col) { return "x"; }
         @Override public Class getType(int col) { return Integer.class; }
         @Override public Object getObject(int col) { return row; }
         @Override public XMetaInfo getXMetaInfo(int col) { return null; }
         @Override public boolean rewind() { return false; }
         @Override public boolean isRewindable() { return false; }
      };

      return new XNodeTableLens(node);
   }

   @Test
   void aFailureOnTheFirstRowFailsTheProbeNamingTableColumnAndCause() {
      IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
         () -> WorksheetTableService.readProbeRows(
            "m_bad", "expression column 'n'", lens(25, 1)));

      assertTrue(ex.getMessage().contains("'m_bad'"), ex.getMessage());
      assertTrue(ex.getMessage().contains("expression column 'n'"), ex.getMessage());
      assertTrue(ex.getMessage().contains(CAUSE), ex.getMessage());
   }

   /** The old moreRows(1) probe could not see a row after the first one. */
   @Test
   void aFailureOnALaterRowFailsTheProbeToo() {
      IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
         () -> WorksheetTableService.readProbeRows(
            "m_bad", "expression column 'n'", lens(25, 25)));

      assertTrue(ex.getMessage().contains(CAUSE), ex.getMessage());
   }

   @Test
   void aTableThatReadsCompletelyPassesTheProbe() {
      assertDoesNotThrow(() -> WorksheetTableService.readProbeRows(
         "m_ok", "expression column 'n'", lens(25, -1)));
   }

   @Test
   void theMessageStillNamesTheTableWhenNoReadTimeColumnIsKnown() {
      XNodeTableLens lens = lens(5, 2);
      lens.moreRows(100);

      IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
         () -> WorksheetTableService.checkLoadFailure("t", "", lens));

      assertFalse(ex.getMessage().contains("evaluating"), ex.getMessage());
      assertTrue(ex.getMessage().contains("'t'"), ex.getMessage());
   }
}
