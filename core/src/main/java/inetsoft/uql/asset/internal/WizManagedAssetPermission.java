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
package inetsoft.uql.asset.internal;

import inetsoft.sree.security.IdentityID;
import inetsoft.sree.security.ResourceAction;
import inetsoft.uql.asset.AssetEntry;
import inetsoft.uql.asset.AssetRepository;

import java.security.Principal;
import java.util.Objects;
import java.util.function.Supplier;

/**
 * Permission rule for the two global-scope folders Wiz chat writes its intermediate assets to:
 * the per-turn worksheets ({@link #WORKSHEET_ROOT_FOLDER_PATH}) and the per-chart viewsheets
 * ({@link #VISUALIZATION_ROOT_FOLDER_PATH}, shown read-only in EM as "Wiz Chats").
 *
 * <p>Chat must work for every user of the org whatever the repository ACL on these folders or
 * their ancestors says, so the rule is decided by ownership rather than by grants:
 * <ul>
 *   <li>The root folder itself: READ and WRITE (WRITE is what adding a child checks) for any
 *       user. Never DELETE, so the folder cannot be deleted, renamed or moved through this
 *       grant (rename and move also check DELETE).</li>
 *   <li>A sheet directly under the root, of the type the root holds: READ, WRITE and DELETE for
 *       its owner only.</li>
 * </ul>
 *
 * <p>The owner is the creator the repository recorded when the sheet was first stored
 * ({@link AssetEntry#getCreatedUsername()} of the entry held by the parent folder). It is never
 * read from the entry a caller passes in: a global-scope {@link AssetEntry} carries no user (the
 * constructor drops it outside the user scope) and its properties may come from a request. The
 * recorded creator is a bare user name, so the caller must also be in the entry's org.
 *
 * <p>{@link #isGranted} only ever adds access. When it answers {@code false} the caller falls
 * through to the normal repository ACL, so an administrator granted the folder in EM still sees
 * every user's chat assets, and everyone else sees only their own.
 */
public final class WizManagedAssetPermission {
   /** Folder of the worksheets Wiz chat builds, one per conversation turn. */
   public static final String WORKSHEET_ROOT_FOLDER_PATH =
      "worksheets-7a3f9c2e-8b5d-4f6a-b1c4-3e7d0a9f2b8c";

   /** Folder of the viewsheets Wiz chat builds, one per chart ("Wiz Chats" in EM). */
   public static final String VISUALIZATION_ROOT_FOLDER_PATH =
      "visualizations-593bb4a4-fd6d-4178-b3f0-c89dad407f02";

   private WizManagedAssetPermission() {
   }

   /**
    * Tells whether the rule grants {@code action} on {@code entry} to {@code user}.
    *
    * @param storedEntry looks up the entry as the repository stores it (in its parent folder),
    *                    or {@code null} if it is not stored. Called only for a managed sheet.
    *
    * @return {@code true} if granted; {@code false} means "not decided here", not "refused".
    */
   public static boolean isGranted(Principal user, AssetEntry entry, ResourceAction action,
                                   Supplier<AssetEntry> storedEntry)
   {
      if(user == null || entry == null || action == null ||
         entry.getScope() != AssetRepository.GLOBAL_SCOPE)
      {
         return false;
      }

      String root = rootFor(entry);
      String path = entry.getPath();

      if(root == null || path == null) {
         return false;
      }

      if(path.equals(root)) {
         return isRootFolderType(entry) &&
            (action == ResourceAction.READ || action == ResourceAction.WRITE);
      }

      if(!isDirectChild(path, root) || !isSheetType(entry)) {
         return false;
      }

      if(action != ResourceAction.READ && action != ResourceAction.WRITE &&
         action != ResourceAction.DELETE)
      {
         return false;
      }

      IdentityID caller = IdentityID.getIdentityIDFromKey(user.getName());

      if(caller == null || caller.getName() == null || caller.getOrgID() == null ||
         !caller.getOrgID().equalsIgnoreCase(entry.getOrgID()))
      {
         return false;
      }

      AssetEntry stored = storedEntry == null ? null : storedEntry.get();
      String creator = stored == null ? null : stored.getCreatedUsername();
      return creator != null && creator.equals(caller.getName());
   }

   /**
    * Creates a managed root folder if it does not exist yet. The folder sits directly under the
    * global repository root, where adding it checks WRITE on "/" — a grant an ordinary user does
    * not have, and that this rule must not hand out. The path is fixed by the server, never taken
    * from a request, so the creation itself skips the permission check. A folder created
    * concurrently by another request is accepted.
    *
    * @param folder one of the two managed root folders.
    *
    * @throws IllegalArgumentException if {@code folder} is not a managed root folder.
    */
   public static void ensureRootFolder(AssetRepository repository, AssetEntry folder,
                                       Principal user)
      throws Exception
   {
      if(folder == null || folder.getScope() != AssetRepository.GLOBAL_SCOPE ||
         !isRootFolderType(folder) || !Objects.equals(folder.getPath(), rootFor(folder)))
      {
         throw new IllegalArgumentException("Not a Wiz managed root folder: " + folder);
      }

      if(repository.containsEntry(folder)) {
         return;
      }

      Boolean ignore = AssetRepository.IGNORE_PERM.get();
      AssetRepository.IGNORE_PERM.set(true);

      try {
         repository.addFolder(folder, user);
      }
      catch(Exception ex) {
         if(!repository.containsEntry(folder)) {
            throw ex;
         }
      }
      finally {
         AssetRepository.IGNORE_PERM.set(ignore);
      }
   }

   /** The managed root this entry's type belongs to, or {@code null}. */
   private static String rootFor(AssetEntry entry) {
      AssetEntry.Type type = entry.getType();

      if(type == AssetEntry.Type.FOLDER || type == AssetEntry.Type.WORKSHEET) {
         return WORKSHEET_ROOT_FOLDER_PATH;
      }

      if(type == AssetEntry.Type.REPOSITORY_FOLDER || type == AssetEntry.Type.VIEWSHEET) {
         return VISUALIZATION_ROOT_FOLDER_PATH;
      }

      return null;
   }

   private static boolean isRootFolderType(AssetEntry entry) {
      AssetEntry.Type type = entry.getType();
      return type == AssetEntry.Type.FOLDER || type == AssetEntry.Type.REPOSITORY_FOLDER;
   }

   private static boolean isSheetType(AssetEntry entry) {
      AssetEntry.Type type = entry.getType();
      return type == AssetEntry.Type.WORKSHEET || type == AssetEntry.Type.VIEWSHEET;
   }

   private static boolean isDirectChild(String path, String root) {
      return path.length() > root.length() + 1 && path.startsWith(root + "/") &&
         path.indexOf('/', root.length() + 1) < 0;
   }
}
