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
import inetsoft.uql.viewsheet.*;
import inetsoft.web.json.ThirdPartySupportModule;
import inetsoft.web.json.TimestampMillisSerializer;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.sql.Timestamp;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #83267: timestamp items of a combo box, radio button and check box that differ only by
 * the milliseconds must stay distinguishable through serialization, parsing and validation.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ListInputTimestampMillisTest {
   private final Timestamp t0 = Timestamp.valueOf("2020-03-01 00:00:00.000");
   private final Timestamp t5 = Timestamp.valueOf("2020-03-01 00:00:00.500");

   public static class Holder {
      @JsonSerialize(contentUsing = TimestampMillisSerializer.class)
      public Object[] values;
      @JsonSerialize(using = TimestampMillisSerializer.class)
      public Object single;
   }

   @Test
   void serializerKeepsMillisOnlyWhenNonZero() throws Exception {
      ObjectMapper mapper = new ObjectMapper().registerModule(new ThirdPartySupportModule());
      Holder holder = new Holder();
      holder.values = new Object[] { t0, t5, "abc", 5, null };
      holder.single = t5;

      String json = mapper.writeValueAsString(holder);
      assertEquals("{\"values\":[\"2020-03-01 00:00:00\",\"2020-03-01 00:00:00.500\"," +
                   "\"abc\",5,null],\"single\":\"2020-03-01 00:00:00.500\"}", json);

      holder.single = t0;
      assertTrue(mapper.writeValueAsString(holder).endsWith("\"single\":\"2020-03-01 00:00:00\"}"));
   }

   @Test
   void inputDataParsesMillisAndWholeSeconds() {
      assertEquals(t5, ListInputVSAssemblyInfo.getInputData(XSchema.TIME_INSTANT,
                                                            "2020-03-01 00:00:00.500"));
      assertEquals(t0, ListInputVSAssemblyInfo.getInputData(XSchema.TIME_INSTANT,
                                                            "2020-03-01 00:00:00"));
   }

   @Test
   void comboBoxKeepsSecondItem() {
      ComboBoxVSAssemblyInfo info = new ComboBoxVSAssemblyInfo();
      info.setDataType(XSchema.TIME_INSTANT);
      info.setValues(new Object[] { t0, t5 });
      info.setSelectedObject(t5);
      info.validate();
      assertEquals(500, ((Timestamp) info.getSelectedObject()).getTime() % 1000);
   }

   @Test
   void comboBoxSelectionNotResetByDefaultWithoutMillis() {
      ComboBoxVSAssemblyInfo info = new ComboBoxVSAssemblyInfo();
      info.setDataType(XSchema.TIME_INSTANT);
      info.setValues(new Object[] { t0, t5 });
      info.setDefaultValue("2020-03-01 00:00:00");
      info.setSelectedObject(t5);
      assertEquals(t5, info.getSelectedObject());
   }

   @Test
   void radioButtonKeepsSecondItem() {
      RadioButtonVSAssemblyInfo info = new RadioButtonVSAssemblyInfo();
      info.setDataType(XSchema.TIME_INSTANT);
      info.setValues(new Object[] { t0, t5 });
      info.setSelectedObject(t5);
      info.validate();
      assertEquals(t5, info.getSelectedObject());
   }

   @Test
   void checkBoxKeepsBothItems() {
      CheckBoxVSAssemblyInfo info = new CheckBoxVSAssemblyInfo();
      info.setDataType(XSchema.TIME_INSTANT);
      info.setValues(new Object[] { t0, t5 });
      info.setSelectedObjects(new Object[] { t5 });
      info.validate();
      assertArrayEquals(new Object[] { t5 }, info.getSelectedObjects());
      info.setSelectedObjects(new Object[] { t5, t0 });
      info.validate();
      assertArrayEquals(new Object[] { t5, t0 }, info.getSelectedObjects());
   }

   @Test
   void labelsFollowExactValue() {
      CheckBoxVSAssemblyInfo info = new CheckBoxVSAssemblyInfo();
      info.setDataType(XSchema.TIME_INSTANT);
      info.setValues(new Object[] { t0, t5 });
      info.setLabels(new String[] { "a", "b" });
      info.setSelectedObjects(new Object[] { t5 });
      assertArrayEquals(new String[] { "b" }, info.getSelectedLabels());
   }
}
