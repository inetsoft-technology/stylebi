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

package inetsoft.web.wiz;

import inetsoft.sree.security.*;
import inetsoft.sree.security.support.SecurityTestDataBuilder;
import inetsoft.test.*;
import inetsoft.uql.asset.AssetEntry;
import inetsoft.uql.asset.AssetRepository;
import inetsoft.uql.util.Identity;
import inetsoft.util.ThreadContext;
import inetsoft.web.wiz.WizRequirementChecker.Outcome;
import inetsoft.web.wiz.WizRequirementChecker.Reason;
import inetsoft.web.wiz.WizRequirements.Requirement;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.security.Principal;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * Which StyleBI permissions an identity holds, and granting the ones it lacks, against a real
 * security engine: a user is judged by the roles and groups the provider gives them, a role or a
 * group as itself.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class WizRequirementCheckerTest {
   private static final String ORG = "wizreqorg";
   private static final String FOLDER = WizRequirements.FOLDER_VIZ_WRITE.resource();

   private SecurityTestDataBuilder builder;
   private SecurityProvider provider;
   private Principal savedContextPrincipal;
   private Principal savedPrincipal;

   @BeforeEach
   void setUp() throws Exception {
      savedContextPrincipal = ThreadContext.getContextPrincipal();
      savedPrincipal = ThreadContext.getPrincipal();

      builder = SecurityTestDataBuilder.create()
         .addOrg("wizReqOrgName", ORG)
         .addUser("plain", ORG, "password")
         .addUser("other", ORG, "password")
         .addUser("viaRole", ORG, "password")
         .addUser("viaGroup", ORG, "password")
         .addUser("siteadmin", ORG, "password")
         .addRole("r1", ORG)
         .addRole("r2", ORG)
         .addRole("r3", ORG)
         .addUserToRole("viaRole", "r1", ORG)
         .addGroup("g1", ORG)
         .addRoleToGroup("r2", "g1", ORG)
         .addUserToGroup("viaGroup", "g1", ORG)
         .addSysAdminRole("siteAdminRole", ORG)
         .addUserToRole("siteadmin", "siteAdminRole", ORG)
         // the Dashboard action goes to role r1, the Data Worksheet action to role r2 (so to g1)
         .grantPermission(ResourceType.VIEWSHEET, "*", ResourceAction.ACCESS, "r1",
                          Identity.ROLE, ORG)
         .markPermissionEdited(ResourceType.VIEWSHEET, "*", ORG)
         .grantPermission(ResourceType.WORKSHEET, "*", ResourceAction.ACCESS, "r2",
                          Identity.ROLE, ORG)
         .markPermissionEdited(ResourceType.WORKSHEET, "*", ORG)
         .setup();

      provider = SecurityEngine.getSecurity().getSecurityProvider();
      ThreadContext.setContextPrincipal(builder.principalOf("plain", ORG));
   }

   @AfterEach
   void tearDown() {
      for(Requirement requirement : WizRequirements.ALL) {
         provider.removePermission(requirement.type(), requirement.resource(), ORG);
      }

      provider.removePermission(ResourceType.REPORT, "/", ORG);
      provider.removePermission(ResourceType.ASSET, "/", ORG);
      ThreadContext.setContextPrincipal(savedContextPrincipal);
      ThreadContext.setPrincipal(savedPrincipal);

      if(builder != null) {
         builder.teardown();
      }
   }

   private static IdentityID id(String name) {
      return new IdentityID(name, ORG);
   }

   private List<String> missing(int type, String name, Requirement... requirements) {
      return WizRequirementChecker.missing(provider, type, id(name), List.of(requirements));
   }

   private Outcome grant(int type, String name, List<Requirement> requirements) {
      return WizRequirementChecker.grant(provider, type, id(name), ORG, requirements, true, false);
   }

   // ---- who is judged how ------------------------------------------------------------------

   @Test
   void aRoleAndAGroupAreJudgedAsThemselves() {
      Principal role = WizRequirementChecker.principalFor(Identity.ROLE, id("r1"));
      Principal group = WizRequirementChecker.principalFor(Identity.GROUP, id("g1"));
      Principal user = WizRequirementChecker.principalFor(Identity.USER, id("plain"));

      assertEquals("true", ((SRPrincipal) role).getProperty("virtual"));
      assertEquals("role", ((SRPrincipal) role).getProperty("identity_type"));
      assertEquals("true", ((SRPrincipal) group).getProperty("virtual"));
      assertEquals("group", ((SRPrincipal) group).getProperty("identity_type"));
      assertNull(((SRPrincipal) user).getProperty("virtual"));
   }

   @Test
   void aUserHoldsWhatTheirRoleHolds() {
      assertEquals(List.of(), missing(Identity.USER, "viaRole", WizRequirements.COMPOSER_DASHBOARD));
      assertEquals(List.of("composer.dashboard"),
                   missing(Identity.USER, "plain", WizRequirements.COMPOSER_DASHBOARD));
   }

   @Test
   void aRoleHoldsWhatIsGrantedToIt() {
      assertEquals(List.of(), missing(Identity.ROLE, "r1", WizRequirements.COMPOSER_DASHBOARD));
      assertEquals(List.of("composer.dashboard"),
                   missing(Identity.ROLE, "r3", WizRequirements.COMPOSER_DASHBOARD));
   }

   @Test
   void aGroupHoldsWhatItsRolesHold() {
      // the Data Worksheet action is granted to role r2, which group g1 holds
      assertEquals(List.of(), missing(Identity.GROUP, "g1", WizRequirements.COMPOSER_WORKSHEET));
      assertEquals(List.of("composer.dashboard"),
                   missing(Identity.GROUP, "g1", WizRequirements.COMPOSER_DASHBOARD));
      // and so does a user of that group
      assertEquals(List.of(), missing(Identity.USER, "viaGroup", WizRequirements.COMPOSER_WORKSHEET));
   }

   @Test
   void anAdministratorHoldsEverything() {
      assertEquals(List.of(), missing(Identity.USER, "siteadmin",
                                      WizRequirements.COMPOSER_DASHBOARD,
                                      WizRequirements.PHYSICAL_TABLE,
                                      WizRequirements.FOLDER_VIZ_WRITE));
   }

   @Test
   void physicalTableIsDeniedUntilGranted() {
      assertEquals(List.of("physical.table"),
                   missing(Identity.USER, "plain", WizRequirements.PHYSICAL_TABLE));
   }

   @Test
   void aToolbarActionIsHeldByEveryoneUntilItIsRestricted() {
      assertEquals(List.of(), missing(Identity.USER, "plain", WizRequirements.TOOLBAR_EXPORT));

      Permission restricted = new Permission();
      restricted.setRoleGrantsForOrg(ResourceAction.READ, Set.of("r1"), ORG);
      restricted.updateGrantAllByOrg(ORG, true);
      provider.setPermission(ResourceType.VIEWSHEET_TOOLBAR_ACTION, "Export", restricted, ORG);

      assertEquals(List.of("toolbar.export"),
                   missing(Identity.USER, "plain", WizRequirements.TOOLBAR_EXPORT));
      assertEquals(List.of(), missing(Identity.USER, "viaRole", WizRequirements.TOOLBAR_EXPORT));
   }

   @Test
   void aFolderIsDeniedToAnOrdinaryUserByDefault() {
      assertEquals(List.of("folder.viz.write"),
                   missing(Identity.USER, "plain", WizRequirements.FOLDER_VIZ_WRITE));
   }

   @Test
   void nothingToCheckMeansNothingMissing() {
      assertEquals(List.of(), WizRequirementChecker.missing(provider, Identity.USER, id("plain"),
                                                            List.of()));
   }

   // ---- granting ---------------------------------------------------------------------------

   @Test
   void grantingAUserTheActionsMakesThemHoldThem() {
      List<Requirement> chat = List.of(WizRequirements.COMPOSER_DASHBOARD,
                                       WizRequirements.COMPOSER_WORKSHEET,
                                       WizRequirements.PHYSICAL_TABLE);
      assertEquals(3, missing(Identity.USER, "plain", chat.toArray(new Requirement[0])).size());

      Outcome outcome = grant(Identity.USER, "plain", chat);

      assertEquals(List.of("composer.dashboard", "composer.worksheet", "physical.table"),
                   outcome.granted());
      assertTrue(outcome.notGrantable().isEmpty());
      assertEquals(List.of(), missing(Identity.USER, "plain", chat.toArray(new Requirement[0])));
   }

   @Test
   void aGrantOnlyAddsAndKeepsWhoAlreadyHadIt() {
      grant(Identity.USER, "plain", List.of(WizRequirements.COMPOSER_DASHBOARD));

      // role r1 still holds it, and so does the new user
      assertEquals(List.of(), missing(Identity.ROLE, "r1", WizRequirements.COMPOSER_DASHBOARD));
      assertEquals(List.of(), missing(Identity.USER, "viaRole", WizRequirements.COMPOSER_DASHBOARD));
      assertEquals(List.of(), missing(Identity.USER, "plain", WizRequirements.COMPOSER_DASHBOARD));
      // somebody else is still refused
      assertEquals(List.of("composer.dashboard"),
                   missing(Identity.USER, "other", WizRequirements.COMPOSER_DASHBOARD));
   }

   @Test
   void aRoleAndAGroupCanBeGrantedToo() {
      grant(Identity.ROLE, "r3", List.of(WizRequirements.PHYSICAL_TABLE));
      grant(Identity.GROUP, "g1", List.of(WizRequirements.COMPOSER_DASHBOARD));

      assertEquals(List.of(), missing(Identity.ROLE, "r3", WizRequirements.PHYSICAL_TABLE));
      assertEquals(List.of(), missing(Identity.GROUP, "g1", WizRequirements.COMPOSER_DASHBOARD));
      assertEquals(List.of(), missing(Identity.USER, "viaGroup", WizRequirements.COMPOSER_DASHBOARD));
   }

   @Test
   void grantingAHeldRequirementIsHarmless() {
      Outcome outcome = grant(Identity.USER, "viaRole", List.of(WizRequirements.COMPOSER_DASHBOARD));

      assertEquals(List.of("composer.dashboard"), outcome.granted());
      assertEquals(List.of(), missing(Identity.USER, "viaRole", WizRequirements.COMPOSER_DASHBOARD));
   }

   // ---- folders ----------------------------------------------------------------------------

   @Test
   void aFolderThatInheritsFromNobodyTakesAnOwnListWithTheIdentity() {
      Outcome outcome = grant(Identity.USER, "plain", List.of(WizRequirements.FOLDER_VIZ_WRITE));

      assertEquals(List.of("folder.viz.write"), outcome.granted());
      Permission stored = provider.getPermission(ResourceType.REPORT, FOLDER, ORG);
      assertNotNull(stored);
      assertTrue(stored.hasOrgEditedGrantAll(ORG));
      assertEquals(List.of(), missing(Identity.USER, "plain", WizRequirements.FOLDER_VIZ_WRITE));
   }

   @Test
   void aFolderThatInheritsFromAParentThatGrantsTheActionIsLeftAlone() {
      Permission root = new Permission();
      root.setRoleGrantsForOrg(ResourceAction.WRITE, Set.of("r1"), ORG);
      root.updateGrantAllByOrg(ORG, true);
      provider.setPermission(ResourceType.REPORT, "/", root, ORG);

      Outcome outcome = grant(Identity.USER, "other", List.of(WizRequirements.FOLDER_VIZ_WRITE));

      assertEquals(List.of(), outcome.granted());
      assertEquals(Map.of("folder.viz.write", Reason.INHERITED_FOLDER), outcome.notGrantable());
      // nothing was written, so r1 keeps what it inherits
      assertNull(provider.getPermission(ResourceType.REPORT, FOLDER, ORG));
      assertEquals(List.of(), missing(Identity.USER, "viaRole", WizRequirements.FOLDER_VIZ_WRITE));
   }

   @Test
   void aFolderWithItsOwnListGainsAnEntryAndKeepsTheOthers() {
      Permission own = new Permission();
      own.setRoleGrantsForOrg(ResourceAction.WRITE, Set.of("r3"), ORG);
      own.updateGrantAllByOrg(ORG, true);
      provider.setPermission(ResourceType.REPORT, FOLDER, own, ORG);

      Outcome outcome = grant(Identity.USER, "plain", List.of(WizRequirements.FOLDER_VIZ_WRITE));

      assertEquals(List.of("folder.viz.write"), outcome.granted());
      assertEquals(List.of(), missing(Identity.ROLE, "r3", WizRequirements.FOLDER_VIZ_WRITE));
      assertEquals(List.of(), missing(Identity.USER, "plain", WizRequirements.FOLDER_VIZ_WRITE));
   }

   @Test
   void theWorksheetFolderIsAnAssetFolder() {
      grant(Identity.ROLE, "r3", List.of(WizRequirements.FOLDER_WS_WRITE));

      assertNotNull(provider.getPermission(ResourceType.ASSET,
                                           WizRequirements.FOLDER_WS_WRITE.resource(), ORG));
      assertEquals(List.of(), missing(Identity.ROLE, "r3", WizRequirements.FOLDER_WS_WRITE));
   }

   // ---- who may grant ----------------------------------------------------------------------

   @Test
   void anOrganizationAdministratorCannotChangeWhatOnlyASiteAdministratorMay() {
      Requirement siteOnly = new Requirement("site.only", ResourceType.EM_COMPONENT,
                                             "settings/general", ResourceAction.ACCESS);

      Outcome outcome = WizRequirementChecker.grant(provider, Identity.USER, id("plain"), ORG,
                                                    List.of(siteOnly), false, true);

      assertEquals(List.of(), outcome.granted());
      assertEquals(Map.of("site.only", Reason.SITE_ADMIN_ONLY), outcome.notGrantable());
   }

   @Test
   void aSingleTenantDeploymentHasNoSuchRestriction() {
      Requirement requirement = new Requirement("x", ResourceType.VIEWSHEET, "*",
                                                ResourceAction.ACCESS);

      Outcome outcome = WizRequirementChecker.grant(provider, Identity.USER, id("plain"), ORG,
                                                    List.of(requirement), false, false);

      assertEquals(List.of("x"), outcome.granted());
   }

   // ---- the folders a grant is about must exist ------------------------------------------------

   @Test
   void aMissingVisualizationFolderIsCreatedAsARepositoryFolder() throws Exception {
      AssetRepository repository = mock(AssetRepository.class);
      when(repository.containsEntry(any(AssetEntry.class))).thenReturn(false);
      Principal admin = mock(Principal.class);

      assertTrue(WizRequirementChecker.ensureFolder(repository, WizRequirements.FOLDER_VIZ_WRITE,
                                                    admin));

      org.mockito.ArgumentCaptor<AssetEntry> captor =
         org.mockito.ArgumentCaptor.forClass(AssetEntry.class);
      verify(repository).addFolder(captor.capture(), eq(admin));
      assertEquals(AssetEntry.Type.REPOSITORY_FOLDER, captor.getValue().getType());
      assertEquals(WizRequirements.FOLDER_VIZ_WRITE.resource(), captor.getValue().getPath());
   }

   @Test
   void aMissingWorksheetFolderIsCreatedAsAFolder() throws Exception {
      AssetRepository repository = mock(AssetRepository.class);
      when(repository.containsEntry(any(AssetEntry.class))).thenReturn(false);

      assertTrue(WizRequirementChecker.ensureFolder(repository, WizRequirements.FOLDER_WS_WRITE,
                                                    mock(Principal.class)));

      org.mockito.ArgumentCaptor<AssetEntry> captor =
         org.mockito.ArgumentCaptor.forClass(AssetEntry.class);
      verify(repository).addFolder(captor.capture(), any(Principal.class));
      assertEquals(AssetEntry.Type.FOLDER, captor.getValue().getType());
      assertEquals(WizRequirements.FOLDER_WS_WRITE.resource(), captor.getValue().getPath());
   }

   @Test
   void anExistingFolderIsLeftAlone() throws Exception {
      AssetRepository repository = mock(AssetRepository.class);
      when(repository.containsEntry(any(AssetEntry.class))).thenReturn(true);

      assertFalse(WizRequirementChecker.ensureFolder(repository, WizRequirements.FOLDER_VIZ_WRITE,
                                                     mock(Principal.class)));

      verify(repository, never()).addFolder(any(AssetEntry.class), any(Principal.class));
   }

   @Test
   void aRequirementThatIsNotAFolderCreatesNothing() throws Exception {
      AssetRepository repository = mock(AssetRepository.class);

      assertFalse(WizRequirementChecker.ensureFolder(repository, WizRequirements.COMPOSER_DASHBOARD,
                                                     mock(Principal.class)));

      verifyNoInteractions(repository);
   }

   @Test
   void aFolderCreatedByAnotherCallerInTheMeantimeIsNotAnError() throws Exception {
      AssetRepository repository = mock(AssetRepository.class);
      when(repository.containsEntry(any(AssetEntry.class))).thenReturn(false, true);
      doThrow(new RuntimeException("exists")).when(repository)
         .addFolder(any(AssetEntry.class), any(Principal.class));

      assertFalse(WizRequirementChecker.ensureFolder(repository, WizRequirements.FOLDER_VIZ_WRITE,
                                                     mock(Principal.class)));
   }

   @Test
   void aFailureToCreateTheFolderIsReported() throws Exception {
      AssetRepository repository = mock(AssetRepository.class);
      when(repository.containsEntry(any(AssetEntry.class))).thenReturn(false);
      doThrow(new RuntimeException("denied")).when(repository)
         .addFolder(any(AssetEntry.class), any(Principal.class));

      assertThrows(RuntimeException.class,
                   () -> WizRequirementChecker.ensureFolder(
                      repository, WizRequirements.FOLDER_VIZ_WRITE, mock(Principal.class)));
   }
}
