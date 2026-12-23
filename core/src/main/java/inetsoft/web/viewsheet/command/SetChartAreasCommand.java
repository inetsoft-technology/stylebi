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
package inetsoft.web.viewsheet.command;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import inetsoft.uql.viewsheet.internal.richtitle.ResolvedRichTitle;
import inetsoft.web.graph.model.*;
import inetsoft.web.viewsheet.AllowNulls;
import org.immutables.value.Value;

import javax.annotation.Nullable;
import java.awt.geom.RectangularShape;
import java.util.List;

@Value.Immutable
@Value.Style(jdkOnly = true)
@JsonSerialize(as = ImmutableSetChartAreasCommand.class)
@JsonDeserialize(as = ImmutableSetChartAreasCommand.class)
public abstract class SetChartAreasCommand implements ViewsheetCommand {
   public abstract boolean invalid();
   public abstract boolean verticallyResizable();
   public abstract boolean horizontallyResizable();
   public abstract double maxHorizontalResize();
   public abstract double maxVerticalResize();
   @Nullable
   public abstract Plot plot();
   public abstract List<Title> titles();
   public abstract List<Axis> axes();
   public abstract List<LegendContainer> legends();
   public abstract List<Facet> facets();
   @AllowNulls
   public abstract List<String> stringDictionary();
   @AllowNulls
   public abstract List<RegionMeta> regionMetaDictionary();
   @Nullable
   public abstract RectangularShape legendsBounds();
   @Nullable
   public abstract RectangularShape contentBounds();
   @Value.Default
   public boolean titleLane() {
      return false;
   }

   @Value.Default
   public double titleLaneHeight() {
      return 0;
   }
   public abstract int legendOption();
   public abstract double initialWidthRatio();
   public abstract double initialHeightRatio();
   public abstract double widthRatio();
   public abstract double heightRatio();
   public abstract boolean resized();
   public abstract boolean changedByScript();
   public abstract boolean completed();
   public abstract boolean noData();

   /**
    * Identifies the graph the regions were created from, if the tooltips of the points were
    * left out of the regions (see {@link #lazyTips()}). The tooltip request carries it so a
    * tooltip of another graph is not returned. Not written if null.
    */
   @Nullable
   @JsonInclude(JsonInclude.Include.NON_NULL)
   public abstract Long tipVersion();

   /**
    * True if the regions of the plot carry a tip key instead of a tooltip, to request the
    * tooltip on demand. Not written if null.
    */
   @Nullable
   @JsonInclude(JsonInclude.Include.NON_NULL)
   public abstract Boolean lazyTips();

   // resolved with the plot's series colours, only for a chart that draws a rich title
   @Nullable
   @JsonInclude(JsonInclude.Include.NON_NULL)
   public abstract ResolvedRichTitle richTitle();

   // the sentence a screen reader says for that rich title
   @Nullable
   @JsonInclude(JsonInclude.Include.NON_NULL)
   public abstract String richTitleSpoken();

   // resolved with the time the plot's data was read, only for a chart that draws a footer
   @Nullable
   @JsonInclude(JsonInclude.Include.NON_NULL)
   public abstract ResolvedRichTitle footer();

   // the sentence a screen reader says for that footer
   @Nullable
   @JsonInclude(JsonInclude.Include.NON_NULL)
   public abstract String footerSpoken();

   // the height that footer takes off the plot
   @Nullable
   @JsonInclude(JsonInclude.Include.NON_NULL)
   public abstract Integer footerBand();

   public static Builder builder() {
      return new Builder();
   }

   public static final class Builder extends ImmutableSetChartAreasCommand.Builder {
   }
}
