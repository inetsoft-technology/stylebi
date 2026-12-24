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

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import inetsoft.test.*;
import inetsoft.uql.schema.XSchema;
import inetsoft.web.json.ThirdPartySupportModule;
import inetsoft.web.json.TimestampMillisSerializer;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.math.BigDecimal;
import java.math.BigInteger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #83268: integral items that a JavaScript double cannot hold exactly must reach the client
 * as strings, and the string the client sends back must select the exact item.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ListInputLongPrecisionTest {
   private static final long P53 = 1L << 53;
   private final Object[] items = {
      P53, P53 + 1, P53 + 2, -(P53 + 1), Long.MAX_VALUE, 0L
   };

   public static class Holder {
      @JsonSerialize(contentUsing = TimestampMillisSerializer.class)
      public Object[] values;
      @JsonSerialize(using = TimestampMillisSerializer.class)
      public Object single;
   }

   private String json(Object... values) throws Exception {
      ObjectMapper mapper = new ObjectMapper().registerModule(new ThirdPartySupportModule());
      Holder holder = new Holder();
      holder.values = values;
      return mapper.writeValueAsString(holder);
   }

   @Test
   void serializerWritesUnsafeIntegralsAsStrings() throws Exception {
      assertEquals("{\"values\":[\"9007199254740992\",\"9007199254740993\"," +
                   "\"-9007199254740993\",\"9223372036854775807\",\"-9223372036854775808\"," +
                   "\"18446744073709551616\",\"9007199254740992\"],\"single\":null}",
                   json(P53, P53 + 1, -(P53 + 1), Long.MAX_VALUE, Long.MIN_VALUE,
                        new BigInteger("18446744073709551616"), new BigDecimal("9007199254740992")));
   }

   @Test
   void serializerKeepsSafeValuesAsNumbers() throws Exception {
      assertEquals("{\"values\":[9007199254740991,-9007199254740991,0,5,1.5," +
                   "\"abc\",null,\"9007199254740993.5\"],\"single\":null}",
                   json(P53 - 1, -(P53 - 1), 0L, 5, 1.5, "abc", null,
                        new BigDecimal("9007199254740993.5")));
   }

   @Test
   void singleValueIsSerializedLikeContent() throws Exception {
      ObjectMapper mapper = new ObjectMapper().registerModule(new ThirdPartySupportModule());
      Holder holder = new Holder();
      holder.single = P53 + 1;
      assertTrue(mapper.writeValueAsString(holder).endsWith("\"single\":\"9007199254740993\"}"));
      holder.single = 7L;
      assertTrue(mapper.writeValueAsString(holder).endsWith("\"single\":7}"));
   }

   @Test
   void comboBoxSelectsExactItemFromString() {
      for(Object item : items) {
         ComboBoxVSAssemblyInfo info = new ComboBoxVSAssemblyInfo();
         info.setDataType(XSchema.LONG);
         info.setValues(items.clone());
         info.setSelectedObject(ListInputVSAssemblyInfo.getInputData(XSchema.LONG, item.toString()));
         info.validate();
         assertEquals(item, info.getSelectedObject());
      }
   }

   /**
    * Bug #82378: a combo box on a double typed column (an Oracle NUMBER) keeps the items above
    * 2^53 exact, so ...992 and ...993 are two items and each selects only itself.
    */
   @Test
   void doubleTypedComboBoxKeepsBigItemsExact() throws Exception {
      Object[] data = {
         new BigDecimal("9007199254740992"), new BigDecimal("9007199254740993"),
         new BigDecimal("1152921504606846976"), 5.5, new BigDecimal("7") };
      ComboBoxVSAssemblyInfo info = new ComboBoxVSAssemblyInfo();
      info.setDataType(XSchema.DOUBLE);
      info.setValues(data.clone());

      assertEquals("{\"values\":[\"9007199254740992\",\"9007199254740993\"," +
                   "\"1152921504606846976\",5.5,7.0],\"single\":null}",
                   json(info.getValues()));

      for(String text : new String[] { "9007199254740992", "9007199254740993",
                                       "1152921504606846976" })
      {
         info.setSelectedObject(ListInputVSAssemblyInfo.getInputData(XSchema.DOUBLE, text));
         info.validate();
         assertEquals(text, new BigDecimal(info.getSelectedObject().toString()).toPlainString());
      }
   }

   @Test
   void radioButtonSelectsExactItemFromString() {
      for(Object item : items) {
         RadioButtonVSAssemblyInfo info = new RadioButtonVSAssemblyInfo();
         info.setDataType(XSchema.LONG);
         info.setValues(items.clone());
         info.setSelectedObject(ListInputVSAssemblyInfo.getInputData(XSchema.LONG, item.toString()));
         info.validate();
         assertEquals(item, info.getSelectedObject());
      }
   }

   @Test
   void checkBoxKeepsExactItemsFromStrings() {
      CheckBoxVSAssemblyInfo info = new CheckBoxVSAssemblyInfo();
      info.setDataType(XSchema.LONG);
      info.setValues(items.clone());
      info.setSelectedObjects(new Object[] {
         ListInputVSAssemblyInfo.getInputData(XSchema.LONG, "9007199254740993"),
         ListInputVSAssemblyInfo.getInputData(XSchema.LONG, "9223372036854775807"),
         ListInputVSAssemblyInfo.getInputData(XSchema.LONG, "0") });
      info.validate();
      assertArrayEquals(new Object[] { P53 + 1, Long.MAX_VALUE, 0L }, info.getSelectedObjects());
   }

   @Test
   void blankItemStaysSelected() {
      ComboBoxVSAssemblyInfo combo = new ComboBoxVSAssemblyInfo();
      combo.setDataType(XSchema.LONG);
      combo.setValues(new Object[] { 5L, "", P53 + 1 });
      combo.setSelectedObject("");
      combo.validate();
      assertEquals("", combo.getSelectedObject());

      // a radio button keeps its blank item as null, which is what the client sends back
      RadioButtonVSAssemblyInfo radio = new RadioButtonVSAssemblyInfo();
      radio.setDataType(XSchema.LONG);
      radio.setValues(new Object[] { 5L, "", P53 + 1 });
      radio.setSelectedObject(null);
      radio.validate();
      assertNull(radio.getSelectedObject());
   }
}
