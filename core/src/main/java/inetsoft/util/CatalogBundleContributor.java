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
package inetsoft.util;

import java.util.List;

/**
 * Adds resource bundles to the default catalog ({@link Catalog#DEFAULT_RESOURCE}). A module that
 * ships its own localized strings registers an implementation as a
 * {@link java.util.ServiceLoader} service ({@code META-INF/services/inetsoft.util.CatalogBundleContributor}).
 * <p>
 * The added bundles are only consulted for a string id that neither the configured catalog
 * resource nor {@link Catalog#DEFAULT_RESOURCE} contains, so they can add strings but never
 * replace one. Each bundle is loaded with the class loader of its contributor and follows the
 * usual {@link java.util.ResourceBundle} locale fallback, so localized variants such as
 * {@code name_de.properties} can be shipped next to the base bundle.
 */
public interface CatalogBundleContributor {
   /**
    * Gets the base names of the resource bundles to add, in lookup order.
    *
    * @return the bundle base names, e.g. {@code com/example/strings}.
    */
   List<String> getBundleNames();
}
