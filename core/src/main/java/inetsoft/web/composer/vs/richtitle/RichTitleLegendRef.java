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
package inetsoft.web.composer.vs.richtitle;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import inetsoft.report.composition.graph.ChartKeyLegends;

import java.io.Serializable;
import java.util.List;
import java.util.Objects;

/**
 * What names one legend descriptor of a chart, as the drawn legend names it.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class RichTitleLegendRef implements Serializable {
   public RichTitleLegendRef() {
   }

   /**
    * @return the ref that names the same legend as a key legend ref.
    */
   public static RichTitleLegendRef of(ChartKeyLegends.Ref ref) {
      RichTitleLegendRef result = new RichTitleLegendRef();
      result.setType(ref.type());
      result.setField(ref.field());
      result.setTargets(ref.targets() == null ? null : List.copyOf(ref.targets()));
      result.setNode(ref.node());
      result.setDimension(ref.dimension());
      return result;
   }

   /**
    * @return the aesthetic type of the legend.
    */
   public String getType() {
      return type;
   }

   public void setType(String type) {
      this.type = type;
   }

   /**
    * @return the field of the legend's frame.
    */
   public String getField() {
      return field;
   }

   public void setField(String field) {
      this.field = field;
   }

   /**
    * @return the measures the legend is for.
    */
   public List<String> getTargets() {
      return targets;
   }

   public void setTargets(List<String> targets) {
      this.targets = targets;
   }

   /**
    * @return true for a network's node legend.
    */
   public boolean isNode() {
      return node;
   }

   public void setNode(boolean node) {
      this.node = node;
   }

   /**
    * @return true if the legend is of a dimension.
    */
   public boolean isDimension() {
      return dimension;
   }

   public void setDimension(boolean dimension) {
      this.dimension = dimension;
   }

   @Override
   public boolean equals(Object obj) {
      return obj == this || obj instanceof RichTitleLegendRef ref && node == ref.node &&
         dimension == ref.dimension && Objects.equals(type, ref.type) &&
         Objects.equals(field, ref.field) && Objects.equals(targets, ref.targets);
   }

   @Override
   public int hashCode() {
      return Objects.hash(type, field, targets, node, dimension);
   }

   private String type;
   private String field;
   private List<String> targets;
   private boolean node;
   private boolean dimension;
}
