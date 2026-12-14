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
package inetsoft.web.admin.schedule;

import inetsoft.sree.SreeEnv;
import inetsoft.sree.schedule.TimeRange;
import inetsoft.sree.security.IdentityID;
import inetsoft.sree.security.IdentityIDWithLabel;
import inetsoft.sree.security.Organization;
import inetsoft.sree.security.ResourceAction;
import inetsoft.sree.security.SRPrincipal;
import inetsoft.sree.security.ResourceType;
import inetsoft.sree.security.SecurityEngine;
import inetsoft.sree.security.SecurityProvider;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.IntegrationTestConfiguration;
import inetsoft.test.SreeHome;
import inetsoft.web.admin.deploy.DeployService;
import inetsoft.web.admin.schedule.ScheduleTaskService.ActionFeatures;
import inetsoft.web.admin.schedule.ScheduleTaskService.ExecuteAsChoices;
import inetsoft.web.admin.schedule.model.ServerLocation;
import inetsoft.web.admin.schedule.model.UsersModel;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.security.Principal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Redmine #82563: the values the Schedule page's editor offers a user, read through the service
 * the editor's own dialog model is built from: the Notification, Save to Disk and Email Delivery
 * options (the server property and the user's right must both allow), the Expand Components right,
 * the Start Time and Time Range options, the time ranges the user may use, the locales and the
 * Save to Disk formats and locations.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ScheduleTaskServiceLookupsTest {
   @BeforeEach
   void setUp() {
      scheduleService = spy(new ScheduleService(null, null, null, new ScheduleConditionService(), null,
                                                mock(DeployService.class), null, null, null,
                                                null, null, null, null));
      securityProvider = mock(SecurityProvider.class);
      securityEngine = mock(SecurityEngine.class);
      service = new ScheduleTaskService(null, null, scheduleService, null, securityProvider, null,
                                        securityEngine);
      principal = mock(Principal.class);
      when(principal.getName()).thenReturn("user~;~org1");
      saved = new String[] {
         SreeEnv.getProperty("schedule.options.notificationEmail"),
         SreeEnv.getProperty("schedule.options.saveToDisk"),
         SreeEnv.getProperty("schedule.options.emailDelivery"),
         SreeEnv.getProperty("schedule.time.ranges"),
         SreeEnv.getProperty("vsexport.menu.options"),
         SreeEnv.getProperty("locale.available")
      };
   }

   @AfterEach
   void tearDown() {
      SreeEnv.setProperty("schedule.options.notificationEmail", saved[0]);
      SreeEnv.setProperty("schedule.options.saveToDisk", saved[1]);
      SreeEnv.setProperty("schedule.options.emailDelivery", saved[2]);
      SreeEnv.setProperty("schedule.time.ranges", saved[3]);
      SreeEnv.setProperty("vsexport.menu.options", saved[4]);
      SreeEnv.setProperty("locale.available", saved[5]);
   }

   private void allow(String option, boolean allowed) {
      doReturn(allowed).when(scheduleService)
         .checkPermission(any(), eq(ResourceType.SCHEDULE_OPTION), eq(option));
   }

   @Test
   void anOptionNeedsTheServerPropertyAndTheUsersRight() throws Exception {
      SreeEnv.setProperty("schedule.options.notificationEmail", "true");
      SreeEnv.setProperty("schedule.options.saveToDisk", "true");
      SreeEnv.setProperty("schedule.options.emailDelivery", "false");
      allow("notificationEmail", true);
      allow("saveToDisk", false);
      allow("emailDelivery", true);
      when(securityEngine.checkPermission(any(), eq(ResourceType.VIEWSHEET_TOOLBAR_ACTION),
                                          eq("ScheduleExpandComponents"),
                                          eq(ResourceAction.READ))).thenReturn(true);

      ActionFeatures features = service.getActionFeatures(principal);

      assertTrue(features.notificationEmail());
      assertFalse(features.saveToDisk(), "the user's right is missing");
      assertFalse(features.emailDelivery(), "the server property is off");
      assertTrue(features.expandComponents());
   }

   @Test
   void theExpandComponentsRightIsTheViewerToolbarActionOfTheUser() throws Exception {
      allow("notificationEmail", true);
      allow("saveToDisk", true);
      allow("emailDelivery", true);
      when(securityEngine.checkPermission(any(), eq(ResourceType.VIEWSHEET_TOOLBAR_ACTION),
                                          eq("ScheduleExpandComponents"),
                                          eq(ResourceAction.READ))).thenReturn(false);

      assertFalse(service.getActionFeatures(principal).expandComponents());
   }

   @Test
   void theStartTimeOptionIsTheUsersScheduleOptionRight() {
      when(securityProvider.checkPermission(any(), eq(ResourceType.SCHEDULE_OPTION),
                                            eq("startTime"), eq(ResourceAction.READ)))
         .thenReturn(false, true);

      assertFalse(service.isStartTimeEnabled(principal));
      assertTrue(service.isStartTimeEnabled(principal));
   }

   @Test
   void theTimeRangeOptionIsTheUsersScheduleOptionRight() {
      when(securityProvider.checkPermission(any(), eq(ResourceType.SCHEDULE_OPTION),
                                            eq("timeRange"), eq(ResourceAction.READ)))
         .thenReturn(false, true);

      assertFalse(service.isTimeRangeEnabled(principal));
      assertTrue(service.isTimeRangeEnabled(principal));
   }

   @Test
   void theTimeRangesAreThoseTheUserMayUseDefaultFirst() {
      SreeEnv.setProperty("schedule.time.ranges",
                          "Morning,0,06:00,12:00;Overnight,1,00:00,06:00;Afternoon,0,12:00,18:00");
      when(securityProvider.checkPermission(any(), eq(ResourceType.SCHEDULE_TIME_RANGE),
                                            anyString(), eq(ResourceAction.ACCESS)))
         .thenAnswer(inv -> !"Afternoon".equals(inv.getArgument(2)));

      List<TimeRange> ranges = service.getAllowedTimeRanges(principal);

      assertEquals("Overnight", ranges.get(0).getName());
      assertEquals(List.of("Overnight", "Morning"),
                   ranges.stream().map(TimeRange::getName).toList());
   }

   @Test
   void theLocalesAreTheServersAvailableOnesInOrder() {
      SreeEnv.setProperty("locale.available", "en_US:fr");

      List<ScheduleTaskService.LocaleOption> locales = service.getLocaleOptions();

      assertEquals(List.of("en_US", "fr"),
                   locales.stream().map(ScheduleTaskService.LocaleOption::code).toList());
   }

   @Test
   void theSaveFormatsAreTheViewerExportMenuOnesInTheDialogsOrder() {
      SreeEnv.setProperty("vsexport.menu.options", "CSV,PDF,Excel");

      assertEquals(List.of("Excel", "PDF", "CSV"), service.getVSSaveFormatNames());
   }

   @Test
   void aSaveLocationIsNamedByItsLabelOnly() {
      doReturn(List.of(ServerLocation.builder().path("/srv/reports").label("Reports share")
                          .build()))
         .when(scheduleService).getServerLocations(any());

      assertEquals(List.of("Reports share"), service.getServerLocationLabels(principal));
   }

   private SRPrincipal member() {
      return new SRPrincipal(new IdentityID("bob", "org1"), new IdentityID[0], new String[0],
                             "org1", 42L);
   }

   private static UsersModel users(String adminName, IdentityIDWithLabel[] owners,
                                   IdentityID[] groups)
   {
      return UsersModel.builder().adminName(adminName).owners(owners).groups(groups)
         .ssoEnable(false).build();
   }

   @Test
   void theExecuteAsPickerIsOffWhenSecurityIsOff() {
      when(securityProvider.isVirtual()).thenReturn(true);

      assertTrue(service.getExecuteAsChoices(member()).isEmpty());
      verify(scheduleService, never()).getUsersModel(any());
   }

   @Test
   void theExecuteAsPickerIsOffInTheSelfOrganization() {
      SRPrincipal selfUser = new SRPrincipal(new IdentityID("sue", Organization.getSelfOrganizationID()),
                                             new IdentityID[0], new String[0],
                                             Organization.getSelfOrganizationID(), 43L);
      when(securityProvider.isVirtual()).thenReturn(false);

      assertTrue(service.getExecuteAsChoices(selfUser).isEmpty());
      assertTrue(service.isSelfOrganization(selfUser));
      assertFalse(service.isSelfOrganization(member()));
      assertFalse(service.isSelfOrganization(principal), "not a StyleBI principal");
      verify(scheduleService, never()).getUsersModel(any());
   }

   @Test
   void theExecuteAsPickerIsOffForAUserWhoCanAdministerNoIdentity() {
      when(securityProvider.isVirtual()).thenReturn(false);
      SRPrincipal bob = member();
      doReturn(users(null, new IdentityIDWithLabel[0], new IdentityID[0]))
         .when(scheduleService).getUsersModel(same(bob));

      assertTrue(service.getExecuteAsChoices(bob).isEmpty(),
                 "the portal disables the picker without an admin name");
   }

   @Test
   void theExecuteAsPickerListsTheUsersAndGroupsOfThePortalsUsersModelOnly() {
      when(securityProvider.isVirtual()).thenReturn(false);
      SRPrincipal bob = member();
      IdentityID alice = new IdentityID("alice", "org1");
      IdentityID carol = new IdentityID("carol", "org1");
      IdentityID sales = new IdentityID("sales", "org1");
      doReturn(users("bob~;~org1",
                     new IdentityIDWithLabel[] { new IdentityIDWithLabel(alice, "Alice A"),
                                                 new IdentityIDWithLabel(carol, null) },
                     new IdentityID[] { sales }))
         .when(scheduleService).getUsersModel(same(bob));

      ExecuteAsChoices choices = service.getExecuteAsChoices(bob).orElseThrow();

      // bob, the caller, is not added: the portal picker lists only what the model holds
      assertEquals(List.of(alice, carol), choices.users());
      assertEquals(List.of(sales), choices.groups());
   }

   @Test
   void anAdministratorGetsEveryUserAndGroupTheModelHolds() {
      when(securityProvider.isVirtual()).thenReturn(false);
      SRPrincipal admin = member();
      IdentityID bob = new IdentityID("bob", "org1");
      IdentityID alice = new IdentityID("alice", "org1");
      IdentityID sales = new IdentityID("sales", "org1");
      IdentityID ops = new IdentityID("ops", "org1");
      doReturn(users("bob~;~org1",
                     new IdentityIDWithLabel[] { new IdentityIDWithLabel(alice, null),
                                                 new IdentityIDWithLabel(bob, null) },
                     new IdentityID[] { ops, sales }))
         .when(scheduleService).getUsersModel(same(admin));

      ExecuteAsChoices choices = service.getExecuteAsChoices(admin).orElseThrow();

      assertEquals(List.of(alice, bob), choices.users());
      assertEquals(List.of(ops, sales), choices.groups());
   }

   private ScheduleTaskService service;
   private ScheduleService scheduleService;
   private SecurityProvider securityProvider;
   private SecurityEngine securityEngine;
   private Principal principal;
   private String[] saved;
}
