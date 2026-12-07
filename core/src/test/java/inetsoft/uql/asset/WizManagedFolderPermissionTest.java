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

/*
 * Wiz chat writes its intermediate worksheets and viewsheets into two global-scope folders. A
 * chat asset is visible to its creator only: the folders follow their own rule
 * (WizManagedAssetPermission), decided first in AbstractAssetEngine.checkAssetPermission0 and
 * final, so neither the repository ACL, nor an administrator role, nor the wiz-principal bypass
 * reaches another user's asset.
 *
 * [ordinary user, no grants]   creates the root folder on first use, then saves, reopens,
 *                              overwrites and deletes their own chat worksheet and viewsheet
 * [another ordinary user]      refused READ/WRITE/DELETE on them, cannot delete them, and does
 *                              not see them when listing the folder
 * [user granted the folders]   an explicit EM grant on both roots still reaches nothing of
 *                              another user's (the same grant on an ordinary folder works: control)
 * [site admin]                 refused too, and sees only their own when listing
 * [wiz-tagged non-owner]       refused, although the same principal passes everywhere else
 *                              (control: WRITE on the global root)
 * [same user, other folder]    still refused WRITE on an ordinary global folder   (control)
 */

import inetsoft.sree.SreeEnv;
import inetsoft.sree.security.*;
import inetsoft.sree.security.support.SecurityTestDataBuilder;
import inetsoft.test.*;
import inetsoft.uql.asset.internal.AssetUtil;
import inetsoft.uql.asset.internal.WizManagedAssetPermission;
import inetsoft.uql.util.Identity;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.util.MessageException;
import inetsoft.util.ThreadContext;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.function.Executable;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.security.Principal;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("slow")
class WizManagedFolderPermissionTest {
   private static final String ORG = Organization.getDefaultOrganizationID();
   private static final String OWNER = "owner_wizfolder";
   private static final String OTHER = "other_wizfolder";
   private static final String SITE_ADMIN = "siteAdmin_wizfolder";
   private static final String GRANTEE = "grantee_wizfolder";
   private static final String GRANTED_FOLDER = "GrantedFolder_wizfolder";
   private static final ResourceAction[] ACTIONS =
      { ResourceAction.READ, ResourceAction.WRITE, ResourceAction.DELETE };

   private SecurityTestDataBuilder builder;
   private AssetRepository repository;
   private SRPrincipal owner;
   private SRPrincipal other;
   private SRPrincipal siteAdmin;
   private SRPrincipal grantee;
   private final List<AssetEntry> cleanup = new ArrayList<>();
   private String oldProvider;
   private Principal savedContextPrincipal;
   private Principal savedPrincipal;

   @BeforeEach
   void setUp() throws Exception {
      savedContextPrincipal = ThreadContext.getContextPrincipal();
      savedPrincipal = ThreadContext.getPrincipal();
      ThreadContext.setContextPrincipal(null);
      ThreadContext.setPrincipal(null);
      oldProvider = SreeEnv.getProperty("security.provider");
      SreeEnv.setProperty("security.provider", "file");

      builder = SecurityTestDataBuilder.create()
         .withMultiTenant("false")
         .addUser(OWNER, ORG, "password")
         .addUser(OTHER, ORG, "password")
         .addUser(SITE_ADMIN, ORG, "password")
         .addSysAdminRole("siteAdmins_wizfolder", ORG)
         .addUserToRole(SITE_ADMIN, "siteAdmins_wizfolder", ORG)
         .addUser(GRANTEE, ORG, "password");

      for(String folder : new String[] {
         WizManagedAssetPermission.VISUALIZATION_ROOT_FOLDER_PATH, GRANTED_FOLDER })
      {
         for(ResourceAction action : ACTIONS) {
            builder.grantPermission(ResourceType.REPORT, folder, action, GRANTEE, Identity.USER,
                                    ORG);
         }

         builder.markPermissionEdited(ResourceType.REPORT, folder, ORG);
      }

      for(ResourceAction action : ACTIONS) {
         builder.grantPermission(ResourceType.ASSET,
                                 WizManagedAssetPermission.WORKSHEET_ROOT_FOLDER_PATH, action,
                                 GRANTEE, Identity.USER, ORG);
      }

      builder.markPermissionEdited(ResourceType.ASSET,
                                   WizManagedAssetPermission.WORKSHEET_ROOT_FOLDER_PATH, ORG)
         .setup();
      assertTrue(SecurityEngine.getSecurity().isSecurityEnabled(), "test requires security on");

      repository = AssetUtil.getAssetRepository(false);
      owner = builder.principalOf(OWNER, ORG);
      other = builder.principalOf(OTHER, ORG);
      siteAdmin = builder.principalOf(SITE_ADMIN, ORG);
      grantee = builder.principalOf(GRANTEE, ORG);
      removeManagedRoots();
   }

