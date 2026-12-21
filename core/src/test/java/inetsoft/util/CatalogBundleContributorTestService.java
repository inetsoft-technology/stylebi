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
 * The resource bundle contributor that the core tests register in
 * {@code META-INF/services/inetsoft.util.CatalogBundleContributor}. Its bundle only has keys under
 * {@code catalog.contributor.test.} and one key that the default bundle already has, so it does
 * not change any string the other tests read. Used by {@link CatalogBundleContributorTest}.
 */
public class CatalogBundleContributorTestService implements CatalogBundleContributor {
   @Override
   public List<String> getBundleNames() {
      return List.of("inetsoft/util/CatalogContributorTestBundle", "inetsoft/util/NoSuchBundle");
   }
}
