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
package inetsoft.uql.viewsheet;

/**
 * SingleInputVSAssembly represents one single input assembly contained in a
 * <tt>Viewsheet</tt>.
 *
 * @version 8.5
 * @author InetSoft Technology Corp
 */
public interface SingleInputVSAssembly extends VSAssembly {
   /**
    * Get the selected object.
    * @return the object which is selected.
    */
   public Object getSelectedObject();

   /**
    * Get the selected value as data, i.e. the value to publish to variables, other data
    * consumers, shared filters and write-back. It differs from {@link #getSelectedObject()} only
    * when the display value has no data meaning (e.g. the blank item of a non-string combo box,
    * which is NULL).
    * @return the selected value for data use.
    */
   public default Object getSelectedDataObject() {
      return getSelectedObject();
   }

   /**
    * Set the selected object.
    * @param obj the specified object selected.
    * @return the hint to reset output data.
    */
   public int setSelectedObject(Object obj);
}
