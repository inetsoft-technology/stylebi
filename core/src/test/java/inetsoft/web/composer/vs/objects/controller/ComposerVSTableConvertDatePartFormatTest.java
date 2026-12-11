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
package inetsoft.web.composer.vs.objects.controller;

import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.report.TableLens;
import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.report.internal.table.TableFormat;
import inetsoft.test.*;
import inetsoft.uql.XConstants;
import inetsoft.uql.XFormatInfo;
import inetsoft.uql.XMetaInfo;
import inetsoft.uql.asset.*;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.erm.DataRef;
import inetsoft.uql.erm.ExpressionRef;
import inetsoft.uql.viewsheet.*;
import inetsoft.util.ThreadContext;
import inetsoft.web.binding.handler.VSAssemblyInfoHandler;
import inetsoft.web.binding.service.VSBindingService;
import inetsoft.web.composer.vs.VSObjectTreeService;
import inetsoft.web.composer.vs.objects.event.ConvertToFreehandTableEvent;
import inetsoft.web.viewsheet.event.OpenViewsheetEvent;
import inetsoft.web.viewsheet.handler.crosstab.CrosstabDrillHandler;
import inetsoft.web.viewsheet.model.VSObjectModelFactoryService;
import inetsoft.web.viewsheet.service.CommandDispatcher;
import inetsoft.web.viewsheet.service.CoreLifecycleService;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.security.Principal;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #82904: a date-part group (Hour/Minute/Second) of a time-typed calc field read
 * "1970-01-01 01" in the converted freehand table where the crosstab read "01". The base
 * table carries a date format for the column header the freehand conversion asks for (the
 * plain calc field name, none for the wrapped "Hour(ntime_calc)" header), which is how the
 * real flow reaches the stamping branch of CalcTableVSAQuery.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome(importResources = "/inetsoft/report/composition/EmbeddedVS1.zip")
@Tag("slow")
@Tag("integration")
class ComposerVSTableConvertDatePartFormatTest {
   @Test
   void hourOfATimeCalcFieldKeepsTheCrosstabText() throws Exception {
      assertSameText("ntime_calc", true, XConstants.HOUR_DATE_GROUP, "time");
   }

   @Test
   void minuteOfATimeCalcFieldKeepsTheCrosstabText() throws Exception {
      assertSameText("ntime_calc", true, XConstants.MINUTE_DATE_GROUP, "time");
   }

   @Test
   void secondOfATimeCalcFieldKeepsTheCrosstabText() throws Exception {
      assertSameText("ntime_calc", true, XConstants.SECOND_DATE_GROUP, "time");
   }

   @Test
   void hourOfDayOfATimeCalcFieldStaysFormattedWhenTheBaseHasAFormat() throws Exception {
      assertSameText("ntime_calc", true, XConstants.HOUR_OF_DAY_DATE_GROUP, "time");
   }

   @Test
   void dayOfWeekOfATimeCalcFieldKeepsTheCrosstabText() throws Exception {
      assertSameText("ntime_calc", true, XConstants.DAY_OF_WEEK_DATE_GROUP, "time");
   }

   @Test
   void hourOfATimeInstantCalcFieldKeepsTheCrosstabText() throws Exception {
      assertSameText("ntime_calc", true, XConstants.HOUR_DATE_GROUP, "timeInstant");
   }

   @Test
   void yearOfATimeCalcFieldKeepsTheCrosstabText() throws Exception {
      assertSameText("ntime_calc", true, XConstants.YEAR_DATE_GROUP, "time");
   }

   @Test
   void yearOfAPlainDateColumnKeepsTheCrosstabText() throws Exception {
      assertSameText("datetime", false, XConstants.YEAR_DATE_GROUP, null);
   }

   @Test
   void monthOfAPlainDateColumnKeepsTheCrosstabText() throws Exception {
      assertSameText("datetime", false, XConstants.MONTH_DATE_GROUP, null);
   }

