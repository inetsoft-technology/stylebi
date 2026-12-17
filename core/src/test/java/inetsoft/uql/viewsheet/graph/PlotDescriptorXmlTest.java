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
package inetsoft.uql.viewsheet.graph;

import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.util.Tool;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.w3c.dom.Document;

import java.io.PrintWriter;
import java.io.StringReader;
import java.io.StringWriter;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Unit tests covering the dual-default invariant for nodeCornerRadius:
 * new PlotDescriptors default to 0.3, but parseXML must override to 0.0
 * when the attribute is missing so saved (legacy) tree charts stay sharp.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class }, initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class PlotDescriptorXmlTest {
   @Test
   void nodeCornerRadius_roundTripPreservesValue() throws Exception {
      PlotDescriptor written = new PlotDescriptor();
      written.setNodeCornerRadius(0.4);

      PlotDescriptor parsed = roundTrip(written);

      assertEquals(0.4, parsed.getNodeCornerRadius(), 1e-9);
   }

   @Test
   void nodeCornerRadius_legacyXmlWithoutAttributeDefaultsToZero() throws Exception {
      Document doc = Tool.parseXML(new StringReader("<plotDescriptor/>"));
      PlotDescriptor parsed = new PlotDescriptor();
      parsed.parseXML(doc.getDocumentElement());

      assertEquals(0.0, parsed.getNodeCornerRadius(), 1e-9,
                   "Legacy charts (XML missing nodeCornerRadius) must stay sharp");
   }

   @Test
   void nodeCornerRadius_newInstanceDefaultsToRounded() {
      assertEquals(0.3, new PlotDescriptor().getNodeCornerRadius(), 1e-9,
                   "New tree charts default to rounded nodes");
   }

   @Test
   void setNodeCornerRadius_clampsBelowZero() {
      PlotDescriptor pd = new PlotDescriptor();
      pd.setNodeCornerRadius(-1.0);
      assertEquals(0.0, pd.getNodeCornerRadius(), 1e-9);
   }

   @Test
   void setNodeCornerRadius_clampsAboveHalf() {
      PlotDescriptor pd = new PlotDescriptor();
      pd.setNodeCornerRadius(2.0);
      assertEquals(0.5, pd.getNodeCornerRadius(), 1e-9);
   }

   @Test
   void treeLayout_roundTripsAllValues() throws Exception {
      String[] layouts = {
         PlotDescriptor.TREE_LAYOUT_AUTO,
         PlotDescriptor.TREE_LAYOUT_TOP_BOTTOM,
         PlotDescriptor.TREE_LAYOUT_BOTTOM_TOP,
         PlotDescriptor.TREE_LAYOUT_LEFT_RIGHT,
         PlotDescriptor.TREE_LAYOUT_RIGHT_LEFT
      };

      for(String layout : layouts) {
         PlotDescriptor written = new PlotDescriptor();
         written.setTreeLayout(layout);
         assertEquals(layout, roundTrip(written).getTreeLayout());
      }
   }

   @Test
   void treeLayout_legacyXmlWithoutAttributeDefaultsToAuto() throws Exception {
      Document doc = Tool.parseXML(new StringReader("<plotDescriptor/>"));
      PlotDescriptor parsed = new PlotDescriptor();
      parsed.parseXML(doc.getDocumentElement());

      assertEquals(PlotDescriptor.TREE_LAYOUT_AUTO, parsed.getTreeLayout());
      assertEquals(PlotDescriptor.TREE_LAYOUT_AUTO, new PlotDescriptor().getTreeLayout());
   }

   @Test
   void treeLayout_explicitChoicesAreWrittenAndAutoIsAbsent() throws Exception {
      for(String layout : new String[] {
         PlotDescriptor.TREE_LAYOUT_TOP_BOTTOM,
         PlotDescriptor.TREE_LAYOUT_BOTTOM_TOP,
         PlotDescriptor.TREE_LAYOUT_LEFT_RIGHT,
         PlotDescriptor.TREE_LAYOUT_RIGHT_LEFT })
      {
         PlotDescriptor written = new PlotDescriptor();
         written.setTreeLayout(layout);
         assertTrue(toXml(written).contains("treeLayout=\"" + layout + "\""), layout);
      }

      assertFalse(toXml(new PlotDescriptor()).contains("treeLayout"));
   }

   @Test
   void treeLayout_nullAndAutoSetterBehaviour() {
      PlotDescriptor pd = new PlotDescriptor();
      pd.setTreeLayout(PlotDescriptor.TREE_LAYOUT_LEFT_RIGHT);
      pd.setTreeLayout(PlotDescriptor.TREE_LAYOUT_AUTO);
      assertEquals(PlotDescriptor.TREE_LAYOUT_AUTO, pd.getTreeLayout());

      // null is not AUTO: a bogus value never becomes the automatic choice
      pd.setTreeLayout(null);
      assertEquals(PlotDescriptor.TREE_LAYOUT_TOP_BOTTOM, pd.getTreeLayout());
   }

   @Test
   void setTreeLayout_unknownValueFallsBackToTopBottom() {
      PlotDescriptor pd = new PlotDescriptor();
      pd.setTreeLayout("BOGUS");
      assertEquals(PlotDescriptor.TREE_LAYOUT_TOP_BOTTOM, pd.getTreeLayout());
   }

   @Test
   void barCornerRadius_newInstanceStillDefaultsToZero() {
      assertEquals(0.0, new PlotDescriptor().getBarCornerRadius(), 1e-9);
   }

   @Test
   void barCornerRadius_roundTripPreservesValue() throws Exception {
      PlotDescriptor written = new PlotDescriptor();
      written.setBarCornerRadius(0.3);

      assertEquals(0.3, roundTrip(written).getBarCornerRadius(), 1e-9);
   }

   @Test
   void barCornerRadius_legacyXmlWithoutAttributeIsZero() throws Exception {
      Document doc = Tool.parseXML(new StringReader("<plotDescriptor/>"));
      PlotDescriptor parsed = new PlotDescriptor();
      // pre-set the opposite value: parseXML must reset it, not merely leave the fresh default
      parsed.setBarCornerRadius(0.3);
      parsed.parseXML(doc.getDocumentElement());

      assertEquals(0.0, parsed.getBarCornerRadius(), 1e-9, "saved charts stay square");
   }

   @Test
   void smoothLines_newInstanceStillDefaultsToFalse() {
      assertFalse(new PlotDescriptor().isSmoothLines());
   }

   @Test
   void smoothLines_roundTripPreservesValue() throws Exception {
      PlotDescriptor written = new PlotDescriptor();
      written.setSmoothLines(true);

      assertTrue(roundTrip(written).isSmoothLines());
   }

   @Test
   void smoothLines_legacyXmlWithoutAttributeIsFalse() throws Exception {
      Document doc = Tool.parseXML(new StringReader("<plotDescriptor/>"));
      PlotDescriptor parsed = new PlotDescriptor();
      // pre-set the opposite value: parseXML must reset it, not merely leave the fresh default
      parsed.setSmoothLines(true);
      parsed.parseXML(doc.getDocumentElement());

      assertFalse(parsed.isSmoothLines(), "saved charts keep straight lines");
   }

   private static String toXml(PlotDescriptor source) {
      StringWriter sw = new StringWriter();
      try(PrintWriter pw = new PrintWriter(sw)) {
         source.writeXML(pw);
      }
      return sw.toString();
   }

   private static PlotDescriptor roundTrip(PlotDescriptor source) throws Exception {
      StringWriter sw = new StringWriter();
      try(PrintWriter pw = new PrintWriter(sw)) {
         source.writeXML(pw);
      }
      Document doc = Tool.parseXML(new StringReader(sw.toString()));
      PlotDescriptor parsed = new PlotDescriptor();
      parsed.parseXML(doc.getDocumentElement());
      return parsed;
   }
}
