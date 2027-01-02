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

import inetsoft.sree.SreeEnv;
import inetsoft.sree.security.OrganizationManager;
import inetsoft.test.*;
import inetsoft.uql.asset.*;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.util.XEmbeddedTable;
import inetsoft.uql.viewsheet.*;
import inetsoft.util.script.graal.pool.PoolConfig;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Bug #85867: an output assembly keeps only its value, so the sandbox records the max rows applied
 * to the data the value was computed from.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class,
                                  LibManagerTestConfiguration.class,
                                  BoundTableConditionIsolationTest.TestConfig.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class OutputAppliedMaxRowsTest {
   @BeforeEach
   void setUp() {
      SreeEnv.setProperty(PoolConfig.ENABLED, "false");
      AssetDataCache.getCache().clearCache();
   }

   @AfterEach
   void tearDown() {
      SreeEnv.remove(PoolConfig.ENABLED);
      AssetDataCache.getCache().clearCache();
   }

   @ParameterizedTest
   @ValueSource(ints = { AbstractSheet.SHEET_RUNTIME_MODE, AbstractSheet.SHEET_DESIGN_MODE })
   void theAppliedMaxRowsFollowTheOutputValue(int mode) throws Exception {
      Worksheet ws = new Worksheet();
      Object[][] data = new Object[21][];
      data[0] = new Object[] { "qty" };

      for(int i = 1; i < data.length; i++) {
         data[i] = new Object[] { 1 };
      }

      EmbeddedTableAssembly capped = new EmbeddedTableAssembly(ws, "capped");
      capped.setEmbeddedData(new XEmbeddedTable(new String[] { XSchema.INTEGER }, data));
      capped.setMaxRows(10);
      ws.addAssembly(capped);
      EmbeddedTableAssembly whole = new EmbeddedTableAssembly(ws, "whole");
      whole.setEmbeddedData(new XEmbeddedTable(new String[] { XSchema.INTEGER }, data));
      ws.addAssembly(whole);

      Viewsheet vs = new Viewsheet();
      Field wsField = Viewsheet.class.getDeclaredField("ws");
      wsField.setAccessible(true);
      wsField.set(vs, ws);
      TextVSAssembly text = new TextVSAssembly(vs, "total");
      ScalarBindingInfo binding = new ScalarBindingInfo();
      binding.setTableName("capped");
      binding.setColumnValue("qty");
      binding.setColumnType(XSchema.INTEGER);
      binding.setAggregateValue("Sum");
      text.setScalarBindingInfo(binding);
      vs.addAssembly(text);

      ViewsheetSandbox box = new ViewsheetSandbox(vs, mode, null, false, new AssetEntry(
         AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.VIEWSHEET, "test/Bug85867", null,
         OrganizationManager.getInstance().getCurrentOrgID()));
      Method create = ViewsheetSandbox.class.getDeclaredMethod(
         "createAssetQuerySandbox", Worksheet.class);
      create.setAccessible(true);
      create.invoke(box, ws);

      assertEquals(10, sum(box, text));
      assertEquals(10, box.getOutputAppliedMaxRows("total"));
      // the value read again from the sandbox keeps what was recorded with it
      assertEquals(10, sum(box, text));
      assertEquals(10, box.getOutputAppliedMaxRows("total"));

      // rebound to data that is not cut, nothing of the old record is left
      binding.setTableName("whole");
      box.resetDataMap("total");

      assertEquals(20, sum(box, text));
      assertEquals(0, box.getOutputAppliedMaxRows("total"));
   }

   private static int sum(ViewsheetSandbox box, TextVSAssembly text) throws Exception {
      box.executeOutput(text.getAssemblyEntry());
      return ((Number) text.getValue()).intValue();
   }
}
