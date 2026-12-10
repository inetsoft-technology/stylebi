/*
 * This file is part of StyleBI.
 * Copyright (C) 2024  InetSoft Technology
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
package inetsoft.web.viewsheet.model.chart;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import inetsoft.report.StyleConstants;
import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.CompositeValue;
import inetsoft.uql.viewsheet.BorderColors;
import inetsoft.uql.viewsheet.ChartVSAssembly;
import inetsoft.uql.viewsheet.VSCompositeFormat;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VizMark;
import inetsoft.uql.viewsheet.internal.richtitle.RichTitle;
import inetsoft.uql.viewsheet.internal.richtitle.RichTitleFixtures;
import inetsoft.uql.viewsheet.internal.richtitle.TextRun;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Color;
import java.awt.Dimension;
import java.awt.Insets;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Feature #83691: the chart model carries the resolved rich title for the browser.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class VSChartModelRichTitleTest {
   @Test
   void noRichTitleMeansNoKey() throws Exception {
      ChartVSAssembly assembly = assembly(VizMark.MODERN_LIGHT, true, false);
      JsonNode json = new ObjectMapper().valueToTree(model(assembly));

      assertFalse(json.has("richTitle"));
   }

   @Test
   void aMarkedChartSendsItsResolvedTitle() throws Exception {
      ChartVSAssembly assembly = assembly(VizMark.MODERN_LIGHT, true, true);
      JsonNode json = new ObjectMapper().valueToTree(model(assembly));
      JsonNode run = json.get("richTitle").get("cells").get(0).get("lines").get(0)
         .get("runs").get(0);

      assertEquals("Revenue", run.get("text").asText());
      assertFalse(run.get("cssFont").asText().isEmpty());
      assertTrue(run.get("color").asText().matches("#[0-9a-f]{6}"));
      assertFalse(run.has("awtFont"));
      assertFalse(run.has("awtColor"));
   }

   @Test
   void anUnmarkedChartSendsOnlyItsOneLineText() throws Exception {
      ChartVSAssembly assembly = assembly(null, true, true);
      VSChartModel model = model(assembly);
      JsonNode json = new ObjectMapper().valueToTree(model);

      assertFalse(json.has("richTitle"));
      assertNull(model.getRichTitle());
      assertEquals(((ChartVSAssemblyInfo) assembly.getVSAssemblyInfo()).getTitle(),
                   model.getTitle());
      assertFalse(model.getTitle().isEmpty());
   }

   @Test
   void aHiddenTitleSendsNoRichTitle() throws Exception {
      ChartVSAssembly assembly = assembly(VizMark.MODERN_LIGHT, false, true);
      VSChartModel model = model(assembly);

      assertNull(model.getRichTitle());
      assertFalse(new ObjectMapper().valueToTree(model).has("richTitle"));
   }

   @Test
   void theTitleFormatHeightIsTheLaneHeight() throws Exception {
      ChartVSAssembly assembly = assembly(VizMark.MODERN_LIGHT, true, true);
      ChartVSAssemblyInfo info = (ChartVSAssemblyInfo) assembly.getVSAssemblyInfo();
      VSChartModel model = model(assembly);

      assertEquals(info.resolveRichTitle().getLaneHeight(),
                   model.getTitleFormat().getHeight(), 0);
      assertEquals(info.resolveRichTitle().getLaneHeight(),
                   model.getRichTitle().getLaneHeight());
   }

   @Test
   void theTitleIsLaidOutAtTheLayoutSizesLane() throws Exception {
      ChartVSAssembly assembly = assembly(VizMark.MODERN_LIGHT, true, true);
      ChartVSAssemblyInfo info = sized(assembly);
      info.setLayoutSize(new Dimension(320, 240));
      // 3 px left, 2 px right
      VSCompositeFormat fmt = new VSCompositeFormat();
      info.getFormatInfo().setFormat(VSAssemblyInfo.TITLEPATH, fmt);
      fmt.getUserDefinedFormat().setBorders(new Insets(
         StyleConstants.NO_BORDER, StyleConstants.THICK_LINE, StyleConstants.NO_BORDER,
         StyleConstants.MEDIUM_LINE));
      fmt.getUserDefinedFormat().setBorderColors(
         new BorderColors(Color.BLACK, Color.BLACK, Color.BLACK, Color.BLACK));

      VSChartModel model = model(assembly);

      assertEquals(320, model.getObjectFormat().getWidth(), 0, "precondition: the drawn size");
      assertEquals("3px solid #000000", model.getTitleFormat().getBorder().getLeft(),
                   "precondition: the browser draws the left border 3 px wide");
      assertEquals("2px solid #000000", model.getTitleFormat().getBorder().getRight(),
                   "precondition: the browser draws the right border 2 px wide");
      // the object less the chart padding, the title padding and the title border
      assertEquals(320 - 20 - 16 - 5, model.getRichTitle().getWidth());
   }

   @Test
   void theTitleIsLaidOutAtTheMaxSizesLane() throws Exception {
      ChartVSAssembly assembly = assembly(VizMark.MODERN_LIGHT, true, true);
      ChartVSAssemblyInfo info = sized(assembly);
      info.setMaxSize(new Dimension(1049, 262));

      VSChartModel model = createModel(assembly);

      assertEquals(1049, model.getObjectFormat().getWidth(), 0, "precondition: the drawn size");
      assertEquals(1049 - 20 - 16, model.getRichTitle().getWidth());
   }

   @Test
   void aChartAtItsPixelSizeKeepsThePixelLane() throws Exception {
      ChartVSAssembly assembly = assembly(VizMark.MODERN_LIGHT, true, true);
      ChartVSAssemblyInfo info = sized(assembly);

      VSChartModel model = createModel(assembly);

      assertEquals(info.resolveRichTitle().getWidth(), model.getRichTitle().getWidth());
      assertEquals(600 - 20 - 16, model.getRichTitle().getWidth());
   }

   private static ChartVSAssemblyInfo sized(ChartVSAssembly assembly) {
      ChartVSAssemblyInfo info = (ChartVSAssemblyInfo) assembly.getVSAssemblyInfo();
      info.setPixelSize(new Dimension(600, 300));
      info.setPadding(new Insets(0, 10, 0, 10));
      info.setTitlePadding(new Insets(4, 8, 4, 8), CompositeValue.Type.CSS);
      return info;
   }

   private static VSChartModel createModel(ChartVSAssembly assembly) {
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      ViewsheetSandbox box = mock(ViewsheetSandbox.class);
      when(rvs.getViewsheetSandbox()).thenReturn(Optional.of(box));
      when(box.getViewsheet()).thenReturn(assembly.getViewsheet());
      return new VSChartModel.VSChartModelFactory().createModel(assembly, rvs);
   }

   private static VSChartModel model(ChartVSAssembly assembly) {
      return new VSChartModel(assembly, mock(RuntimeViewsheet.class));
   }

   private static ChartVSAssembly assembly(VizMark mark, boolean titleVisible, boolean rich)
      throws Exception
   {
      Viewsheet vs = new Viewsheet();
      ChartVSAssembly assembly = new ChartVSAssembly(vs, "Chart1");
      vs.addAssembly(assembly);
      ChartVSAssemblyInfo info = (ChartVSAssemblyInfo) assembly.getVSAssemblyInfo();
      info.setVizMark(mark);
      info.setTitleVisible(titleVisible);

      if(rich) {
         RichTitle title = RichTitleFixtures.pattern("A");

         for(var run : title.getRuns()) {
            if("r3".equals(run.getId())) {
               ((TextRun) run).getValue().setRValue("$4.82M");
            }
         }

         info.setRichTitle(title);
      }

      return assembly;
   }
}
