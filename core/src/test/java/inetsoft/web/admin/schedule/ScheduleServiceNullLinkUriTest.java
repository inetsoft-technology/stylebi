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
package inetsoft.web.admin.schedule;

import inetsoft.sree.schedule.ViewsheetAction;
import inetsoft.sree.schedule.ScheduleAction;
import inetsoft.test.*;
import inetsoft.web.admin.schedule.model.GeneralActionModel;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.security.Principal;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

/**
 * Bug #83024, the admin plan preview builds the action without a link URI. A viewsheet action
 * with recipients or notifications must still convert, as the Schedule tab conversion does.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class ScheduleServiceNullLinkUriTest {
   private static final String SHEET = "1^128^__NULL__^Examples/Sales Summary^host-org";

   private ScheduleService service() {
      return new ScheduleService(null, null, null, new ScheduleConditionService(), null, null,
                                 null, null, null, null, null, null, null);
   }

   private GeneralActionModel.Builder base() {
      return GeneralActionModel.builder().actionType("ViewsheetAction").sheet(SHEET);
   }

   @Test
   void emailActionWithNullLinkUriConverts() throws Exception {
      GeneralActionModel model = base().deliverEmailsEnabled(true).to("qa@example.com").build();

      ScheduleAction action = service().getActionFromModel(
         model, null, mock(Principal.class), null);

      ViewsheetAction vs = assertInstanceOf(ViewsheetAction.class, action);
      assertEquals("qa@example.com", vs.getEmails());
      assertNull(vs.getLinkURI());
   }

   @Test
   void notifyActionWithNullLinkUriConverts() throws Exception {
      GeneralActionModel model = base().notificationEnabled(true).notifications("ops@example.com")
         .build();

      ScheduleAction action = service().getActionFromModel(
         model, null, mock(Principal.class), null);

      ViewsheetAction vs = assertInstanceOf(ViewsheetAction.class, action);
      assertEquals("ops@example.com", vs.getNotifications());
      assertNull(vs.getLinkURI());
   }
}
