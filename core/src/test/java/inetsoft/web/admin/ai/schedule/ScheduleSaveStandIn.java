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
package inetsoft.web.admin.ai.schedule;

import inetsoft.sree.schedule.ScheduleManager;
import inetsoft.sree.schedule.ScheduleTask;
import inetsoft.uql.asset.AssetEntry;
import inetsoft.web.admin.schedule.ScheduleTaskService;
import inetsoft.web.admin.schedule.model.*;

import java.security.Principal;
import java.util.*;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Bug #82615, the gateway stores its tasks through the Schedule tab's save
 * ({@link ScheduleTaskService}). For the tests of what the gateway builds and refuses, this
 * stand-in makes a mocked save store the task the gateway handed it, the way the gateway stored
 * it before: {@code createTask} stores it in the folder (root folder without a folder entry),
 * {@code saveTask} in the folder the task is in, {@code validateTask} returns it. The tests of
 * the save itself are in {@code AdminScheduleGatewayScheduleSaveTest}.
 */
final class ScheduleSaveStandIn {
   private ScheduleSaveStandIn() {
   }

   static void install(ScheduleTaskService service, ScheduleManager scheduleManager)
      throws Exception
   {
      Map<String, ScheduleTask> handed = new HashMap<>();

      when(service.getEditorModel(any(), any())).thenAnswer(inv -> {
         ScheduleTask task = inv.getArgument(0);
         String key = "stand-in-" + handed.size();
         handed.put(key, task);
         return model(key, task);
      });
      when(service.validateTask(any(), any(), any(), anyBoolean(), any())).thenAnswer(
         inv -> handed.get(((ScheduleTaskEditorModel) inv.getArgument(0)).taskName()));
      when(service.createTask(any(), any(), any(), any(), anyBoolean(), any(), anyBoolean()))
         .thenAnswer(inv -> {
            ScheduleTask task =
               handed.get(((ScheduleTaskEditorModel) inv.getArgument(0)).taskName());
            AssetEntry folder = inv.getArgument(1);
            Principal user = inv.getArgument(3);

            if((Boolean) inv.getArgument(6)) {
               if(folder == null) {
                  scheduleManager.setScheduleTask(task.getTaskId(), task, user);
               }
               else {
                  scheduleManager.setScheduleTask(task.getTaskId(), task, folder, user);
               }
            }

            return task;
         });
      when(service.saveTask(any(), any(), any(), anyBoolean(), any())).thenAnswer(inv -> {
         ScheduleTaskEditorModel model = inv.getArgument(0);
         ScheduleTask task = handed.get(model.taskName());
         AssetEntry folder = task.getOwner() == null ? null :
            ScheduleChangesetApplyService.getFolderEntry(task, task.getOwner().getOrgID());
         scheduleManager.setScheduleTask(model.oldTaskName(), task, folder, inv.getArgument(2));
         return null;
      });
   }

   /** A model with an action model for every action, which is all the gateway reads of it. */
   private static ScheduleTaskEditorModel model(String key, ScheduleTask task) {
      List<ScheduleActionModel> actions = new ArrayList<>();

      for(int i = 0; i < task.getActionCount(); i++) {
         actions.add(GeneralActionModel.builder()
                        .label("action")
                        .actionType(task.getAction(i).getClass().getSimpleName())
                        .originalIndex(i)
                        .build());
      }

      return ScheduleTaskEditorModel.builder()
         .taskName(key)
         .oldTaskName(task.getTaskId() == null ? "" : task.getTaskId())
         .actions(actions)
         .options(TaskOptionsPaneModel.builder()
                     .enabled(task.isEnabled())
                     .deleteIfNotScheduledToRun(task.isDeleteIfNoMoreRun())
                     .securityEnabled(false)
                     .locale(task.getLocale())
                     .build())
         .build();
   }
}
