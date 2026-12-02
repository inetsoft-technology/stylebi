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
package inetsoft.web.wiz.controller;

import inetsoft.util.MessageException;
import inetsoft.web.security.auth.ResourceExistsException;
import inetsoft.web.wiz.WizControllerErrorHandler;
import inetsoft.web.wiz.service.WizScheduleOptionsService;
import inetsoft.web.wiz.service.WizScheduleService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup;

/**
 * Bug #82615: the Schedule tab's own refusals reach the wiz schedule endpoints through the shared
 * save, and must come back as client errors that carry the tab's message - the message the
 * Enterprise Manager and the admin plugin show for the same input - and not as the wiz advice's
 * "server bug" or its generic "Forbidden". Run with the advice registered, since the advice
 * outranks every other handler and a local handler only wins if Spring really picks it.
 */
@Tag("core")
class WizScheduleControllerRefusalTest {
   @BeforeEach
   void setUp() {
      service = mock(WizScheduleService.class);
      mvc = standaloneSetup(new WizScheduleController(service,
                                                      mock(WizScheduleOptionsService.class)))
         .setControllerAdvice(new WizControllerErrorHandler())
         .build();
   }

   @Test
   void aDuplicateNameIsAConflictNamingTheDuplicate() throws Exception {
      when(service.getEditorModel(anyString(), any()))
         .thenThrow(new ResourceExistsException("The specified task name exists."));

      mvc.perform(get("/api/wiz/v1/schedule/tasks/t/editor").accept(MediaType.APPLICATION_JSON))
         .andExpect(status().isConflict())
         .andExpect(jsonPath("$.error").value("The specified task name exists."));
   }

   @Test
   void aRefusedSaveIsABadRequestWithTheScheduleTabsMessage() throws Exception {
      when(service.getEditorModel(anyString(), any()))
         .thenThrow(new MessageException("The hour must be between 0 and 23."));

      mvc.perform(get("/api/wiz/v1/schedule/tasks/t/editor").accept(MediaType.APPLICATION_JSON))
         .andExpect(status().isBadRequest())
         .andExpect(jsonPath("$.error").value("The hour must be between 0 and 23."));
   }

   @Test
   void anotherOwnersTaskIsForbiddenNamingTheTaskButNotThePrincipal() throws Exception {
      when(service.getEditorModel(anyString(), any())).thenThrow(
         new inetsoft.sree.security.SecurityException(
            "Unauthorized access to resource \"carol~;~orga:Task1\" by " +
            "Principal[alice~;~orga,10.1.2.3]Roles:[Everyone,] Groups:[] Organization:orga"));

      mvc.perform(get("/api/wiz/v1/schedule/tasks/t/editor").accept(MediaType.APPLICATION_JSON))
         .andExpect(status().isForbidden())
         .andExpect(jsonPath("$.error", containsString("your own schedule tasks")))
         .andExpect(jsonPath("$.error", containsString("carol~;~orga:Task1")))
         .andExpect(jsonPath("$.error", not(containsString("10.1.2.3"))))
         .andExpect(jsonPath("$.error", not(containsString("Principal"))));
   }

   @Test
   void aPermissionRefusalKeepsItsReason() throws Exception {
      when(service.getEditorModel(anyString(), any())).thenThrow(
         new SecurityException("You do not have permission to use the Schedule tab."));

      mvc.perform(get("/api/wiz/v1/schedule/tasks/t/editor").accept(MediaType.APPLICATION_JSON))
         .andExpect(status().isForbidden())
         .andExpect(jsonPath("$.error")
                       .value("You do not have permission to use the Schedule tab."));
   }

   @Test
   void anotherOrganizationIsForbiddenWithoutThePrincipal() throws Exception {
      when(service.getEditorModel(anyString(), any())).thenThrow(
         new SecurityException("Unauthorized access to organization \"orgb\" by " + PRINCIPAL));

      mvc.perform(get("/api/wiz/v1/schedule/tasks/t/editor").accept(MediaType.APPLICATION_JSON))
         .andExpect(status().isForbidden())
         .andExpect(jsonPath("$.error").value("Unauthorized access to organization \"orgb\"."));
   }

