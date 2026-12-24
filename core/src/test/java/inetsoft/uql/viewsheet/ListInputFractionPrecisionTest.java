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

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import inetsoft.test.*;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.util.Tool;
import inetsoft.web.json.ThirdPartySupportModule;
import inetsoft.web.json.TimestampMillisSerializer;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.io.*;
import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #85402: the items of a double typed combo box, radio button and check box on a
 * DECIMAL(21,1) column around 2^53 must stay distinct on the server, on the client and in the
 * saved state, and each must select only itself.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ListInputFractionPrecisionTest {
   private static final String[] TEXT = {
      "-9007199254740994.5", "5.5", "9007199254740991.5", "9007199254740992.0",
      "9007199254740992.5", "9007199254740993.0", "9007199254740994.5"
   };

   public static class Holder {
      @JsonSerialize(contentUsing = TimestampMillisSerializer.class)
      public Object[] values;
   }

   private static Object[] items() {
      Object[] items = new Object[TEXT.length];

      for(int i = 0; i < TEXT.length; i++) {
         // as the query returns them: an exact BigDecimal, a Double where a double holds it
         items[i] = i == 1 ? (Object) 5.5 : new BigDecimal(TEXT[i]);
      }

      return items;
   }

   private static Object input(String text) {
      return ListInputVSAssemblyInfo.getInputData(XSchema.DOUBLE, text);
   }

   private static void assertItem(int i, Object value) {
      assertNotNull(value, TEXT[i]);
      assertEquals(0, new BigDecimal(value.toString()).compareTo(new BigDecimal(TEXT[i])),
                   TEXT[i] + " selected " + value);
   }

   @Test
   void clientReceivesDistinctExactItems() throws Exception {
      Holder holder = new Holder();
      holder.values = items();
      ComboBoxVSAssemblyInfo info = new ComboBoxVSAssemblyInfo();
      info.setDataType(XSchema.DOUBLE);
      info.setValues(holder.values);

      String json = new ObjectMapper().registerModule(new ThirdPartySupportModule())
         .writeValueAsString(holder);

      assertEquals("{\"values\":[\"-9007199254740994.5\",5.5,\"9007199254740991.5\"," +
                      "\"9007199254740992\",\"9007199254740992.5\",\"9007199254740993\"," +
                      "\"9007199254740994.5\"]}", json);
   }

   @Test
   void comboAndRadioSelectExactlyTheClickedItem() {
      for(ListInputVSAssemblyInfo info : new ListInputVSAssemblyInfo[] {
         new ComboBoxVSAssemblyInfo(), new RadioButtonVSAssemblyInfo() })
      {
         info.setDataType(XSchema.DOUBLE);
         info.setValues(items());

         for(int i = 0; i < TEXT.length; i++) {
            // the client sends back the string (or the number) it was given
            String sent = i == 3 ? "9007199254740992" : i == 5 ? "9007199254740993" : TEXT[i];
            ((InputVSAssemblyInfo) info).setSelectedObject(input(sent));
            info.validate();
            assertItem(i, info.getSelectedObject());
         }
      }
   }

   @Test
   void checkBoxKeepsExactlyTheCheckedItems() {
      CheckBoxVSAssemblyInfo info = new CheckBoxVSAssemblyInfo();
      info.setDataType(XSchema.DOUBLE);
      info.setValues(items());
      info.setSelectedObjects(new Object[] {
         input("9007199254740991.5"), input("9007199254740992"), input("9007199254740992.5") });
      info.validate();

      Object[] selected = info.getSelectedObjects();
      assertEquals(3, selected.length);
      assertItem(2, selected[0]);
      assertItem(3, selected[1]);
      assertItem(4, selected[2]);
   }

   // a selection saved by the old server is the rounded Double 2^53: it is the item 2^53
   @Test
   void oldRoundedSelectionSelectsTheItemWithThatValue() {
      ComboBoxVSAssemblyInfo info = new ComboBoxVSAssemblyInfo();
      info.setDataType(XSchema.DOUBLE);
      info.setValues(items());
      info.setSelectedObject(InputVSAssemblyInfo.getPersistentData(
         XSchema.DOUBLE, "9.007199254740992E15", false));
      info.validate();
      assertItem(3, info.getSelectedObject());
   }

   @Test
   void bookmarkStateKeepsExactSelection() throws Exception {
      for(int i : new int[] { 0, 2, 4, 5, 6 }) {
         Viewsheet vs0 = build();
         Object item = items()[i];
         ((ComboBoxVSAssembly) vs0.getAssembly("CB")).setSelectedObject(item);
         ((RadioButtonVSAssembly) vs0.getAssembly("RB")).setSelectedObject(item);
         ((CheckBoxVSAssembly) vs0.getAssembly("CK")).setSelectedObjects(new Object[] { item });
         StringWriter buf = new StringWriter();
         PrintWriter writer = new PrintWriter(buf);
         vs0.writeState(writer, false);
         writer.flush();

         Viewsheet vs = build();
         vs.parseState(Tool.parseXML(new StringReader(buf.toString())).getDocumentElement(), true);

         assertItem(i, ((ComboBoxVSAssembly) vs.getAssembly("CB")).getSelectedObject());
         assertItem(i, ((RadioButtonVSAssembly) vs.getAssembly("RB")).getSelectedObject());
         Object[] checked = ((CheckBoxVSAssembly) vs.getAssembly("CK")).getSelectedObjects();
         assertEquals(1, checked.length);
         assertItem(i, checked[0]);
      }
   }

   @Test
   void savedXmlKeepsExactItemsAndSelection() throws Exception {
      ComboBoxVSAssemblyInfo info = new ComboBoxVSAssemblyInfo();
      info.setDataType(XSchema.DOUBLE);
      info.setValues(items());
      info.setSelectedObject(items()[5]);

      StringWriter buf = new StringWriter();
      PrintWriter writer = new PrintWriter(buf);
      info.writeXML(writer);
      writer.flush();

      ComboBoxVSAssemblyInfo info2 = new ComboBoxVSAssemblyInfo();
      info2.parseXML(Tool.parseXML(new StringReader(buf.toString())).getDocumentElement());

      Object[] values = info2.getValues();

      for(int i = 0; i < TEXT.length; i++) {
         assertItem(i, values[i]);
      }

      assertItem(5, info2.getSelectedObject());
   }

   private Viewsheet build() {
      Viewsheet vs = new Viewsheet();
      ComboBoxVSAssembly cb = new ComboBoxVSAssembly(vs, "CB");
      ((ComboBoxVSAssemblyInfo) cb.getInfo()).setDataType(XSchema.DOUBLE);
      ((ComboBoxVSAssemblyInfo) cb.getInfo()).setValues(items());
      RadioButtonVSAssembly rb = new RadioButtonVSAssembly(vs, "RB");
      ((RadioButtonVSAssemblyInfo) rb.getInfo()).setDataType(XSchema.DOUBLE);
      ((RadioButtonVSAssemblyInfo) rb.getInfo()).setValues(items());
      CheckBoxVSAssembly ck = new CheckBoxVSAssembly(vs, "CK");
      ((CheckBoxVSAssemblyInfo) ck.getInfo()).setDataType(XSchema.DOUBLE);
      ((CheckBoxVSAssemblyInfo) ck.getInfo()).setValues(items());

      for(VSAssembly assembly : new VSAssembly[] { cb, rb, ck }) {
         vs.addAssembly(assembly);
      }

      return vs;
   }
}
