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
package inetsoft.web.binding.controller;

import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.uql.service.DataSourceRegistry;
import inetsoft.uql.viewsheet.internal.VSAssemblyInfo;
import inetsoft.util.ConfigurationContext;

import java.util.Optional;

/**
 * Checks a layout or binding change for a new data-model trap before it is written, and formats
 * the warning reported to a caller that has no confirm dialog.
 */
public interface LayoutChangeGuard {
   /**
    * Compares two caller-supplied info objects. Callers pass clones; the live assembly is not
    * touched.
    *
    * @param rvs      the runtime viewsheet.
    * @param registry the data source registry.
    * @param oldInfo  the info before the change.
    * @param newInfo  the info after the change.
    *
    * @return the trap description when {@code newInfo} introduces a trap that {@code oldInfo}
    *         did not have, otherwise empty.
    */
   Optional<String> check(RuntimeViewsheet rvs, DataSourceRegistry registry,
                          VSAssemblyInfo oldInfo, VSAssemblyInfo newInfo);

   /**
    * Formats the warning for a trap condition.
    *
    * @param condition the trap condition.
    *
    * @return the warning text.
    */
   String formatWarning(String condition);

   /**
    * The default used when no bean is available.
    */
   LayoutChangeGuard DEFAULT = new DefaultLayoutChangeGuard();

   /**
    * Gets the guard bean, or the default guard when no bean is available.
    */
   static LayoutChangeGuard get() {
      LayoutChangeGuard bean = ConfigurationContext.getContext()
         .getOptionalSpringBean(LayoutChangeGuard.class);
      return bean != null ? bean : DEFAULT;
   }
}
