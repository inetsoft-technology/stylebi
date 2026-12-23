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
package inetsoft.sree.schedule;

import inetsoft.test.*;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.w3c.dom.Element;
import org.xml.sax.InputSource;

import javax.xml.parsers.DocumentBuilderFactory;
import java.io.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Feature #85033: the light option of a task's email is stored only when it is on, and a task
 * stored without it, or with an unknown value, is exported as designed.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class EmailInfoLightExportTest {
   @Test
   void anAsDesignedEmailIsStoredAsBeforeTheOption() {
      // the text the version before the option wrote for the same settings
      assertEquals("<MailTo  email=\"a@x.com\" format=\"PDF\" compressFile=\"false\"" +
                      " matched=\"false\" expandSelections=\"false\"" +
                      " onlyDataComponents=\"false\" exportAllTabbedTables=\"false\"" +
                      " useCredential=\"false\" attachmentName=\"\" subject=\"\"></MailTo>",
                   write(info(false)).replaceAll("[\\r\\n]", ""));
   }

   @Test
   void onlyTheAttributeIsAddedForALightEmail() {
      String light = write(info(true));

      assertTrue(light.contains(" lightExport=\"true\""), light);
      assertEquals(write(info(false)), light.replace(" lightExport=\"true\"", ""));
   }

   @Test
   void theChoiceSurvivesAStoreAndReload() throws Exception {
      EmailInfo loaded = parse(write(info(true)));

      assertTrue(loaded.isLightExport());
      assertTrue(parse(write(loaded)).isLightExport(), "stored a second time");
      assertFalse(parse(write(info(false))).isLightExport());
   }

   @ParameterizedTest
   @ValueSource(strings = { "", " lightExport=\"\"", " lightExport=\"false\"",
                            " lightExport=\"yes\"", " lightExport=\"1\"" })
   void aMissingOrUnknownValueIsAsDesigned(String attribute) throws Exception {
      EmailInfo info = new EmailInfo();
      // a value from an earlier parse must not stay either
      info.setLightExport(true);
      info.parseXML(element("<MailTo email=\"a@x.com\" format=\"PDF\"" + attribute + "/>"));

      assertFalse(info.isLightExport());
      assertEquals("PDF", info.getFileFormat());
   }

   @Test
   void twoEmailsThatDifferOnlyInTheOptionAreNotEqual() {
      assertEquals(info(true), info(true));
      assertEquals(info(false), info(false));
      assertNotEquals(info(true), info(false));
      assertNotEquals(info(false), info(true));
   }

   @Test
   void aCopyKeepsTheOptionAndIsIndependent() {
      EmailInfo original = info(true);
      EmailInfo copy = (EmailInfo) original.clone();

      assertTrue(copy.isLightExport());
      copy.setLightExport(false);
      assertTrue(original.isLightExport());
   }

   private static EmailInfo info(boolean light) {
      EmailInfo info = new EmailInfo();
      info.setEmails("a@x.com");
      info.setLightExport(light);
      return info;
   }

   private static String write(EmailInfo info) {
      StringWriter out = new StringWriter();
      PrintWriter writer = new PrintWriter(out);
      info.writeXML(writer);
      writer.flush();
      return out.toString();
   }

   private static EmailInfo parse(String xml) throws Exception {
      EmailInfo info = new EmailInfo();
      info.parseXML(element(xml));
      return info;
   }

   private static Element element(String xml) throws Exception {
      DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
      factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
      return factory.newDocumentBuilder().parse(new InputSource(new StringReader(xml)))
         .getDocumentElement();
   }
}
