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
package inetsoft.web.viewsheet.model;

import inetsoft.analytic.composition.VSCSSUtil;
import inetsoft.uql.viewsheet.internal.kpicard.KpiCard;
import inetsoft.uql.viewsheet.internal.kpicard.KpiCardBox;

import java.awt.Insets;
import java.util.List;
import java.util.Locale;

/**
 * What the browser needs to draw a KPI card around its pieces. The fill is the background of the
 * object format.
 */
public class VSKpiCardLookModel {
   public VSKpiCardLookModel(KpiCard card, KpiCardBox box) {
      stripes = card.getStripes().stream()
         .map(side -> side.name().toLowerCase(Locale.ROOT))
         .toList();
      stripeWidth = card.getStripeWidth();
      stripeColor = VSCSSUtil.getBackgroundColor(box.stripeColor());
      innerCorner = box.innerCorner();
      Insets content = box.contentInsets();
      Insets border = box.border();
      padding = new Insets(content.top - border.top, content.left - border.left,
                           content.bottom - border.bottom, content.right - border.right);
   }

   /**
    * Get the sides with a stripe: top, left, bottom and right.
    */
   public List<String> getStripes() {
      return stripes;
   }

   public int getStripeWidth() {
      return stripeWidth;
   }

   public String getStripeColor() {
      return stripeColor;
   }

   /**
    * Get the corner radius inside the border.
    */
   public int getInnerCorner() {
      return innerCorner;
   }

   /**
    * Get the space from the inside of the border to the pieces: stripe and padding.
    */
   public Insets getPadding() {
      return padding;
   }

   private final List<String> stripes;
   private final int stripeWidth;
   private final String stripeColor;
   private final int innerCorner;
   private final Insets padding;
}
