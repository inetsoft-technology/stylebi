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
package inetsoft.web.vswizard.service;

import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.sree.SreeEnv;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.test.SwapperTestConfiguration;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.web.vswizard.handler.VSWizardBindingHandler;
import inetsoft.web.vswizard.model.VSWizardOriginalModel;
import inetsoft.web.vswizard.model.recommender.VSTemporaryInfo;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Dimension;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Bug #79582: the wizard preview box (fixTempAssemblySize) and the untouched object sizes.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class WizardSliderPreviewSizeTest {
   @AfterEach
   void reset() {
      SreeEnv.setProperty("viewsheet.density", null);
   }

   @Test
   void previewSliderKeepsDensityHeightWhenMarked() {
      assertEquals(new Dimension(350, 82), preview(true, "comfortable"));
      assertEquals(new Dimension(350, 74), preview(true, "compact"));
      assertEquals(new Dimension(350, 66), preview(true, "dense"));
   }

   @Test
   void previewSliderKeepsLegacyHeightWhenUnmarked() {
      assertEquals(new Dimension(350, 50), preview(false, "comfortable"));
   }

   @Test
   void otherWizardObjectSizesAreUnchanged() {
      WizardViewsheetService svc = new WizardViewsheetService(null, null);
      Viewsheet vs = new Viewsheet();
      assertEquals(new Dimension(100, 120),
                   svc.getDefaultAssemblyPixelSize(new SelectionListVSAssembly(vs, "l")));
      assertEquals(new Dimension(100, 120),
                   svc.getDefaultAssemblyPixelSize(new SelectionTreeVSAssembly(vs, "t")));
      assertEquals(new Dimension(300, 200),
                   svc.getDefaultAssemblyPixelSize(new CalendarVSAssembly(vs, "c")));
      assertEquals(new Dimension(100, 40),
                   svc.getDefaultAssemblyPixelSize(new TextVSAssembly(vs, "x")));
   }

   @Test
   void newChartPreviewKeepsDefaultProportionsAndIsEnlargedAtMostTwice() {
      // the default chart is 400x240; the pane has room for far more than twice that
      assertEquals(new Dimension(800, 480), chartPreview(true, new Dimension(1000, 1100), null));
      // a pane with less room limits the enlargement by its width, keeping 5:3
      assertEquals(new Dimension(600, 360), chartPreview(true, new Dimension(600, 900), null));
   }

   @Test
   void chartPreviewShrinksToFitASmallPane() {
      assertEquals(new Dimension(300, 180), chartPreview(true, new Dimension(300, 600), null));
   }

   @Test
   void classicChartPreviewFillsThePaneLikeMain() {
      assertEquals(new Dimension(1000, 1100), chartPreview(false, new Dimension(1000, 1100), null));
      assertEquals(new Dimension(1000, 500),
                   chartPreview(false, new Dimension(1000, 500), new Dimension(600, 300)));
   }

   @Test
   void classicChartPreviewFillsASmallPaneToo() {
      assertEquals(new Dimension(300, 600), chartPreview(false, new Dimension(300, 600), null));
   }

   @Test
   void editedChartPreviewUsesTheSizeOfTheObjectBeingEdited() {
      // 600x300 (2:1) at twice its size would be 1200x600, which the 1000x500 pane limits
      assertEquals(new Dimension(1000, 500),
                   chartPreview(true, new Dimension(1000, 1100), new Dimension(600, 300)));
      assertEquals(new Dimension(600, 300),
                   chartPreview(true, new Dimension(600, 1100), new Dimension(300, 150)));
   }

   @Test
   void tablePreviewStillFillsThePane() {
      TableVSAssembly assembly = new TableVSAssembly(new Viewsheet(), "Table1");
      VSTemporaryInfo ti = temporaryInfo(new Dimension(800, 600), null);
      fixSize(assembly.getVSAssemblyInfo(), ti, null);

      assertEquals(new Dimension(800, 600), assembly.getVSAssemblyInfo().getPixelSize());
   }

   /**
    * @param marked   whether the temp chart carries a modern mark (classic is unmarked)
    * @param original the size of the chart being edited, or null for a new chart
    */
   private Dimension chartPreview(boolean marked, Dimension pane, Dimension original) {
      Viewsheet vs = new Viewsheet();
      RuntimeViewsheet rvs = null;

      if(original != null) {
         ChartVSAssembly source = new ChartVSAssembly(vs, "Chart1");
         source.setPixelSize(original);
         vs.addAssembly(source);
         rvs = mock(RuntimeViewsheet.class);
         when(rvs.getViewsheet()).thenReturn(vs);
      }

      ChartVSAssembly assembly = new ChartVSAssembly(vs, "TempChart");
      assembly.getVSAssemblyInfo().setVizMark(marked ? VizMark.MODERN_LIGHT : null);
      fixSize(assembly.getVSAssemblyInfo(), temporaryInfo(pane, original == null ? null : "Chart1"),
              rvs);
      return assembly.getVSAssemblyInfo().getPixelSize();
   }

   private VSTemporaryInfo temporaryInfo(Dimension pane, String originalName) {
      VSTemporaryInfo ti = mock(VSTemporaryInfo.class);
      when(ti.getPreviewPaneSize()).thenReturn(pane);

      if(originalName != null) {
         VSWizardOriginalModel model = mock(VSWizardOriginalModel.class);
         when(model.getOriginalName()).thenReturn(originalName);
         when(ti.getOriginalModel()).thenReturn(model);
      }

      return ti;
   }

   private void fixSize(VSAssemblyInfo info, VSTemporaryInfo ti, RuntimeViewsheet rvs) {
      VSWizardTemporaryInfoService tis = mock(VSWizardTemporaryInfoService.class);
      when(tis.getVSTemporaryInfo(rvs)).thenReturn(ti);
      new VSWizardBindingHandler(null, null, null, null, null, null, null, null, null, null, null,
                                 tis, null, null).fixTempAssemblySize(info, rvs);
   }

   private Dimension preview(boolean marked, String density) {
      SreeEnv.setProperty("viewsheet.density", density);
      TimeSliderVSAssembly assembly = new TimeSliderVSAssembly(new Viewsheet(), "Slider1");
      TimeSliderVSAssemblyInfo info = (TimeSliderVSAssemblyInfo) assembly.getVSAssemblyInfo();
      info.setVizMark(marked ? VizMark.MODERN_LIGHT : null);
      VSWizardTemporaryInfoService tis = mock(VSWizardTemporaryInfoService.class);
      VSTemporaryInfo ti = mock(VSTemporaryInfo.class);
      when(ti.getPreviewPaneSize()).thenReturn(new Dimension(800, 600));
      when(tis.getVSTemporaryInfo(null)).thenReturn(ti);
      new VSWizardBindingHandler(null, null, null, null, null, null, null, null, null, null, null,
                                 tis, null, null).fixTempAssemblySize(info, null);
      return info.getPixelSize();
   }
}
