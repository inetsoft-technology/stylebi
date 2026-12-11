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

import inetsoft.sree.AnalyticRepository;
import inetsoft.sree.RepletEngine;
import inetsoft.sree.internal.DataCycleManager;
import inetsoft.sree.schedule.BatchAction;
import inetsoft.sree.schedule.InternalScheduledTaskService;
import inetsoft.sree.schedule.ScheduleManager;
import inetsoft.sree.schedule.ScheduleTask;
import inetsoft.sree.security.AuthenticationProvider;
import inetsoft.sree.security.IdentityID;
import inetsoft.sree.security.SRPrincipal;
import inetsoft.sree.security.SecurityProvider;
import inetsoft.uql.util.XSessionService;
import inetsoft.web.admin.schedule.model.ScheduleTaskList;
import inetsoft.web.admin.schedule.model.ScheduleTaskModel;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * Redmine #82563: the rule that decides which tasks the portal Schedule page lists for a user,
 * lifted out of the portal controller so the schedule tools list the same tasks.
 */
@Tag("core")
class ScheduleServicePortalVisibilityTest {
   private static final String ORG = "org1";
   private static final IdentityID BOB = new IdentityID("bob", ORG);
   private static final IdentityID ALICE = new IdentityID("alice", ORG);
   private static final IdentityID ADMIN_ROLE = new IdentityID("Administrator", ORG);

   private MockedStatic<XSessionService> sessionStatic;
   private final ScheduleManager manager = mock(ScheduleManager.class);
   private final RepletEngine engine = mock(RepletEngine.class);
   private final AuthenticationProvider authentication = mock(AuthenticationProvider.class);
   private ScheduleService service;
   private SRPrincipal bob;

   @BeforeEach
   void setUp() {
      sessionStatic = mockStatic(XSessionService.class);
      sessionStatic.when(XSessionService::getService).thenReturn(mock(XSessionService.class));
      bob = new SRPrincipal(BOB, new IdentityID[0], new String[0], ORG, 42L);

      AnalyticRepository repository = mock(AnalyticRepository.class);
      when(repository.isWrapperFor(RepletEngine.class)).thenReturn(true);
      when(repository.unwrap(RepletEngine.class)).thenReturn(engine);
      SecurityProvider provider = mock(SecurityProvider.class);
      when(provider.getAuthenticationProvider()).thenReturn(authentication);
      when(authentication.getRoles(any(IdentityID.class))).thenReturn(new IdentityID[0]);
      service = new ScheduleService(repository, manager, null, null, provider, null, null, null,
                                    null, null, null, null, null);
   }

   @AfterEach
   void tearDown() {
      sessionStatic.close();
   }

   @Test
   void theUsersOwnTasksAreListedAndAnotherUsersAreNot() {
      ScheduleTaskModel mine = model("mine", BOB);
      ScheduleTaskModel theirs = model("theirs", ALICE);

      assertEquals(List.of(mine), service.filterPortalVisible(list(mine, theirs), bob).tasks());
   }

   @Test
   void aTaskSharedByTheGroupOfItsOwnerIsListed() {
      ScheduleTaskModel shared = model("shared", ALICE);
      when(engine.taskHasShareGroupPermission(ALICE, bob)).thenReturn(true);

      assertEquals(List.of(shared), service.filterPortalVisible(list(shared), bob).tasks());
   }

   @Test
   void aDataCycleTaskIsListedForAnAdministratorOnly() {
      ScheduleTaskModel cycle = model(DataCycleManager.TASK_PREFIX + "nightly", ALICE);

      assertEquals(List.of(), service.filterPortalVisible(list(cycle), bob).tasks());

      when(authentication.getRoles(BOB)).thenReturn(new IdentityID[] { ADMIN_ROLE });
      when(authentication.isSystemAdministratorRole(ADMIN_ROLE)).thenReturn(true);

      assertEquals(List.of(cycle), service.filterPortalVisible(list(cycle), bob).tasks());
   }

   @Test
   void anInternalTaskIsNeverListedNotEvenForItsOwner() {
      ScheduleTaskModel internal = model(InternalScheduledTaskService.ASSET_FILE_BACKUP, BOB);

      assertEquals(List.of(), service.filterPortalVisible(list(internal), bob).tasks());
   }

   @Test
   void aTaskOfABatchActionIsNeverListed() {
      ScheduleTask batch = new ScheduleTask();
      batch.setName("batch");
      batch.setOwner(BOB);
      batch.addAction(new BatchAction());
      when(manager.getScheduleTask(batch.getTaskId())).thenReturn(batch);
      ScheduleTaskModel model = model("batch", BOB);

      assertEquals(List.of(), service.filterPortalVisible(list(model), bob).tasks());
      assertFalse(service.isPortalVisible(model, bob));
   }

   @Test
   void theSingleTaskRuleAgreesWithTheListFilter() {
      ScheduleTaskModel mine = model("mine", BOB);
      ScheduleTaskModel theirs = model("theirs", ALICE);

      assertTrue(service.isPortalVisible(mine, bob));
      assertFalse(service.isPortalVisible(theirs, bob));

      when(engine.taskHasShareGroupPermission(ALICE, bob)).thenReturn(true);

      assertTrue(service.isPortalVisible(theirs, bob));
   }

   private static ScheduleTaskModel model(String name, IdentityID owner) {
      ScheduleTaskModel model = mock(ScheduleTaskModel.class);
      when(model.name()).thenReturn(name);
      when(model.owner()).thenReturn(owner);
      return model;
   }

   private static ScheduleTaskList list(ScheduleTaskModel... tasks) {
      return ScheduleTaskList.builder().addTasks(tasks).dateTimeFormat("yyyy-MM-dd")
         .timeZone("UTC").timeZoneId("UTC").timeZoneOffset(0L).showOwners(true).build();
   }
}
