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
import java.util.Locale;
import java.util.Objects;

/**
 * A trend run: a small line, area or bars over the points of its host. The points are the
 * host's and never stored here.
 */
public class TrendRun extends TitleRun {
   /**
    * What the points are drawn as.
    */
   public enum Type {
      LINE, AREA, BARS;

      /**
       * The lower-case name written to XML.
       */
      public String getName() {
         return name().toLowerCase(Locale.ROOT);
      }

      /**
       * @return the type of the name, or AREA for an unknown name.
       */
      public static Type of(String name) {
         for(Type type : values()) {
            if(type.getName().equals(name)) {
               return type;
            }
         }

         return AREA;
      }
   }

   /**
    * The width of a trend that takes the rest of its line.
    */
   public static final int FILL = 0;
   /**
    * The narrowest a trend that takes the rest of its line is drawn.
    */
   public static final int FILL_MIN_WIDTH = 40;
   /**
    * The width a trend gets when it is switched to a fixed width.
    */
   public static final int DEFAULT_FIXED_WIDTH = 96;
   public static final int MIN_FIXED_WIDTH = 24;
   public static final int MAX_FIXED_WIDTH = 1000;
   public static final int DEFAULT_HEIGHT = 32;
   public static final int MIN_HEIGHT = 12;
   public static final int MAX_HEIGHT = 200;

   /**
    * @param type the type, or null for AREA.
    */
   public TrendRun(String id, Type type) {
      setId(id);
      setType(type);
   }

   public Type getType() {
      return type;
   }

   public void setType(Type type) {
      this.type = type == null ? Type.AREA : type;
   }

   /**
    * @return true to mark the last point; bars ignore it.
    */
   public boolean isEndDot() {
      return endDot;
   }

   public void setEndDot(boolean endDot) {
      this.endDot = endDot;
   }

   /**
    * @return the fixed width in px, or FILL for a trend that takes the rest of its line.
    */
   public int getWidth() {
      return width;
   }

   /**
    * Sets the fixed width; 0 or less is FILL, anything else is kept within the fixed range.
    */
   public void setWidth(int width) {
      this.width = width <= 0 ? FILL :
         Math.max(MIN_FIXED_WIDTH, Math.min(MAX_FIXED_WIDTH, width));
   }

   /**
    * @return true if the trend takes the rest of its line.
    */
   public boolean isFill() {
      return width == FILL;
   }

   public int getHeight() {
      return height;
   }

   /**
    * Sets the height, kept within the height range.
    */
   public void setHeight(int height) {
      this.height = Math.max(MIN_HEIGHT, Math.min(MAX_HEIGHT, height));
   }

   /**
    * Sets the ink; a series colour is dropped.
    */
   @Override
   public void setForeground(RunColor foreground) {
      super.setForeground(withoutSeries(foreground));
   }

   /**
    * @return true if a script hid the run; without enough points a trend draws nothing anyway.
    */
   @Override
   public boolean isHidden() {
      return isScriptHidden();
   }

   @Override
   protected void writeKindAttributes(PrintWriter writer) {
      writer.print(" type=\"" + type.getName() + "\"");

      if(!endDot) {
         writer.print(" endDot=\"false\"");
      }

      if(width != FILL) {
         writer.print(" width=\"" + width + "\"");
      }

      if(height != DEFAULT_HEIGHT) {
         writer.print(" height=\"" + height + "\"");
      }
   }

   @Override
   public void writeXML(PrintWriter writer) {
      writer.print("<trend");
      writeCommonAttributes(writer);
      writer.print(">");
      writeDriver(writer);
      writeTrailingChildren(writer);
      writer.println("</trend>");
   }

   @Override
   void parseXML(Element elem) throws Exception {
      parseCommonAttributes(elem);
      setForeground(getForeground());
      type = Type.of(Tool.getAttribute(elem, "type"));
      endDot = !"false".equals(Tool.getAttribute(elem, "endDot"));
      setWidth(parseInt(Tool.getAttribute(elem, "width"), FILL));
      setHeight(parseInt(Tool.getAttribute(elem, "height"), DEFAULT_HEIGHT));
      parseDriver(elem);
   }

   @Override
   public TrendRun clone() {
      return (TrendRun) super.clone();
   }

   @Override
   public boolean equals(Object obj) {
      if(!super.equals(obj)) {
         return false;
      }

      TrendRun run = (TrendRun) obj;
      return type == run.type && endDot == run.endDot && width == run.width &&
         height == run.height;
   }

   @Override
   public int hashCode() {
      return Objects.hash(super.hashCode(), type, endDot, width, height);
   }

   @Override
   String getNamePrefix() {
      return "trend";
   }

   private Type type;
   private boolean endDot = true;
   private int width = FILL;
   private int height = DEFAULT_HEIGHT;
}
