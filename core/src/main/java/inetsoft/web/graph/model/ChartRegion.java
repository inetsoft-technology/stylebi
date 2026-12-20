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
package inetsoft.web.graph.model;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import inetsoft.web.composer.model.vs.HyperlinkModel;
import org.immutables.value.Value;

import javax.annotation.Nullable;
import java.awt.*;
import java.util.List;

/**
 * A visual object region contained within a ChartObject
 */
@Value.Immutable
@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonSerialize(as = ImmutableChartRegion.class)
public interface ChartRegion {
   // if segType is RECT or ELLIPSE, the pts contains [[x, y], [w, h]]
   public static final int RECT_PATH = 8;
   public static final int ELLIPSE_PATH = 9;
   public static final int LINE_PATH = 10;

   // The type of segment to draw associated with the coordinates
   @Nullable
   short[][] segTypes();

   // A GeoJSON multi-polygon coordinates array
   @Nullable
   double[][][][] pts();

   // The center point of the region
   @Nullable
   Point centroid();

   // An index used to enumerate this region
   @Nullable
   Integer index();

   // The index in the string dictionary that has the tooltip for this region
   int tipIdx();

   // Set instead of tipIdx (-1) if the tooltip was left out of the chart areas because there
   // are too many points: the key to request the tooltip from the server, see
   // PlotArea.getLazyToolTip
   @Nullable
   Integer tipKey();

   // For a value label, the index of the label within the point of tipKey
   @Nullable
   Integer tipSub();

   // For interactive areas, the row number in the underlying table data
   int rowIdx();

   // index in the regionMetaDictionary for getting region meta information
   @Nullable
   Integer metaIdx();

   // The index in the string dictionary that has the value for this region
   @Nullable
   Integer valIdx();

   @Nullable
   Integer axisFldIdx();

   // Hyperlink models associated with the region
   @Nullable
   List<HyperlinkModel> hyperlinks();

   // A boolean to determine if a region is selectable
   @Nullable
   Boolean noselect();

   // A boolean to determine if a region contained grouped fields
   @Nullable
   Boolean grouped();

   // true if the field bound to this region (axis) is an aggregate
   @Nullable
   Boolean isAggr();

   // The size of the boundary that is referred to by this region
   @Nullable
   Integer boundaryIdx();

   @Nullable
   List<Integer> parentVals();

   @Nullable
   Integer legendItemIdx();

   // Check if this region is period dimension.
   @Nullable
   Boolean period();

   // rows that are used to select intersecting vo.
   @Nullable
   int[] selectRows();

   @Nullable
   Double cornerRadius();

   @Nullable
   Integer barDirection();

   @Nullable
   Double stackDimension();

   @Nullable
   Double outerEdgeOffset();

   @Nullable
   Double innerEdgeOffset();

   /**
    * For a linked axis label or a linked data-label text, whether the tile actually draws the
    * label. False for an axis label the tile omits (thinned or dropped as overlapping). Null for
    * every other region.
    */
   @Nullable
   Boolean drawn();

   /**
    * For a linked axis label or a linked data-label text, the baseline of the rendered text (not
    * the hit region, which is wider than the text), in the same coordinates as {@link #pts()}:
    * {startX, startY, endX, endY, angle, textHeight}. The angle is the direction of the text
    * baseline in degrees (y down, clockwise positive) and the text height is the line height of
    * the label font. For a label of several lines the box is that of the last (lowest) line.
    * An axis label carries four more values (descent, line count, widest line and last line
    * offset, for the focus ring: 10 in all); a data-label text carries these six only.
    * Null for every other region, and for a label that takes no hover cue.
    */
   @Nullable
   double[] textBox();

   /**
    * For a linked data-label text that has a {@link #textBox()}, the colour (#rrggbb) the tile
    * paints the label in, which the client's hover underline takes. Null for every other region.
    */
   @Nullable
   String labelColor();

   static Builder builder() {
      return new Builder();
   }

   class Builder extends ImmutableChartRegion.Builder {}
}
