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
package inetsoft.web.portal.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import inetsoft.sree.schedule.ScheduleManager;
import inetsoft.sree.security.ResourceAction;
import inetsoft.sree.security.SecurityEngine;
import inetsoft.uql.asset.AssetEntry;
import inetsoft.uql.asset.AssetRepository;
import inetsoft.web.admin.schedule.ScheduleTaskFolderService;
import inetsoft.web.admin.schedule.ScheduleTaskService;
import inetsoft.web.admin.schedule.model.PortalCreateTaskRequest;
import inetsoft.web.admin.schedule.model.PortalNewTaskRequest;
import org.junit.jupiter.api.*;
import org.mockito.ArgumentCaptor;

import java.security.Principal;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Bug #77379, a new portal task is created in a folder of the user's organization, not in the
 * organization named by the client's folder entry.
 */
@Tag("core")
class ScheduleTaskControllerNewTaskParentTest {
   @Test
   void parentOfOtherOrg_isFolderOfUserOrg() throws Exception {
      ScheduleTaskService taskService = mock(ScheduleTaskService.class);
      ScheduleTaskFolderService folderService = mock(ScheduleTaskFolderService.class);
      when(folderService.checkFolderPermission(anyString(), any(), any())).thenReturn(true);
      ScheduleTaskController controller = new ScheduleTaskController(
         taskService, folderService, mock(SecurityEngine.class), mock(ScheduleManager.class));
      Principal principal = mock(Principal.class);
      PortalNewTaskRequest request = new PortalNewTaskRequest();
      request.setParentEntry(new AssetEntry(AssetRepository.GLOBAL_SCOPE,
                                            AssetEntry.Type.SCHEDULE_TASK_FOLDER, "Mine", null,
                                            "orgb"));

      controller.getNewTaskDialogModel(request, principal);

      ArgumentCaptor<PortalNewTaskRequest> captor =
         ArgumentCaptor.forClass(PortalNewTaskRequest.class);
      verify(taskService).getNewTaskDialogModel(captor.capture(), eq(principal));
      AssetEntry parent = captor.getValue().getParentEntry();
      assertEquals("Mine", parent.getPath());
      assertEquals(AssetEntry.Type.SCHEDULE_TASK_FOLDER, parent.getType());
      assertNotEquals("orgb", parent.getOrgID());
      verify(folderService).checkFolderPermission("Mine", principal, ResourceAction.READ);
   }

   /** Bug #85245, the body the editor posts on the first save of a new task. */
   @Test
   void createRequestReadsTheEditorsBody() throws Exception {
      String json = """
         {"parentPath": "Mine",
          "conditionModel": {"conditionType": "TimeCondition", "type": 5, "hour": 6},
          "task": {"taskName": "Task1", "oldTaskName": "admin:Task1", "itemsIdentified": true,
             "conditions": [{"conditionType": "TimeCondition", "type": 5, "hour": 6}],
             "actions": [],
             "options": {"enabled": true, "deleteIfNotScheduledToRun": false,
                         "securityEnabled": true, "idType": 0}}}""";

      PortalCreateTaskRequest request =
         new ObjectMapper().readValue(json, PortalCreateTaskRequest.class);

      assertEquals("Mine", request.getParentPath());
      assertNotNull(request.getConditionModel());
      assertEquals("Task1", request.getTask().taskName());
      assertEquals(1, request.getTask().conditions().size());
      assertTrue(request.getTask().options().enabled());
   }

   /** Bug #85245, the first save names the folder by its path, in the user's organization. */
   @Test
   void createUsesTheFolderOfUserOrg() throws Exception {
      ScheduleTaskService taskService = mock(ScheduleTaskService.class);
      ScheduleTaskController controller = new ScheduleTaskController(
         taskService, mock(ScheduleTaskFolderService.class), mock(SecurityEngine.class),
         mock(ScheduleManager.class));
      Principal principal = mock(Principal.class);
      PortalCreateTaskRequest request = new PortalCreateTaskRequest();
      request.setParentPath("Mine");

      controller.createTask(request, "link", principal);

      ArgumentCaptor<AssetEntry> parent = ArgumentCaptor.forClass(AssetEntry.class);
      verify(taskService).createPortalTask(
         isNull(), parent.capture(), isNull(), eq("link"), eq(principal));
      assertEquals("Mine", parent.getValue().getPath());
      assertEquals(AssetEntry.Type.SCHEDULE_TASK_FOLDER, parent.getValue().getType());
      assertEquals(AssetRepository.GLOBAL_SCOPE, parent.getValue().getScope());
   }
}
