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

/*
 * The two folders Wiz chat writes its intermediate assets to (the per-turn worksheets and the
 * per-chart viewsheets) are ordinary global-scope folders. Chat must work for any user of the
 * org whatever the repository ACL says, and a user must only reach the assets they created.
 *
 * [root folder]        READ and WRITE (add a child) for any user, never DELETE (so it cannot be
 *                      deleted, renamed or moved through this grant)
 * [own direct child]   READ, WRITE, DELETE; the owner is the creator recorded on the STORED entry
 * [other's child]      nothing (falls through to the normal ACL)
 * [creator only on the passed entry, or not stored]  nothing
 * [same name, other org]  nothing
 * [nested / wrong type / wrong scope / other global folder]  nothing
 */

import inetsoft.sree.security.IdentityID;
import inetsoft.sree.security.ResourceAction;
import inetsoft.uql.asset.AssetEntry;
import inetsoft.uql.asset.AssetRepository;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.security.Principal;
import java.util.function.Supplier;

import static inetsoft.uql.asset.internal.WizManagedAssetPermission.VISUALIZATION_ROOT_FOLDER_PATH;
import static inetsoft.uql.asset.internal.WizManagedAssetPermission.WORKSHEET_ROOT_FOLDER_PATH;
import static org.junit.jupiter.api.Assertions.*;

@Tag("core")
class WizManagedAssetPermissionTest {
   private static final String ORG = "host-org";
   private static final IdentityID ALICE = new IdentityID("alice", ORG);
   private static final IdentityID BOB = new IdentityID("bob", ORG);
   private static final Principal ALICE_P = principal(ALICE);
   private static final Principal BOB_P = principal(BOB);

   @Test
   void rootFoldersAllowReadAndWriteButNotDelete() {
      for(AssetEntry root : new AssetEntry[] { wsRoot(), vsRoot() }) {
         assertTrue(isGranted(ALICE_P, root, ResourceAction.READ), root.toString());
         assertTrue(isGranted(ALICE_P, root, ResourceAction.WRITE), root.toString());
         assertFalse(isGranted(ALICE_P, root, ResourceAction.DELETE), root.toString());
         assertFalse(isGranted(ALICE_P, root, ResourceAction.ADMIN), root.toString());
      }
   }

   @Test
   void parentOfAManagedSheetIsTheGrantedRoot() {
      // setSheet checks WRITE on entry.getParent() when it adds a new sheet
      assertTrue(isGranted(ALICE_P, ws(ALICE).getParent(), ResourceAction.WRITE));
      assertTrue(isGranted(ALICE_P, vs(ALICE).getParent(), ResourceAction.WRITE));
   }

   @Test
   void ownerHasReadWriteDeleteOnOwnSheets() {
      for(AssetEntry entry : new AssetEntry[] { ws(ALICE), vs(ALICE) }) {
         for(ResourceAction action : new ResourceAction[] {
            ResourceAction.READ, ResourceAction.WRITE, ResourceAction.DELETE })
         {
            assertTrue(isGranted(ALICE_P, entry, action), action + " " + entry);
         }

         assertFalse(isGranted(ALICE_P, entry, ResourceAction.ADMIN), entry.toString());
      }
   }

   @Test
   void nonOwnerGetsNothingOnOthersSheets() {
      for(AssetEntry entry : new AssetEntry[] { ws(ALICE), vs(ALICE) }) {
         for(ResourceAction action : new ResourceAction[] {
            ResourceAction.READ, ResourceAction.WRITE, ResourceAction.DELETE })
         {
            assertFalse(isGranted(BOB_P, entry, action), action + " " + entry);
         }
      }
   }

   @Test
   void sameNameInAnotherOrgIsNotTheOwner() {
      Principal otherOrgAlice = principal(new IdentityID("alice", "other-org"));
      assertFalse(isGranted(otherOrgAlice, vs(ALICE), ResourceAction.READ));
   }

   @Test
   void sheetWithoutRecordedCreatorIsNotGranted() {
      assertFalse(isGranted(ALICE_P, vsOf(null, VISUALIZATION_ROOT_FOLDER_PATH + "/x"),
                            ResourceAction.READ));
   }

   @Test
   void creatorOnThePassedEntryIsIgnored() {
      // a request may carry entry properties; only the stored copy's creator counts
      AssetEntry passed = vs(ALICE);
      AssetEntry stored = vs(BOB);
      assertFalse(WizManagedAssetPermission.isGranted(ALICE_P, passed, ResourceAction.READ,
                                                      () -> stored));
      assertFalse(WizManagedAssetPermission.isGranted(ALICE_P, passed, ResourceAction.READ,
                                                      () -> null));
   }

