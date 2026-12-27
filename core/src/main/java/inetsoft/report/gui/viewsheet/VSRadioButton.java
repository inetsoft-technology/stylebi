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
package inetsoft.report.gui.viewsheet;

import inetsoft.uql.viewsheet.VSCompositeFormat;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.uql.viewsheet.internal.RadioButtonVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.ListInputVSAssemblyInfo;
import inetsoft.util.Tool;

import javax.swing.*;
import java.awt.*;

/**
 * VSRadioButtonGroup component for view sheet.
 *
 * @version 8.5, 7/27/2006
 * @author InetSoft Technology Corp
 */
public class VSRadioButton extends VSCompound {
   /**
    * Constructor.
    */
   public VSRadioButton(Viewsheet vs) {
      super(vs);
   }

   /**
    * Check if the item at the index is painted as selected.
    */
   static boolean isSelected(RadioButtonVSAssemblyInfo info, int index) {
      Object obj = ListInputVSAssemblyInfo.getInputData(info.getDataType(),
                                                        info.getValues()[index]);
      return Tool.equals(obj, info.getSelectedObject());
   }

   /**
    * Create JRadioButton.
    */
   @Override
   public JComponent createComponent(int index) {
      RadioButtonVSAssemblyInfo info = (RadioButtonVSAssemblyInfo) getAssemblyInfo();
      String icon = isSelected(info, index) ? "selectedUpIcon" : "upIcon";
      Image img = getTheme().getImage("s|RadioButton", icon, -1, -1);

      JLabel com = new JLabel() {
         @Override
         public GraphicsConfiguration getGraphicsConfiguration() {
            GraphicsConfiguration gc = null;

            try {
               gc = super.getGraphicsConfiguration();

               return gc != null ? gc : GraphicsEnvironment.
                  getLocalGraphicsEnvironment().getDefaultScreenDevice().
                     getDefaultConfiguration();
            }
            catch(Exception ex) {
               return gc;
            }
         }
      };

      com.setOpaque(false);
      com.setIcon(new ImageIcon(img));

      VSCompositeFormat[] vsformats = info.getFormats();
      VSCompositeFormat format = null;

      if(vsformats != null && vsformats.length > 0) {
         format = vsformats[0];
      }

      if(format != null && format.getFont() != null) {
         com.setFont(format.getFont());
      }

      if(format != null && format.getForeground() != null) {
         com.setForeground(format.getForeground());
      }

      return com;
   }
}
