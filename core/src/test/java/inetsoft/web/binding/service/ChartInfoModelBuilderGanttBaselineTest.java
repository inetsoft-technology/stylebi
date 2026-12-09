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
package inetsoft.web.binding.service;

import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.LibManagerTestConfiguration;
import inetsoft.test.SreeHome;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.internal.VizContext;
import inetsoft.web.binding.model.BAggregateRefModel;
import inetsoft.web.binding.model.ChartBindingModel;
import inetsoft.web.binding.model.FormulaOptionModel;
import inetsoft.web.binding.model.SortOptionModel;
import inetsoft.web.binding.model.graph.AllChartAggregateRefModel;
import inetsoft.web.binding.model.graph.ChartDimensionRefModel;
import inetsoft.web.binding.model.graph.ChartRefModel;
import inetsoft.web.binding.model.graph.OriginalDescriptor;
import inetsoft.web.binding.service.graph.ChartAestheticService;
import inetsoft.web.binding.service.graph.ChartRefModelFactoryService;
import inetsoft.web.binding.service.graph.aesthetic.VisualFrameModelFactoryService;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Color;
import java.util.ArrayList;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * The Gantt baseline strip color and follow-bar flag travel between the chart and its binding
 * model, in both directions.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, LibManagerTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ChartInfoModelBuilderGanttBaselineTest {
   @Test
   void testBindingModelCarriesColorAndFollow() {
      GanttVSChartInfo info = gantt();
      info.setBaselineColor(new Color(0x12AB34));
      info.setBaselineFollowsBar(true);

      ChartBindingModel model = builder().createChartBinding(info, new PlotDescriptor(), false);

      assertEquals("#12AB34", model.getBaselineColor().toUpperCase());
      assertTrue(model.isBaselineFollowsBar());

      // the set path writes an edit back to the chart
      model.setBaselineColor("#00FF00");
      model.setBaselineFollowsBar(false);
      GanttVSChartInfo updated = update(model, info);

      assertEquals(new Color(0x00FF00), updated.getBaselineColor());
      assertFalse(updated.isBaselineFollowsBar());

      // a cleared color is the default gray again
      model.setBaselineColor(null);
      assertNull(update(model, info).getBaselineColor());
   }

   @Test
   void testMalformedColorIsTheDefault() {
      GanttVSChartInfo info = gantt();
      info.setBaselineColor(new Color(0x12AB34));
      ChartBindingModel model = builder().createChartBinding(info, new PlotDescriptor(), false);

      for(String bad : new String[] { "#12", "#GGHHII", "red" }) {
         model.setBaselineColor(bad);
         model.setBaselineFollowsBar(true);
         GanttVSChartInfo updated = update(model, info);

         assertNull(updated.getBaselineColor(), bad);
         assertTrue(updated.isBaselineFollowsBar(), bad);
      }
   }

   @Test
   void testDefaultsStayNull() {
      ChartBindingModel model =
         builder().createChartBinding(gantt(), new PlotDescriptor(), false);

      assertNull(model.getBaselineColor());
      assertFalse(model.isBaselineFollowsBar());
      assertNull(model.getBaselineStartField());
      assertNull(model.getBaselineEndField());
   }

   @Test
   void testBaselineFieldsRoundTrip() {
      GanttVSChartInfo info = gantt();
      info.setBaselineStartField(date("PlanStart"));
      info.setBaselineEndField(date("PlanEnd"));

      ChartBindingModel model = builder().createChartBinding(info, new PlotDescriptor(), false);

      assertEquals(OriginalDescriptor.BASELINE_START,
                   model.getBaselineStartField().getOriginal().getSource());
      assertEquals(OriginalDescriptor.BASELINE_END,
                   model.getBaselineEndField().getOriginal().getSource());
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

   private static VSChartAggregateRef date(String name) {
      VSChartAggregateRef ref = new VSChartAggregateRef();
      ref.setColumnValue(name);
      ref.setOriginalDataType(XSchema.DATE);
      return ref;
   }
}
