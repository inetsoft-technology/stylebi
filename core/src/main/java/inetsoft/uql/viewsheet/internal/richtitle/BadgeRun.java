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

import inetsoft.uql.viewsheet.DynamicValue2;
import inetsoft.util.Tool;
import org.w3c.dom.Element;

import java.io.PrintWriter;
import java.util.Objects;

/**
 * A badge: a text value drawn in a pill, with an optional leading symbol. The inherited
 * foreground is the pill's text colour.
 */
public class BadgeRun extends TextRun {
   public BadgeRun(String id, String value) {
      super(id, value);
   }

   /**
    * @return the leading symbol, or null for none.
    */
   public SymbolShape getLeading() {
      return leading;
   }

   public void setLeading(SymbolShape leading) {
      this.leading = leading;
   }

   /**
    * @return the pill colour, or null for the default.
    */
   public RunColor getBackground() {
      return background;
   }

   public void setBackground(RunColor background) {
      this.background = background;
   }

   /**
    * @return the leading symbol to draw, AUTO resolved from the driver, or the value when
    * there is no driver; null without a leading symbol.
    */
   public SymbolShape leadingDirection() {
      if(leading == null) {
         return null;
      }

      DynamicValue2 source = hasDriver() ? getDriver() : getValue();
      return leading.resolve(source.getRuntimeValue(true));
   }

   @Override
   protected String getTagName() {
      return "badge";
   }

   @Override
   protected void writeKindAttributes(PrintWriter writer) {
      if(leading != null) {
         writer.print(" leading=\"" + leading.getName() + "\"");
      }

      if(background != null) {
         writer.print(" bg=\"" + background.toAttribute() + "\"");
      }
   }

   @Override
   void parseXML(Element elem) throws Exception {
      super.parseXML(elem);
      leading = SymbolShape.of(Tool.getAttribute(elem, "leading"), null);
      background = RunColor.parse(Tool.getAttribute(elem, "bg"));
   }

   @Override
   public BadgeRun clone() {
      return (BadgeRun) super.clone();
   }

   @Override
   public boolean equals(Object obj) {
      if(!super.equals(obj)) {
         return false;
      }

      BadgeRun run = (BadgeRun) obj;
      return leading == run.leading && Objects.equals(background, run.background);
   }

   @Override
   public int hashCode() {
      return Objects.hash(super.hashCode(), leading, background);
   }

   private SymbolShape leading;
   private RunColor background;
}
