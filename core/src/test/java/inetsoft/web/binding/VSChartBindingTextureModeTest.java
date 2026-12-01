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
package inetsoft.web.binding;

import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.viewsheet.internal.VizMark;
import inetsoft.web.binding.service.graph.aesthetic.VisualFrameModelFactoryService;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Bug #82588: the texture picker shows the modern patterns only for a chart marked modern. A
 * chart with no mark, no assembly given, or a mark that cannot be resolved is classic.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class }, initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class VSChartBindingTextureModeTest {
   private VSChartBindingController controller(VSChartBindingServiceProxy service) {
      return new VSChartBindingController(new VisualFrameModelFactoryService(List.of()), service);
   }

   @Test
   void aMarkedChartIsModern() throws Exception {
      VSChartBindingServiceProxy service = mock(VSChartBindingServiceProxy.class);
      when(service.getChartVizMark(eq("vs-1"), eq("Chart1"), any())).thenReturn(VizMark.MODERN_LIGHT);
      when(service.getChartVizMark(eq("vs-1"), eq("Chart2"), any())).thenReturn(VizMark.MODERN_DARK);

      assertTrue(controller(service).isModernTexturePatterns(null, "vs-1", "Chart1", null));
      assertTrue(controller(service).isModernTexturePatterns(null, "vs-1", "Chart2", null));
   }

   @Test
   void anUnmarkedChartIsClassic() throws Exception {
      VSChartBindingServiceProxy service = mock(VSChartBindingServiceProxy.class);
      when(service.getChartVizMark(any(), any(), any())).thenReturn(null);

      assertFalse(controller(service).isModernTexturePatterns(null, "vs-1", "Chart1", null));
   }

   @Test
   void noAssemblyIsClassicEvenWhenTheGateIsOn() throws Exception {
      VSChartBindingServiceProxy service = mock(VSChartBindingServiceProxy.class);
      when(service.getChartVizMark(any(), any(), any())).thenReturn(VizMark.MODERN_LIGHT);

      assertFalse(controller(service).isModernTexturePatterns(null, null, null, null));
      assertFalse(controller(service).isModernTexturePatterns(null, "vs-1", "", null));
      assertFalse(controller(service).isModernTexturePatterns(null, "", "Chart1", null));
   }

   @Test
   void anUnresolvableMarkIsClassic() throws Exception {
      VSChartBindingServiceProxy service = mock(VSChartBindingServiceProxy.class);
      when(service.getChartVizMark(any(), any(), any())).thenThrow(new RuntimeException("expired"));

      assertFalse(controller(service).isModernTexturePatterns(null, "vs-1", "Chart1", null));
      assertFalse(controller(null).isModernTexturePatterns(null, "vs-1", "Chart1", null));
   }
}
