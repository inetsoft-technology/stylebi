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

import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.DynamicValue;
import inetsoft.uql.viewsheet.DynamicValue2;
import inetsoft.util.Tool;
import org.w3c.dom.Element;

import java.io.PrintWriter;
import java.util.ArrayList;
import java.util.List;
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

   /**
    * @return the tooltip, or null when unset.
    */
   public DynamicValue2 getTooltip() {
      return tooltip;
   }

   /**
    * Sets the tooltip's design value; null or empty clears it.
    */
   public void setTooltipValue(String value) {
      tooltip = value == null || value.isEmpty() ? null : new DynamicValue2(value, XSchema.STRING);
   }

   /**
    * @return the tooltip's design value, or null when unset.
    */
   public String getTooltipValue() {
      return tooltip == null ? null : tooltip.getDValue();
   }

   /**
    * @return the tooltip's runtime value as text, or null.
    */
   public String getTooltipText() {
      Object value = tooltip == null ? null : tooltip.getRuntimeValue(true);
      return value == null ? null : value.toString();
   }

   /**
    * @return for an info symbol, true when its tooltip text is null or blank; otherwise the
    *         rule of every run.
    */
   @Override
   public boolean isHidden() {
      if(shape == SymbolShape.INFO && !isScriptHidden()) {
         String text = getTooltipText();
         return text == null || text.isBlank();
      }

      return super.isHidden();
   }

   @Override
   public List<DynamicValue> getDynamicValues() {
      List<DynamicValue> values = new ArrayList<>(super.getDynamicValues());

      if(tooltip != null) {
         values.add(tooltip);
      }

      return values;
   }

   @Override
   public void resetRuntimeValues() {
      super.resetRuntimeValues();

      if(tooltip != null) {
         tooltip.setRValue(null);
      }
   }

   @Override
   public void fillSample() {
      super.fillSample();

      if(tooltip != null) {
         tooltip.setRValue("0");
      }
   }

   @Override
   protected void writeKindAttributes(PrintWriter writer) {
      writer.print(" shape=\"" + shape.getName() + "\"");
   }

   @Override
   protected boolean hasTrailingChildren() {
      return tooltip != null || super.hasTrailingChildren();
   }

   @Override
   protected void writeTrailingChildren(PrintWriter writer) {
      if(tooltip != null) {
         writer.print("<tooltip><![CDATA[" + Tool.cdataText(tooltip.getDValue()) +
                      "]]></tooltip>");
      }

      super.writeTrailingChildren(writer);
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
      setTooltipValue(Tool.getChildValueByTagName(elem, "tooltip"));
   }

   @Override
   public SymbolRun clone() {
      SymbolRun copy = (SymbolRun) super.clone();
      copy.tooltip = tooltip == null ? null : (DynamicValue2) tooltip.clone();
      return copy;
   }

   @Override
   public boolean equals(Object obj) {
      return super.equals(obj) && shape == ((SymbolRun) obj).shape &&
         Objects.equals(getTooltipValue(), ((SymbolRun) obj).getTooltipValue());
   }

   @Override
   public int hashCode() {
      return Objects.hash(super.hashCode(), shape, getTooltipValue());
   }

   @Override
   String getNamePrefix() {
      return "symbol";
   }

   @Override
   void applyScript(TitleProperty prop, Object value) {
      super.applyScript(prop, value);

      if(prop == TitleProperty.SHAPE) {
         setShape((SymbolShape) value);
      }
      else if(prop == TitleProperty.TOOLTIP) {
         tooltip = scriptedValue(value);
      }
   }

   private SymbolShape shape;
   private DynamicValue2 tooltip;
}
