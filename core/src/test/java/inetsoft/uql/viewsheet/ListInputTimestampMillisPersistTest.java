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
package inetsoft.uql.viewsheet;

import inetsoft.test.*;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.util.Tool;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.io.*;
import java.sql.Timestamp;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #83561: the selected timestamp of a combo box, radio button and check box that differs
 * from another item only by the milliseconds must survive the bookmark state and the saved
 * XML, instead of being restored as the whole-second item.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ListInputTimestampMillisPersistTest {
   private final Timestamp t0 = Timestamp.valueOf("2020-03-01 00:00:00.000");
   private final Timestamp t5 = Timestamp.valueOf("2020-03-01 00:00:00.500");

   @Test
   void bookmarkStateKeepsMillis() throws Exception {
      Viewsheet vs0 = build();
      ((ComboBoxVSAssembly) vs0.getAssembly("CB")).setSelectedObject(t5);
      ((RadioButtonVSAssembly) vs0.getAssembly("RB")).setSelectedObject(t5);
      ((CheckBoxVSAssembly) vs0.getAssembly("CK")).setSelectedObjects(new Object[] { t5, t0 });
      String xml = writeState(vs0);

      assertTrue(xml.contains("2020-03-01 00:00:00.500"), xml);

      Viewsheet vs = build();
      vs.parseState(Tool.parseXML(new StringReader(xml)).getDocumentElement(), true);

      assertEquals(t5, ((ComboBoxVSAssembly) vs.getAssembly("CB")).getSelectedObject());
      assertEquals(t5, ((RadioButtonVSAssembly) vs.getAssembly("RB")).getSelectedObject());
      assertArrayEquals(new Object[] { t5, t0 },
                        ((CheckBoxVSAssembly) vs.getAssembly("CK")).getSelectedObjects());
   }

   @Test
   void bookmarkStateKeepsWholeSecondItem() throws Exception {
      Viewsheet vs0 = build();
      ((ComboBoxVSAssembly) vs0.getAssembly("CB")).setSelectedObject(t0);
      ((RadioButtonVSAssembly) vs0.getAssembly("RB")).setSelectedObject(t0);
      ((CheckBoxVSAssembly) vs0.getAssembly("CK")).setSelectedObjects(new Object[] { t0 });
      String xml = writeState(vs0);

      Viewsheet vs = build();
      vs.parseState(Tool.parseXML(new StringReader(xml)).getDocumentElement(), true);

      assertEquals(t0, ((ComboBoxVSAssembly) vs.getAssembly("CB")).getSelectedObject());
      assertEquals(t0, ((RadioButtonVSAssembly) vs.getAssembly("RB")).getSelectedObject());
      assertArrayEquals(new Object[] { t0 },
                        ((CheckBoxVSAssembly) vs.getAssembly("CK")).getSelectedObjects());
   }

   // the output of a server before the fix has no milliseconds and must still be read
   @Test
   void oldWholeSecondStateStillParses() throws Exception {
      Viewsheet vs0 = build();
      ((ComboBoxVSAssembly) vs0.getAssembly("CB")).setSelectedObject(t0);
      String xml = writeState(vs0);
      assertTrue(xml.contains("<![CDATA[2020-03-01 00:00:00]]>"), xml);

      Viewsheet vs = build();
      ((ComboBoxVSAssembly) vs.getAssembly("CB")).setSelectedObject(null);
      vs.parseState(Tool.parseXML(new StringReader(xml)).getDocumentElement(), true);
      assertEquals(t0, ((ComboBoxVSAssembly) vs.getAssembly("CB")).getSelectedObject());
   }

   // a whole-second timestamp is written exactly as before the fix
   @Test
   void wholeSecondOutputUnchanged() {
      assertEquals(Tool.getPersistentDataString(t0, XSchema.TIME_INSTANT),
                   InputVSAssemblyInfo.getPersistentDataString(t0, XSchema.TIME_INSTANT));
      assertEquals("2020-03-01 00:00:00",
                   InputVSAssemblyInfo.getPersistentDataString(t0, XSchema.TIME_INSTANT));
      assertEquals("2020-03-01 00:00:00.500",
                   InputVSAssemblyInfo.getPersistentDataString(t5, XSchema.TIME_INSTANT));
      // other types are not touched
      assertEquals(Tool.getPersistentDataString(t5, XSchema.STRING),
                   InputVSAssemblyInfo.getPersistentDataString(t5, XSchema.STRING));
      assertEquals(Tool.getPersistentDataString(t5, XSchema.DATE),
                   InputVSAssemblyInfo.getPersistentDataString(t5, XSchema.DATE));
      assertEquals(Tool.getPersistentDataString(null, XSchema.TIME_INSTANT),
                   InputVSAssemblyInfo.getPersistentDataString(null, XSchema.TIME_INSTANT));
   }

   @Test
   void persistentParseAcceptsBothForms() {
      assertEquals(t5, InputVSAssemblyInfo.getPersistentData(XSchema.TIME_INSTANT,
                                                             "2020-03-01 00:00:00.500", true));
      assertEquals(t0, InputVSAssemblyInfo.getPersistentData(XSchema.TIME_INSTANT,
                                                             "2020-03-01 00:00:00", true));
   }

   @Test
   void savedXmlKeepsListValuesAndSelection() throws Exception {
      ComboBoxVSAssemblyInfo info = new ComboBoxVSAssemblyInfo();
      info.setDataType(XSchema.TIME_INSTANT);
      info.setValues(new Object[] { t0, t5 });
      info.setSelectedObject(t5);

      StringWriter buf = new StringWriter();
      PrintWriter writer = new PrintWriter(buf);
      info.writeXML(writer);
      writer.flush();

      ComboBoxVSAssemblyInfo info2 = new ComboBoxVSAssemblyInfo();
      info2.parseXML(Tool.parseXML(new StringReader(buf.toString())).getDocumentElement());

      assertArrayEquals(new Object[] { t0, t5 }, info2.getValues());
      assertEquals(t5, info2.getSelectedObject());
   }

   @Test
   void listDataKeepsMillis() throws Exception {
      ListData data = new ListData();
      data.setDataType(XSchema.TIME_INSTANT);
      data.setValues(new Object[] { t0, t5 });
      data.setLabels(new String[] { "a", "b" });

      StringWriter buf = new StringWriter();
      PrintWriter writer = new PrintWriter(buf);
      data.writeXML(writer);
      writer.flush();

      ListData data2 = new ListData();
      data2.parseXML(Tool.parseXML(new StringReader(buf.toString())).getDocumentElement());
      assertArrayEquals(new Object[] { t0, t5 }, data2.getValues());
   }

   private static String writeState(Viewsheet vs) {
      StringWriter buf = new StringWriter();
      PrintWriter writer = new PrintWriter(buf);
      vs.writeState(writer, false);
      writer.flush();
      return buf.toString();
   }

   private Viewsheet build() {
      Viewsheet vs = new Viewsheet();
      ComboBoxVSAssembly cb = new ComboBoxVSAssembly(vs, "CB");
      ((ComboBoxVSAssemblyInfo) cb.getInfo()).setDataType(XSchema.TIME_INSTANT);
      ((ComboBoxVSAssemblyInfo) cb.getInfo()).setValues(new Object[] { t0, t5 });
      RadioButtonVSAssembly rb = new RadioButtonVSAssembly(vs, "RB");
      ((RadioButtonVSAssemblyInfo) rb.getInfo()).setDataType(XSchema.TIME_INSTANT);
      ((RadioButtonVSAssemblyInfo) rb.getInfo()).setValues(new Object[] { t0, t5 });
      CheckBoxVSAssembly ck = new CheckBoxVSAssembly(vs, "CK");
      ((CheckBoxVSAssemblyInfo) ck.getInfo()).setDataType(XSchema.TIME_INSTANT);
      ((CheckBoxVSAssemblyInfo) ck.getInfo()).setValues(new Object[] { t0, t5 });

      for(VSAssembly assembly : new VSAssembly[] { cb, rb, ck }) {
         vs.addAssembly(assembly);
      }

      return vs;
   }
}
