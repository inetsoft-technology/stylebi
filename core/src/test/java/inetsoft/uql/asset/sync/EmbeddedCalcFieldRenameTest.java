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
package inetsoft.uql.asset.sync;

import inetsoft.report.TableLens;
import inetsoft.report.composition.ChangedAssemblyList;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.test.*;
import inetsoft.uql.asset.*;
import inetsoft.uql.viewsheet.Viewsheet;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #86285: a host dashboard stores a copy of the calculated fields of the dashboard it embeds.
 * A rename in the worksheet does not reach that copy when the host does not use the worksheet, so
 * the copy must not replace the calculated fields read from the embedded dashboard.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class,
                                  RenameTestSupport.Beans.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class EmbeddedCalcFieldRenameTest extends RenameTestSupport {
   private static final String DATA = "[region, Sum(CF)][E, 16.0][W, 20.0]";

   @ParameterizedTest
   @ValueSource(booleans = { false, true })
   void embeddedCalcFieldFollowsTableRename(boolean hostWorksheet) throws Exception {
      AssetEntry ws = worksheet("ws1", "Sales");
      AssetEntry a = viewsheet("a", dashboard(ws, "Sales"));
      AssetEntry b = host("b", hostWorksheet ? worksheet("ws2", "Sales") : null, a);

      renameInWorksheet(ws, "Sales", "Revenue");

      assertEmbedded(open(b), b, "VS1.", "Revenue", "amount");
   }

   @ParameterizedTest
   @ValueSource(booleans = { false, true })
   void embeddedCalcFieldFollowsColumnRename(boolean hostWorksheet) throws Exception {
      AssetEntry ws = worksheet("ws1", "Sales");
      AssetEntry a = viewsheet("a", dashboard(ws, "Sales"));
      AssetEntry b = host("b", hostWorksheet ? worksheet("ws2", "Sales") : null, a);

      renameInWorksheet(ws, "Sales.amount", "money");

      assertEmbedded(open(b), b, "VS1.", "Sales", "money");
   }

   // a sheet that was open during the rename holds the old names at every embedded level
   @Test
   void nestedCalcFieldFollowsRename() throws Exception {
      AssetEntry ws = worksheet("ws1", "Sales");
      AssetEntry a = viewsheet("a", dashboard(ws, "Sales"));
      AssetEntry b = host("b", null, a);
      AssetEntry c = host("c", null, b);
      Viewsheet opened = open(c);
      assertEmbedded(opened, c, "VS1.VS1.", "Sales", "amount");

      renameInWorksheet(ws, "Sales", "Revenue");

      assertEmbedded(open(c), c, "VS1.VS1.", "Revenue", "amount");
      assertTrue(opened.update(repository, c, null));
      assertEmbedded(opened, c, "VS1.VS1.", "Revenue", "amount");
   }

   // an embedded dashboard that is not newer than the copy in the host still wins
   @Test
   void embeddedDefinitionWinsOverCopyInHost() throws Exception {
      AssetEntry ws = worksheet("ws1", "Sales");
      AssetEntry a = viewsheet("a", dashboard(ws, "Sales"));
      AssetEntry b = host("b", null, a);
      Viewsheet vs = load(a);
      long modified = vs.getLastModified();
      vs.removeCalcField("Sales", "CF");
      addCalcField(vs, "Sales", "CF", "field['amount']*10");
      vs.setLastModified(modified);
      repository.setSheet(a, vs, null, true);

      assertEquals("Sales field['amount']*10", describe(open(b)).get("VS1.CF"));
   }

   private static Viewsheet dashboard(AssetEntry ws, String table) {
      Viewsheet vs = new Viewsheet(ws);
      addCalcField(vs, table, "CF", "field['amount']*2");
      addCrosstab(vs, "Crosstab", table(table), "CF");
      return vs;
   }

   private AssetEntry host(String name, AssetEntry worksheet, AssetEntry embedded)
      throws Exception
   {
      Viewsheet vs = worksheet == null ? new Viewsheet() : new Viewsheet(worksheet);
      embed(vs, "VS1", embedded);
      return store(entry(AssetEntry.Type.VIEWSHEET, name), vs);
   }

   private Viewsheet open(AssetEntry entry) throws Exception {
      Viewsheet vs = load(entry);
      assertTrue(vs.update(repository, entry, null));
      return vs;
   }

   private static void assertEmbedded(Viewsheet vs, AssetEntry entry, String prefix, String table,
                                      String column)
      throws Exception
   {
      Map<String, String> expected = new TreeMap<>();
      expected.put(prefix + "CF", table + " field['" + column + "']*2");
      expected.put(prefix + "Crosstab", table + " Sum(CF)");
      assertEquals(expected, describe(vs));
      assertEquals(DATA, data(vs, entry, prefix + "Crosstab"));
   }

   private static String data(Viewsheet vs, AssetEntry entry, String name) throws Exception {
      ViewsheetSandbox box = new ViewsheetSandbox(
         vs, AbstractSheet.SHEET_RUNTIME_MODE, null, false, entry);

      try {
         box.reset(null, vs.getAssemblies(), new ChangedAssemblyList(), true, true, null);
         TableLens lens = (TableLens) box.getData(name);
         StringBuilder text = new StringBuilder();

         for(int r = 0; lens.moreRows(r); r++) {
            text.append('[');

            for(int c = 0; c < lens.getColCount(); c++) {
               text.append(c == 0 ? "" : ", ").append(lens.getObject(r, c));
            }

            text.append(']');
         }

         return text.toString();
      }
      finally {
         box.dispose();
      }
   }
}
