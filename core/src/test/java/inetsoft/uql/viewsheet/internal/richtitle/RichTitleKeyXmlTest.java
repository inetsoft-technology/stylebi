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
package inetsoft.uql.viewsheet.internal.richtitle;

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
import org.w3c.dom.Element;
import org.w3c.dom.NamedNodeMap;
import org.w3c.dom.Node;

import java.awt.Font;
import java.io.PrintWriter;
import java.io.StringReader;
import java.io.StringWriter;
import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class RichTitleKeyXmlTest {
   @Test
   void keyRoundTripsWithCommonAttributesOnly() throws Exception {
      KeyRun key = fullKey("k1");
      key.setDriver("ignored");
      key.setHideWhenEmpty(true);
      String xml = write(titleOf(key));
      Document doc = Tool.parseXML(new StringReader(xml));
      Element elem = (Element) doc.getElementsByTagName("key").item(0);
      NamedNodeMap attrs = elem.getAttributes();
      Set<String> names = new HashSet<>();

      for(int i = 0; i < attrs.getLength(); i++) {
         names.add(attrs.item(i).getNodeName());
      }

      assertEquals(Set.of("id", "font", "fg", "breakBefore"), names);
      assertEquals("k1", elem.getAttribute("id"));

      for(Node child = elem.getFirstChild(); child != null; child = child.getNextSibling()) {
         assertFalse(child instanceof Element);
      }

      RichTitle parsed = parse(xml);
      assertEquals(key, parsed.getRuns().get(0));
      assertEquals(xml, write(parsed));
   }

   @Test
   void keyRunEqualsAndClones() {
      KeyRun a = fullKey("k1");
      KeyRun b = fullKey("k1");
      assertEquals(a, b);
      assertEquals(a.hashCode(), b.hashCode());
      KeyRun copy = a.clone();
      assertEquals(a, copy);
      assertNotSame(a, copy);
      assertNotEquals(a, fullKey("k2"));
      assertNotEquals(new TextRun("k1", "x"), new KeyRun("k1"));
      assertNotEquals(new KeyRun("k1"), new TextRun("k1", "x"));
   }

   @Test
   void hasKeyFindsAKey() throws Exception {
      for(String name : new String[] { "A", "B", "C", "D" }) {
         RichTitle title = RichTitleFixtures.pattern(name);
         assertFalse(title.hasKey(), name);
         title.getCells().get(0).getRuns().add(new KeyRun("k9"));
         assertTrue(title.hasKey(), name);
      }
   }

   @Test
   void titleWithoutKeyWritesNoKeyAndRoundTrips() throws Exception {
      for(String name : new String[] { "A", "B", "C", "D" }) {
         String xml = write(RichTitleFixtures.pattern(name));
         assertFalse(xml.contains("<key"), name);
         assertEquals(xml, write(parse(xml)), name);
      }
   }

   private static KeyRun fullKey(String id) {
      KeyRun key = new KeyRun(id);
      key.setFont(new Font("Roboto", Font.BOLD, 13));
      key.setForeground(RunColor.parse("#4b5563"));
      key.setBreakBefore(true);
      return key;
   }

   private static RichTitle titleOf(TitleRun run) {
      RichTitle title = new RichTitle();
      TitleCell cell = new TitleCell(0, 0);
      cell.getRuns().add(run);
      title.getCells().add(cell);
      return title;
   }

   private static String write(RichTitle title) {
      StringWriter buf = new StringWriter();
      PrintWriter writer = new PrintWriter(buf);
      title.writeXML(writer);
      writer.flush();
      return buf.toString();
   }

   private static RichTitle parse(String xml) throws Exception {
      Document doc = Tool.parseXML(new StringReader(xml));
      RichTitle title = new RichTitle();
      title.parseXML(doc.getDocumentElement());
      return title;
   }
}
