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
import inetsoft.uql.viewsheet.VSCompositeFormat;

import java.awt.Color;
import java.awt.Font;
import java.awt.Insets;
import java.util.HashMap;
import java.util.Map;

/**
 * Resolves a rich title's run content and sizes its lane.
 */
public final class RichTitleResolver {
   private RichTitleResolver() {
   }

   /**
    * @param insets the space between the lane's edges and its content box (the title border
    *               and padding), or null for none.
    * @param laneWidth the width of the content box.
    * @param authorHeight the author's lane height, or 0 or less for automatic.
    */
   public static ResolvedRichTitle resolve(RichTitle rt, VSCompositeFormat titleFormat,
                                           Insets insets, int laneWidth,
                                           int minLaneHeight, int authorHeight,
                                           TextMeasurer m)
   {
      Map<String, RunContent> content = new HashMap<>();

      for(TitleCell cell : rt.getCells()) {
         Color boxColor = cell.getBox() == null || cell.getBox().getForeground() == null ?
            null : cell.getBox().getForeground().getColor();

         for(TitleRun run : cell.getRuns()) {
            if(run instanceof TextRun && run.getId() != null) {
               content.put(run.getId(), content((TextRun) run, titleFormat, boxColor));
            }
         }
      }

      ResolvedRichTitle resolved = RichTitleLayout.layout(rt, content, laneWidth, m);
      int top = insets == null ? 0 : insets.top;
      int bottom = insets == null ? 0 : insets.bottom;

      if(authorHeight > 0) {
         resolved.setLaneHeight(authorHeight);
         resolved.setOffsetY(0);
      }
      else {
         int ch = resolved.getContentHeight();
         int lane = Math.max(ch + top + bottom, minLaneHeight);
         resolved.setLaneHeight(lane);
         resolved.setOffsetY((lane - top - bottom - ch) / 2);
      }

      return resolved;
   }

   private static RunContent content(TextRun run, VSCompositeFormat titleFormat, Color boxColor) {
      Font font = run.getFont();

      if(font != null && titleFormat != null) {
         float scale = titleFormat.getRScaleFont();

         if(scale != 1) {
            font = font.deriveFont(font.getSize2D() * scale);
         }
      }

      if(font == null && titleFormat != null) {
         font = titleFormat.getFont();
      }

      if(font == null) {
         font = new StyleFont(StyleFont.DEFAULT_FONT_FAMILY, Font.BOLD, 11);
      }

      Color color = run.getForeground() == null ? null : run.getForeground().getColor();

      if(color == null) {
         color = boxColor;
      }

      if(color == null && titleFormat != null) {
         color = titleFormat.getForeground();
      }

      if(color == null) {
         color = Color.BLACK;
      }

      return new RunContent(RichTitleText.runText(run, titleFormat), font, color);
   }
}