   @AfterEach
   void tearDown() throws Exception {
      try {
         AssetRepository.IGNORE_PERM.set(true);

         try {
            for(AssetEntry entry : cleanup) {
               if(repository.containsEntry(entry)) {
                  repository.removeSheet(entry, null, true);
               }
            }
         }
         finally {
            AssetRepository.IGNORE_PERM.remove();
         }

         removeManagedRoots();
      }
      finally {
         cleanup.clear();

         if(builder != null) {
            builder.teardown();
         }

         SreeEnv.setProperty("security.provider", oldProvider == null ? "" : oldProvider);
         ThreadContext.setContextPrincipal(savedContextPrincipal);
         ThreadContext.setPrincipal(savedPrincipal);
      }
   }

   @Test
   void precondition_ownerHasNoWriteOnTheGlobalRoot() {
      AssetEntry wsRoot = new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.FOLDER,
                                         "/", null, ORG);
      AssetEntry vsRoot = new AssetEntry(AssetRepository.GLOBAL_SCOPE,
                                         AssetEntry.Type.REPOSITORY_FOLDER, "/", null, ORG);
      assertFalse(OrganizationManager.getInstance().isSiteAdmin(owner));
      assertRefused(owner, wsRoot, ResourceAction.WRITE);
      assertRefused(owner, vsRoot, ResourceAction.WRITE);
   }

   @Test
   void ordinaryUserCanRunTheWholeLifecycleOfOwnChatWorksheet() throws Exception {
      runLifecycle(managedWs(owner), new Worksheet());
   }

   @Test
   void ordinaryUserCanRunTheWholeLifecycleOfOwnChatViewsheet() throws Exception {
      runLifecycle(managedVs(owner), new Viewsheet());
   }

   @Test
   void anotherUserIsRefusedOnSomeoneElsesChatAssets() throws Exception {
      AssetEntry ws = save(owner, managedWs(owner), new Worksheet());
      AssetEntry vs = save(owner, managedVs(owner), new Viewsheet());

      for(AssetEntry entry : new AssetEntry[] { ws, vs }) {
         assertAll(Arrays.stream(ACTIONS)
                      .map(action -> (Executable) () -> assertRefused(other, entry, action)));
         as(other, () -> assertThrows(MessageException.class,
                                      () -> repository.removeSheet(entry, other, true)));
         assertTrue(exists(entry), "the owner's chat asset must survive");
      }
   }

   @Test
   void anotherUserDoesNotSeeSomeoneElsesChatAssetsInTheFolder() throws Exception {
      AssetEntry mine = save(other, managedVs(other), new Viewsheet());
      AssetEntry theirs = save(owner, managedVs(owner), new Viewsheet());
      List<String> listed = listVisualizations(other);

      assertTrue(listed.contains(mine.getPath()), "the user must see their own chat viewsheet");
      assertFalse(listed.contains(theirs.getPath()),
                  "the user must not see another user's chat viewsheet");
   }

   @Test
   void ordinaryGlobalFoldersStillFollowTheAcl() {
      AssetEntry elsewhere = new AssetEntry(AssetRepository.GLOBAL_SCOPE,
                                            AssetEntry.Type.VIEWSHEET,
                                            "NotWiz_" + System.nanoTime() + "/x",
                                            owner.getIdentityID(), ORG);
      assertRefused(owner, elsewhere.getParent(), ResourceAction.WRITE);
   }

   @Test
   void siteAdminIsRefusedOnSomeoneElsesChatAssets() throws Exception {
      assertTrue(OrganizationManager.getInstance().isSiteAdmin(siteAdmin));
      AssetEntry ws = save(owner, managedWs(owner), new Worksheet());
      AssetEntry vs = save(owner, managedVs(owner), new Viewsheet());

      for(AssetEntry entry : new AssetEntry[] { ws, vs }) {
         assertAll(Arrays.stream(ACTIONS)
                      .map(action -> (Executable) () -> assertRefused(siteAdmin, entry, action)));
      }

      AssetEntry own = save(siteAdmin, managedVs(siteAdmin), new Viewsheet());
      List<String> listed = listVisualizations(siteAdmin);
      assertTrue(listed.contains(own.getPath()), "the admin must see their own chat viewsheet");
      assertFalse(listed.contains(vs.getPath()), "the admin must not see another user's");
   }

   @Test
   void explicitGrantOnTheFoldersDoesNotReachSomeoneElsesChatAssets() throws Exception {
      AssetEntry granted = new AssetEntry(AssetRepository.GLOBAL_SCOPE,
                                          AssetEntry.Type.REPOSITORY_FOLDER, GRANTED_FOLDER,
                                          null, ORG);
      as(grantee, () -> assertDoesNotThrow(
         () -> repository.checkAssetPermission(grantee, granted, ResourceAction.READ),
         "the grant must work on an ordinary folder, or the refusals below prove nothing"));

      AssetEntry ws = save(owner, managedWs(owner), new Worksheet());
      AssetEntry vs = save(owner, managedVs(owner), new Viewsheet());

      for(AssetEntry entry : new AssetEntry[] { ws, vs }) {
         assertAll(Arrays.stream(ACTIONS)
                      .map(action -> (Executable) () -> assertRefused(grantee, entry, action)));
      }
   }

   @Test
   void wizTaggedNonOwnerIsRefused() throws Exception {
      SRPrincipal wizOther = builder.principalOf(OTHER, ORG);
      wizOther.setProperty("wiz", "true");
      AssetEntry globalRoot = new AssetEntry(AssetRepository.GLOBAL_SCOPE,
                                             AssetEntry.Type.REPOSITORY_FOLDER, "/", null, ORG);
      as(wizOther, () -> assertDoesNotThrow(
         () -> repository.checkAssetPermission(wizOther, globalRoot, ResourceAction.WRITE),
         "the wiz bypass must be in effect, or the refusals below prove nothing"));

      AssetEntry ws = save(owner, managedWs(owner), new Worksheet());
      AssetEntry vs = save(owner, managedVs(owner), new Viewsheet());

      for(AssetEntry entry : new AssetEntry[] { ws, vs }) {
         assertAll(Arrays.stream(ACTIONS)
                      .map(action -> (Executable) () -> assertRefused(wizOther, entry, action)));
         as(wizOther, () -> assertThrows(MessageException.class, () -> repository.getSheet(
            entry, wizOther, true, AssetContent.ALL), "opening must be refused"));
      }
   }

   private List<String> listVisualizations(SRPrincipal user) {
      AssetEntry root = new AssetEntry(
         AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.REPOSITORY_FOLDER,
         WizManagedAssetPermission.VISUALIZATION_ROOT_FOLDER_PATH, null, ORG);
      List<String> listed = new ArrayList<>();
      as(user, () -> Arrays.stream(repository.getEntries(
            root, user, ResourceAction.READ, new AssetEntry.Selector(AssetEntry.Type.VIEWSHEET)))
         .map(AssetEntry::getPath)
         .forEach(listed::add));
      return listed;
   }

   private void runLifecycle(AssetEntry entry, AbstractSheet sheet) throws Exception {
      AssetEntry saved = save(owner, entry, sheet);

      for(ResourceAction action : ACTIONS) {
         as(owner, () -> assertDoesNotThrow(
            () -> repository.checkAssetPermission(owner, saved, action),
            OWNER + " must pass " + action + " on own " + saved));
      }

      as(owner, () -> assertNotNull(repository.getSheet(saved, owner, true, AssetContent.ALL)));
      as(owner, () -> assertDoesNotThrow(() -> repository.setSheet(saved, sheet, owner, true),
                                         "overwrite of own chat asset"));
      as(owner, () -> assertDoesNotThrow(() -> repository.removeSheet(saved, owner, true),
                                         "delete of own chat asset"));
      assertFalse(exists(saved));
   }

   /** Saves as {@code user}, with no bypass, as the wiz chat services do on first use. */
   private AssetEntry save(SRPrincipal user, AssetEntry entry, AbstractSheet sheet) {
      cleanup.add(entry);
      as(user, () -> {
         AssetEntry root = entry.getParent();

         if(!repository.containsEntry(root)) {
            WizManagedAssetPermission.ensureRootFolder(repository, root, user);
         }

         repository.setSheet(entry, sheet, user, true);
      });
      AssetEntry reopened = AssetEntry.createAssetEntry(entry.toIdentifier());
      assertTrue(exists(reopened));
      return reopened;
   }

   private static AssetEntry managedWs(SRPrincipal user) {
      return new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.WORKSHEET,
                            WizManagedAssetPermission.WORKSHEET_ROOT_FOLDER_PATH + "/" +
                               UUID.randomUUID(), user.getIdentityID(), ORG);
   }

   private static AssetEntry managedVs(SRPrincipal user) {
      return new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.VIEWSHEET,
                            WizManagedAssetPermission.VISUALIZATION_ROOT_FOLDER_PATH + "/" +
                               UUID.randomUUID(), user.getIdentityID(), ORG);
   }

   private void removeManagedRoots() throws Exception {
      AssetRepository.IGNORE_PERM.set(true);

      try {
         for(AssetEntry root : new AssetEntry[] {
            new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.FOLDER,
                           WizManagedAssetPermission.WORKSHEET_ROOT_FOLDER_PATH, null, ORG),
            new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.REPOSITORY_FOLDER,
                           WizManagedAssetPermission.VISUALIZATION_ROOT_FOLDER_PATH, null, ORG) })
         {
            if(repository.containsEntry(root)) {
               repository.removeFolder(root, null, true);
            }
         }
      }
      finally {
         AssetRepository.IGNORE_PERM.remove();
      }
   }

   private void assertRefused(SRPrincipal user, AssetEntry entry, ResourceAction action) {
      as(user, () -> assertThrows(
         MessageException.class, () -> repository.checkAssetPermission(user, entry, action),
         user.getName() + " must be refused " + action + " on " + entry));
   }

   private boolean exists(AssetEntry entry) {
      try {
         return repository.containsEntry(AssetEntry.createAssetEntry(entry.toIdentifier()));
      }
      catch(Exception ex) {
         throw new AssertionError(ex);
      }
   }

   /** Runs as the request thread of {@code user} does: with it as the thread principal. */
   private static void as(Principal user, ThrowingRunnable runnable) {
      Principal context = ThreadContext.getContextPrincipal();
      Principal principal = ThreadContext.getPrincipal();
      ThreadContext.setContextPrincipal(user);
      ThreadContext.setPrincipal(user);

      try {
         runnable.run();
      }
      catch(RuntimeException | Error ex) {
         throw ex;
      }
      catch(Throwable ex) {
         throw new AssertionError(ex);
      }
      finally {
         ThreadContext.setContextPrincipal(context);
         ThreadContext.setPrincipal(principal);
      }
   }

   @FunctionalInterface
   private interface ThrowingRunnable {
      void run() throws Throwable;
   }
}
