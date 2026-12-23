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

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import inetsoft.sree.schedule.ViewsheetAction;
import inetsoft.test.*;
import inetsoft.web.admin.deploy.DeployService;
import inetsoft.web.admin.schedule.model.GeneralActionModel;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.security.Principal;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * Feature #85033: the task editors read and store the light option of the email, and a client
 * that doesn't know the option doesn't turn it off.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ScheduleServiceLightExportTest {
   @BeforeEach
   void setUp() {
      service = new ScheduleService(null, null, null, new ScheduleConditionService(), null,
                                    mock(DeployService.class), null, null, null, null, null, null,
                                    null);
      principal = mock(Principal.class);
      when(principal.getName()).thenReturn("oa~;~org1");
   }

   @ParameterizedTest
   @ValueSource(booleans = { true, false })
   void theEditorGetsTheStoredValueAndStoresItBack(boolean light) throws Exception {
      ViewsheetAction stored = action(SHEET, light);
      GeneralActionModel model = model(stored);

      assertEquals(light, model.emailLightExport());
      assertEquals(light, save(model, stored).isEmailLightExport());
   }

   @ParameterizedTest
   @ValueSource(booleans = { true, false })
   void theValueOfTheEditorReplacesTheStoredOne(boolean light) throws Exception {
      ViewsheetAction stored = action(SHEET, !light);
      GeneralActionModel model =
         GeneralActionModel.builder().from(model(stored)).emailLightExport(light).build();

      assertEquals(light, save(model, stored).isEmailLightExport());
      assertEquals(light, save(model, null).isEmailLightExport(), "a new action");
   }

   @Test
   void aClientWithoutTheOptionKeepsTheStoredValueOfTheSameSheet() throws Exception {
      GeneralActionModel model = withoutOption(model(action(SHEET, true)));
      assertNull(model.emailLightExport());

      assertTrue(save(model, action(SHEET, true)).isEmailLightExport());
      assertFalse(save(model, action(SHEET, false)).isEmailLightExport());
      assertFalse(save(model, action(OTHER_SHEET, true)).isEmailLightExport(),
                  "another dashboard's choice is not taken over");
      assertFalse(save(model, null).isEmailLightExport(), "a new action is as designed");
   }

   private GeneralActionModel model(ViewsheetAction action) {
      return (GeneralActionModel) service.getActionModel(action, principal, true);
   }

   private ViewsheetAction save(GeneralActionModel model, ViewsheetAction stored)
      throws Exception
   {
      return (ViewsheetAction) service.getActionFromModel(
         model, stored, principal, "http://host/");
   }

   // the request of a client that has never heard of the option
   private static GeneralActionModel withoutOption(GeneralActionModel model) throws Exception {
      ObjectMapper mapper = new ObjectMapper();
      ObjectNode json = mapper.valueToTree(model);
      assertNotNull(json.remove("emailLightExport"));
      return mapper.treeToValue(json, GeneralActionModel.class);
   }

   private static ViewsheetAction action(String sheet, boolean light) {
      ViewsheetAction action = new ViewsheetAction();
      action.setViewsheet(sheet);
      action.setEmails("a@example.com");
      action.setFileFormat("PDF");
      action.setEmailLightExport(light);
      return action;
   }

   private static final String SHEET = "1^128^__NULL__^Examples/Census^org1";
   private static final String OTHER_SHEET = "1^128^__NULL__^Examples/Other^org1";
   private ScheduleService service;
   private Principal principal;
}
