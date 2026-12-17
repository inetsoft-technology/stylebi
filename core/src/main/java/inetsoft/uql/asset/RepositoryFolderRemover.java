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
package inetsoft.uql.asset;

import inetsoft.sree.RepletRegistry;
import inetsoft.sree.RepletRegistryManager;
import inetsoft.util.Tool;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.security.Principal;

/**
 * Removes a repository folder from the asset repository whether or not it is registered in the
 * replet registry.
 * <p>
 * A folder created through the repository tree (for example the Composer's New Folder) is in the
 * asset repository and in the replet registry. The asset repository refuses to remove such a folder
 * directly: the registry has to be told first, and its folder removal event then removes the asset
 * folder. A folder created directly in the asset repository is not registered and is removed
 * directly. Which case applies is decided per folder by the registry, never by who created the
 * folder, because registering a folder also registers its ancestors.
 */
public final class RepositoryFolderRemover {
   private RepositoryFolderRemover() {
   }

   /**
    * Removes a repository folder and everything in it. The caller has already checked that the
    * principal may delete the folder.
    *
    * @param repository the asset repository the folder is in.
    * @param entry      the repository folder.
    * @param principal  the principal that removes the folder.
    */
   public static void removeFolder(AssetRepository repository, AssetEntry entry,
                                   Principal principal) throws Exception
   {
      // this is called without RepletEngine's write lock; the registry's folder event listener
      // takes it
      RepletRegistry registry = null;
      String path = entry.getPath();

      try {
         registry = RepletRegistryManager.getInstance().getRegistry(entry.getUser());

         if(entry.getUser() != null) {
            path = Tool.MY_DASHBOARD + "/" + path;
         }
      }
      catch(Exception ex) {
         LOG.error("Failed to get replet registry", ex);
      }

      if(registry != null && registry.isFolder(path)) {
         // the registry's removal event removes the asset folder as well
         registry.removeFolder(path, true, true);

         // the event handler only logs a failure to remove the asset folder
         if(repository.containsEntry(entry)) {
            repository.removeFolder(entry, principal, true);
         }
      }
      else {
         repository.removeFolder(entry, principal, true);
      }
   }

   private static final Logger LOG = LoggerFactory.getLogger(RepositoryFolderRemover.class);
}
