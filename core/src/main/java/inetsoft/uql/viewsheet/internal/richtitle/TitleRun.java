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

import inetsoft.report.StyleFont;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.DynamicValue;
import inetsoft.uql.viewsheet.DynamicValue2;
import inetsoft.util.Tool;
import org.w3c.dom.Element;

import java.awt.Font;
import java.io.PrintWriter;
import java.io.Serializable;
import java.util.List;
import java.util.Objects;

/**
 * A run of content inside a cell of a rich title.
 */
public abstract class TitleRun implements Cloneable, Serializable {
   public String getId() {
      return id;
   }

   public void setId(String id) {
      this.id = id;
   }

   /**
    * @return the font, or null to inherit.
    */
   public Font getFont() {
      return font;
   }

   public void setFont(Font font) {
      this.font = font;
   }

   /**
    * @return the foreground, or null to inherit.
    */
   public RunColor getForeground() {
      return foreground;
   }

   public void setForeground(RunColor foreground) {
      this.foreground = foreground;
   }

   public boolean isBreakBefore() {
      return breakBefore;
   }

   public void setBreakBefore(boolean breakBefore) {
      this.breakBefore = breakBefore;
   }

   /**
    * @return the driver, or null to use the run's value (a symbol has no value).
    */
   public DynamicValue2 getDriver() {
      return driver;
   }

   /**
    * Sets the driver's design value; null or empty clears it.
    */
   public void setDriver(String value) {
      driver = value == null || value.isEmpty() ? null : new DynamicValue2(value, XSchema.STRING);
   }

   /**
    * @return true if the driver is set and its design value is not empty.
    */
   protected boolean hasDriver() {
      return driverValue() != null;
   }

   /**
    * @return the run's dynamic values, ending with the driver when set.
    */
   public List<DynamicValue> getDynamicValues() {
      return hasDriver() ? List.of(driver) : List.of();
   }

   public void resetRuntimeValues() {
      if(driver != null) {
         driver.setRValue(null);
      }
   }

   public abstract void writeXML(PrintWriter writer);

   abstract void parseXML(Element elem) throws Exception;

   /**
    * Parses a run element.
    * @return the run, or null for an unknown tag.
    */
   public static TitleRun parse(Element elem) throws Exception {
      TitleRun run;

      switch(elem.getTagName()) {
      case "text":
         run = new TextRun(null, null);
         break;
      case "symbol":
         run = new SymbolRun(null, null);
         break;
      case "badge":
         run = new BadgeRun(null, null);
         break;
      default:
         return null;
      }

      run.parseXML(elem);
      return run;
   }

   /**
    * Writes the attributes shared by every run, each only when not default.
    */
   protected void writeCommonAttributes(PrintWriter writer) {
      writer.print(" id=\"" + Tool.escape(id) + "\"");
      writeKindAttributes(writer);

      if(font != null) {
         writer.print(" font=\"" + Tool.escape(StyleFont.toString(font)) + "\"");
      }

      if(foreground != null) {
         writer.print(" fg=\"" + foreground.toAttribute() + "\"");
      }

      if(breakBefore) {
         writer.print(" breakBefore=\"true\"");
      }
   }

   /**
    * Writes the attributes of the run's kind, right after its id, each only when not default.
    */
   protected void writeKindAttributes(PrintWriter writer) {
   }

   protected void parseCommonAttributes(Element elem) {
      id = Tool.getAttribute(elem, "id");
      font = StyleFont.decode(Tool.getAttribute(elem, "font"));
      foreground = RunColor.parse(Tool.getAttribute(elem, "fg"));
      breakBefore = "true".equals(Tool.getAttribute(elem, "breakBefore"));
   }

   /**
    * Writes the driver child, only when set; it follows the run's other children.
    */
   protected void writeDriver(PrintWriter writer) {
      if(hasDriver()) {
         writer.print("<driver><![CDATA[" + Tool.cdataText(driverValue()) + "]]></driver>");
      }
   }

   protected void parseDriver(Element elem) {
      setDriver(Tool.getChildValueByTagName(elem, "driver"));
   }

   // the driver's design value, null when unset or empty
   private String driverValue() {
      String text = driver == null ? null : driver.getDValue();
      return text == null || text.isEmpty() ? null : text;
   }

   @Override
   public TitleRun clone() {
      try {
         TitleRun copy = (TitleRun) super.clone();
         copy.driver = driver == null ? null : (DynamicValue2) driver.clone();
         return copy;
      }
      catch(CloneNotSupportedException ex) {
         throw new IllegalStateException(ex);
      }
   }

   @Override
   public boolean equals(Object obj) {
      if(obj == null || getClass() != obj.getClass()) {
         return false;
      }

      TitleRun run = (TitleRun) obj;

      // StyleFont.toString may rewrite a default family, so compare the encoded form
      return Objects.equals(id, run.id) && breakBefore == run.breakBefore &&
         Objects.equals(foreground, run.foreground) &&
         Objects.equals(font == null ? null : StyleFont.toString(font),
                        run.font == null ? null : StyleFont.toString(run.font)) &&
         Objects.equals(driverValue(), run.driverValue());
   }

   @Override
   public int hashCode() {
      return Objects.hash(id, breakBefore, foreground,
                          font == null ? null : StyleFont.toString(font), driverValue());
   }

   private String id;
   private Font font;
   private RunColor foreground;
   private boolean breakBefore;
   private DynamicValue2 driver;
}
