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
package inetsoft.report.composition.graph;

import inetsoft.graph.EGraph;
import inetsoft.graph.aesthetic.GShape;
import inetsoft.graph.element.*;
import inetsoft.report.StyleConstants;
import inetsoft.test.*;
import inetsoft.test.dc.DcInMemoryViewsheetFixture;
import inetsoft.test.dc.DcShape;
import inetsoft.uql.XConstants;
import inetsoft.uql.asset.ColumnRef;
import inetsoft.uql.asset.SourceInfo;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.ChartVSAssembly;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.graph.aesthetic.StaticShapeFrameWrapper;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.DateComparisonInfo;
import inetsoft.util.graphics.SVGSupport;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

/**
 * Date comparison draws the change as points over the value bars, with a white outline. The
 * chart must paint when the author cleared the shape of those points.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class,
                                  LibManagerTestConfiguration.class, PluginsTestConfiguration.class,
                                  DcInMemoryViewsheetFixture.Config.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class DateComparisonClearedPointShapeTest {
   private final DcInMemoryViewsheetFixture fixture = new DcInMemoryViewsheetFixture();
   private SVGSupport savedSvgSupport;

   // Batik is not on the core test classpath: use a stub that never sees an SVG graphics
   @BeforeEach
   void setUp() {
      fixture.setUp();
      savedSvgSupport = SVGSupport._CACHE[0];
      SVGSupport._CACHE[0] = mock(SVGSupport.class);
   }

   @AfterEach
   void tearDown() {
      SVGSupport._CACHE[0] = savedSvgSupport;
      fixture.tearDown();
   }

   @Test
   void changePointsWithAClearedShapePaint() throws Exception {
      VGraphPair pair = plot();
      EGraph graph = pair.getEGraph();
      boolean bars = false;
      boolean clearedWithOutline = false;

      for(int i = 0; i < graph.getElementCount(); i++) {
         GraphElement elem = graph.getElement(i);
         bars = bars || elem instanceof IntervalElement;

         if(elem instanceof PointElement point && point.getOutlineColor() != null) {
            clearedWithOutline = clearedWithOutline ||
               point.getShapeFrame().getShape(point.getVar(0)) == GShape.NIL;
         }
      }

      assertTrue(bars, "premise: the values are bars");
      assertTrue(clearedWithOutline, "premise: outlined points with a cleared shape");

      BufferedImage img = (BufferedImage) pair.getImage(false, 72);
      assertTrue(img.getWidth() > 0 && img.getHeight() > 0);
   }

   /** A multi-style point chart with a cleared shape, comparing value and change by year. */
   private VGraphPair plot() throws Exception {
      List<Object[]> rows = new ArrayList<>();

      for(LocalDate day = LocalDate.of(2023, 1, 1); day.getYear() < 2026; day = day.plusDays(7)) {
         rows.add(new Object[] { java.sql.Date.valueOf(day),
                                 DcInMemoryViewsheetFixture.dayValue(day) });
      }

      DcInMemoryViewsheetFixture.Sheet sheet = fixture.open("Date", "Paid", rows);
      ChartVSAssembly chart =
         new ChartVSAssembly(sheet.vs(), DcInMemoryViewsheetFixture.CHART);
      chart.setSourceInfo((SourceInfo) sheet.source().clone());

      ColumnRef date = new ColumnRef(new AttributeRef(null, "Date"));
      date.setDataType(XSchema.DATE);
      VSChartDimensionRef dim = new VSChartDimensionRef(date);
      dim.setGroupColumnValue("Date");
      dim.setDateLevelValue(XConstants.YEAR_DATE_GROUP + "");
      dim.setTimeSeries(true);

      StaticShapeFrameWrapper cleared = new StaticShapeFrameWrapper();
      cleared.setShape(StyleConstants.NIL + "");
      VSChartAggregateRef paid = new VSChartAggregateRef();
      paid.setColumnValue("Paid");
      paid.setFormulaValue("Sum");
      paid.setChartType(GraphTypes.CHART_POINT);
      paid.setRTChartType(GraphTypes.CHART_POINT);
      paid.setShapeFrameWrapper(cleared);

      VSChartInfo info = chart.getVSChartInfo();
      info.addXField(dim);
      info.addYField(paid);
      info.setMultiStyles(true);
      info.setChartType(GraphTypes.CHART_POINT);
      info.setRTChartType(GraphTypes.CHART_POINT);

      ChartVSAssemblyInfo assembly = (ChartVSAssemblyInfo) chart.getVSAssemblyInfo();
      assembly.setPixelSize(new Dimension(600, 400));
      assembly.setDateComparisonEnabled(true);
      assembly.setDateComparisonInfo(DcShape.byId("Y-all-gM").toInfo(
         "2025-12-31", false, true, DateComparisonInfo.CHANGE_VALUE, 2, true));
      sheet.vs().addAssembly(chart);

      return sheet.box().getVGraphPair(DcInMemoryViewsheetFixture.CHART);
   }
}
