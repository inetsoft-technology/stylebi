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
package inetsoft.web.viewsheet.service;

import inetsoft.uql.XPrincipal;
import inetsoft.uql.asset.AssetEntry;
import inetsoft.uql.asset.AssetRepository;
import inetsoft.util.ConfigurationContext;

/**
 * Checks, before a bookmark save writes a viewsheet asset, that the principal may write it.
 */
public interface BookmarkSaveGuard {
   /**
    * Checks that the principal may save the asset. Returns normally when the save may proceed.
    *
    * @param repository the asset repository.
    * @param entry      the asset to be saved.
    * @param principal  the principal saving the asset.
    * @param kind       the kind of asset, for the error text.
    *
    * @throws Exception if the save must be refused.
    */
   void check(AssetRepository repository, AssetEntry entry, XPrincipal principal, String kind)
      throws Exception;

   /**
    * The default used when no bean is available.
    */
   BookmarkSaveGuard DEFAULT = new DefaultBookmarkSaveGuard();

   /**
    * Gets the guard bean, or the default guard when no bean is available.
    */
   static BookmarkSaveGuard get() {
      BookmarkSaveGuard bean = ConfigurationContext.getContext()
         .getOptionalSpringBean(BookmarkSaveGuard.class);
      return bean != null ? bean : DEFAULT;
   }
}