   @Test
   void storedEntryIsNotLookedUpForRootFoldersOrForeignPaths() {
      Supplier<AssetEntry> mustNotBeCalled = () -> {
         throw new AssertionError("stored entry looked up");
      };
      assertTrue(WizManagedAssetPermission.isGranted(ALICE_P, vsRoot(), ResourceAction.WRITE,
                                                     mustNotBeCalled));
      assertFalse(WizManagedAssetPermission.isGranted(ALICE_P, vsOf(ALICE, "Sales/x"),
                                                      ResourceAction.READ, mustNotBeCalled));
   }

   @Test
   void nestedPathsAndLookalikePrefixesAreNotGranted() {
      assertFalse(isGranted(ALICE_P, vsOf(ALICE, VISUALIZATION_ROOT_FOLDER_PATH + "/a/b"),
                            ResourceAction.READ));
      assertFalse(isGranted(ALICE_P, vsOf(ALICE, VISUALIZATION_ROOT_FOLDER_PATH + "-evil/a"),
                            ResourceAction.READ));
      assertFalse(isGranted(ALICE_P, new AssetEntry(
         AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.REPOSITORY_FOLDER,
         VISUALIZATION_ROOT_FOLDER_PATH + "/sub", null, ORG), ResourceAction.WRITE));
   }

   @Test
   void wrongTypeUnderARootIsNotGranted() {
      // a viewsheet placed under the worksheet root, and a worksheet under the viewsheet root
      assertFalse(isGranted(ALICE_P, created(new AssetEntry(
         AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.VIEWSHEET,
         WORKSHEET_ROOT_FOLDER_PATH + "/x", null, ORG), ALICE), ResourceAction.READ));
      assertFalse(isGranted(ALICE_P, created(new AssetEntry(
         AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.WORKSHEET,
         VISUALIZATION_ROOT_FOLDER_PATH + "/x", null, ORG), ALICE), ResourceAction.READ));
   }

   @Test
   void otherScopesAndOtherFoldersAreNotGranted() {
      assertFalse(isGranted(ALICE_P, created(new AssetEntry(
         AssetRepository.USER_SCOPE, AssetEntry.Type.VIEWSHEET,
         VISUALIZATION_ROOT_FOLDER_PATH + "/x", null, ORG), ALICE), ResourceAction.READ));
      assertFalse(isGranted(ALICE_P, vsOf(ALICE, "Sales/x"), ResourceAction.READ));
      assertFalse(isGranted(ALICE_P, new AssetEntry(
         AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.REPOSITORY_FOLDER, "/", null, ORG),
                            ResourceAction.WRITE));
   }

   @Test
   void nullArgumentsAreNotGranted() {
      assertFalse(isGranted(null, vs(ALICE), ResourceAction.READ));
      assertFalse(isGranted(ALICE_P, null, ResourceAction.READ));
      assertFalse(isGranted(ALICE_P, vs(ALICE), null));
   }

   private static AssetEntry wsRoot() {
      return new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.FOLDER,
                            WORKSHEET_ROOT_FOLDER_PATH, null, ORG);
   }

   private static AssetEntry vsRoot() {
      return new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.REPOSITORY_FOLDER,
                            VISUALIZATION_ROOT_FOLDER_PATH, null, ORG);
   }

   private static AssetEntry ws(IdentityID owner) {
      return created(new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.WORKSHEET,
                                    WORKSHEET_ROOT_FOLDER_PATH + "/3b1e2c4d", null, ORG), owner);
   }

   private static AssetEntry vs(IdentityID owner) {
      return vsOf(owner, VISUALIZATION_ROOT_FOLDER_PATH + "/9f8e7d6c");
   }

   private static AssetEntry vsOf(IdentityID owner, String path) {
      return created(new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.VIEWSHEET,
                                    path, null, ORG), owner);
   }

   /** Records the creator the way the repository does when it stores a sheet. */
   private static AssetEntry created(AssetEntry entry, IdentityID owner) {
      entry.setCreatedUsername(owner == null ? null : owner.getName());
      return entry;
   }

   /** Checks with the entry itself standing in for the copy its parent folder stores. */
   private static boolean isGranted(Principal user, AssetEntry entry, ResourceAction action) {
      return WizManagedAssetPermission.isGranted(user, entry, action, () -> entry);
   }

   /** The rule only reads {@link Principal#getName()}, which is the identity key, as on SRPrincipal. */
   private static Principal principal(IdentityID id) {
      String name = id.convertToKey();
      return () -> name;
   }
}
