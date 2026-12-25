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
package inetsoft.sree.schedule.quartz;

import inetsoft.mv.MVDef;
import inetsoft.sree.internal.cluster.Cluster;
import inetsoft.sree.internal.cluster.DistributedMap;
import inetsoft.sree.schedule.*;
import inetsoft.sree.schedule.Scheduler;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.quartz.*;
import org.quartz.impl.matchers.GroupMatcher;

import java.lang.reflect.Method;
import java.security.Principal;
import java.util.*;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.AdditionalAnswers.delegatesTo;
import static org.mockito.Mockito.*;

/**
 * Bug #85328: an MV is "Pending" until its action runs, so the status must be removed with a
 * background MV task which can never run.
 */
@Tag("core")
class JobCompletionListenerMVStatusTest {
   @Test
   void removingAnUnrunnableStageTwoTaskRemovesThePendingStatus() throws Exception {
      ScheduleTask stage2 =
         new ScheduleTask("stage2", ScheduleTask.Type.MV_TASK);
      stage2.setDeleteIfNoMoreRun(true);
      stage2.setEditable(false);
      stage2.addCondition(new CompletionCondition("stage1"));
      MVDef def = new MVDef();
      def.setMVName("assoc");
      stage2.addAction(new MVAction(def));

      JobKey key = new JobKey("stage2", Scheduler.GROUP_NAME);
      JobDataMap data = new JobDataMap();
      data.put(ScheduleTask.class.getName(), stage2);
      JobDetail detail = mock(JobDetail.class);
      when(detail.getJobDataMap()).thenReturn(data);
      org.quartz.Scheduler quartz = mock(org.quartz.Scheduler.class);
      when(quartz.getJobKeys(any())).thenReturn(Set.of(key));
      when(quartz.getJobDetail(key)).thenReturn(detail);
      JobExecutionContext context = mock(JobExecutionContext.class);
      when(context.getScheduler()).thenReturn(quartz);

      Map<Object, Object> statusMap = new HashMap<>(Map.of("assoc", "Pending", "other", "Pending"));
      Cluster cluster = mock(Cluster.class);
      DistributedMap<Object, Object> distributed =
         mock(DistributedMap.class, delegatesTo(statusMap));
      doReturn(distributed).when(cluster).getMap("inetsoft.mv.status.map");

      try(MockedStatic<Cluster> clusters = mockStatic(Cluster.class);
          MockedStatic<ScheduleManager> managers = mockStatic(ScheduleManager.class))
      {
         clusters.when(Cluster::getInstance).thenReturn(cluster);
         managers.when(ScheduleManager::getScheduleManager)
            .thenReturn(mock(ScheduleManager.class));

         Method method = JobCompletionListener.class.getDeclaredMethod(
            "removeUnrunnableDependants", JobExecutionContext.class, String.class,
            Principal.class);
         method.setAccessible(true);
         method.invoke(new JobCompletionListener("mv-status"), context, "stage1", null);
      }

      assertEquals(Map.of("other", "Pending"), statusMap);
      verify(quartz).deleteJob(key);
   }
}
