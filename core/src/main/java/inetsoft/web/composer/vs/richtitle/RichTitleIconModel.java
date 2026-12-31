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

import inetsoft.uql.viewsheet.internal.richtitle.IconShape;

import java.util.Arrays;
import java.util.List;

/**
 * An icon of the closed list.
 *
 * @param name the stored name.
 * @param path the outline as SVG path data in a 24 by 24 view box.
 */
public record RichTitleIconModel(String name, String path) {
   /**
    * @return the icons in their declared order.
    */
   public static List<RichTitleIconModel> all() {
      return Arrays.stream(IconShape.values())
         .map(icon -> new RichTitleIconModel(icon.getName(), icon.svgPath()))
         .toList();
   }
}
