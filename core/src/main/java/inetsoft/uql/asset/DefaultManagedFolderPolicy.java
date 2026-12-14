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
import org.springframework.stereotype.Component;

import java.security.Principal;
import java.util.List;

/**
 * The default managed folder policy: there are no managed folders and no session working copies.
 * An asset without a scope is listed for a published request and not for a shared request.
 */
@Component
public class DefaultManagedFolderPolicy implements ManagedFolderPolicy {
   @Override
   public boolean isManagedFolder(String path) {
      return false;
   }

   @Override
   public void afterFolderRemoved(AssetRepository repository, String path, Principal principal) {
      // nothing belongs to a folder
   }

   @Override
   public List<String> getRootFolders() {
      return List.of();
   }

   @Override
   public String getFolderLabel(String path) {
      return null;
   }

   @Override
   public List<Folder> getAssetTreeRootFolders(boolean shared) {
      return List.of();
   }

   @Override
   public String getAssetTreeFolderLabel(String path) {
      return null;
   }

   @Override
   public boolean isVisibleInScope(AssetEntry entry, boolean publish, boolean shared) {
      if(publish) {
         return true;
      }
      else if(shared) {
         return false;
      }

      return true;
   }

   @Override
   public boolean isSessionRootFolder(AssetEntry entry) {
      return false;
   }

   @Override
   public boolean isSessionWorkingCopyPath(ResourceType type, String path) {
      return false;
   }

   @Override
   public boolean isHiddenWorkingCopy(AssetEntry entry, boolean shared) {
      return false;
   }

   @Override
   public boolean isHiddenWorkingCopyPath(String path) {
      return false;
   }
}
