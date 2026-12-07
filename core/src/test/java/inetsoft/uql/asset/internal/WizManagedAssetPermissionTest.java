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
 * per-chart viewsheets). A chat asset is visible to its creator only, so for anything under the
 * two roots the rule is authoritative: GRANT or DENY, never "ask the ACL".
 *
 * [root folder]        GRANT READ and WRITE (list, add a child) for any user; DENY DELETE/ADMIN
 * [own direct child]   GRANT READ, WRITE, DELETE; owner = creator recorded on the STORED entry
 * [other's child]      DENY (no ACL fallback, so no grant or admin role reaches it)
 * [creator only on the passed entry, or not stored]  DENY
 * [same name, other org]  DENY
 * [nested folder or sheet, sheet of the other root's kind]  DENY
 * [table/column under a managed worksheet]  null (reached through the sheet; ACL decides)
 * [other scope, other global folder, lookalike prefix]  null (not managed)
 */

import inetsoft.sree.security.IdentityID;
import inetsoft.sree.security.ResourceAction;
import inetsoft.uql.asset.AssetEntry;
import inetsoft.uql.asset.AssetRepository;
import inetsoft.uql.asset.internal.WizManagedAssetPermission.Decision;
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
   private static final ResourceAction[] RWD =
      { ResourceAction.READ, ResourceAction.WRITE, ResourceAction.DELETE };

   @Test
   void rootFoldersGrantReadAndWriteAndDenyTheRest() {
      for(AssetEntry root : new AssetEntry[] { wsRoot(), vsRoot() }) {
         assertEquals(Decision.GRANT, decide(BOB_P, root, ResourceAction.READ), root.toString());
         assertEquals(Decision.GRANT, decide(BOB_P, root, ResourceAction.WRITE), root.toString());
         assertEquals(Decision.DENY, decide(BOB_P, root, ResourceAction.DELETE), root.toString());
         assertEquals(Decision.DENY, decide(BOB_P, root, ResourceAction.ADMIN), root.toString());
      }
   }

   @Test
   void parentOfAManagedSheetIsTheGrantedRoot() {
      // setSheet checks WRITE on entry.getParent() when it adds a new sheet
      assertEquals(Decision.GRANT, decide(ALICE_P, ws(ALICE).getParent(), ResourceAction.WRITE));
      assertEquals(Decision.GRANT, decide(ALICE_P, vs(ALICE).getParent(), ResourceAction.WRITE));
   }

   @Test
   void ownerIsGrantedReadWriteDelete() {
      for(AssetEntry entry : new AssetEntry[] { ws(ALICE), vs(ALICE) }) {
         for(ResourceAction action : RWD) {
            assertEquals(Decision.GRANT, decide(ALICE_P, entry, action), action + " " + entry);
         }

         assertEquals(Decision.DENY, decide(ALICE_P, entry, ResourceAction.ADMIN));
      }
   }

   @Test
   void everyoneElseIsDenied() {
      for(AssetEntry entry : new AssetEntry[] { ws(ALICE), vs(ALICE) }) {
         for(ResourceAction action : RWD) {
            assertEquals(Decision.DENY, decide(BOB_P, entry, action), action + " " + entry);
         }
      }
   }

   @Test
   void sameNameInAnotherOrgIsDenied() {
      Principal otherOrgAlice = principal(new IdentityID("alice", "other-org"));
      assertEquals(Decision.DENY, decide(otherOrgAlice, vs(ALICE), ResourceAction.READ));
   }

   @Test
   void sheetWithoutRecordedCreatorIsDenied() {
      assertEquals(Decision.DENY, decide(ALICE_P, vsOf(null, VISUALIZATION_ROOT_FOLDER_PATH + "/x"),
                                         ResourceAction.READ));
   }

   @Test
   void creatorOnThePassedEntryIsIgnored() {
      // a request may carry entry properties; only the stored copy's creator counts
      AssetEntry passed = vs(ALICE);
      AssetEntry stored = vs(BOB);
      assertEquals(Decision.DENY, WizManagedAssetPermission.decide(
         ALICE_P, passed, ResourceAction.READ, () -> stored));
      assertEquals(Decision.DENY, WizManagedAssetPermission.decide(
         ALICE_P, passed, ResourceAction.READ, () -> null));
   }

   @Test
   void storedEntryIsNotLookedUpForRootFoldersOrForeignPaths() {
      Supplier<AssetEntry> mustNotBeCalled = () -> {
         throw new AssertionError("stored entry looked up");
      };
      assertEquals(Decision.GRANT, WizManagedAssetPermission.decide(
         ALICE_P, vsRoot(), ResourceAction.WRITE, mustNotBeCalled));
      assertNull(WizManagedAssetPermission.decide(
         ALICE_P, vsOf(ALICE, "Sales/x"), ResourceAction.READ, mustNotBeCalled));
   }

   @Test
   void nestedFoldersAndSheetsAreDenied() {
      assertEquals(Decision.DENY, decide(ALICE_P, vsOf(ALICE, VISUALIZATION_ROOT_FOLDER_PATH + "/a/b"),
                                         ResourceAction.READ));
      assertEquals(Decision.DENY, decide(ALICE_P, new AssetEntry(
         AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.REPOSITORY_FOLDER,
         VISUALIZATION_ROOT_FOLDER_PATH + "/sub", null, ORG), ResourceAction.WRITE));
   }

   @Test
   void sheetOfTheOtherRootsKindIsDenied() {
      assertEquals(Decision.DENY, decide(ALICE_P, created(new AssetEntry(
         AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.VIEWSHEET,
         WORKSHEET_ROOT_FOLDER_PATH + "/x", null, ORG), ALICE), ResourceAction.READ));
      assertEquals(Decision.DENY, decide(ALICE_P, created(new AssetEntry(
         AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.WORKSHEET,
         VISUALIZATION_ROOT_FOLDER_PATH + "/x", null, ORG), ALICE), ResourceAction.READ));
   }

   @Test
   void worksheetTablesAndColumnsAreLeftToTheAcl() {
      assertNull(decide(ALICE_P, new AssetEntry(
         AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.TABLE,
         WORKSHEET_ROOT_FOLDER_PATH + "/3b1e2c4d/Query1", null, ORG), ResourceAction.READ));
   }

   @Test
   void unmanagedEntriesAreLeftToTheAcl() {
      assertNull(decide(ALICE_P, created(new AssetEntry(
         AssetRepository.USER_SCOPE, AssetEntry.Type.VIEWSHEET,
         VISUALIZATION_ROOT_FOLDER_PATH + "/x", ALICE, ORG), ALICE), ResourceAction.READ));
      assertNull(decide(ALICE_P, vsOf(ALICE, "Sales/x"), ResourceAction.READ));
      assertNull(decide(ALICE_P, vsOf(ALICE, VISUALIZATION_ROOT_FOLDER_PATH + "-evil/a"),
                        ResourceAction.READ));
      assertNull(decide(ALICE_P, new AssetEntry(
         AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.REPOSITORY_FOLDER, "/", null, ORG),
                        ResourceAction.WRITE));
   }

   @Test
   void noUserOrEntryIsLeftToTheCaller() {
      assertNull(decide(null, vs(ALICE), ResourceAction.READ));
      assertNull(decide(ALICE_P, null, ResourceAction.READ));
   }

   @Test
   void isManagedCoversTheRootsAndEverythingUnderThem() {
      assertTrue(WizManagedAssetPermission.isManaged(vsRoot()));
      assertTrue(WizManagedAssetPermission.isManaged(wsRoot()));
      assertTrue(WizManagedAssetPermission.isManaged(vs(ALICE)));
      assertTrue(WizManagedAssetPermission.isManaged(ws(ALICE)));
      assertTrue(WizManagedAssetPermission.isManaged(new AssetEntry(
         AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.TABLE,
         WORKSHEET_ROOT_FOLDER_PATH + "/3b1e2c4d/Query1", null, ORG)));
      assertFalse(WizManagedAssetPermission.isManaged(vsOf(ALICE, "Sales/x")));
      assertFalse(WizManagedAssetPermission.isManaged(
         vsOf(ALICE, VISUALIZATION_ROOT_FOLDER_PATH + "-evil/a")));
      assertFalse(WizManagedAssetPermission.isManaged(null));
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

   /** Decides with the entry itself standing in for the copy its parent folder stores. */
   private static Decision decide(Principal user, AssetEntry entry, ResourceAction action) {
      return WizManagedAssetPermission.decide(user, entry, action, () -> entry);
   }

   /** The rule only reads {@link Principal#getName()}, which is the identity key, as on SRPrincipal. */
   private static Principal principal(IdentityID id) {
      String name = id.convertToKey();
      return () -> name;
   }
}
