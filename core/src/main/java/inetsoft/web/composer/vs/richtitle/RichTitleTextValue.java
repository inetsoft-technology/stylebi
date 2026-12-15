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
package inetsoft.web.composer.vs.richtitle;

import java.io.Serializable;

/**
 * An output bound to one aggregate value, as the dialog's Text value menu lists it.
 */
public class RichTitleTextValue implements Serializable {
   public RichTitleTextValue() {
   }

   public RichTitleTextValue(String name, String label, boolean hidden) {
      this.name = name;
      this.label = label;
      this.hidden = hidden;
   }

   /**
    * @return the assembly name.
    */
   public String getName() {
      return name;
   }

   public void setName(String name) {
      this.name = name;
   }

   /**
    * @return the binding, such as Sum(Amount).
    */
   public String getLabel() {
      return label;
   }

   public void setLabel(String label) {
      this.label = label;
   }

   /**
    * @return true if the assembly is hidden at design time.
    */
   public boolean isHidden() {
      return hidden;
   }

   public void setHidden(boolean hidden) {
      this.hidden = hidden;
   }

   private String name;
   private String label;
   private boolean hidden;
}
