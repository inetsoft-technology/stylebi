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
import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.test.*;
import inetsoft.uql.asset.*;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.erm.DataRef;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.CalcTableVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VizMark;
import inetsoft.util.ThreadContext;
import inetsoft.web.binding.handler.VSAssemblyInfoHandler;
import inetsoft.web.binding.model.table.*;
import inetsoft.web.binding.service.VSBindingService;
import inetsoft.web.composer.vs.VSObjectTreeService;
import inetsoft.web.composer.vs.objects.event.ConvertToFreehandTableEvent;
import inetsoft.web.viewsheet.event.OpenViewsheetEvent;
import inetsoft.web.viewsheet.handler.crosstab.CrosstabDrillHandler;
import inetsoft.web.viewsheet.model.VSFormatModel;
import inetsoft.web.viewsheet.model.VSObjectModelFactoryService;
import inetsoft.web.viewsheet.service.CommandDispatcher;
import inetsoft.web.viewsheet.service.CoreLifecycleService;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #85043: the text color that the freehand table layout editor gets for a crosstab converted to
 * a freehand table. The layout does not read the table style, so its cells take the text color of
 * the table's object format, and black there is unreadable on a dark table.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome(importResources = "/inetsoft/report/composition/EmbeddedVS1.zip")
@Tag("core")
@Tag("integration")
class FreehandLayoutTextColorTest {
   @Test
   void aDarkConvertedTableHasLightTextInTheLayout() throws Exception {
      assertEquals(Collections.nCopies(4, "#e6e0e9"), layoutTextColors(VizMark.MODERN_DARK));
   }

   @Test
   void aLightConvertedTableKeepsBlackTextInTheLayout() throws Exception {
      assertEquals(Collections.nCopies(4, "#000000"), layoutTextColors(VizMark.MODERN_LIGHT));
   }

   @Test
   void aClassicConvertedTableKeepsBlackTextInTheLayout() throws Exception {
      assertEquals(Collections.nCopies(4, "#000000"), layoutTextColors(null));
   }

   // adds a crosstab to a sheet with the mark, converts it, and returns the text color of each cell
   private List<String> layoutTextColors(VizMark mark) throws Exception {
      RuntimeViewsheet rvs = vsResource.getRuntimeViewsheet();
      ViewsheetSandbox box = rvs.getViewsheetSandbox().orElseThrow();
      Viewsheet vs = box.getViewsheet();
      vs.getVSAssemblyInfo().setVizMark(mark);
      addCrosstab(vs);
      convert(rvs);

      CalcTableVSAssembly calc =
         assertInstanceOf(CalcTableVSAssembly.class, vs.getAssembly(CROSSTAB));
      assertEquals(mark, calc.getVSAssemblyInfo().getVizMark(),
                   "premise: the freehand table has the sheet's mark");
      CalcTableLayout layout =
         new CalcTableLayout((CalcTableVSAssemblyInfo) calc.getInfo(), calc.getFormatInfo(),
                             box.getVSTableLens(CROSSTAB, false));
      List<String> colors = new ArrayList<>();

      for(CalcTableRow row : layout.getTableRows()) {
         for(CalcTableCell cell : row.getTableCells()) {
            colors.add(((VSFormatModel) cell.getVsFormat()).getForeground());
         }
      }

      return colors;
   }

   private static void addCrosstab(Viewsheet vs) {
      CrosstabVSAssembly crosstab = new CrosstabVSAssembly(vs, CROSSTAB);
      crosstab.initDefaultFormat();
      crosstab.setSourceInfo(
         (SourceInfo) ((TableVSAssembly) vs.getAssembly(TABLE)).getSourceInfo().clone());
      VSDimensionRef type = new VSDimensionRef(new ColumnRef(new AttributeRef(null, "type")));
      type.setGroupColumnValue("type");
      VSAggregateRef wind = new VSAggregateRef();
      wind.setColumnValue("wind");
      wind.setFormulaValue("Count");
      VSCrosstabInfo cinfo = crosstab.getVSCrosstabInfo();
      cinfo.setDesignRowHeaders(new DataRef[] { type });
      cinfo.setDesignAggregates(new DataRef[] { wind });
      vs.addAssembly(crosstab);
   }

   private void convert(RuntimeViewsheet rvs) throws Exception {
      ComposerVSTableService service = new ComposerVSTableService(
         Mockito.mock(CoreLifecycleService.class), Mockito.mock(VSObjectTreeService.class),
         Mockito.mock(VSObjectModelFactoryService.class), Mockito.mock(VSBindingService.class),
         assetRepository, viewsheetService, Mockito.mock(CrosstabDrillHandler.class),
         Mockito.mock(VSAssemblyInfoHandler.class));
      ConvertToFreehandTableEvent event = new ConvertToFreehandTableEvent();
      event.setName(CROSSTAB);
      service.convertToFreehandTable(rvs.getID(), event, ThreadContext.getPrincipal(),
                                     "http://localhost:8080/sree",
                                     Mockito.mock(CommandDispatcher.class));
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
