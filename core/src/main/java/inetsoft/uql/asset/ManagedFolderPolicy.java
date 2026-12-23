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

import inetsoft.sree.security.ResourceType;
import inetsoft.util.ConfigurationContext;

import java.security.Principal;
import java.util.List;

/**
 * Describes the repository folders that are created and maintained by an extension rather than
 * by users, and the working copies kept in them.
 */
public interface ManagedFolderPolicy {
   /**
    * Determines if a repository folder path is one of the managed folders, or inside one. Such a
    * folder may or may not be registered in the replet registry, so it is removed through
    * {@link RepositoryFolderRemover} instead of the recycle bin.
    *
    * @param path the path of the repository folder.
    *
    * @return {@code true} if the folder is managed.
    */
   boolean isManagedFolder(String path);

   /**
    * Called after a managed folder was removed, to remove anything that belongs to it.
    *
    * @param repository the asset repository the folder was removed from.
    * @param path       the path of the removed folder.
    * @param principal  the principal that removed the folder.
    */
   void afterFolderRemoved(AssetRepository repository, String path, Principal principal);

   /**
    * Gets the managed folders that the content repository tree shows as additional roots. They
    * are shown read-only, with everything inside them.
    *
    * @return the folder paths.
    */
   List<String> getRootFolders();

   /**
    * Gets the label of a managed folder in the repository trees (the content repository tree
    * of the Enterprise Manager and the repository tree of the portal). The label replaces the
    * display name of the folder node only; its path and identifier are unchanged.
    *
    * @param path the path of the folder.
    *
    * @return the catalog key of the label, or {@code null} if the folder has no special label.
    */
   String getFolderLabel(String path);

   /**
    * Gets the managed folders that the asset tree adds as root nodes for a load request.
    *
    * @param shared {@code true} if the request asks for the shared folder.
    *
    * @return the folders, in the order of the nodes.
    */
   List<Folder> getAssetTreeRootFolders(boolean shared);

   /**
    * Gets the label of a folder node of the asset tree. A folder with a label also shows it as its
    * alias.
    *
    * @param path the path of the folder.
    *
    * @return the catalog key of the label, or {@code null} if the folder has no special label.
    */
   String getAssetTreeFolderLabel(String path);

   /**
    * Determines if an asset that is not a folder is listed in the asset tree for a request that
    * filters by scope.
    *
    * @param entry   the asset.
    * @param publish {@code true} if the request lists published assets.
    * @param shared  {@code true} if the request lists shared assets.
    *
    * @return {@code true} if the asset is listed.
    */
   boolean isVisibleInScope(AssetEntry entry, boolean publish, boolean shared);

   /**
    * Determines if an entry is one of the folders that hold session working copies. Only the
    * folder itself matches, not the resources inside it.
    *
    * @param entry the entry to check.
    *
    * @return {@code true} if the entry is a session root folder.
    */
   boolean isSessionRootFolder(AssetEntry entry);

   /**
    * Determines if a permission resource is a session working copy.
    *
    * @param type the resource type of the permission.
    * @param path the resource path of the permission.
    *
    * @return {@code true} if the resource is a session working copy.
    */
   boolean isSessionWorkingCopyPath(ResourceType type, String path);

   /**
    * Determines if an asset belongs to a user's session and is never shared with other
    * organizations, so the read access that exposing the default organization's viewsheets to all
    * organizations grants does not apply to it.
    *
    * @param entry the asset.
    *
    * @return {@code true} if the asset is private to a session.
    */
   default boolean isSessionPrivateAsset(AssetEntry entry) {
      return false;
   }

   /**
    * Determines if a tree that lists the repository leaves an entry out because it is a working
    * copy, or a folder that holds them, that is currently hidden. Opening, saving and
    * exporting the entry by its path are not affected.
    *
    * @param entry  the entry to check.
    * @param shared {@code true} if the entry is listed for a request that lists shared assets,
    *               which keeps the folder that serves as the save root of shared assets.
    *
    * @return {@code true} if the entry is left out.
    */
   boolean isHiddenWorkingCopy(AssetEntry entry, boolean shared);

   /**
    * Determines if a repository tree leaves out a global repository path because it is a
    * working copy, or a folder that holds them, that is currently hidden.
    *
    * @param path the repository path.
    *
    * @return {@code true} if the path is left out.
    */
   boolean isHiddenWorkingCopyPath(String path);

   /**
    * A folder node added to the asset tree.
    *
    * @param path  the path of the folder.
    * @param label the catalog key of the label of the node.
    */
   record Folder(String path, String label) {
   }

   /**
    * The default used when no bean is available.
    */
   ManagedFolderPolicy DEFAULT = new DefaultManagedFolderPolicy();

   /**
    * Gets the policy bean, or the default policy when no bean is available.
    */
   static ManagedFolderPolicy get() {
      ManagedFolderPolicy bean = ConfigurationContext.getContext()
         .getOptionalSpringBean(ManagedFolderPolicy.class);
      return bean != null ? bean : DEFAULT;
   }
}
