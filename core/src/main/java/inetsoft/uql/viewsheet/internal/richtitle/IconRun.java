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
package inetsoft.uql.viewsheet.internal.richtitle;

import inetsoft.util.Tool;
import org.w3c.dom.Element;

import java.io.PrintWriter;
import java.util.Objects;

/**
 * An icon run: a silent icon of the closed list, alone or in a tinted circle.
 */
public class IconRun extends TitleRun {
   public static final int DEFAULT_SIZE = 16;
   public static final int MIN_SIZE = 8;
   public static final int MAX_SIZE = 64;

   /**
    * @param iconName a name of {@link IconShape}; an unknown one is kept and draws nothing.
    */
   public IconRun(String id, String iconName) {
      setId(id);
      setIconName(iconName);
   }

   /**
    * @return the stored name, which may be unknown, never null.
    */
   public String getIconName() {
      return iconName;
   }

   public void setIconName(String iconName) {
      this.iconName = iconName == null ? "" : iconName;
   }

   /**
    * @return the icon, or null when the name is unknown.
    */
   public IconShape getIcon() {
      return IconShape.of(iconName);
   }

   /**
    * @return the glyph's size in px, without the circle.
    */
   public int getSize() {
      return size;
   }

   /**
    * Sets the glyph's size, kept within the size range.
    */
   public void setSize(int size) {
      this.size = Math.max(MIN_SIZE, Math.min(MAX_SIZE, size));
   }

   public boolean isCircle() {
      return circle;
   }

   public void setCircle(boolean circle) {
      this.circle = circle;
   }

   /**
    * Sets the ink; a series colour is dropped.
    */
   @Override
   public void setForeground(RunColor foreground) {
      super.setForeground(withoutSeries(foreground));
   }

   /**
    * @return true if a script hid the run, or if hidden when empty and its driver is set and
    *         empty; an icon without a driver has nothing that can be empty.
    */
   @Override
   public boolean isHidden() {
      return isScriptHidden() ||
         isHideWhenEmpty() && hasDriver() && isEmptyValue(getDriverValue());
   }

   @Override
   protected void writeKindAttributes(PrintWriter writer) {
      writer.print(" icon=\"" + Tool.escape(Tool.replaceXMLIllegalChars(iconName)) + "\"");

      if(size != DEFAULT_SIZE) {
         writer.print(" size=\"" + size + "\"");
      }

      if(circle) {
         writer.print(" circle=\"true\"");
      }
   }

   @Override
   public void writeXML(PrintWriter writer) {
      writer.print("<icon");
      writeCommonAttributes(writer);
      writer.print(">");
      writeDriver(writer);
      writeTrailingChildren(writer);
      writer.println("</icon>");
   }

   @Override
   void parseXML(Element elem) throws Exception {
      parseCommonAttributes(elem);
      setForeground(getForeground());
      setIconName(Tool.getAttribute(elem, "icon"));
      setSize(parseInt(Tool.getAttribute(elem, "size"), DEFAULT_SIZE));
      circle = "true".equals(Tool.getAttribute(elem, "circle"));
      parseDriver(elem);
   }

   @Override
   public IconRun clone() {
      return (IconRun) super.clone();
   }

   @Override
   public boolean equals(Object obj) {
      if(!super.equals(obj)) {
         return false;
      }

      IconRun run = (IconRun) obj;
      return iconName.equals(run.iconName) && size == run.size && circle == run.circle;
   }

   @Override
   public int hashCode() {
      return Objects.hash(super.hashCode(), iconName, size, circle);
   }

   @Override
   String getNamePrefix() {
      return "icon";
   }

   private String iconName;
   private int size = DEFAULT_SIZE;
   private boolean circle;
}
