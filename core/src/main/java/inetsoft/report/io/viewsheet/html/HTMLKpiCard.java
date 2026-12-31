/*
 * This file is part of StyleBI.
 * Copyright (C) 2026  InetSoft Technology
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
package inetsoft.report.io.viewsheet.html;

import inetsoft.analytic.composition.VSCSSUtil;
import inetsoft.report.Hyperlink;
import inetsoft.report.io.viewsheet.KpiCardDrawing;
import inetsoft.uql.viewsheet.internal.kpicard.KpiCard.Side;
import inetsoft.uql.viewsheet.internal.kpicard.KpiCardBox;

import java.awt.*;
import java.awt.geom.Rectangle2D;
import java.util.Map;

/**
 * Makes the HTML of a KPI card's frame. Its pieces are written over it as a rich title.
 */
final class HTMLKpiCard {
   private HTMLKpiCard() {
   }

   /**
    * @param bounds the card's box on the page.
    * @param border the styles of the border and the round corner.
    * @param ref    the card's link, or null.
    */
   static String frame(KpiCardDrawing card, Rectangle2D bounds, String border, Hyperlink.Ref ref) {
      KpiCardBox box = card.geometry();
      StringBuilder buf = new StringBuilder("<div id='")
         .append(HTMLEscape.attribute(card.info().getAbsoluteName())).append("'");
      HTMLRichTitle.appendAlt(buf, card.frameAlt());
      buf.append(" style='position:absolute;overflow:hidden;" +
                 "-webkit-print-color-adjust:exact;print-color-adjust:exact;z-index:")
         .append(card.info().getZIndex()).append(";");
      HTMLRichTitle.appendBox(buf, bounds.getX(), bounds.getY(), bounds.getWidth(),
                              bounds.getHeight());

      if(box.fill() != null) {
         buf.append("background:").append(VSCSSUtil.getBackgroundRGBA(box.fill())).append(";");
      }

      buf.append(border);
      HTMLRichTitle.appendLink(buf, ref);
      buf.append("'>");

      // placed inside the border, whose inner corner cuts them
      for(Map.Entry<Side, Rectangle> stripe : box.stripes().entrySet()) {
         buf.append("<div style='position:absolute;").append(pins(stripe.getKey()))
            .append(HTMLRichTitle.px(isLevel(stripe.getKey()) ? stripe.getValue().height :
                                        stripe.getValue().width))
            .append(";background:").append(VSCSSUtil.getBackgroundRGBA(box.stripeColor()))
            .append("'></div>");
      }

      return buf.append("</div>").toString();
   }

   private static boolean isLevel(Side side) {
      return side == Side.TOP || side == Side.BOTTOM;
   }

   private static String pins(Side side) {
      return switch(side) {
         case TOP -> "left:0;right:0;top:0;height:";
         case BOTTOM -> "left:0;right:0;bottom:0;height:";
         case LEFT -> "top:0;bottom:0;left:0;width:";
         case RIGHT -> "top:0;bottom:0;right:0;width:";
      };
   }
}
