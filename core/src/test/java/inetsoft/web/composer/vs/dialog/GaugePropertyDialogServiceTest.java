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
package inetsoft.web.composer.vs.dialog;

import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.test.*;
import inetsoft.uql.viewsheet.GaugeVSAssembly;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.uql.viewsheet.internal.GaugeVSAssemblyInfo;
import inetsoft.web.binding.handler.VSAssemblyInfoHandler;
import inetsoft.web.composer.model.vs.GaugeAdvancedPaneModel;
import inetsoft.web.composer.model.vs.GaugePropertyDialogModel;
import inetsoft.web.composer.model.vs.VSAssemblyScriptPaneModel;
import inetsoft.web.composer.vs.objects.controller.VSObjectPropertyService;
import inetsoft.web.composer.vs.objects.controller.VSTrapService;
import inetsoft.web.portal.controller.database.QueryManagerService;
import inetsoft.web.viewsheet.service.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.*;
import java.security.Principal;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;

@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class }, initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome()
@ExtendWith({MockitoExtension.class})
@Tag("core")
class GaugePropertyDialogServiceTest {
   @BeforeEach
   void setup() throws Exception {
      // the real property service; with no sandbox it returns right after merging the dialog
      // info into the live assembly (setVSAssemblyInfo -> copyInfo)
      VSObjectPropertyService propertyService = new VSObjectPropertyService(
         mock(CoreLifecycleService.class), null, null, null, null, null, null, null,
         mock(QueryManagerService.class));
      service = new GaugePropertyDialogService(propertyService, vsOutputService, dialogService,
                                               engine, trapService, assemblyInfoHandler,
                                               mock(QueryManagerService.class));

      viewsheet = new Viewsheet();
      gauge = new GaugeVSAssembly(viewsheet, "Gauge1");
      viewsheet.addAssembly(gauge);

      lenient().when(engine.getViewsheet(anyString(), nullable(Principal.class))).thenReturn(rvs);
      lenient().when(rvs.getViewsheet()).thenReturn(viewsheet);
      lenient().when(dialogService.getAssemblyPosition(any(), any())).thenReturn(new Point(0, 0));
      lenient().when(dialogService.getAssemblySize(any(), any()))
         .thenReturn(new Dimension(200, 200));
   }

   /**
    * Bug #77205: deleting a range-shrinking script through the real Gauge property dialog
    * GET/SET round trip (Advanced tab untouched) must restore the design ranges on the live
    * assembly.
    */
   @Test
   void deletingRangeScriptRestoresDesignRanges() throws Exception {
      GaugeVSAssemblyInfo live = (GaugeVSAssemblyInfo) gauge.getVSAssemblyInfo();
      live.setRangeValues(new String[] { "500", "1000", "1500", "", "" });
      live.setRangeColorsValue(new Color[] { Color.RED, Color.YELLOW, Color.GREEN });

      saveWithScript("this.ranges = [520]; this.rangeColors = [\"#0000FF\"];");
      // executeView runs the new script
      live.setRanges(new Object[] { "520" });
      live.setRangeColors(new Color[] { Color.BLUE });
      assertArrayEquals(new double[] { 520.0 }, live.getRanges(), 1e-6);

      saveWithScript("");

      assertArrayEquals(new double[] { 500.0, 1000.0, 1500.0, Double.NaN, Double.NaN },
                        live.getRanges(), 1e-6);
      assertArrayEquals(new Color[] { Color.RED, Color.YELLOW, Color.GREEN, null, null, null },
                        live.getRangeColors());
   }

   private void saveWithScript(String script) throws Exception {
      GaugePropertyDialogModel model =
         service.getGaugePropertyDialogModel("Viewsheet1", "Gauge1", null);
      model.setVsAssemblyScriptPaneModel(VSAssemblyScriptPaneModel.builder()
                                            .scriptEnabled(true)
                                            .expression(script)
                                            .build());
      service.setGaugePropertyDialogModel("Viewsheet1", "Gauge1", model, "", null,
                                          commandDispatcher);
   }

