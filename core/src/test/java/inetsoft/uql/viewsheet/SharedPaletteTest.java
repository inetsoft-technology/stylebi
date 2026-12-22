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
package inetsoft.uql.viewsheet;

import inetsoft.graph.aesthetic.CategoricalColorFrame;
import inetsoft.report.composition.graph.VSFrameVisitor;
import inetsoft.test.*;
import inetsoft.uql.viewsheet.graph.aesthetic.CategoricalColorFrameContext;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

import javax.xml.parsers.DocumentBuilderFactory;
import java.awt.Color;
import java.io.ByteArrayInputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The palette the charts that share colors on a column all use, saved with the sheet so it does
 * not depend on which chart renders first.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class SharedPaletteTest {
   @Test
   void noPaletteIsAssignedUntilOneIsSet() {
      assertTrue(new Viewsheet().getSharedPalette("Category").isEmpty());
   }

   @Test
   void aPaletteIsKeyedByTheColumnWithoutItsEntity() {
      Viewsheet vs = new Viewsheet();
      vs.setSharedPalette("Product:Category", List.of(Color.RED, Color.BLUE));

      assertEquals(List.of(Color.RED, Color.BLUE), vs.getSharedPalette("Category"));
      assertEquals(List.of(Color.RED, Color.BLUE), vs.getSharedPalette("Product:Category"));
      assertTrue(vs.getSharedPalette("Region").isEmpty());
   }

   @Test
   void anEmptyPaletteRemovesTheSharedOne() {
      Viewsheet vs = new Viewsheet();
      vs.setSharedPalette("Category", List.of(Color.RED));
      vs.setSharedPalette("Category", List.of());

      assertTrue(vs.getSharedPalette("Category").isEmpty());
   }

   @Test
   void theColorsResetClearsThePaletteToo() {
      Viewsheet vs = new Viewsheet();
      vs.setSharedPalette("Category", List.of(Color.RED));
      vs.clearDimensionColors();

      assertTrue(vs.getSharedPalette("Category").isEmpty());
   }

   @Test
   void aCopyOfTheSheetKeepsThePalette() {
      Viewsheet vs = new Viewsheet();
      vs.setSharedPalette("Category", List.of(Color.RED, Color.GREEN));

      Viewsheet copy = (Viewsheet) vs.clone();

      assertEquals(List.of(Color.RED, Color.GREEN), copy.getSharedPalette("Category"));
   }

   @Test
   void thePaletteIsSavedAndRestored() throws Exception {
      Viewsheet vs = new Viewsheet();
      vs.setSharedPalette("Category", List.of(new Color(0x112233), new Color(0xAABBCC)));

      StringWriter sw = new StringWriter();
      PrintWriter writer = new PrintWriter(sw);
      vs.writeXML(writer);
      writer.flush();

      Viewsheet restored = new Viewsheet();
      restored.parseXML(parse(sw.toString()));

      assertEquals(List.of(new Color(0x112233), new Color(0xAABBCC)),
                   restored.getSharedPalette("Category"));
   }

   @Test
   void aSheetSavedWithoutAPaletteStaysWithoutOne() throws Exception {
      StringWriter sw = new StringWriter();
      PrintWriter writer = new PrintWriter(sw);
      new Viewsheet().writeXML(writer);
      writer.flush();

      assertFalse(sw.toString().contains("sharedPalettes"),
                  "an old reader never sees an element it does not know");

      Viewsheet restored = new Viewsheet();
      restored.parseXML(parse(sw.toString()));
      assertTrue(restored.getSharedPalette("Category").isEmpty());
   }

   @Test
   void aSharingFrameTakesTheSavedPaletteOverItsOwn() {
      CategoricalColorFrame frame = new CategoricalColorFrame();

      // the context keeps a palette only while it is bound
      try(CategoricalColorFrameContext.Scope scope = CategoricalColorFrameContext.bind(null)) {
         CategoricalColorFrameContext.getContext()
            .setSharedPalette(List.of(new Color(0x112233), new Color(0xAABBCC)));
         VSFrameVisitor.applySharedPalette(frame);
      }

      assertEquals(new Color(0x112233), frame.getUserColor(0));
      assertEquals(new Color(0xAABBCC), frame.getUserColor(1));
   }

   @Test
   void aFrameKeepsItsOwnPaletteWhenNoneIsSaved() {
      CategoricalColorFrame frame = new CategoricalColorFrame();

      try(CategoricalColorFrameContext.Scope scope = CategoricalColorFrameContext.bind(null)) {
         VSFrameVisitor.applySharedPalette(frame);
      }

      assertNull(frame.getUserColor(0));
   }

   private static Element parse(String xml) throws Exception {
      DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
      factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
      factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
      factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
      Document doc = factory.newDocumentBuilder()
         .parse(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));
      return doc.getDocumentElement();
   }
}
