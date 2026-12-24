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
package inetsoft.web.vswizard.handler;

import inetsoft.report.Hyperlink;
import inetsoft.report.filter.HighlightGroup;
import inetsoft.report.filter.TextHighlight;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.LibManagerTestConfiguration;
import inetsoft.test.SreeHome;
import inetsoft.uql.Condition;
import inetsoft.uql.ConditionItem;
import inetsoft.uql.ConditionList;
import inetsoft.uql.asset.AggregateFormula;
import inetsoft.uql.asset.SourceInfo;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.ChartVSAssembly;
import inetsoft.uql.viewsheet.VSCompositeFormat;
import inetsoft.uql.viewsheet.VSCube;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.graph.aesthetic.CategoricalColorFrameWrapper;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VizMark;
import inetsoft.web.graph.handler.ChartRegionHandler;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Color;
import java.awt.Font;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

/**
 * Guards the null-tempInfo config-sync path (the external service's rebuild calls syncConfigs(null, ..) -> the real
 * SyncChartHandler.syncChart with tempInfo == null). SyncInfoHandlerSyncConfigsTest mocks SyncChartHandler,
 * so it never exercises this real path; without the null-guard in syncChartProperties a scripted source chart
 * NPEs on tempInfo.getOriginalModel() and syncChart's catch silently swallows it, aborting the ENTIRE
 * per-chart sync (script/condition/format/hyperlink/highlight). This test drives the real handler.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, LibManagerTestConfiguration.class }, initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class SyncChartHandlerNullTempInfoTest {
   private ChartVSAssembly newChart(Viewsheet vs, String name) {
      ChartVSAssembly chart = new ChartVSAssembly(vs, name);
      chart.setVSChartInfo(new VSChartInfo());
      chart.setXCube(new VSCube());
      chart.setChartDescriptor(new ChartDescriptor());
      return chart;
   }

   @Test
   void syncChartWithNullTempInfoCopiesScriptFromScriptedSource() {
      SyncChartHandler handler = new SyncChartHandler(mock(ChartRegionHandler.class));
      Viewsheet vs = new Viewsheet();
      ChartVSAssembly from = newChart(vs, "Source");
      ChartVSAssembly target = newChart(vs, "Target");

      // A non-empty script drives the previously-unguarded tempInfo.getOriginalModel() deref.
      from.getChartInfo().setScript("data['x'] = 1;");

      // tempInfo == null mirrors the rebuild config-sync path — must NOT NPE.
      handler.syncChart(null, from, target, true, true);

      // Script is set at the very line that used to NPE. If the deref had thrown, syncChart's catch would
      // have swallowed it and left the target script null (and everything after it un-synced).
      assertEquals("data['x'] = 1;", target.getChartInfo().getScript());
   }

   @ParameterizedTest
   @ValueSource(booleans = { false, true })
   void syncConfigsWithNullTempInfoCarriesTheSourceChartsSettings(boolean marked) {
      SyncInfoHandler handler = new SyncInfoHandler(
         new SyncChartHandler(new ChartRegionHandler()), mock(SyncTableHandler.class),
         mock(SyncCrosstabHandler.class));
      Viewsheet vs = new Viewsheet();
      ChartVSAssembly from = boundChart(vs, "Source", "Table1", marked);
      ChartVSAssembly target = boundChart(vs, "Target", "Table2", marked);

      LegendsDescriptor legends = from.getChartDescriptor().getLegendsDescriptor();
      legends.setAuthorLayout(LegendsDescriptor.BOTTOM);
      legends.getColorLegendDescriptor().setTitleValue("Regions");
      legends.getColorLegendDescriptor().setReversed(true);

      CompositeTextFormat title = from.getChartDescriptor().getTitlesDescriptor()
         .getXTitleDescriptor().getTextFormat();
      title.setRotation(90);
      title.getUserDefinedFormat().setColor(Color.RED);

      VSChartDimensionRef dim = dimension(from);
      dim.getAxisDescriptor().getAxisLabelTextFormat().getUserDefinedFormat()
         .setColor(Color.BLUE);
      dim.setHyperlink(new Hyperlink("http://example.com", Hyperlink.WEB_LINK));
      HighlightGroup highlights = new HighlightGroup();
      TextHighlight highlight = new TextHighlight();
      highlight.setName("highlight1");
      highlights.addHighlight("highlight1", highlight);
      dim.setHighlightGroup(highlights);

      ConditionList condition = new ConditionList();
      condition.append(new ConditionItem(new AttributeRef(null, "state"), new Condition(), 0));
      from.setPreConditionList(condition);

      VSCompositeFormat objectFormat = new VSCompositeFormat();
      Font font = new Font("Dialog", Font.BOLD, 17);
      objectFormat.getUserDefinedFormat().setFontValue(font);
      from.getFormatInfo().setFormat(VSAssemblyInfo.OBJECTPATH, objectFormat);

      handler.syncConfigs(null, from, target);

      LegendsDescriptor copied = target.getChartDescriptor().getLegendsDescriptor();
      assertEquals(LegendsDescriptor.BOTTOM, copied.getLayout());
      assertEquals("Regions", copied.getColorLegendDescriptor().getTitleValue());
      assertTrue(copied.getColorLegendDescriptor().isReversed());

      CompositeTextFormat copiedTitle = target.getChartDescriptor().getTitlesDescriptor()
         .getXTitleDescriptor().getTextFormat();
      assertEquals(90, copiedTitle.getRotation().intValue());
      assertEquals(Color.RED, copiedTitle.getColor());

      VSChartDimensionRef copiedDim = dimension(target);
      assertEquals(Color.BLUE,
                   copiedDim.getAxisDescriptor().getAxisLabelTextFormat().getColor());
      assertNotNull(copiedDim.getHyperlink(), "hyperlink");
      assertEquals("http://example.com", copiedDim.getHyperlink().getLink());
      assertNotNull(copiedDim.getHighlightGroup(), "highlight");
      assertNotNull(copiedDim.getHighlightGroup().getHighlight("highlight1"));
      assertNotNull(target.getPreConditionList(), "condition");
      assertEquals(1, target.getPreConditionList().getSize());
      assertEquals(font, target.getFormatInfo().getFormat(VSAssemblyInfo.OBJECTPATH).getFont());
   }

   private static ChartVSAssembly boundChart(Viewsheet vs, String name, String table,
                                             boolean marked)
   {
      ChartVSAssembly chart = new ChartVSAssembly(vs, name);
      vs.addAssembly(chart);
      chart.getVSAssemblyInfo().initDefaultFormat();
      chart.setSourceInfo(new SourceInfo(SourceInfo.ASSET, null, table));
      ChartVSAssemblyInfo info = chart.getChartInfo();
      info.setVizMark(marked ? VizMark.MODERN_LIGHT : null);
      VSChartInfo cinfo = info.getVSChartInfo();
      VSChartDimensionRef dim = new VSChartDimensionRef(new AttributeRef(null, "state"));
      dim.setDataType(XSchema.STRING);
      dim.setGroupColumnValue("state");
      VSChartAggregateRef agg = new VSChartAggregateRef();
      agg.setDataRef(new AttributeRef(null, "v"));
      agg.setColumnValue("v");
      agg.setFormula(AggregateFormula.SUM);
      cinfo.addXField(dim);
      cinfo.addYField(agg);
      VSAestheticRef color = new VSAestheticRef();
      color.setDataRef(new VSChartDimensionRef(new AttributeRef(null, "region")));
      color.setVisualFrameWrapper(new CategoricalColorFrameWrapper());
      cinfo.setColorField(color);
      cinfo.setChartType(GraphTypes.CHART_BAR);
      return chart;
   }

   private static VSChartDimensionRef dimension(ChartVSAssembly chart) {
      return (VSChartDimensionRef) chart.getVSChartInfo().getXField(0);
   }
}
