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
import inetsoft.report.filter.Highlight;
import inetsoft.report.filter.TextHighlight;
import inetsoft.util.Tool;
import org.w3c.dom.Element;

import java.awt.Color;
import java.awt.Font;
import java.io.PrintWriter;
import java.util.Objects;

/**
 * A highlight rule of a title run. Its colours are fixed colours or tones.
 */
public class RunHighlight extends TextHighlight {
   /**
    * @return the foreground, a fixed colour or a tone, or null.
    */
   public RunColor getRunForeground() {
      return fgTone != null ? RunColor.tone(fgTone) : RunColor.fixed(foreground);
   }

   public void setRunForeground(RunColor color) {
      fgTone = color == null ? null : color.getTone();
      foreground = color == null ? null : color.getColor();
   }

   /**
    * @return the background, a fixed colour or a tone, or null.
    */
   public RunColor getRunBackground() {
      return bgTone != null ? RunColor.tone(bgTone) : RunColor.fixed(background);
   }

   public void setRunBackground(RunColor color) {
      bgTone = color == null ? null : color.getTone();
      background = color == null ? null : color.getColor();
   }

   @Override
   public void setForeground(Color fGround) {
      super.setForeground(fGround);

      if(fGround != null) {
         fgTone = null;
      }
   }

   @Override
   public void setBackground(Color bGround) {
      super.setBackground(bGround);

      if(bGround != null) {
         bgTone = null;
      }
   }

   @Override
   public void writeXML(PrintWriter writer) {
      if(isConditionEmpty()) {
         return;
      }

      writer.print("<HighlightAttr type=\"" + TEXT + "\"");

      if(getName() != null) {
         writer.print(" name=\"" + Tool.escape(getName()) + "\"");
      }

      Font font = getFont();

      if(font != null) {
         writer.print(" font=\"" + Tool.escape(StyleFont.toString(font)) + "\"");
      }

      Color fg = getForeground();

      if(fg != null) {
         writer.print(" foreground=\"" + fg.getRGB() + "\"");
      }

      Color bg = getBackground();

      if(bg != null) {
         writer.print(" background=\"" + bg.getRGB() + "\"");
      }

      if(fgTone != null) {
         writer.print(" fgTone=\"" + fgTone.getName() + "\"");
      }

      if(bgTone != null) {
         writer.print(" bgTone=\"" + bgTone.getName() + "\"");
      }

      writer.println(">");
      conditions.writeXML(writer);
      writer.println("</HighlightAttr>");
   }

   @Override
   public void parseXML(Element tag) throws Exception {
      super.parseXML(tag);
      fgTone = Tone.of(Tool.getAttribute(tag, "fgTone"));
      bgTone = Tone.of(Tool.getAttribute(tag, "bgTone"));
   }

   @Override
   public Highlight clone() {
      RunHighlight attr = new RunHighlight();
      attr.tFont = tFont;
      attr.foreground = foreground;
      attr.background = background;
      attr.fgTone = fgTone;
      attr.bgTone = bgTone;
      attr.name = name;
      attr.conditions = conditions.clone();
      return attr;
   }

   @Override
   public boolean equals(Object obj) {
      if(!(obj instanceof RunHighlight) || !super.equals(obj)) {
         return false;
      }

      RunHighlight other = (RunHighlight) obj;
      return fgTone == other.fgTone && bgTone == other.bgTone;
   }

   @Override
   public int hashCode() {
      return Objects.hash(tFont, foreground, background, fgTone, bgTone);
   }

   private Tone fgTone;
   private Tone bgTone;
}
