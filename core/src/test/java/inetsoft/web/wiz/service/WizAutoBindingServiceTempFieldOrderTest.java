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

import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.report.composition.execution.AssetQuerySandbox;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.test.*;
import inetsoft.uql.ColumnSelection;
import inetsoft.uql.VariableTable;
import inetsoft.uql.asset.*;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.util.XEmbeddedTable;
import inetsoft.uql.viewsheet.ChartVSAssembly;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.web.vswizard.handler.VSWizardBindingHandler;
import inetsoft.web.vswizard.model.recommender.VSTemporaryInfo;
import inetsoft.web.vswizard.recommender.WizardRecommenderUtil;
import inetsoft.web.vswizard.recommender.execution.WizardDataCache;
import inetsoft.web.vswizard.recommender.execution.data.WizardDataMap;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.MockedStatic;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.sql.Timestamp;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Bug #83127: on the autoBinding path the temp chart's source has to be set before the temp
 * fields are built, because building them stamps each date entry's auto date level ("interval")
 * with a query against that source. With the source still empty the query finds nothing and the
 * level is never stamped, so every date reads the Year default.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class,
                                  IntegrationTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class WizAutoBindingServiceTempFieldOrderTest {
   @Test
   void dateIntervalIsStampedFromTheSourceTable() throws Exception {
      Worksheet ws = new Worksheet();
      EmbeddedTableAssembly table = new EmbeddedTableAssembly(ws, "tbl");
      ColumnSelection cs = new ColumnSelection();
      cs.addAttribute(new ColumnRef(new AttributeRef("order_date")));
      cs.addAttribute(new ColumnRef(new AttributeRef("amt")));
      table.setColumnSelection(cs, false);
      // a five month range: Month is the auto level for a range of 3+ months but under 3 years
      Object[][] rows = {
         { "order_date", "amt" },
         { Timestamp.valueOf("2024-01-01 00:00:00"), 1.0 },
         { Timestamp.valueOf("2024-06-01 00:00:00"), 2.0 },
         { Timestamp.valueOf("2024-03-01 00:00:00"), 3.0 } };
      table.setEmbeddedData(new XEmbeddedTable(new String[] { "timeInstant", "double" }, rows));
      ws.addAssembly(table);

      Viewsheet vs = new Viewsheet();
      Method setBase = Viewsheet.class.getDeclaredMethod("setBaseWorksheet", Worksheet.class);
      setBase.setAccessible(true);
      setBase.invoke(vs, ws);
      vs.setBaseEntry(new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.WORKSHEET,
                                     "WS83127", null));
      ViewsheetSandbox box = new ViewsheetSandbox(
         vs, AbstractSheet.SHEET_RUNTIME_MODE, null, false,
         new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.VIEWSHEET, "VS83127", null));
      Field wbox = ViewsheetSandbox.class.getDeclaredField("wbox");
      wbox.setAccessible(true);
      wbox.set(box, new AssetQuerySandbox(ws, null, new VariableTable()));

      AssetEntry entry = new AssetEntry(AssetRepository.QUERY_SCOPE, AssetEntry.Type.COLUMN,
                                        "tbl/order_date", null);
      entry.setProperty("assembly", "tbl");
      entry.setProperty("attribute", "order_date");
      entry.setProperty("dtype", XSchema.TIME_INSTANT);
      entry.setProperty("refType", "1");
      AssetEntry[] entries = { entry };

      ChartVSAssembly tempChart = new ChartVSAssembly(vs, "tempChart");
      VSTemporaryInfo tempInfo = mock(VSTemporaryInfo.class);
      when(tempInfo.getTempChart()).thenReturn(tempChart);
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.getViewsheetSandbox()).thenReturn(Optional.of(box));

      // the real handler starts updateTemporaryFields with exactly this call
      VSWizardBindingHandler handler = mock(VSWizardBindingHandler.class);
      when(handler.getCurrentSource(any(), any()))
         .thenReturn(new SourceInfo(SourceInfo.ASSET, null, "tbl"));
      doAnswer(inv -> {
         WizardRecommenderUtil.refreshDateInterval(box, inv.getArgument(1), inv.getArgument(2));
         return null;
      }).when(handler).updateTemporaryFields(any(), any(), any());

      WizAutoBindingService service =
         new WizAutoBindingService(null, null, null, handler, null, null, null, null);

      try(MockedStatic<WizardDataCache> cache = mockStatic(WizardDataCache.class)) {
         WizardDataMap map = new WizardDataMap();
         cache.when(() -> WizardDataCache.getCache(anyString())).thenReturn(map);
         service.bindTempFields(rvs, entries, tempInfo, "tbl");
      }

      assertEquals(String.valueOf(DateRangeRef.MONTH_INTERVAL), entry.getProperty("interval"));
   }
}
