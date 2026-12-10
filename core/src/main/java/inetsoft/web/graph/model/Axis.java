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

import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import inetsoft.web.viewsheet.model.table.DrillLevel;
import org.immutables.value.Value;

import java.util.Optional;

@Value.Immutable
@JsonSerialize(as = ImmutableAxis.class)
@JsonDeserialize(as = ImmutableAxis.class)
public abstract class Axis extends ChartObject {
   /**
    * @return 'x' or 'y' if this is a horizontal/vertical axis
    */
   public abstract Optional<String> axisType();

   /**
    * The sort order of the axis. null, "", "Asc", or "Desc"
    */
   public abstract Optional<String> sortOp();

   /**
    * The drill ops on this axis
    */
   public abstract Optional<String[]> axisOps();

   /**
    * The names of the fields bound to this axis
    */
   public abstract Optional<String[]> axisFields();

   /**
    * The drill op of each field, parallel to {@link #axisFields()}. The same ops as
    * {@link #axisOps()}, which the client reverses in place for an x axis to match how it draws the
    * labels, so it cannot be paired with the fields; this can.
    */
   public abstract Optional<String[]> axisFieldOps();

   /**
    * The date level of each field that can be drilled, as a DateRangeRef range value ("Month"),
    * or "" for a field that has none.
    */
   public abstract Optional<String[]> axisLevels();

   /**
    * The date level a drill up of each field goes to, or "" if it is not known or not possible.
    */
   public abstract Optional<String[]> axisUpLevels();

   /**
    * The date level a drill down of each field goes to, or "" if it is not known or not possible.
    */
   public abstract Optional<String[]> axisDownLevels();

   /**
    * The size of each level of this axis
    */
   public abstract Optional<int[]> axisSizes();

   /**
    * If the axis is secondary.
    */
   public abstract Optional<Boolean> secondary();

   /**
    * The sort field of this axis
    */
   public abstract Optional<String> sortField();

   /**
    * The levels of the fields bound to this axis
    */
   public abstract Optional<DrillLevel[]> drillLevels();

   /**
    * The colour of the axis label text as the server rendered it, as #rrggbb. The client draws
    * the hover cue of a linked label in this colour.
    */
   public abstract Optional<String> labelColor();

   /**
    * The flat colour the axis lies on, as #rrggbb: the chart object's background flattened over
    * the dashboard page. Only a modern chart on the default page colour with a flat background
    * has it; the client tests the label colour's contrast against it for the focus ring.
    */
   public abstract Optional<String> backgroundColor();

   /**
    * Whether the sort filed is calc agg.
    * @return
    */
   @Value.Default
   public boolean sortFieldIsCalc() {
      return false;
   }

   /**
    * If the axis has drill filter.
    */
   public abstract Optional<Boolean> drillFilter();

   public static Builder builder() {
      return new Builder();
   }

   public static class Builder extends ImmutableAxis.Builder {}
}
