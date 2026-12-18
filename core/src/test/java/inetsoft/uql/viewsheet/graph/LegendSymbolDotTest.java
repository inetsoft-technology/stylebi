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
package inetsoft.uql.viewsheet.graph;

import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.LibManagerTestConfiguration;
import inetsoft.test.SreeHome;
import inetsoft.util.Tool;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.io.PrintWriter;
import java.io.StringReader;
import java.io.StringWriter;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The legend descriptor's Dot symbol flag: written only when set, read back, copied and compared.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, LibManagerTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class LegendSymbolDotTest {
   @Test
   void aLegendWithoutDotWritesNoAttribute() {
      assertFalse(write(new LegendDescriptor()).contains("symbolDot"));

      for(boolean corners : new boolean[] { false, true }) {
         LegendDescriptor desc = new LegendDescriptor();
         desc.setSymbolRoundCorners(corners);
         String xml = write(desc);

         assertFalse(xml.contains("symbolDot"), "corners=" + corners);
         assertTrue(xml.contains(" symbolRoundCorners=\"" + corners + "\" "));
      }
   }

   @Test
   void parsingOldXmlClearsAStaleDot() throws Exception {
      String old = write(new LegendDescriptor());
      LegendDescriptor desc = new LegendDescriptor();
      desc.setSymbolDot(true);

      desc.parseXML(Tool.parseXML(new StringReader(old)).getDocumentElement());

      assertFalse(desc.isSymbolDot());
   }

   @Test
   void dotRoundTrips() throws Exception {
      LegendDescriptor desc = new LegendDescriptor();
      desc.setSymbolRoundCorners(false);
      desc.setSymbolDot(true);
      String xml = write(desc);

      assertTrue(xml.contains("symbolDot=\"true\""));
      assertTrue(parse(xml).isSymbolDot());
      assertFalse(parse(xml).isSymbolRoundCorners());

      desc.setSymbolRoundCorners(true);
      assertTrue(parse(write(desc)).isSymbolRoundCorners());
   }

   @Test
   void anOldFileReadsNoDot() throws Exception {
      String xml = write(new LegendDescriptor());

      assertFalse(parse(xml).isSymbolDot());
      assertFalse(parse(xml.replace("<legendDescriptor", "<legendDescriptor symbolDot=\"false\""))
                     .isSymbolDot());
   }

   @Test
   void equalsContentTellsDotApart() {
      LegendDescriptor a = new LegendDescriptor();
      LegendDescriptor b = new LegendDescriptor();
      assertTrue(a.equalsContent(b));

      a.setSymbolDot(true);
      assertFalse(a.equalsContent(b));
      assertFalse(b.equalsContent(a));

      b.setSymbolDot(true);
      assertTrue(a.equalsContent(b));
   }

   @Test
   void cloneKeepsDot() {
      LegendDescriptor desc = new LegendDescriptor();
      desc.setSymbolDot(true);

      assertTrue(((LegendDescriptor) desc.clone()).isSymbolDot());
   }

   @Test
   void legendArrayBroadcastsDot() {
      LegendDescriptor a = new LegendDescriptor();
      LegendDescriptor b = new LegendDescriptor();
      LegendDescriptor.LegendArray array =
         new LegendDescriptor.LegendArray(new LegendDescriptor[] { a, b });

      array.setSymbolDot(true);

      assertTrue(a.isSymbolDot());
      assertTrue(b.isSymbolDot());
      assertTrue(array.isSymbolDot());

      a.setSymbolDot(false);
      assertTrue(array.isSymbolDot());
      b.setSymbolDot(false);
      assertFalse(array.isSymbolDot());
   }

   private static String write(LegendDescriptor desc) {
      StringWriter buf = new StringWriter();
      PrintWriter writer = new PrintWriter(buf);
      desc.writeXML(writer);
      writer.flush();
      return buf.toString();
   }

   private static LegendDescriptor parse(String xml) throws Exception {
      LegendDescriptor desc = new LegendDescriptor();
      desc.parseXML(Tool.parseXML(new StringReader(xml)).getDocumentElement());
      return desc;
   }
}
