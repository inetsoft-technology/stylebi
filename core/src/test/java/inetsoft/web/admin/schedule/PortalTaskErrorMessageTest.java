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

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/**
 * Bug #85247, the failure text a portal user sees must not hold a stack trace, class names, a mail
 * host or an address. The class is a pure function, so it needs no Spring context.
 */
@Tag("core")
class PortalTaskErrorMessageTest {
   private static final String FALLBACK = "See status details in Scheduler log file.";

   @Test
   void keepsTheMessageOfTheFirstLineOnly() {
      String trace = "org.quartz.JobExecutionException: Failed to run the action\n" +
         "\tat inetsoft.sree.schedule.ScheduleTaskJob.execute(ScheduleTaskJob.java:99)\n" +
         "Caused by: java.io.IOException: boom";

      assertEquals("Failed to run the action", PortalTaskErrorMessage.of(trace, FALLBACK));
   }

   @Test
   void cutsTheNestedExceptionText() {
      String trace = "org.quartz.JobExecutionException: Mail failed [See nested exception: " +
         "jakarta.mail.MessagingException: Could not connect to SMTP host: smtp.example.com]\n\tat x";

      assertEquals("Mail failed", PortalTaskErrorMessage.of(trace, FALLBACK));
   }

   @Test
   void fallsBackWhenTheLineNamesAHostOrAnAddress() {
      assertEquals(FALLBACK, PortalTaskErrorMessage.of(
         "jakarta.mail.MessagingException: Could not connect to smtp.example.com, port 25\n\tat a",
         FALLBACK));
      assertEquals(FALLBACK, PortalTaskErrorMessage.of(
         "java.io.IOException: 550 client 203.0.113.7 is not allowed\n\tat a", FALLBACK));
      assertEquals(FALLBACK, PortalTaskErrorMessage.of(
         "java.io.IOException: client 2001:db8:85a3:0:0:8a2e:370:7334 refused", FALLBACK));
   }

   @Test
   void fallsBackWhenOnlyTheClassNameIsThere() {
      assertEquals(FALLBACK, PortalTaskErrorMessage.of(
         "java.lang.NullPointerException\n\tat a.B.c(B.java:1)", FALLBACK));
   }

   @Test
   void leavesAnEmptyErrorAlone() {
      assertEquals(null, PortalTaskErrorMessage.of(null, FALLBACK));
      assertEquals("", PortalTaskErrorMessage.of("", FALLBACK));
   }

   @Test
   void neverReturnsAStackFrame() {
      String trace = "java.lang.IllegalStateException: Task was cancelled\n" +
         "\tat inetsoft.sree.schedule.Scheduler.run(Scheduler.java:5)";

      assertFalse(PortalTaskErrorMessage.of(trace, FALLBACK).contains("\tat"));
      assertFalse(PortalTaskErrorMessage.of(trace, FALLBACK).contains("inetsoft."));
   }
}
