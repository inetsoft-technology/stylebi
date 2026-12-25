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
package inetsoft.web.wiz.service;

import inetsoft.sree.AnalyticRepository;
import inetsoft.sree.schedule.ScheduleTask;
import inetsoft.sree.schedule.ServerPathInfo;
import inetsoft.sree.schedule.ViewsheetAction;
import inetsoft.sree.security.ResourceType;
import inetsoft.uql.viewsheet.FileFormatInfo;
import inetsoft.web.admin.schedule.ScheduleService;
import inetsoft.web.admin.schedule.ScheduleTaskService;
import inetsoft.web.wiz.service.WizScheduleService.SaveFileSpec;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.security.Principal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Redmine #82563, the comparison that refuses what the Schedule tab's save would silently change
 * for a user without the Save to Disk or Notification of Task Status option, against the portal's
 * own public {@link ScheduleTaskService#sanitizeAction}, not against the hand copy of it the
 * other tests' stand-in for the save holds (a copy can drift from the real thing).
 */
@Tag("core")
class WizScheduleDeliverySanitizerTest {
   private static final String SHEET = "1^128^__NULL__^Sales/Overview^org1";
   private static final int PDF = FileFormatInfo.EXPORT_TYPE_PDF;

   private ScheduleTaskService service;
   private Principal principal;

   @BeforeEach
   void setUp() {
      ScheduleService schedule = mock(ScheduleService.class);
      principal = mock(Principal.class);
      // the user may deliver by email and may do neither of the two things under test
      when(schedule.checkPermission(eq(principal), eq(ResourceType.SCHEDULE_OPTION), any()))
         .thenAnswer(inv -> "emailDelivery".equals(inv.getArgument(2)));
      service = new ScheduleTaskService(mock(AnalyticRepository.class), null, schedule, null, null,
                                        null, null);
   }

   @Test
   void aChangedFileIsRestoredByTheRealSaveAndTheComparisonRefusesIt() throws Exception {
      ViewsheetAction stored = action("/data/a.pdf", "ops@x.com");
      ViewsheetAction want = action("/data/b.pdf", "ops@x.com");
      ViewsheetAction got = copyOf(want);

      service.sanitizeAction(got, stored, principal);

      assertEquals("/data/a.pdf", got.getFilePath(PDF), "the premise: the real save restores it");
      IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
         () -> WizScheduleActions.requireKept(List.of(asked(want, "/data/b.pdf", false)),
                                              task(got)));
      assertTrue(e.getMessage().contains("actions[0].saveToDisk.files[0]"), e.getMessage());
   }

   @Test
   void aChangedLayoutOfTheSavedFilesIsRestoredByTheRealSaveAndRefused() throws Exception {
      ViewsheetAction stored = action("/data/a.pdf", "ops@x.com");
      stored.setSaveToServerMatch(true);
      ViewsheetAction want = action("/data/a.pdf", "ops@x.com");
      want.setSaveToServerMatch(false);
      ViewsheetAction got = copyOf(want);

      service.sanitizeAction(got, stored, principal);

      assertTrue(got.isSaveToServerMatch(), "the premise: the real save restores it");
      IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
         () -> WizScheduleActions.requireKept(List.of(asked(want, "/data/a.pdf", false)),
                                              task(got)));
      assertTrue(e.getMessage().contains("actions[0].saveToDisk.matchLayout"), e.getMessage());
   }

   @Test
   void aChangedOrRemovedNotificationIsRestoredByTheRealSaveAndRefused() throws Exception {
      ViewsheetAction stored = action("/data/a.pdf", "ops@x.com");

      for(String asked : new String[] { "other@x.com", null }) {
         ViewsheetAction want = action("/data/a.pdf", asked);
         ViewsheetAction got = copyOf(want);

         service.sanitizeAction(got, stored, principal);

         assertEquals("ops@x.com", got.getNotifications(),
                      "the premise: the real save restores it");
         IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
            () -> WizScheduleActions.requireKept(List.of(asked(want, "/data/a.pdf", true)),
                                                 task(got)), String.valueOf(asked));
         assertTrue(e.getMessage().contains("actions[0].notification.to"), e.getMessage());
      }
   }

   @Test
   void whatTheActionAlreadyHasIsAcceptedAndWhatTheRealSaveRewritesIsNotInTheWay()
      throws Exception
   {
      ViewsheetAction stored = action("/data/a.pdf", "ops@x.com");
      ViewsheetAction want = action("/data/a.pdf", "ops@x.com");
      ViewsheetAction got = copyOf(want);

      service.sanitizeAction(got, stored, principal);

      WizScheduleActions.requireKept(List.of(asked(want, "/data/a.pdf", true)), task(got));
   }

   private static ViewsheetAction action(String file, String notify) {
      ViewsheetAction action = new ViewsheetAction();
      action.setViewsheet(SHEET);
      action.setEmails("a@x.com");
      action.setFileFormat("PDF");
      action.setFilePath(PDF, new ServerPathInfo(file));
      action.setNotifications(notify);
      return action;
   }

   /**
    * What the save is given for an action the request built: a copy that shares nothing with it.
    * {@code ViewsheetAction.clone()} is shallow and shares the map of the saved files, and the
    * real save rewrites that map, which would change the action the request asked for as well.
    */
   private static ViewsheetAction copyOf(ViewsheetAction original) {
      ViewsheetAction copy = action(original.getFilePath(PDF), original.getNotifications());
      copy.setSaveToServerMatch(original.isSaveToServerMatch());
      return copy;
   }

   private static WizScheduleActions.Asked asked(ViewsheetAction action, String file,
                                                 boolean notification)
   {
      WizScheduleDelivery.SaveFiles files = WizScheduleDelivery.files(
         List.of(new SaveFileSpec("PDF", null, file, null, null, null)), 0, null, List.of(),
         List.of("PDF"), false);
      return new WizScheduleActions.Asked(action, files, notification, false);
   }

   private static ScheduleTask task(ViewsheetAction action) {
      ScheduleTask task = new ScheduleTask();
      task.addAction(action);
      return task;
   }
}
