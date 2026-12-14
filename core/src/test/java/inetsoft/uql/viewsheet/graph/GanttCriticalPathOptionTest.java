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
package inetsoft.uql.viewsheet.graph;

import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.LibManagerTestConfiguration;
import inetsoft.test.SreeHome;
import inetsoft.uql.viewsheet.internal.VizContext;
import inetsoft.util.Tool;
import inetsoft.web.binding.model.BAggregateRefModel;
import inetsoft.web.binding.model.ChartBindingModel;
import inetsoft.web.binding.model.FormulaOptionModel;
import inetsoft.web.binding.model.SortOptionModel;
import inetsoft.web.binding.model.graph.AllChartAggregateRefModel;
import inetsoft.web.binding.model.graph.ChartDimensionRefModel;
import inetsoft.web.binding.model.graph.ChartRefModel;
import inetsoft.web.binding.service.ChartInfoModelBuilder;
import inetsoft.web.binding.service.graph.ChartAestheticService;
import inetsoft.web.binding.service.graph.ChartRefModelFactoryService;
import inetsoft.web.binding.service.graph.aesthetic.VisualFrameModelFactoryService;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.io.PrintWriter;
import java.io.StringReader;
import java.io.StringWriter;
import java.util.ArrayList;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * The Show Critical Path option of a Gantt: off by default, saved with the chart, cloned,
 * compared, and carried to and from the binding model.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, LibManagerTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class GanttCriticalPathOptionTest {
   @Test
   void isOffByDefault() {
      assertFalse(gantt().isShowCriticalPath());
   }

   @Test
   void xmlRoundTripsBothValues() throws Exception {
      for(boolean on : new boolean[] { true, false }) {
         GanttVSChartInfo info = gantt();
         info.setShowCriticalPath(on);

         assertEquals(on, roundTrip(info).isShowCriticalPath(), "show " + on);
      }
   }

   @Test
   void aFileSavedWithoutItLoadsAsOff() throws Exception {
      GanttVSChartInfo info = gantt();
      String xml = xml(info);

      assertFalse(xml.contains("<criticalPath"), "premise: the default writes nothing");
      GanttVSChartInfo parsed = new GanttVSChartInfo();
      parsed.parseXML(Tool.parseXML(new StringReader(xml)).getDocumentElement());
      assertFalse(parsed.isShowCriticalPath());
   }

   @Test
   void itSavesAlongsideTheBaselineStyle() throws Exception {
      GanttVSChartInfo info = gantt();
      info.setBaselineFollowsBar(true);
      info.setShowCriticalPath(true);
      GanttVSChartInfo parsed = roundTrip(info);

      assertTrue(parsed.isShowCriticalPath());
      assertTrue(parsed.isBaselineFollowsBar(), "the baseline style still loads");
   }

   @Test
   void cloneKeepsItAndEqualsSeesIt() {
      GanttVSChartInfo info = gantt();
      info.setShowCriticalPath(true);
      GanttVSChartInfo copy = (GanttVSChartInfo) info.clone();

      assertTrue(copy.isShowCriticalPath());
      assertTrue(info.equalsContent(copy));

      copy.setShowCriticalPath(false);
      assertFalse(info.equalsContent(copy));
   }

   @Test
   void removeFieldsResetsIt() {
      GanttVSChartInfo info = gantt();
      info.setShowCriticalPath(true);
      info.removeFields();

      assertFalse(info.isShowCriticalPath());
   }

   @Test
   void theBindingModelCarriesItBothWays() {
      GanttVSChartInfo info = gantt();
      info.setShowCriticalPath(true);
      ChartBindingModel model = builder().createChartBinding(info, new PlotDescriptor(), false);

      assertTrue(model.isShowCriticalPath());

      model.setShowCriticalPath(false);
      assertFalse(update(model, info).isShowCriticalPath());

      model.setShowCriticalPath(true);
      assertTrue(update(model, gantt()).isShowCriticalPath());
   }

   private static GanttVSChartInfo update(ChartBindingModel model, GanttVSChartInfo info) {
      model.setXFields(new ArrayList<>());
      model.setYFields(new ArrayList<>());
      model.setGroupFields(new ArrayList<>());
      model.setStartField(null);
      model.setEndField(null);
      model.setMilestoneField(null);
      model.setProgressField(null);
      model.setBaselineStartField(null);
      model.setBaselineEndField(null);
      GanttVSChartInfo ncinfo = (GanttVSChartInfo) info.clone();
      builder().updateChartInfo(model, info, ncinfo, new ChartDescriptor());
      return ncinfo;
   }

   private static ChartInfoModelBuilder builder() {
      VisualFrameModelFactoryService visualService =
         new VisualFrameModelFactoryService(new ArrayList<>());
      ChartAestheticService aesService = mock(ChartAestheticService.class);
      ChartRefModelFactoryService refService = mock(ChartRefModelFactoryService.class);
      when(refService.createRefModel(any(), any(), any())).thenAnswer(inv -> {
         ChartRefModel model = inv.getArgument(0) instanceof ChartAggregateRef ?
            new AllChartAggregateRefModel() : new ChartDimensionRefModel();
         model.setOriginal(inv.getArgument(2));
         return model;
      });

      return new ChartInfoModelBuilder(refService, aesService, null, visualService)
      {
         @Override
         protected VizContext getVizContext() {
            return VizContext.LEGACY;
         }

         @Override
         protected SortOptionModel createSortOptionModel() {
            return null;
         }

         @Override
         protected FormulaOptionModel createFormulaOptionModel(BAggregateRefModel cmodel) {
            return new FormulaOptionModel(false);
         }
      };
   }

   private static GanttVSChartInfo gantt() {
      GanttVSChartInfo info = new GanttVSChartInfo();
      info.setChartType(GraphTypes.CHART_GANTT);
      return info;
   }

   private static String xml(GanttVSChartInfo src) {
      StringWriter sw = new StringWriter();
      PrintWriter pw = new PrintWriter(sw);
      src.writeXML(pw);
      pw.flush();
      return sw.toString();
   }

   private static GanttVSChartInfo roundTrip(GanttVSChartInfo src) throws Exception {
      GanttVSChartInfo parsed = new GanttVSChartInfo();
      parsed.parseXML(Tool.parseXML(new StringReader(xml(src))).getDocumentElement());
      return parsed;
   }
}
