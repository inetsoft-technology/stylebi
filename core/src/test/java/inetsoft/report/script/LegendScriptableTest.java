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
package inetsoft.report.script;

import inetsoft.report.internal.AllLegendDescriptor;
import inetsoft.test.*;
import inetsoft.uql.viewsheet.graph.LegendDescriptor;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class }, initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
public class LegendScriptableTest {
   @Test
   void symbolRoundCornersPropertyRoutesToDescriptor() {
      LegendDescriptor legend = new LegendDescriptor();
      LegendScriptable scriptable = new LegendScriptable(legend);

      assertEquals(Boolean.TRUE, scriptable.getMember("symbolRoundCorners"));

      scriptable.putMember("symbolRoundCorners", Boolean.FALSE);
      assertFalse(legend.isSymbolRoundCorners());

      legend.setSymbolRoundCorners(true);
      assertEquals(Boolean.TRUE, scriptable.getMember("symbolRoundCorners"));
   }

   @Test
   void symbolRoundCornersBroadcastsAcrossAllLegendDescriptor() {
      LegendDescriptor a = new LegendDescriptor();
      LegendDescriptor b = new LegendDescriptor();
      AllLegendDescriptor all = new AllLegendDescriptor(List.of(a, b));
      LegendScriptable scriptable = new LegendScriptable(all);

      scriptable.putMember("symbolRoundCorners", Boolean.FALSE);

      assertFalse(a.isSymbolRoundCorners());
      assertFalse(b.isSymbolRoundCorners());
   }

   @Test
   void symbolDotPropertyRoutesToDescriptor() {
      LegendDescriptor legend = new LegendDescriptor();
      LegendScriptable scriptable = new LegendScriptable(legend);

      assertEquals(Boolean.FALSE, scriptable.getMember("symbolDot"));

      scriptable.putMember("symbolDot", Boolean.TRUE);
      assertTrue(legend.isSymbolDot());
   }

   @Test
   void symbolDotBroadcastsAcrossAllLegendDescriptor() {
      LegendDescriptor a = new LegendDescriptor();
      LegendDescriptor b = new LegendDescriptor();
      AllLegendDescriptor all = new AllLegendDescriptor(List.of(a, b));
      LegendScriptable scriptable = new LegendScriptable(all);

      scriptable.putMember("symbolDot", Boolean.TRUE);

      assertTrue(a.isSymbolDot());
      assertTrue(b.isSymbolDot());
      assertTrue(all.isSymbolDot());
   }

   @Test
   void theScriptEditorListsSymbolDot() {
      LegendScriptable scriptable = new LegendScriptable(new LegendDescriptor());

      assertTrue(Arrays.asList(scriptable.getMemberKeys()).contains("symbolDot"));
   }
}
