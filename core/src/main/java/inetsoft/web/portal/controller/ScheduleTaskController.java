/*
 * This file is part of StyleBI.
 * Copyright (C) 2024  InetSoft Technology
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

import inetsoft.sree.schedule.ScheduleManager;
import inetsoft.sree.schedule.ScheduleTask;
import inetsoft.sree.security.SecurityException;
import inetsoft.sree.security.*;
import inetsoft.uql.asset.AssetEntry;
import inetsoft.uql.asset.AssetRepository;
import inetsoft.util.Catalog;
import inetsoft.util.Tool;
import inetsoft.web.admin.schedule.ScheduleTaskFolderService;
import inetsoft.web.admin.schedule.ScheduleTaskService;
import inetsoft.web.admin.schedule.model.*;
import inetsoft.web.security.RequiredPermission;
import inetsoft.web.security.Secured;
import inetsoft.web.viewsheet.service.LinkUri;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

import java.security.Principal;

/**
 * Controller that provides a REST endpoint used for the scheduled tasks dialog.
 *
 * @since 12.3
 */
@RestController
public class ScheduleTaskController {
   /**
    * Creates a new instance of <tt>ScheduleTaskController</tt>.
    */
   @Autowired
   public ScheduleTaskController(ScheduleTaskService scheduleTaskService,
                                 ScheduleTaskFolderService scheduleTaskFolderService,
                                 SecurityEngine securityEngine,
                                 ScheduleManager scheduleManager)
   {
      this.scheduleTaskService = scheduleTaskService;
      this.scheduleTaskFolderService = scheduleTaskFolderService;
      this.securityEngine = securityEngine;
      this.scheduleManager = scheduleManager;
   }

   /**
    * Gets a new task model.
    *
    * @param principal the user
    *
    * @return the dialog model
    * @throws Exception if could not get task
    */
   @Secured({
      @RequiredPermission(resourceType = ResourceType.PORTAL_TAB, resource = "Schedule"),
      @RequiredPermission(
         resourceType = ResourceType.SCHEDULER,
         resource = "*",
         actions = ResourceAction.ACCESS
      )
   })
   @PostMapping("/api/portal/schedule/new")
   public ScheduleTaskDialogModel getNewTaskDialogModel(
      @RequestBody(required = false) PortalNewTaskRequest model, Principal principal)
      throws Exception
   {
      AssetEntry parentEntry = getParentFolder(model);
      model.setParentEntry(parentEntry);

      if(parentEntry != null && !scheduleTaskFolderService.checkFolderPermission(
         parentEntry.getPath(), principal, ResourceAction.READ))
      {
         throw new SecurityException(Catalog.getCatalog().getString(
            "schedule.tasks.nopermission.create"));
      }

      return scheduleTaskService.getNewTaskDialogModel(model, principal);
   }

   /**
    * Bug #85245, stores a new task on its first save. {@link #getNewTaskDialogModel} stores
    * nothing, so a task that is never saved leaves nothing behind.
    *
    * @param request   the new task.
    * @param principal the user
    *
    * @return the dialog model of the stored task
    */
   @Secured({
      @RequiredPermission(resourceType = ResourceType.PORTAL_TAB, resource = "Schedule"),
      @RequiredPermission(
         resourceType = ResourceType.SCHEDULER,
         resource = "*",
         actions = ResourceAction.ACCESS
      )
   })
   @PostMapping("/api/portal/schedule/create")
   public ScheduleTaskDialogModel createTask(@RequestBody PortalCreateTaskRequest request,
                                             @LinkUri String linkURI, Principal principal)
      throws Exception
   {
      // the service checks the permission on the folder
      return scheduleTaskService.createPortalTask(
         request.getTask(), getParentFolder(request), request.getConditionModel(), linkURI,
         principal);
   }

   /**
    * Bug #77379, the organization of the client's folder entry isn't trusted, the task is
    * created in a folder of the user's organization.
    */
   private static AssetEntry getParentFolder(PortalNewTaskRequest request) {
      String path = request.getParentEntry() != null ?
         request.getParentEntry().getPath() : request.getParentPath();
      return path == null ? null : new AssetEntry(
         AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.SCHEDULE_TASK_FOLDER, path, null);
   }

   /**
    * Gets the schedule task dialog model
    *
    * @param taskName  the task name
    * @param principal the user
    *
    * @return the dialog model
    * @throws Exception if could not get task
    */
   @Secured({
      @RequiredPermission(resourceType = ResourceType.PORTAL_TAB, resource = "Schedule"),
      @RequiredPermission(
         resourceType = ResourceType.SCHEDULER,
         resource = "*",
         actions = ResourceAction.ACCESS
      )
   })
   @GetMapping(value = "/api/portal/schedule/edit")
   public ScheduleTaskDialogModel getDialogModel(@RequestParam("name") String taskName,
                                                 Principal principal)
      throws Exception
   {
      try {
         taskName = Tool.byteDecode(taskName);
      }
      catch(Exception ignore) {
      }

      // Bug #79866, the EM edit refuses a task in a folder the user can't read, as the other
      // portal task actions do. Internal tasks aren't in a task folder.
      if(!ScheduleManager.isInternalTask(taskName)) {
         ScheduleTask task = scheduleManager.getScheduleTask(taskName);

         if(task != null && !scheduleTaskFolderService.checkFolderPermission(
            ScheduleTaskFolderService.getTaskFolderPath(task), principal, ResourceAction.READ))
         {
            throw new SecurityException(Catalog.getCatalog().getString(
               "en.schedule.task.unauthorized", "\"" + taskName + "\""));
         }
      }

      return scheduleTaskService.getDialogModel(taskName, principal);
   }

   @Secured({
      @RequiredPermission(resourceType = ResourceType.PORTAL_TAB, resource = "Schedule"),
      @RequiredPermission(
         resourceType = ResourceType.SCHEDULER,
         resource = "*",
         actions = ResourceAction.ACCESS
      )
   })
   @PostMapping(value = "/api/portal/schedule/save")
   public ScheduleTaskDialogModel saveDialogModel(@RequestBody ScheduleTaskEditorModel model,
                                                  @LinkUri String linkURI,
                                                  Principal principal)
      throws Exception
   {
      return scheduleTaskService.saveTask(model, linkURI, principal);
   }

   @Secured({
      @RequiredPermission(resourceType = ResourceType.PORTAL_TAB, resource = "Schedule"),
      @RequiredPermission(
         resourceType = ResourceType.SCHEDULER,
         resource = "*",
         actions = ResourceAction.ACCESS
      )
   })
   @GetMapping("/api/portal/schedule/enable/task")
   public void toggleTaskEnabled(@RequestParam("name") String taskName, Principal principal)
      throws Exception
   {
      taskName = Tool.byteDecode(taskName);
      ScheduleTask task = scheduleManager.getScheduleTask(taskName);

      if(!(securityEngine.checkPermission(principal, ResourceType.SCHEDULE_TASK, taskName,
            ResourceAction.WRITE) || (task != null && scheduleTaskService.canDeleteTask(task, principal))))
      {
         return;
      }

      boolean enabled = !scheduleTaskService.isTaskEnabled(taskName);
      scheduleTaskService.setTaskEnabled(taskName, enabled, principal);
   }

   private final ScheduleTaskService scheduleTaskService;
   private final ScheduleTaskFolderService scheduleTaskFolderService;
   private final SecurityEngine securityEngine;
   private final ScheduleManager scheduleManager;

   private static final Logger LOG =
      LoggerFactory.getLogger(ScheduleTaskController.class);
}
