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
package inetsoft.report.gui.viewsheet;

import inetsoft.test.*;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.internal.*;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Bug #85402: the exported image of a combo box, check box and radio button shows the selected
 * item, not another item that rounds to the same Double.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ListInputPainterPrecisionTest {
   private static final String[] TEXT = {
      "9007199254740991.5", "9007199254740992.0", "9007199254740992.5",
      "9007199254740993.0", "9007199254740994.5"
   };

   private static Object[] items() {
      Object[] items = new Object[TEXT.length];

      for(int i = 0; i < TEXT.length; i++) {
         items[i] = new BigDecimal(TEXT[i]);
      }

      return items;
   }

   private static <T extends ListInputVSAssemblyInfo> T init(T info) {
      info.setDataType(XSchema.DOUBLE);
      info.setValues(items());
      info.setLabels(TEXT.clone());
      return info;
   }

   @Test
   void comboBoxPaintsTheSelectedLabel() {
      for(int i = 0; i < TEXT.length; i++) {
         ComboBoxVSAssemblyInfo info = init(new ComboBoxVSAssemblyInfo());
         info.setSelectedObject(new BigDecimal(TEXT[i]));
         assertEquals(TEXT[i], VSComboBox.getDisplayLabel(info));
      }
   }

   @Test
   void onlyTheSelectedRadioButtonIsPainted() {
      for(int i = 0; i < TEXT.length; i++) {
         RadioButtonVSAssemblyInfo info = init(new RadioButtonVSAssemblyInfo());
         info.setSelectedObject(new BigDecimal(TEXT[i]));

         for(int j = 0; j < TEXT.length; j++) {
            assertEquals(i == j, VSRadioButton.isSelected(info, j), TEXT[i] + " / " + TEXT[j]);
         }
      }
   }

   @Test
   void onlyTheCheckedBoxesArePainted() {
      CheckBoxVSAssemblyInfo info = init(new CheckBoxVSAssemblyInfo());
      info.setSelectedObjects(new Object[] { new BigDecimal(TEXT[1]), new BigDecimal(TEXT[3]) });

      for(int j = 0; j < TEXT.length; j++) {
         assertEquals(j == 1 || j == 3, VSCheckBox.isSelected(info, j), TEXT[j]);
      }
   }
}
