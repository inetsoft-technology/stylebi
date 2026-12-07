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
 * ({@link #VISUALIZATION_ROOT_FOLDER_PATH}).
 *
 * <p>A chat asset is visible to the user who created it and to nobody else: not to another user,
 * not to an org or site administrator, and not through any grant on these folders or their
 * ancestors. For an entry under one of the two roots the rule is therefore authoritative, it
 * answers {@link Decision#GRANT} or {@link Decision#DENY} and the repository ACL is never
 * consulted:
 * <ul>
 *   <li>The root folder itself: READ and WRITE (WRITE is what adding a child checks) for any
 *       user, so everyone can list it (seeing only their own children) and save into it. Never
 *       DELETE, so the folder cannot be deleted, renamed or moved (rename and move also check
 *       DELETE).</li>
 *   <li>A sheet directly under the root, of the type the root holds: READ, WRITE and DELETE for
 *       its owner; everything else denied.</li>
 *   <li>Any other folder or sheet under a root (nested, or of the other root's kind): denied.
 *       Wiz never creates one.</li>
 * </ul>
 * Entries outside the two roots, and entries under them that are neither a folder nor a sheet
 * (a worksheet's tables and columns, reached through their sheet), get {@code null}: the ACL
 * decides.
 *
 * <p>The owner is the creator the repository recorded when the sheet was first stored
 * ({@link AssetEntry#getCreatedUsername()} of the entry held by the parent folder). It is never
 * read from the entry a caller passes in: a global-scope {@link AssetEntry} carries no user (the
 * constructor drops it outside the user scope) and its properties may come from a request. The
 * recorded creator is a bare user name, so the caller must also be in the entry's org.
 */
public final class WizManagedAssetPermission {
   /** Folder of the worksheets Wiz chat builds, one per conversation turn. */
   public static final String WORKSHEET_ROOT_FOLDER_PATH =
      "worksheets-7a3f9c2e-8b5d-4f6a-b1c4-3e7d0a9f2b8c";

   /** Folder of the viewsheets Wiz chat builds, one per chart. */
   public static final String VISUALIZATION_ROOT_FOLDER_PATH =
      "visualizations-593bb4a4-fd6d-4178-b3f0-c89dad407f02";

   /** The rule's answer for a managed entry. */
   public enum Decision { GRANT, DENY }

   private WizManagedAssetPermission() {
   }

   /**
    * Tells whether {@code entry} is one of the two roots or anything under them, whatever its
    * type. Used by listings that read storage directly, without a permission check, to leave
    * chat assets out.
    */
   public static boolean isManaged(AssetEntry entry) {
      if(entry == null || entry.getScope() != AssetRepository.GLOBAL_SCOPE ||
         entry.getPath() == null)
      {
         return false;
      }

      String path = entry.getPath();
      return isRootOrUnder(path, WORKSHEET_ROOT_FOLDER_PATH) ||
         isRootOrUnder(path, VISUALIZATION_ROOT_FOLDER_PATH);
   }

   /**
    * Decides {@code action} on {@code entry} for {@code user}.
    *
    * @param storedEntry looks up the entry as the repository stores it (in its parent folder),
    *                    or {@code null} if it is not stored. Called only for a managed sheet.
    *
    * @return {@code null} if the entry is not managed (or there is no user to decide for), so
    *         the ACL decides; otherwise the rule's final answer.
    */
   public static Decision decide(Principal user, AssetEntry entry, ResourceAction action,
                                 Supplier<AssetEntry> storedEntry)
   {
      if(user == null || entry == null || entry.getScope() != AssetRepository.GLOBAL_SCOPE) {
         return null;
      }

      String path = entry.getPath();
      String root = path == null ? null :
         isRootOrUnder(path, WORKSHEET_ROOT_FOLDER_PATH) ? WORKSHEET_ROOT_FOLDER_PATH :
         isRootOrUnder(path, VISUALIZATION_ROOT_FOLDER_PATH) ? VISUALIZATION_ROOT_FOLDER_PATH :
         null;

      if(root == null) {
         return null;
      }

      String typeRoot = rootFor(entry);

      // a worksheet's tables and columns (and other non-folder, non-sheet entries) are reached
      // through their sheet, which this rule already guards; the ACL keeps deciding those
      if(typeRoot == null) {
         return null;
      }

      // a folder or sheet of the other root's kind does not belong here
      if(!root.equals(typeRoot)) {
         return Decision.DENY;
      }

      if(path.equals(root)) {
         return isRootFolderType(entry) &&
            (action == ResourceAction.READ || action == ResourceAction.WRITE) ?
            Decision.GRANT : Decision.DENY;
      }

      if(!isDirectChild(path, root) || !isSheetType(entry) ||
         (action != ResourceAction.READ && action != ResourceAction.WRITE &&
          action != ResourceAction.DELETE))
      {
         return Decision.DENY;
      }

      IdentityID caller = IdentityID.getIdentityIDFromKey(user.getName());

      if(caller == null || caller.getName() == null || caller.getOrgID() == null ||
         !caller.getOrgID().equalsIgnoreCase(entry.getOrgID()))
      {
         return Decision.DENY;
      }

      AssetEntry stored = storedEntry == null ? null : storedEntry.get();
      String creator = stored == null ? null : stored.getCreatedUsername();
      return creator != null && creator.equals(caller.getName()) ?
         Decision.GRANT : Decision.DENY;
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

   private static boolean isRootOrUnder(String path, String root) {
      return path.equals(root) || path.startsWith(root + "/");
   }

   private static boolean isDirectChild(String path, String root) {
      return path.length() > root.length() + 1 && path.startsWith(root + "/") &&
         path.indexOf('/', root.length() + 1) < 0;
   }
}
