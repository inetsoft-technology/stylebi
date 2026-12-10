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

import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.asset.internal.AssetUtil;
import inetsoft.uql.viewsheet.ChartVSAssembly;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Dimension;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Bug #83687 (criterion 25): the chart model carries the authored size, which is the device
 * layout size when set and otherwise the assembly's pixel size, and enlarging the chart (max
 * size), scaling it to fit or changing its size by script does not change what the factory reads.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class VSChartModelOriginalSizeTest {
   @Test
   void theLayoutSizeIsTheAuthoredSizeWhenSet() {
      Viewsheet vs = new Viewsheet();
      ChartVSAssembly assembly = assembly(vs, new Dimension(444, 111));
      ChartVSAssemblyInfo info = (ChartVSAssemblyInfo) assembly.getInfo();
      info.setLayoutSize(new Dimension(320, 240));

      assertEquals(new Dimension(320, 240), VSChartModel.getOriginalSize(info, vs));
   }

   @Test
   void thePixelSizeIsTheAuthoredSizeWithoutALayoutSize() {
      Viewsheet vs = new Viewsheet();
      ChartVSAssembly assembly = assembly(vs, new Dimension(444, 111));
      ChartVSAssemblyInfo info = (ChartVSAssemblyInfo) assembly.getInfo();

      assertEquals(new Dimension(444, 111), VSChartModel.getOriginalSize(info, vs));
   }

   @Test
   void anUnsizedChartGetsTheDefaultSize() {
      Viewsheet vs = new Viewsheet();
      ChartVSAssembly assembly = new ChartVSAssembly(vs, "Chart1");
      vs.addAssembly(assembly);
      ChartVSAssemblyInfo info = (ChartVSAssemblyInfo) assembly.getInfo();
      info.setPixelSize(null);

      assertEquals(new Dimension(AssetUtil.defw, AssetUtil.defh),
                   VSChartModel.getOriginalSize(info, vs));
   }

   @Test
   void theEnlargedSizeDoesNotChangeTheAuthoredSize() {
      Viewsheet vs = new Viewsheet();
      ChartVSAssembly assembly = assembly(vs, new Dimension(444, 111));
      ChartVSAssemblyInfo info = (ChartVSAssemblyInfo) assembly.getInfo();
      info.setMaxSize(new Dimension(1049, 262));

      assertEquals(new Dimension(444, 111), VSChartModel.getOriginalSize(info, vs));
   }

   @Test
   void scaleToFitDoesNotChangeTheAuthoredSize() {
      Viewsheet vs = new Viewsheet();
      ChartVSAssembly assembly = assembly(vs, new Dimension(444, 111));
      ChartVSAssemblyInfo info = (ChartVSAssemblyInfo) assembly.getInfo();
      info.setLayoutSize(new Dimension(444, 111));
      info.setScaledSize(new Dimension(401, 100));

      assertEquals(new Dimension(444, 111), VSChartModel.getOriginalSize(info, vs));
   }

   @Test
   void aScriptSizeIsTheAuthoredSize() {
      Viewsheet vs = new Viewsheet();
      ChartVSAssembly assembly = assembly(vs, new Dimension(444, 111));
      ChartVSAssemblyInfo info = (ChartVSAssemblyInfo) assembly.getInfo();
      // VSAScriptable.setSize stores the script size as the pixel size
      info.setPixelSize(new Dimension(500, 300));

      assertEquals(new Dimension(500, 300), VSChartModel.getOriginalSize(info, vs));
   }

   @Test
   void theModelKeepsWhatItIsGiven() {
      Viewsheet vs = new Viewsheet();
      VSChartModel model = new VSChartModel(assembly(vs, new Dimension(444, 111)),
                                            mock(RuntimeViewsheet.class));

      assertEquals(0, model.getOriginalWidth());
      assertEquals(0, model.getOriginalHeight());
      model.setOriginalWidth(444);
      model.setOriginalHeight(111);
      assertEquals(444, model.getOriginalWidth());
      assertEquals(111, model.getOriginalHeight());
   }

   // the wiring of createModel itself, with a mocked runtime viewsheet: the authored size is read
   // before the enlarged size replaces the object size
   @Test
   void createModelKeepsTheAuthoredSizeWhileTheObjectFormatTakesTheMaxSize() {
      Viewsheet vs = new Viewsheet();
      ChartVSAssembly assembly = assembly(vs, new Dimension(444, 111));
      ChartVSAssemblyInfo info = (ChartVSAssemblyInfo) assembly.getInfo();
      info.setMaxSize(new Dimension(1049, 262));

      VSChartModel model = createModel(assembly, vs);

      assertEquals(444, model.getOriginalWidth());
      assertEquals(111, model.getOriginalHeight());
      assertEquals(1049, model.getObjectFormat().getWidth());
      assertEquals(262, model.getObjectFormat().getHeight());
   }

   @Test
   void createModelPrefersTheLayoutSizeAndSurvivesNoMaxSize() {
      Viewsheet vs = new Viewsheet();
      ChartVSAssembly assembly = assembly(vs, new Dimension(444, 111));
      ChartVSAssemblyInfo info = (ChartVSAssemblyInfo) assembly.getInfo();
      info.setLayoutSize(new Dimension(320, 240));
      info.setMaxSize(new Dimension(1018, 764));

      VSChartModel enlarged = createModel(assembly, vs);
      assertEquals(320, enlarged.getOriginalWidth());
      assertEquals(240, enlarged.getOriginalHeight());
      assertEquals(1018, enlarged.getObjectFormat().getWidth());

      info.setMaxSize(null);
      VSChartModel normal = createModel(assembly, vs);
      assertEquals(320, normal.getOriginalWidth());
      assertEquals(240, normal.getOriginalHeight());
   }

   private static VSChartModel createModel(ChartVSAssembly assembly, Viewsheet vs) {
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      ViewsheetSandbox box = mock(ViewsheetSandbox.class);
      when(rvs.getViewsheetSandbox()).thenReturn(Optional.of(box));
      when(box.getViewsheet()).thenReturn(vs);
      return new VSChartModel.VSChartModelFactory().createModel(assembly, rvs);
   }

   private static ChartVSAssembly assembly(Viewsheet vs, Dimension pixelSize) {
      ChartVSAssembly assembly = new ChartVSAssembly(vs, "Chart1");
      vs.addAssembly(assembly);
      ((ChartVSAssemblyInfo) assembly.getInfo()).setPixelSize(pixelSize);
      return assembly;
   }
}
