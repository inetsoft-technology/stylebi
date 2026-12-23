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
package inetsoft.web.viewsheet.controller.dialog;

import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.sree.schedule.*;
import inetsoft.sree.security.*;
import inetsoft.test.*;
import inetsoft.uql.asset.AssetEntry;
import inetsoft.uql.viewsheet.FileFormatInfo;
import inetsoft.web.admin.schedule.ScheduleService;
import inetsoft.web.viewsheet.model.dialog.schedule.TimeConditionModel;
import inetsoft.web.viewsheet.model.dialog.schedule.*;
import inetsoft.web.viewsheet.service.CommandDispatcher;
import inetsoft.web.viewsheet.service.VSBookmarkService;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.security.Principal;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Feature #85033: the light option of the viewer's simple Schedule dialog is stored in the task
 * it creates, unless the user may not set up the email.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ScheduleDialogServiceLightExportTest {
   @ParameterizedTest
   @CsvSource({ "true,true,true", "false,true,false", "true,false,false" })
   void theChoiceIsStoredInTheTask(boolean light, boolean canEmail, boolean stored)
      throws Exception
   {
      Principal principal = TestPrincipals.user("alice", "host-org");
      ViewsheetService viewsheetService = mock(ViewsheetService.class);
      ScheduleManager scheduleManager = mock(ScheduleManager.class);
      SecurityEngine securityEngine = mock(SecurityEngine.class);
      when(securityEngine.checkPermission(any(), any(ResourceType.class), anyString(), any()))
         .thenReturn(true);
      when(securityEngine.checkPermission(any(), eq(ResourceType.SCHEDULE_OPTION),
                                          eq("emailDelivery"), any())).thenReturn(canEmail);
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.getEntry()).thenReturn(
         AssetEntry.createAssetEntry("1^128^__NULL__^Own/Dashboard^host-org"));
      when(rvs.getViewsheetSandbox()).thenReturn(Optional.empty());
      when(viewsheetService.getViewsheet("vs-1", principal)).thenReturn(rvs);
      ScheduleDialogService service = new ScheduleDialogService(
         viewsheetService, mock(SecurityProvider.class), securityEngine,
         mock(ScheduleService.class), mock(VSBookmarkService.class), scheduleManager);

      service.scheduleVS("vs-1", dialog(light), principal, mock(CommandDispatcher.class));

      ArgumentCaptor<ScheduleTask> task = ArgumentCaptor.forClass(ScheduleTask.class);
      verify(scheduleManager).setScheduleTask(anyString(), task.capture(), same(principal));
      ViewsheetAction action = (ViewsheetAction) task.getValue().getAction(0);
      assertEquals(stored, action.isEmailLightExport());
   }

   private static ScheduleDialogModel dialog(boolean light) {
      EmailInfoModel email = EmailInfoModel.builder()
         .emails("a@example.com")
         .formatType(FileFormatInfo.EXPORT_TYPE_PDF)
         .lightExport(light)
         .build();
      TimeConditionModel time = TimeConditionModel.builder()
         .label("t").type(TimeCondition.EVERY_DAY).hour(5).minute(15).second(0).build();
      return ScheduleDialogModel.builder()
         .simpleScheduleDialogModel(
            SimpleScheduleDialogModel.builder()
               .startTimeEnabled(true)
               .timeRangeEnabled(false)
               .taskName("task85033")
               .actionModel(ViewsheetActionModel.builder().emailInfoModel(email).build())
               .timeConditionModel(time)
               .build())
         .build();
   }
}
