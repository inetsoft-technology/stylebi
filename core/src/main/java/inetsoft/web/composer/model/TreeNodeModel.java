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
package inetsoft.web.composer.model;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import org.immutables.serial.Serial;
import org.immutables.value.Value;

import javax.annotation.Nullable;
import java.util.*;

@Value.Immutable
@Serial.Structural
@JsonSerialize(as = ImmutableTreeNodeModel.class)
@JsonDeserialize(as = ImmutableTreeNodeModel.class)
@JsonInclude(JsonInclude.Include.NON_NULL)
public interface TreeNodeModel extends Comparable<TreeNodeModel> {
   @Nullable String label();

   @Nullable
   String baseLabel();

   @Nullable
   String alias();

   @Nullable
   String organization();

   @Nullable
   Object data();

   @Nullable String dataLabel();

   @Nullable String icon();

   @Nullable String expandedIcon();

   @Nullable String collapsedIcon();

   @Nullable String toggleExpandedIcon();

   @Nullable String toggleCollapsedIcon();

   @Nullable String tooltip();

   @Value.Default
   default boolean leaf() {
      return false;
   }

   @Value.Default
   default List<TreeNodeModel> children() {
      return new ArrayList<>();
   }

   @Value.Default
   default boolean expanded() {
      return false;
   }

   @Nullable String dragName();

   @Nullable String dragData();

   @Nullable String type();

   @Nullable String cssClass();

   @Nullable Boolean defaultOrgAsset();

   /**
    * Whether the requesting user may use physical tables of this JDBC data source node. Only the
    * external-service annotation tree sets it, and only on JDBC data source nodes; {@code null} (and therefore
    * absent from the JSON) everywhere else.
    */
   @Nullable Boolean physicalTableAccess();

   @Value.Default
   default boolean expired() {return false;}

   @Value.Default
   default boolean disabled() {
      return false;
   }

   @Value.Default
   default boolean materialized() {
      return false;
   }

   @Value.Default
   default boolean calculatedFieldPermission() {
      return true;
   }

   @Override
   default int compareTo(TreeNodeModel node) {
      return Comparator.comparing(
         TreeNodeModel::label, Comparator.nullsFirst(Comparator.naturalOrder()))
         .compare(this, node);
   }

   static Builder builder() {
      return new Builder();
   }

   class Builder extends ImmutableTreeNodeModel.Builder {
   }
}
