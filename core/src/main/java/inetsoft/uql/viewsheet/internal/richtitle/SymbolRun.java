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
 * A symbol run: a fixed shape, or an auto shape that follows its driver.
 */
public class SymbolRun extends TitleRun {
   public SymbolRun(String id, SymbolShape shape) {
      setId(id);
      setShape(shape);
   }

   public SymbolShape getShape() {
      return shape;
   }

   /**
    * Sets the shape; null is AUTO.
    */
   public void setShape(SymbolShape shape) {
      this.shape = shape == null ? SymbolShape.AUTO : shape;
   }

   /**
    * @return the shape to draw, AUTO resolved from the driver's runtime value.
    */
   public SymbolShape direction() {
      return shape.resolve(hasDriver() ? getDriver().getRuntimeValue(true) : null);
   }

   @Override
   protected void writeKindAttributes(PrintWriter writer) {
      writer.print(" shape=\"" + shape.getName() + "\"");
   }

   @Override
   public void writeXML(PrintWriter writer) {
      writer.print("<symbol");
      writeCommonAttributes(writer);

      if(!hasDriver() && !hasTrailingChildren()) {
         writer.println("/>");
         return;
      }

      writer.println(">");
      writeDriver(writer);
      writeTrailingChildren(writer);
      writer.println("</symbol>");
   }

   @Override
   void parseXML(Element elem) throws Exception {
      parseCommonAttributes(elem);
      shape = SymbolShape.of(Tool.getAttribute(elem, "shape"), SymbolShape.AUTO);
      parseDriver(elem);
   }

   @Override
   public SymbolRun clone() {
      return (SymbolRun) super.clone();
   }

   @Override
   public boolean equals(Object obj) {
      return super.equals(obj) && shape == ((SymbolRun) obj).shape;
   }

   @Override
   public int hashCode() {
      return Objects.hash(super.hashCode(), shape);
   }

   private SymbolShape shape;
}
