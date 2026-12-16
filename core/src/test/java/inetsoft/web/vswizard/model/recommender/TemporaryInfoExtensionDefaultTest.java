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
package inetsoft.web.vswizard.model.recommender;

import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.util.Tool;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.w3c.dom.Element;

import java.io.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Without an extension bean, {@link TemporaryInfoExtension#get()} returns the community default:
 * the extension attributes of a {@link VSTemporaryInfo} are neither written nor read.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class TemporaryInfoExtensionDefaultTest {
   // an attribute that only an extension writes, unknown to the community temporary info
   private static final String EXTENSION_ATTRIBUTE = "extensionSourceAssembly";

   @Test
   void getReturnsTheDefaultExtensionWhenNoBeanIsDefined() {
      assertInstanceOf(DefaultTemporaryInfoExtension.class, TemporaryInfoExtension.get());
   }

   @Test
   void extensionAttributesAreNotWritten() {
      VSTemporaryInfo info = new VSTemporaryInfo();
      info.setDescription("desc");
      String before = write(info);
      info.setExtensionAttribute(EXTENSION_ATTRIBUTE, "Chart1");

      StringWriter out = new StringWriter();
      PrintWriter writer = new PrintWriter(out);
      TemporaryInfoExtension.get().writeAttributes(info, writer);
      writer.flush();

      assertEquals("", out.toString());
      assertEquals(before, write(info), "the XML is the same with an extension attribute");
      assertFalse(write(info).contains("Chart1"));
   }

   @Test
   void unknownExtensionAttributesAreIgnoredOnRead() throws Exception {
      VSTemporaryInfo info = new VSTemporaryInfo();
      info.setDescription("desc");
      String plain = write(info);
      String withAttribute = plain.replaceFirst(
         "<VSTemporaryInfo ", "<VSTemporaryInfo " + EXTENSION_ATTRIBUTE + "=\"Chart1\" ");
      assertNotEquals(plain, withAttribute);

      VSTemporaryInfo expected = parse(plain);
      VSTemporaryInfo actual = assertDoesNotThrow(() -> parse(withAttribute));

      assertNull(actual.getExtensionAttribute(EXTENSION_ATTRIBUTE));
      assertEquals("desc", actual.getDescription());
      assertEquals(write(expected), write(actual));
   }

   @Test
   void readingLeavesExistingExtensionAttributesAlone() throws Exception {
      VSTemporaryInfo info = new VSTemporaryInfo();
      info.setExtensionAttribute(EXTENSION_ATTRIBUTE, "Chart1");
      Element elem = Tool.parseXML(new StringReader(
         "<VSTemporaryInfo " + EXTENSION_ATTRIBUTE + "=\"Chart2\"/>")).getDocumentElement();

      TemporaryInfoExtension.get().readAttributes(info, elem);

      assertEquals("Chart1", info.getExtensionAttribute(EXTENSION_ATTRIBUTE));
   }

   private static String write(VSTemporaryInfo info) {
      StringWriter out = new StringWriter();
      PrintWriter writer = new PrintWriter(out);
      info.writeXML(writer);
      writer.flush();
      return out.toString();
   }

   private static VSTemporaryInfo parse(String xml) throws Exception {
      VSTemporaryInfo info = new VSTemporaryInfo();
      info.parseXML(Tool.parseXML(new StringReader(xml)).getDocumentElement());
      return info;
   }
}
