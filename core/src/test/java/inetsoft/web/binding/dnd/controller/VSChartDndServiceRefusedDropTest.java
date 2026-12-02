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
package inetsoft.web.binding.dnd.controller;

import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.graph.aesthetic.CategoricalColorFrame;
import inetsoft.graph.aesthetic.VisualFrame;
import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.sree.AnalyticRepository;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.LibManagerTestConfiguration;
import inetsoft.test.SreeHome;
import inetsoft.uql.asset.AggregateFormula;
import inetsoft.uql.asset.AssetEntry;
import inetsoft.uql.asset.AssetRepository;
import inetsoft.uql.asset.SourceInfo;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.ChartVSAssembly;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.graph.aesthetic.CategoricalColorFrameContext;
import inetsoft.uql.viewsheet.graph.aesthetic.SharedFrameParameters;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VizMark;
import inetsoft.web.binding.dnd.BindingDropTarget;
import inetsoft.web.binding.dnd.ChartAestheticDropTarget;
import inetsoft.web.binding.dnd.ChartViewDropTarget;
import inetsoft.web.binding.event.ImmutableVSDndEvent;
import inetsoft.web.binding.handler.*;
import inetsoft.web.binding.service.VSBindingService;
import inetsoft.web.binding.service.graph.ChartRefModelFactoryService;
import inetsoft.web.viewsheet.handler.VSDrillHandler;
import inetsoft.web.viewsheet.service.CommandDispatcher;
import inetsoft.web.viewsheet.service.CoreLifecycleService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Color;
import java.security.Principal;
import java.util.Optional;
import java.util.WeakHashMap;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/** A drop the chart refuses leaves the chart and the sheet's shared colors as they were. */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, LibManagerTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class VSChartDndServiceRefusedDropTest {
   @BeforeEach
   void setup() throws Exception {
      viewsheet = new Viewsheet();
      rvs = mock(RuntimeViewsheet.class);
      when(rvs.getViewsheet()).thenReturn(viewsheet);
      when(rvs.getViewsheetSandbox()).thenReturn(Optional.empty());
      ViewsheetService viewsheetService = mock(ViewsheetService.class);
      when(viewsheetService.getViewsheet(eq(RUNTIME_ID), any())).thenReturn(rvs);

      VSChartBindingHandler chartHandler = new VSChartBindingHandler(
         new ChartDndHandler(mock(ChartRefModelFactoryService.class)),
         mock(VSDrillHandler.class), mock(VSChartDataHandler.class),
         mock(AnalyticRepository.class));
      dataHandler = mock(VSChartDataHandler.class);
      // the sheet is not executed here, so put the changed info on the chart as the handler does
      doAnswer(inv -> {
         ChartVSAssemblyInfo ninfo = inv.getArgument(2);
         ((ChartVSAssembly) viewsheet.getAssembly(ninfo.getAbsoluteName2()))
            .setVSAssemblyInfo(ninfo);
         return null;
      }).when(dataHandler).changeChartData(any(), any(), any(), any(), any(), any());

      assemblyInfoHandler = mock(VSAssemblyInfoHandler.class);
      service = new VSChartDndService(viewsheetService, chartHandler, dataHandler,
                                      assemblyInfoHandler,
                                      mock(VSBindingService.class),
                                      mock(CoreLifecycleService.class));
      sharedKey = new SharedFrameParameters();
      sharedKey.addParameter("Sector");
      sharedFrame = new CategoricalColorFrame();
      viewsheet.getSharedFrames().put(sharedKey, sharedFrame);
   }

   @AfterEach
   void reset() {
      // the drop hands this sheet's map to the thread's color context
      CategoricalColorFrameContext.getContext().setSharedFrames(new WeakHashMap<>());
   }

   @Test
   void aRefusedColorDropOnAMarkedCandleKeepsTheSharedColors() throws Exception {
      ChartVSAssembly chart = chart(candle(), true);

      drop(column("Ticker", XSchema.STRING), aesthetic("6"));

      assertSame(sharedFrame, viewsheet.getSharedFrames().get(sharedKey),
                 "the shared colors were cleared");
      assertNull(chart.getVSChartInfo().getColorField());
   }

   @Test
   void aRefusedColorDropKeepsTheCandlesOwnColors() throws Exception {
      VSChartInfo info = candle();
      CategoricalColorFrame frame = new CategoricalColorFrame();
      frame.setColor("Tech", Color.RED);
      info.setColorField(aestheticRef(dim("Sector"), frame));
      ChartVSAssembly chart = chart(info, true);

      drop(column("Ticker", XSchema.STRING), aesthetic("6"));

      AestheticRef color = chart.getVSChartInfo().getColorField();
      assertEquals("Sector", color.getDataRef().getName());
      CategoricalColorFrame kept = (CategoricalColorFrame) color.getVisualFrame();
      assertEquals(Color.RED, kept.getColor("Tech"), "the candle's own colors were cleared");
   }

   @Test
   void aRefusedDropOnAMarkedCandlesPlotAppliesNothing() throws Exception {
      ChartVSAssembly chart = chart(candle(), true);

      drop(column("Ticker", XSchema.STRING), view("1"));

      verify(dataHandler, never()).changeChartData(any(), any(), any(), any(), any(), any());
      assertNull(chart.getVSChartInfo().getColorField());
   }

   // the composer asks before it changes the source, then sends the drop
   @Test
   void aRefusedDropFromAnotherTableKeepsTheSource() throws Exception {
      ChartVSAssembly chart = chart(candle(), true);
      when(assemblyInfoHandler.sourceChanged(eq(OTHER), any())).thenReturn(true);
      doAnswer(inv -> {
         ChartVSAssembly target = inv.getArgument(0);
         target.getChartInfo().setSourceInfo(new SourceInfo(SourceInfo.ASSET, null, OTHER));
         return null;
      }).when(assemblyInfoHandler).changeSource(any(), eq(OTHER), anyInt(), any());

      drop(column(OTHER, "Ticker", XSchema.STRING), view("1"), OTHER);

      assertEquals(TABLE, chart.getChartInfo().getSourceInfo().getSource());
      verify(dataHandler, never()).changeChartData(any(), any(), any(), any(), any(), any());
   }

   @Test
   void aMeasureOnAMarkedCandlesColorStillResetsTheSharedColors() throws Exception {
      ChartVSAssembly chart = chart(candle(), true);

      drop(column("Volume", XSchema.DOUBLE), aesthetic("6"));

      assertTrue(viewsheet.getSharedFrames().isEmpty());
      assertEquals("Volume", chart.getVSChartInfo().getColorField().getDataRef().getName());
   }

   @Test
   void aDimensionOnAClassicCandlesColorStillResetsTheSharedColors() throws Exception {
      ChartVSAssembly chart = chart(candle(), false);

      drop(column("Ticker", XSchema.STRING), aesthetic("6"));

      assertTrue(viewsheet.getSharedFrames().isEmpty());
      assertEquals("Ticker", chart.getVSChartInfo().getColorField().getDataRef().getName());
   }

   @Test
   void aDimensionOnAMarkedBarsColorStillResetsTheSharedColors() throws Exception {
      VSChartInfo info = new DefaultVSChartInfo();
      info.setChartType(GraphTypes.CHART_BAR);
      info.addXField(dim("Day"));
      info.addYField(sum("Close"));
      ChartVSAssembly chart = chart(info, true);

      drop(column("Ticker", XSchema.STRING), aesthetic("6"));

      assertTrue(viewsheet.getSharedFrames().isEmpty());
      assertEquals("Ticker", chart.getVSChartInfo().getColorField().getDataRef().getName());
   }

   private void drop(AssetEntry entry, BindingDropTarget target) throws Exception {
      drop(entry, target, TABLE);
   }

   private void drop(AssetEntry entry, BindingDropTarget target, String table) throws Exception {
      target.setAssembly(CHART);
      ImmutableVSDndEvent event = ImmutableVSDndEvent.builder()
         .name(CHART)
         .confirmed(false)
         .checkTrap(false)
         .sourceChanged(false)
         .dropTarget(target)
         .entries(new AssetEntry[] { entry })
         .table(table)
         .build();
      service.addColumns(RUNTIME_ID, event, mock(Principal.class), "/link",
                         mock(CommandDispatcher.class));
   }

   private ChartVSAssembly chart(VSChartInfo info, boolean marked) {
      ChartVSAssembly chart = new ChartVSAssembly(viewsheet, CHART);
      chart.setVSChartInfo(info);
      chart.setChartDescriptor(new ChartDescriptor());
      chart.getChartInfo().setSourceInfo(new SourceInfo(SourceInfo.ASSET, null, TABLE));
      // set either way: a new assembly inherits the sheet's mark, stamped from the org gate
      chart.getVSAssemblyInfo().setVizMark(marked ? VizMark.MODERN_LIGHT : null);
      viewsheet.addAssembly(chart);
      return chart;
   }

   // a column of the table as the binding tree sends it
   private static AssetEntry column(String name, String dtype) {
      return column(TABLE, name, dtype);
   }

   private static AssetEntry column(String table, String name, String dtype) {
      AssetEntry entry = new AssetEntry(AssetRepository.COMPONENT_SCOPE, AssetEntry.Type.COLUMN,
                                        table + "/" + name, null);
      entry.setProperty("assembly", table);
      entry.setProperty("dtype", dtype);
      return entry;
   }

   private static ChartAestheticDropTarget aesthetic(String type) {
      ChartAestheticDropTarget target = new ChartAestheticDropTarget();
      target.setDropType(type);
      return target;
   }

   private static ChartViewDropTarget view(String type) {
      ChartViewDropTarget target = new ChartViewDropTarget();
      target.setDropType(type);
      return target;
   }

   private static VSChartInfo candle() {
      VSChartInfo info = new CandleVSChartInfo();
      info.setChartType(GraphTypes.CHART_CANDLE);
      info.addXField(dim("Day"));
      return info;
   }

   private static AestheticRef aestheticRef(VSChartDimensionRef ref, VisualFrame frame) {
      AestheticRef aes = new VSAestheticRef();
      aes.setDataRef(ref);
      aes.setVisualFrame(frame);
      return aes;
   }

   private static VSChartDimensionRef dim(String name) {
      VSChartDimensionRef ref = new VSChartDimensionRef(new AttributeRef(null, name));
      ref.setDataType(XSchema.STRING);
      ref.setGroupColumnValue(name);
      return ref;
   }

   private static VSChartAggregateRef sum(String name) {
      VSChartAggregateRef ref = new VSChartAggregateRef();
      ref.setDataRef(new AttributeRef(null, name));
      ref.setColumnValue(name);
      ref.setFormula(AggregateFormula.SUM);
      return ref;
   }

   private static final String RUNTIME_ID = "rid";
   private static final String CHART = "Chart1";
   private static final String TABLE = "Orders";
   private static final String OTHER = "Returns";
   private Viewsheet viewsheet;
   private RuntimeViewsheet rvs;
   private VSChartDataHandler dataHandler;
   private VSAssemblyInfoHandler assemblyInfoHandler;
   private VSChartDndService service;
   private SharedFrameParameters sharedKey;
   private CategoricalColorFrame sharedFrame;
}
