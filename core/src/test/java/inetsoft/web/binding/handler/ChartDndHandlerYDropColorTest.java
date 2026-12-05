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
package inetsoft.web.binding.handler;

import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.report.composition.region.ChartConstants;
import inetsoft.sree.AnalyticRepository;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.LibManagerTestConfiguration;
import inetsoft.test.SreeHome;
import inetsoft.uql.asset.AggregateFormula;
import inetsoft.uql.asset.AssetEntry;
import inetsoft.uql.asset.AssetRepository;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.ChartVSAssembly;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.graph.aesthetic.StaticColorFrameWrapper;
import inetsoft.uql.viewsheet.internal.VizContext;
import inetsoft.uql.viewsheet.internal.VizMark;
import inetsoft.web.binding.dnd.BindingDropTarget;
import inetsoft.web.binding.service.graph.ChartRefModelFactoryService;
import inetsoft.web.viewsheet.handler.VSDrillHandler;
import inetsoft.web.viewsheet.service.CommandDispatcher;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Color;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** A measure dropped on Y of a modern chart takes its colour against the Y side alone. */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, LibManagerTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ChartDndHandlerYDropColorTest {
   private static final Color LEGACY_1 = new Color(0x518DB9);
   private static final Color LEGACY_2 = new Color(0xB9DBF4);
   private static final Color MODERN_1 = new Color(0x0490FF);
   private static final Color MODERN_2 = new Color(0xFF5A35);
   private static final Color DARK_1 = new Color(0x4FA5FF);
   private static final Color DARK_2 = new Color(0xFF8367);
   private static final Color AUTHOR = new Color(0x123456);

   @BeforeEach
   void setup() {
      dndHandler = new ChartDndHandler(mock(ChartRefModelFactoryService.class));
      handler = new VSChartBindingHandler(dndHandler, mock(VSDrillHandler.class),
                                          mock(VSChartDataHandler.class),
                                          mock(AnalyticRepository.class));
      viewsheet = new Viewsheet();
      rvs = mock(RuntimeViewsheet.class);
      when(rvs.getViewsheetSandbox()).thenReturn(Optional.empty());
      when(rvs.getViewsheet()).thenReturn(viewsheet);
   }

   @Test
   void aYMeasureAfterAnXMeasureTakesTheModernSlotOne() throws Exception {
      ChartVSAssembly chart = chart(GraphTypes.CHART_POINT, VizMark.MODERN_LIGHT);

      drop(chart, measure("Price"), ChartConstants.DROP_REGION_X);
      drop(chart, measure("Units"), ChartConstants.DROP_REGION_Y);

      assertEquals(MODERN_1, defaultColor(x(chart, 0)));
      assertEquals(MODERN_1, defaultColor(y(chart, 0)));
   }

   @Test
   void aYMeasureDroppedFirstKeepsTodaysSlots() throws Exception {
      ChartVSAssembly chart = chart(GraphTypes.CHART_POINT, VizMark.MODERN_LIGHT);

      drop(chart, measure("Units"), ChartConstants.DROP_REGION_Y);
      drop(chart, measure("Price"), ChartConstants.DROP_REGION_X);

      assertEquals(MODERN_1, defaultColor(y(chart, 0)));
      assertEquals(MODERN_2, defaultColor(x(chart, 0)));
   }

   @Test
   void aDarkYMeasureAfterAnXMeasureTakesTheDarkSlotOne() throws Exception {
      ChartVSAssembly chart = chart(GraphTypes.CHART_POINT, VizMark.MODERN_DARK);

      drop(chart, measure("Price"), ChartConstants.DROP_REGION_X);
      drop(chart, measure("Units"), ChartConstants.DROP_REGION_Y);

      assertEquals(DARK_1, defaultColor(y(chart, 0)));
   }

   @Test
   void aDarkYMeasureDroppedFirstPushesTheXMeasureToTheDarkSlotTwo() throws Exception {
      ChartVSAssembly chart = chart(GraphTypes.CHART_POINT, VizMark.MODERN_DARK);

      drop(chart, measure("Units"), ChartConstants.DROP_REGION_Y);
      drop(chart, measure("Price"), ChartConstants.DROP_REGION_X);

      assertEquals(DARK_1, defaultColor(y(chart, 0)));
      assertEquals(DARK_2, defaultColor(x(chart, 0)));
   }

   @Test
   void twoYMeasuresAfterAnXMeasureTakeSlotsOneAndTwo() throws Exception {
      ChartVSAssembly chart = chart(GraphTypes.CHART_POINT, VizMark.MODERN_LIGHT);

      drop(chart, measure("Price"), ChartConstants.DROP_REGION_X);
      drop(chart, measure("Units"), ChartConstants.DROP_REGION_Y);
      drop(chart, measure("Revenue"), ChartConstants.DROP_REGION_Y, 1);

      assertEquals("Units", y(chart, 0).getName());
      assertEquals(MODERN_1, defaultColor(y(chart, 0)));
      assertEquals(MODERN_2, defaultColor(y(chart, 1)));
   }

   @Test
   void aClassicYMeasureAfterAnXMeasureKeepsTheLegacySlotTwo() throws Exception {
      ChartVSAssembly chart = chart(GraphTypes.CHART_POINT, null);

      drop(chart, measure("Price"), ChartConstants.DROP_REGION_X);
      drop(chart, measure("Units"), ChartConstants.DROP_REGION_Y);

      assertEquals(LEGACY_1, defaultColor(x(chart, 0)));
      assertEquals(LEGACY_2, defaultColor(y(chart, 0)));
   }

   @Test
   void aYMeasureOverADimensionTakesTheModernSlotOne() throws Exception {
      ChartVSAssembly chart = chart(GraphTypes.CHART_POINT, VizMark.MODERN_LIGHT);

      drop(chart, dimension("Seg"), ChartConstants.DROP_REGION_X);
      drop(chart, measure("Price"), ChartConstants.DROP_REGION_Y);

      assertEquals(MODERN_1, defaultColor(y(chart, 0)));
   }

   @Test
   void aBarsTwoYMeasuresOverADimensionTakeSlotsOneAndTwo() throws Exception {
      ChartVSAssembly chart = chart(GraphTypes.CHART_BAR, VizMark.MODERN_LIGHT);

      drop(chart, dimension("Seg"), ChartConstants.DROP_REGION_X);
      drop(chart, measure("Price"), ChartConstants.DROP_REGION_Y);
      drop(chart, measure("Units"), ChartConstants.DROP_REGION_Y, 1);

      assertEquals(MODERN_1, defaultColor(y(chart, 0)));
      assertEquals(MODERN_2, defaultColor(y(chart, 1)));
   }

   // the chart view's secondary axis drop
   @Test
   void aSecondaryYMeasureAfterAnXMeasureTakesTheModernSlotOne() {
      DefaultVSChartInfo info = info(GraphTypes.CHART_POINT);
      info.addXField(agg("Price", MODERN_1));
      VSChartAggregateRef units = agg("Units", LEGACY_1);

      dndHandler.addChartRef(ChartConstants.DROP_REGION_Y2, -1, units, info,
                             VizContext.of(VizMark.MODERN_LIGHT));

      assertEquals(MODERN_1, defaultColor(units));
   }

   @Test
   void aClassicSecondaryYMeasureKeepsTheLegacySlotTwo() {
      DefaultVSChartInfo info = info(GraphTypes.CHART_POINT);
      info.addXField(agg("Price", LEGACY_1));
      VSChartAggregateRef units = agg("Units", LEGACY_1);

      dndHandler.addChartRef(ChartConstants.DROP_REGION_Y2, -1, units, info, VizContext.LEGACY);

      assertEquals(LEGACY_2, defaultColor(units));
   }

   @Test
   void anAuthorColourSurvivesAModernYDrop() {
      DefaultVSChartInfo info = info(GraphTypes.CHART_POINT);
      info.addXField(agg("Price", MODERN_1));
      VSChartAggregateRef units = agg("Units", MODERN_2);
      frame(units).setUserColor(AUTHOR);

      dndHandler.addChartRef(ChartConstants.DROP_REGION_Y, -1, units, info,
                             VizContext.of(VizMark.MODERN_LIGHT));

      assertEquals(AUTHOR, frame(units).getColor());
   }

   private void drop(ChartVSAssembly chart, AssetEntry entry, int region) throws Exception {
      drop(chart, entry, region, 0);
   }

   private void drop(ChartVSAssembly chart, AssetEntry entry, int region, int index)
      throws Exception
   {
      BindingDropTarget target = new BindingDropTarget();
      target.setDropType(String.valueOf(region));
      target.setDropIndex(index);
      handler.addColumns(rvs, chart, new AssetEntry[] { entry }, target,
                         mock(CommandDispatcher.class), "/link");
   }

   private ChartVSAssembly chart(int type, VizMark mark) {
      ChartVSAssembly chart = new ChartVSAssembly(viewsheet, "Chart1");
      chart.setVSChartInfo(info(type));
      chart.setChartDescriptor(new ChartDescriptor());
      chart.getVSAssemblyInfo().setVizMark(mark);
      return chart;
   }

   private static DefaultVSChartInfo info(int type) {
      DefaultVSChartInfo info = new DefaultVSChartInfo();
      info.setChartType(type);
      return info;
   }

   // a numeric column of the pt table, dropped as a measure
   private static AssetEntry measure(String name) {
      AssetEntry entry = column(name);
      entry.setProperty("dtype", XSchema.DOUBLE);
      entry.setProperty(AssetEntry.CUBE_COL_TYPE, String.valueOf(AssetEntry.MEASURES));
      return entry;
   }

   private static AssetEntry dimension(String name) {
      AssetEntry entry = column(name);
      entry.setProperty("dtype", XSchema.STRING);
      return entry;
   }

   private static AssetEntry column(String name) {
      AssetEntry entry = new AssetEntry(AssetRepository.COMPONENT_SCOPE, AssetEntry.Type.COLUMN,
                                        "pt/" + name, null);
      entry.setProperty("assembly", "pt");
      return entry;
   }

   private static VSChartAggregateRef agg(String name, Color color) {
      AttributeRef column = new AttributeRef(null, name);
      column.setDataType(XSchema.DOUBLE);
      VSChartAggregateRef ref = new VSChartAggregateRef();
      ref.setDataRef(column);
      ref.setColumnValue(name);
      ref.setFormula(AggregateFormula.SUM);
      frame(ref).setDefaultColor(color);
      return ref;
   }

   private static ChartAggregateRef x(ChartVSAssembly chart, int index) {
      return aggregate(chart.getVSChartInfo().getXField(index));
   }

   private static ChartAggregateRef y(ChartVSAssembly chart, int index) {
      return aggregate(chart.getVSChartInfo().getYField(index));
   }

   private static ChartAggregateRef aggregate(ChartRef ref) {
      assertInstanceOf(ChartAggregateRef.class, ref, "not a measure");
      return (ChartAggregateRef) ref;
   }

   private static StaticColorFrameWrapper frame(ChartAggregateRef ref) {
      return (StaticColorFrameWrapper) ref.getColorFrameWrapper();
   }

   private static Color defaultColor(ChartAggregateRef ref) {
      return frame(ref).getDefaultColor();
   }

   private ChartDndHandler dndHandler;
   private VSChartBindingHandler handler;
   private Viewsheet viewsheet;
   private RuntimeViewsheet rvs;
}
