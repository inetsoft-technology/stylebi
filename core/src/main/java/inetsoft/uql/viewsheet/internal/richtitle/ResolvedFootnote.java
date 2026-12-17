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

import java.awt.Color;
import java.awt.Font;
import java.util.List;

/**
 * The info footnote of a rich title, laid out in lines for an export or print.
 */
public final class ResolvedFootnote {
   /**
    * The space between the plot and the footnote.
    */
   public static final int GAP = 4;

   /**
    * A piece of a line in one font.
    * @param x the offset from the line's start.
    */
   public record Run(String text, Font font, Color color, float x) {
   }

   public record Line(List<Run> runs) {
      public Line {
         runs = List.copyOf(runs);
      }
   }

   /**
    * @param width the width the lines were wrapped to.
    * @param text the notes in full, one to a line.
    */
   public ResolvedFootnote(List<Line> lines, int lineHeight, float ascent, int width,
                           String text)
   {
      this.lines = List.copyOf(lines);
      this.lineHeight = lineHeight;
      this.ascent = ascent;
      this.width = width;
      this.text = text;
   }

   public List<Line> getLines() {
      return lines;
   }

   public int getLineHeight() {
      return lineHeight;
   }

   /**
    * @return the distance from a line's top to its baseline.
    */
   public float getAscent() {
      return ascent;
   }

   public int getHeight() {
      return lines.size() * lineHeight;
   }

   /**
    * @return the height the plot gives up: the lines and the gap above them.
    */
   public int getBand() {
      return getHeight() + GAP;
   }

   public int getWidth() {
      return width;
   }

   /**
    * @return the notes in full, one to a line, for alternative text.
    */
   public String getText() {
      return text;
   }

   private final List<Line> lines;
   private final int lineHeight;
   private final float ascent;
   private final int width;
   private final String text;
}