   @Mock VSOutputService vsOutputService;
   @Mock VSDialogService dialogService;
   @Mock ViewsheetService engine;
   @Mock VSTrapService trapService;
   @Mock VSAssemblyInfoHandler assemblyInfoHandler;
   @Mock RuntimeViewsheet rvs;
   @Mock CommandDispatcher commandDispatcher;
   private Viewsheet viewsheet;
   private GaugeVSAssembly gauge;
   private GaugePropertyDialogService service;

   @Test
   void captionFontRoundTripsThroughTheDialogFields() {
      GaugeAdvancedPaneModel model = new GaugeAdvancedPaneModel();
      // nothing set: no override
      assertNull(GaugePropertyDialogService.writeCaptionFont(model));

      model.setCaptionFontFamily("Arial");
      model.setCaptionFontSize(14);
      model.setCaptionBold(true);
      model.setCaptionItalic(true);
      assertEquals("Arial-BOLDITALIC-14", GaugePropertyDialogService.writeCaptionFont(model));

      GaugeAdvancedPaneModel read = new GaugeAdvancedPaneModel();
      GaugePropertyDialogService.readCaptionFont("Arial Narrow-BOLD-9", read);
      assertEquals("Arial Narrow", read.getCaptionFontFamily());
      assertEquals(9, read.getCaptionFontSize());
      assertTrue(read.isCaptionBold());
      assertTrue(!read.isCaptionItalic());

      GaugePropertyDialogService.readCaptionFont(null, read);
      assertEquals("Default", read.getCaptionFontFamily());
      assertEquals(0, read.getCaptionFontSize());
   }

   @Test
   void captionColorFromThePickerBecomesADesignValue() {
      assertNull(GaugePropertyDialogService.captionColorValue(null));
      assertNull(GaugePropertyDialogService.captionColorValue("transparent"));
      assertEquals(Integer.toString(new Color(0xcc0044).getRGB()),
                   GaugePropertyDialogService.captionColorValue("#cc0044"));
   }

   @Test
   void captionFontKeepsTheFaceDefaultSizeAndAnyFontTheFieldsCannotExpress() {
      GaugeAdvancedPaneModel model = new GaugeAdvancedPaneModel();
      model.setCaptionBold(true);
      // size 0 stays 0: the face supplies its own default size
      assertEquals("Default-BOLD-0", GaugePropertyDialogService.writeCaptionFont(model));

      GaugeAdvancedPaneModel read = new GaugeAdvancedPaneModel();
      GaugePropertyDialogService.readCaptionFont("Default-BOLD-0", read);
      assertEquals(0, read.getCaptionFontSize());
      assertNull(read.getCaptionFontRaw());

      // a variable or an imported font with extra attributes is carried through untouched
      for(String odd : new String[] { "$(captionFont)", "Arial-BOLD-12-UNDERLINE" }) {
         GaugeAdvancedPaneModel m = new GaugeAdvancedPaneModel();
         GaugePropertyDialogService.readCaptionFont(odd, m);
         assertEquals(odd, m.getCaptionFontRaw());
         assertEquals(odd, GaugePropertyDialogService.writeCaptionFont(m));

         // choosing a font in the dialog replaces it
         m.setCaptionBold(true);
         assertEquals("Default-BOLD-0", GaugePropertyDialogService.writeCaptionFont(m));
      }
   }

   @Test
   void colourFieldsKeepAnExpressionUnlessAColourIsPicked() {
      assertEquals("#cc0044", GaugePropertyDialogService.hexColor(
         Integer.toString(new Color(0xcc0044).getRGB())));
      assertNull(GaugePropertyDialogService.hexColor("$(clr)"));
      assertNull(GaugePropertyDialogService.hexColor(null));

      assertEquals("$(clr)", GaugePropertyDialogService.colorDesignValue(null, "$(clr)"));
      assertEquals(Integer.toString(new Color(0xcc0044).getRGB()),
                   GaugePropertyDialogService.colorDesignValue("#cc0044", "$(clr)"));
      assertNull(GaugePropertyDialogService.colorDesignValue(null, null));
   }
}