   @Test
   void aRunAsIdentityRefusalKeepsItsReasonWithoutThePrincipal() throws Exception {
      when(service.getEditorModel(anyString(), any())).thenThrow(new SecurityException(
         "Unauthorized assignment of task run-as identity \"bob\" by " + PRINCIPAL +
         ", the task would run as its owner \"alice\""));

      mvc.perform(get("/api/wiz/v1/schedule/tasks/t/editor").accept(MediaType.APPLICATION_JSON))
         .andExpect(status().isForbidden())
         .andExpect(jsonPath("$.error").value(
            "Unauthorized assignment of task run-as identity \"bob\", the task would run as " +
            "its owner \"alice\"."));
   }

   @Test
   void everyScheduleRefusalFormDropsTheCaller() {
      String[][] cases = {
         { "Unauthorized access to resource \"carol~;~orga:Task1\" by " + PRINCIPAL,
           "your own schedule tasks: \"carol~;~orga:Task1\"" },
         { "Unauthorized access to organization \"orgb\" by " + PRINCIPAL,
           "Unauthorized access to organization \"orgb\"." },
         { "Unauthorized assignment of task owner \"carol\" by " + PRINCIPAL,
           "Unauthorized assignment of task owner \"carol\"." },
         { "Unauthorized change of task owner \"carol\" by " + PRINCIPAL,
           "Unauthorized change of task owner \"carol\"." },
         { "Unauthorized assignment of task run-as identity \"bob\" by " + PRINCIPAL,
           "Unauthorized assignment of task run-as identity \"bob\"." },
         { "Unauthorized assignment of task run-as identity \"bob\" by " + PRINCIPAL +
              ", the task would run as its owner \"alice\"",
           "Unauthorized assignment of task run-as identity \"bob\", the task would run as " +
              "its owner \"alice\"." },
         { "Unauthorized creation of a task owned by \"admin\" by " + PRINCIPAL +
              ", the owner doesn't exist and has the name of a site admin",
           "Unauthorized creation of a task owned by \"admin\", the owner doesn't exist and " +
              "has the name of a site admin." },
         // Bug #83051, the refusal names the run principal that cannot read the dashboard
         { "Unauthorized access to viewsheet \"1^128^__NULL__^Examples/Census^host-org\" by " +
              PRINCIPAL + ", it isn't readable by the user or the task's run principal " +
              "qa-perm-user1~;~host-org",
           "Unauthorized access to viewsheet \"1^128^__NULL__^Examples/Census^host-org\", " +
              "it isn't readable by the user or the task's run principal " +
              "qa-perm-user1~;~host-org." },
         { "Unauthorized access to resource \"/Reports\" by user " + PRINCIPAL,
           "Unauthorized access to resource \"/Reports\"." },
         { "Unauthorized access to resource(s) \"/a, /b\" by user alice.",
           "Unauthorized access to resource(s) \"/a, /b\"." },
         { "Something else went wrong for " + PRINCIPAL,
           "You do not have permission to do this with the schedule task." },
      };

      for(String[] c : cases) {
         String out = WizScheduleController.forbiddenMessage(c[0]);
         org.junit.jupiter.api.Assertions.assertTrue(out.contains(c[1]),
                                                     () -> c[0] + " -> " + out);

         for(String leak : new String[] { "Principal", "10.1.2.3", "Roles:", "Groups:",
                                          "Organization:", "Everyone", "devs" })
         {
            org.junit.jupiter.api.Assertions.assertFalse(out.contains(leak),
                                                         () -> c[0] + " -> " + out);
         }
      }
   }

   private static final String PRINCIPAL =
      "Principal[alice~;~orga,10.1.2.3]Roles:[Everyone,] Groups:[devs,] Organization:orga";
   private WizScheduleService service;
   private MockMvc mvc;
}
