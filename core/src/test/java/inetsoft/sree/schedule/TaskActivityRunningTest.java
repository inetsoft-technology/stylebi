/*
 * This file is part of StyleBI.
 * Copyright (C) 2027  InetSoft Technology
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
package inetsoft.sree.schedule;

import inetsoft.util.Catalog;
import inetsoft.web.admin.schedule.model.ScheduleTaskStatusModel;
import org.junit.jupiter.api.*;

import java.lang.reflect.Field;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

/**
 * Bug #85261 -- the task list enables Stop Now from the running flag of the messages published
 * when a run starts and ends.
 */
@Tag("core")
class TaskActivityRunningTest {
   private SchedulerTestHarness harness;
   private Field quartzField;
   private Object originalQuartz;

   @BeforeEach
   void setUp() throws Exception {
      harness = new SchedulerTestHarness();
      // the listener reads the triggers of the running job through the Scheduler singleton
      quartzField = Scheduler.class.getDeclaredField("scheduler");
      quartzField.setAccessible(true);
      originalQuartz = quartzField.get(Scheduler.getScheduler());
      quartzField.set(Scheduler.getScheduler(), harness.getQuartz());
   }

   @AfterEach
   void tearDown() throws Exception {
      quartzField.set(Scheduler.getScheduler(), originalQuartz);
      harness.close();
   }

   @Test
   void aRunPublishesRunningAtItsStartAndNotRunningAtItsEnd() throws Exception {
      ScheduleTask task = new ScheduleTask("t-85261-" + System.nanoTime());
      task.addAction(mock(ScheduleAction.class));
      harness.registerTask(task);
      harness.triggerNow(task.getTaskId());

      TaskActivity started = nextActivity();
      assertTrue(started.isRunning());
      assertTrue(ScheduleTaskStatusModel.builder().from(started).build().running());

      TaskActivity ended = nextActivity();
      assertFalse(ended.isRunning());
      assertFalse(ScheduleTaskStatusModel.builder().from(ended).build().running());
   }

   // the path of a list request for a run on another node, and of a task saved during its run
   @Test
   void aStoredStatusIsRunningOnlyWhileItsRunIsStarted() throws Exception {
      String name = "t-85261-stored-" + System.nanoTime();

      assertTrue(activityFor(name, Scheduler.Status.STARTED).isRunning());
      assertFalse(activityFor(name, Scheduler.Status.FINISHED).isRunning());
      assertFalse(activityFor(name, Scheduler.Status.FAILED).isRunning());
      assertFalse(activityFor(name, Scheduler.Status.INTERRUPTED).isRunning());
   }

   private TaskActivity activityFor(String name, Scheduler.Status status) {
      TaskActivity activity = new TaskActivity(name);
      Scheduler.getScheduler().updateLastRun(
         activity,
         harness.getDao().setStatus(name, status, System.currentTimeMillis(), 0L, null, false),
         Catalog.getCatalog());
      return activity;
   }

   private TaskActivity nextActivity() throws InterruptedException {
      Object message;

      while((message = harness.getClusterMessages().poll(10, TimeUnit.SECONDS)) != null) {
         if(message instanceof TaskActivityMessage activity) {
            return activity.getActivity();
         }
      }

      return fail("no task activity was published");
   }
}