   private void assertSameText(String col, boolean calc, int level, String calcType)
      throws Exception
   {
      Viewsheet vs = box().getViewsheet();
      SourceInfo source = (SourceInfo) ((TableVSAssembly) vs.getAssembly(TABLE)).getSourceInfo()
         .clone();

      // a format for the plain column header only, none for a wrapped Func(col) header
      for(Assembly a : vs.getBaseWorksheet().getAssemblies()) {
         if(a instanceof EmbeddedTableAssembly) {
            XMetaInfo meta = new XMetaInfo();
            meta.setXFormatInfo(new XFormatInfo(TableFormat.DATE_FORMAT, "yyyy-MM-dd HH:mm:ss"));
            ((EmbeddedTableAssembly) a).getEmbeddedData().setXMetaInfo(col, meta);
         }
      }

      if(calc) {
         ExpressionRef exp = new ExpressionRef(null, col);
         exp.setExpression("field['datetime']");
         CalculateRef ref = new CalculateRef(true);
         ref.setDataRef(exp);
         ref.setDataType(calcType);
         vs.addCalcField(source.getSource(), ref);
      }

      CrosstabVSAssembly crosstab = new CrosstabVSAssembly(vs, CROSSTAB);
      crosstab.setSourceInfo(source);
      VSCrosstabInfo cinfo = crosstab.getVSCrosstabInfo();
      VSDimensionRef dim = new VSDimensionRef(new ColumnRef(new AttributeRef(null, col)));
      dim.setGroupColumnValue(col);
      dim.setDateLevel(level);
      cinfo.setDesignRowHeaders(new DataRef[] { dim });
      VSAggregateRef agg = new VSAggregateRef();
      agg.setColumnValue("wind");
      agg.setFormulaValue("Count");
      cinfo.setDesignAggregates(new DataRef[] { agg });
      vs.addAssembly(crosstab);

      String before = text(box().getVSTableLens(CROSSTAB, false));
      convert(CROSSTAB);
      String after = text(box().getVSTableLens(CROSSTAB, false));

      assertFalse(before.isEmpty());
      assertEquals(before, after);
   }

   private static String text(TableLens lens) {
      StringBuilder sb = new StringBuilder();
      lens.moreRows(Integer.MAX_VALUE);

      for(int r = 0; r < Math.min(lens.getRowCount(), 6); r++) {
         for(int c = 0; c < lens.getColCount(); c++) {
            sb.append(lens.getObject(r, c)).append("|");
         }

         sb.append("\n");
      }

      return sb.toString();
   }

   private void convert(String name) throws Exception {
      RuntimeViewsheet rvs = vsResource.getRuntimeViewsheet();
      ComposerVSTableService service = new ComposerVSTableService(
         Mockito.mock(CoreLifecycleService.class), Mockito.mock(VSObjectTreeService.class),
         Mockito.mock(VSObjectModelFactoryService.class), Mockito.mock(VSBindingService.class),
         assetRepository, viewsheetService, Mockito.mock(CrosstabDrillHandler.class),
         Mockito.mock(VSAssemblyInfoHandler.class));
      ConvertToFreehandTableEvent event = new ConvertToFreehandTableEvent();
      event.setName(name);
      Principal principal = ThreadContext.getPrincipal();
      service.convertToFreehandTable(rvs.getID(), event, principal, "http://localhost:8080/sree",
                                     Mockito.mock(CommandDispatcher.class));
   }

   private ViewsheetSandbox box() {
      return vsResource.getRuntimeViewsheet().getViewsheetSandbox().orElseThrow();
   }

   private static OpenViewsheetEvent openViewsheetEvent() {
      OpenViewsheetEvent event = new OpenViewsheetEvent();
      event.setEntryId("1^128^__NULL__^EmbeddedVS1^host-org");
      event.setViewer(true);
      return event;
   }

   @RegisterExtension
   RuntimeViewsheetExtension vsResource = new RuntimeViewsheetExtension(openViewsheetEvent());
   @Autowired
   private ViewsheetService viewsheetService;
   @Autowired
   private AssetRepository assetRepository;
   private static final String TABLE = "TableView1";
   private static final String CROSSTAB = "Crosstab1";
}
