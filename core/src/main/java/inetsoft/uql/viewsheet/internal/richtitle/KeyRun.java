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

import org.w3c.dom.Element;

import java.io.PrintWriter;

/**
 * A key run: the chart's colour legend, drawn as one line of swatches and labels.
 */
public class KeyRun extends TitleRun {
   public KeyRun(String id) {
      setId(id);
   }

   // a key has no driver
   @Override
   public void setDriver(String value) {
   }

   // a key is never hidden when empty
   @Override
   public void setHideWhenEmpty(boolean hideWhenEmpty) {
   }

   // a key has no rules
   @Override
   public void setHighlightGroup(RunHighlightGroup highlightGroup) {
   }

   @Override
   public void writeXML(PrintWriter writer) {
      writer.print("<key");
      writeCommonAttributes(writer);
      writer.println("/>");
   }

   @Override
   void parseXML(Element elem) throws Exception {
      parseCommonAttributes(elem);
      super.setHideWhenEmpty(false);
      super.setHighlightGroup(null);
   }

   @Override
   public KeyRun clone() {
      return (KeyRun) super.clone();
   }

   @Override
   String getNamePrefix() {
      return "legend";
   }

   // a key has no driver
   @Override
   void applyScript(TitleProperty prop, Object value) {
      if(prop != TitleProperty.DRIVER) {
         super.applyScript(prop, value);
      }
   }
}
