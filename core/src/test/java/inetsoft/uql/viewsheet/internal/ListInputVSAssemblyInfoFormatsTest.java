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
package inetsoft.uql.viewsheet.internal;

import inetsoft.test.*;
import inetsoft.uql.viewsheet.VSCompositeFormat;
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
 * Bug #82541: a bound combo box stores the runtime item formats with the viewsheet. Every
 * slot holds the same format object, and each was written as a full VSCompositeFormat, so
 * a combo box with 50,000 items made the saved asset about 65 MB.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ListInputVSAssemblyInfoFormatsTest {
   @Test
   void sharedFormatIsWrittenOnce() {
      ComboBoxVSAssemblyInfo info = comboBox(1000);
      VSCompositeFormat fmt = format("#ff0000");
      info.setFormats(fill(1000, fmt));

      assertEquals(1, count(formatsElement(write(info)), "<VSCompositeFormat"));
   }

   @Test
   void sharedFormatRoundTripsToEveryItem() throws Exception {
      ComboBoxVSAssemblyInfo info = comboBox(1000);
      VSCompositeFormat fmt = format("#ff0000");
      info.setFormats(fill(1000, fmt));

      VSCompositeFormat[] formats = roundTrip(info).getFormats();

      assertEquals(1000, formats.length);

      for(VSCompositeFormat parsed : formats) {
         assertEquals(fmt, parsed);
      }
   }

   @Test
   void mixedFormatsAndNullSlotKeepTheirPositions() throws Exception {
      VSCompositeFormat a = format("#ff0000");
      VSCompositeFormat b = format("#0000ff");
      ComboBoxVSAssemblyInfo info = comboBox(6);
      info.setFormats(new VSCompositeFormat[] { a, b, b, a, null, b });

      assertEquals(2, count(formatsElement(write(info)), "<VSCompositeFormat"));

      VSCompositeFormat[] formats = roundTrip(info).getFormats();

      assertEquals(6, formats.length);
      assertEquals(a, formats[0]);
      assertEquals(b, formats[1]);
      assertEquals(b, formats[2]);
      assertEquals(a, formats[3]);
      assertNull(formats[4]);
      assertEquals(b, formats[5]);
      assertNotEquals(formats[0], formats[1]);
   }

   @Test
   void oldLayoutWithOneFormatPerItemStillParses() throws Exception {
      VSCompositeFormat a = format("#ff0000");
      VSCompositeFormat b = format("#0000ff");
      ComboBoxVSAssemblyInfo info = comboBox(3);
      info.setFormats(new VSCompositeFormat[] { a, b, a });
      String xml = write(info);

      // the layout written before the fix: one full format per item and no index list
      int start = xml.indexOf("<formats");
      int end = xml.indexOf("</formats>") + "</formats>".length();
      String old = "<formats>" + xml(a) + xml(b) + xml(a) + "</formats>";
      xml = xml.substring(0, start) + old + xml.substring(end);

      ComboBoxVSAssemblyInfo parsed = new ComboBoxVSAssemblyInfo();
      parsed.parseXML(parse(xml));
      VSCompositeFormat[] formats = parsed.getFormats();

      assertEquals(3, formats.length);
      assertEquals(a, formats[0]);
      assertEquals(b, formats[1]);
      assertEquals(a, formats[2]);
   }

   private static ComboBoxVSAssemblyInfo comboBox(int count) {
      ComboBoxVSAssemblyInfo info = new ComboBoxVSAssemblyInfo();
      Object[] values = new Object[count];
      String[] labels = new String[count];

      for(int i = 0; i < count; i++) {
         values[i] = "C" + (1000000 + i);
         labels[i] = "C" + (1000000 + i);
      }

      info.setValues(values);
      info.setLabels(labels);
      return info;
   }

   private static VSCompositeFormat format(String foreground) {
      VSCompositeFormat fmt = new VSCompositeFormat();
      fmt.getUserDefinedFormat().setForegroundValue(foreground);
      return fmt;
   }

   private static VSCompositeFormat[] fill(int count, VSCompositeFormat fmt) {
      VSCompositeFormat[] formats = new VSCompositeFormat[count];
      java.util.Arrays.fill(formats, fmt);
      return formats;
   }

   private static ComboBoxVSAssemblyInfo roundTrip(ComboBoxVSAssemblyInfo info) throws Exception {
      ComboBoxVSAssemblyInfo parsed = new ComboBoxVSAssemblyInfo();
      parsed.parseXML(parse(write(info)));
      return parsed;
   }

   /**
    * The item formats element, without the assembly's own format.
    */
   private static String formatsElement(String xml) {
      int start = xml.indexOf("<formats");
      int end = xml.indexOf("</formats>");
      assertTrue(start >= 0 && end > start, xml);
      return xml.substring(start, end);
   }

   private static int count(String text, String token) {
      int count = 0;

      for(int i = text.indexOf(token); i >= 0; i = text.indexOf(token, i + 1)) {
         count++;
      }

      return count;
   }

   private static String xml(VSCompositeFormat fmt) {
      StringWriter buffer = new StringWriter();

      try(PrintWriter writer = new PrintWriter(buffer)) {
         fmt.writeXML(writer);
      }

      return buffer.toString();
   }

   private static String write(ComboBoxVSAssemblyInfo info) {
      StringWriter buffer = new StringWriter();

      try(PrintWriter writer = new PrintWriter(buffer)) {
         info.writeXML(writer);
      }

      return buffer.toString();
   }

   private static Element parse(String xml) throws Exception {
      return Tool.parseXML(new StringReader(xml)).getDocumentElement();
   }
}
