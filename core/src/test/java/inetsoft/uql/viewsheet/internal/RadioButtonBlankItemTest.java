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
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.RadioButtonVSAssembly;
import inetsoft.uql.viewsheet.Viewsheet;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #83665: the blank item of a boolean radio button reverted to the first value on validate,
 * and published "" (which a condition turns into false) instead of null.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class RadioButtonBlankItemTest {
   private static RadioButtonVSAssemblyInfo create(String type, Object... values) {
      RadioButtonVSAssemblyInfo info = new RadioButtonVSAssemblyInfo();
      info.setDataType(type);
      info.setValues(values);
      return info;
   }

   private static Object[] booleanList() {
      return new Object[] { Boolean.FALSE, Boolean.TRUE, null };
   }

   @Test
   void booleanBlankSurvivesRepeatedValidate() {
      for(Object selected : new Object[] { "", null }) {
         RadioButtonVSAssemblyInfo info = create(XSchema.BOOLEAN, booleanList());
         info.setSelectedObject(selected);

         for(int i = 0; i < 3; i++) {
            info.validate();
            assertEquals("", info.getSelectedObject(), "selected=" + selected + " round " + i);
         }

         info.setValues(booleanList());
         assertEquals("", info.getSelectedObject());
      }
   }

   @Test
   void booleanBlankPublishesNull() {
      RadioButtonVSAssemblyInfo info = create(XSchema.BOOLEAN, booleanList());
      info.setSelectedObject("");
      info.validate();
      assertEquals("", info.getSelectedObject());
      assertNull(info.getSelectedDataObject());

      Viewsheet vs = new Viewsheet();
      RadioButtonVSAssembly radio = new RadioButtonVSAssembly(vs, "RadioButton1");
      radio.setDataType(XSchema.BOOLEAN);
      radio.setSelectedObject("");
      assertNull(radio.getSelectedDataObject());
   }

   @Test
   void booleanRealValuesUnchanged() {
      RadioButtonVSAssemblyInfo info = create(XSchema.BOOLEAN, booleanList());
      info.setSelectedObject(Boolean.TRUE);
      info.validate();
      info.validate();
      assertEquals(Boolean.TRUE, info.getSelectedObject());
      assertEquals(Boolean.TRUE, info.getSelectedDataObject());

      info.setSelectedObject(Boolean.FALSE);
      info.validate();
      assertEquals(Boolean.FALSE, info.getSelectedDataObject());
   }

   @Test
   void booleanWithoutBlankItemStillFallsBackToFirst() {
      RadioButtonVSAssemblyInfo info = create(XSchema.BOOLEAN, Boolean.FALSE, Boolean.TRUE);
      info.setSelectedObject("");
      info.validate();
      assertEquals(Boolean.FALSE, info.getSelectedObject());
   }

   @Test
   void numberAndDateBlankUnchanged() {
      RadioButtonVSAssemblyInfo num = create(XSchema.INTEGER, 1, 2, null);
      num.setSelectedObject(null);
      num.validate();
      num.validate();
      assertNull(num.getSelectedObject());
      assertNull(num.getSelectedDataObject());
      num.setSelectedObject(2);
      num.validate();
      assertEquals(2, num.getSelectedObject());
      assertEquals(2, num.getSelectedDataObject());

      RadioButtonVSAssemblyInfo date = create(XSchema.DATE,
         java.sql.Date.valueOf("2020-01-01"), null);
      date.setSelectedObject(null);
      date.validate();
      date.validate();
      assertNull(date.getSelectedObject());
      assertNull(date.getSelectedDataObject());
   }

   @Test
   void stringBlankKeepsBlank() {
      RadioButtonVSAssemblyInfo info = create(XSchema.STRING, "a", "b", "");
      info.setSelectedObject("");
      info.validate();
      info.validate();
      assertEquals("", info.getSelectedObject());
      assertEquals("", info.getSelectedDataObject());
   }
}
