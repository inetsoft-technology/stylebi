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
import inetsoft.web.wiz.service.WizScheduleFolders;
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
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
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
      folders = mock(WizScheduleFolders.class);
      mvc = standaloneSetup(new WizScheduleController(service,
                                                      mock(WizScheduleOptionsService.class),
                                                      folders))
         .setControllerAdvice(new WizControllerErrorHandler())
         .build();
   }

   @Test
   void aFolderOperationAnswersWhatItDid() throws Exception {
      when(folders.apply(any(), any())).thenReturn(new WizScheduleFolders.FolderResult(
         "create", true, "Finance", null, null, java.util.List.of("Finance"),
         java.util.List.of()));

      mvc.perform(post("/api/wiz/v1/schedule/folders").accept(MediaType.APPLICATION_JSON)
                     .contentType(MediaType.APPLICATION_JSON)
                     .content("{\"operation\":\"create\",\"path\":\"Finance\"}"))
         .andExpect(status().isOk())
         .andExpect(jsonPath("$.operation").value("create"))
         .andExpect(jsonPath("$.done").value(true))
         .andExpect(jsonPath("$.folders[0]").value("Finance"))
         .andExpect(jsonPath("$.newPath").doesNotExist());
   }

   @Test
   void aRefusedFolderOperationIsABadRequestNamingTheField() throws Exception {
      when(folders.validate(any(), any())).thenThrow(new IllegalArgumentException(
         "'path': a task folder \"Finance\" already exists."));

      mvc.perform(post("/api/wiz/v1/schedule/folders/validate").accept(MediaType.APPLICATION_JSON)
                     .contentType(MediaType.APPLICATION_JSON)
                     .content("{\"operation\":\"create\",\"path\":\"Finance\"}"))
         .andExpect(status().isBadRequest())
         .andExpect(jsonPath("$.error").value("'path': a task folder \"Finance\" already exists."));
   }

   @Test
   void aFolderRightRefusalIsForbiddenWithItsReason() throws Exception {
      when(folders.apply(any(), any())).thenThrow(new inetsoft.sree.security.SecurityException(
         "'folders[0]': you may not delete the task folder \"Finance\" (it needs the Delete " +
         "right)."));

      mvc.perform(post("/api/wiz/v1/schedule/folders").accept(MediaType.APPLICATION_JSON)
                     .contentType(MediaType.APPLICATION_JSON)
                     .content("{\"operation\":\"delete\",\"folders\":[\"Finance\"]}"))
         .andExpect(status().isForbidden())
         .andExpect(jsonPath("$.error", containsString("'folders[0]'")))
         .andExpect(jsonPath("$.error", containsString("Delete right")));
   }

   @Test
   void aRunAnswersThatTheSchedulerWasAskedAndPassesTheOwner() throws Exception {
      when(service.run(org.mockito.ArgumentMatchers.eq("Daily"),
                       org.mockito.ArgumentMatchers.eq("alice"), any()))
         .thenReturn(new WizScheduleService.RunResult("run", true, null));

      mvc.perform(post("/api/wiz/v1/schedule/tasks/Daily/run").param("owner", "alice")
                     .accept(MediaType.APPLICATION_JSON))
         .andExpect(status().isOk())
         .andExpect(jsonPath("$.action").value("run"))
         .andExpect(jsonPath("$.requested").value(true));
   }

   @Test
   void aStopAnswersThatTheSchedulerWasAsked() throws Exception {
      when(service.stop(org.mockito.ArgumentMatchers.eq("Daily"),
                        org.mockito.ArgumentMatchers.isNull(), any()))
         .thenReturn(new WizScheduleService.RunResult("stop", true, null));

      mvc.perform(post("/api/wiz/v1/schedule/tasks/Daily/stop")
                     .accept(MediaType.APPLICATION_JSON))
         .andExpect(status().isOk())
         .andExpect(jsonPath("$.action").value("stop"))
         .andExpect(jsonPath("$.requested").value(true));
   }

   // the scheduler not being started, a disabled task: the portal's own message, a client error
   @Test
   void aRunThePortalRefusesIsABadRequestWithThePortalText() throws Exception {
      when(service.run(anyString(), any(), any())).thenThrow(
         new MessageException("The scheduler has not been started."));
      when(service.validateRun(anyString(), any(), any())).thenThrow(
         new MessageException("The scheduler has not been started."));

      mvc.perform(post("/api/wiz/v1/schedule/tasks/Daily/run").accept(MediaType.APPLICATION_JSON))
         .andExpect(status().isBadRequest())
         .andExpect(jsonPath("$.error").value("The scheduler has not been started."));
      mvc.perform(post("/api/wiz/v1/schedule/tasks/Daily/run/validate")
                     .accept(MediaType.APPLICATION_JSON))
         .andExpect(status().isBadRequest())
         .andExpect(jsonPath("$.error").value("The scheduler has not been started."));
   }

   @Test
   void aStopThePortalRefusesIsABadRequestNotAServerFault() throws Exception {
      when(service.stop(anyString(), any(), any())).thenThrow(
         new IllegalArgumentException("Task Daily is disabled."));

      mvc.perform(post("/api/wiz/v1/schedule/tasks/Daily/stop").accept(MediaType.APPLICATION_JSON))
         .andExpect(status().isBadRequest())
         .andExpect(jsonPath("$.error").value("Task Daily is disabled."));
   }

   @Test
   void aRunWithoutTheRightIsForbiddenWithItsReason() throws Exception {
      when(service.run(anyString(), any(), any())).thenThrow(
         new inetsoft.sree.security.SecurityException(
            "You do not have permission to use the Schedule tab."));

      mvc.perform(post("/api/wiz/v1/schedule/tasks/Daily/run").accept(MediaType.APPLICATION_JSON))
         .andExpect(status().isForbidden())
         .andExpect(jsonPath("$.error", containsString("Schedule tab")));
   }

   // a key a folder request does not have is refused, not ignored: with the application's own
   // mapper (WebConfig builds a plain ObjectMapper, which fails on an unknown property)
   @Test
   void anUnknownKeyOfAFolderRequestIsRefused() throws Exception {
      MockMvc strict = standaloneSetup(new WizScheduleController(
         service, mock(WizScheduleOptionsService.class), folders))
         .setControllerAdvice(new WizControllerErrorHandler())
         .setMessageConverters(new org.springframework.http.converter.json
                                  .MappingJackson2HttpMessageConverter(
                                     new com.fasterxml.jackson.databind.ObjectMapper()))
         .build();

      strict.perform(post("/api/wiz/v1/schedule/folders").accept(MediaType.APPLICATION_JSON)
                     .contentType(MediaType.APPLICATION_JSON)
                     .content("{\"operation\":\"create\",\"path\":\"A\",\"pth\":\"B\"}"))
         .andExpect(status().is4xxClientError());

      verifyNoInteractions(folders);
   }

   @Test
   void severalTasksAreDeletedTogether() throws Exception {
      when(service.deleteTasks(any(), any(), any())).thenReturn(java.util.List.of("a", "b"));

      mvc.perform(post("/api/wiz/v1/schedule/tasks/delete").accept(MediaType.APPLICATION_JSON)
                     .contentType(MediaType.APPLICATION_JSON)
                     .content("{\"names\":[\"a\",\"b\"]}"))
         .andExpect(status().isOk())
         .andExpect(jsonPath("$.deleted").value(true))
         .andExpect(jsonPath("$.names[1]").value("b"));
   }

   /** Bug #83320: the owner of a shared task reaches the editor, update and delete routes. */
   @Test
   void theOwnerOfASharedTaskReachesTheWriteRoutes() throws Exception {
      mvc.perform(get("/api/wiz/v1/schedule/tasks/T/editor?owner=alice")
                     .accept(MediaType.APPLICATION_JSON))
         .andExpect(status().isOk());
      verify(service).getEditorModel(org.mockito.ArgumentMatchers.eq("T"),
                                     org.mockito.ArgumentMatchers.eq("alice"), any());

      mvc.perform(delete("/api/wiz/v1/schedule/tasks/T?owner=alice")
                     .accept(MediaType.APPLICATION_JSON))
         .andExpect(status().isOk());
      verify(service).delete(org.mockito.ArgumentMatchers.eq("T"),
                             org.mockito.ArgumentMatchers.eq("alice"), any());

      mvc.perform(delete("/api/wiz/v1/schedule/tasks/T").accept(MediaType.APPLICATION_JSON))
         .andExpect(status().isOk());
      verify(service).delete(org.mockito.ArgumentMatchers.eq("T"),
                             org.mockito.ArgumentMatchers.isNull(), any());
   }

   @Test
   void severalTasksWithOwnersAreDeletedTogether() throws Exception {
      when(service.deleteTasks(any(), any(), any())).thenReturn(java.util.List.of("a", "b"));

      mvc.perform(post("/api/wiz/v1/schedule/tasks/delete").accept(MediaType.APPLICATION_JSON)
                     .contentType(MediaType.APPLICATION_JSON)
                     .content("{\"tasks\":[{\"name\":\"a\"},{\"name\":\"b\",\"owner\":\"alice\"}]}"))
         .andExpect(status().isOk());

      verify(service).deleteTasks(org.mockito.ArgumentMatchers.isNull(),
         org.mockito.ArgumentMatchers.eq(java.util.List.of(
            new WizScheduleService.TaskRef("a", null),
            new WizScheduleService.TaskRef("b", "alice"))), any());
   }

   @Test
   void aRefusedBulkDeleteNamesTheTask() throws Exception {
      when(service.validateDeleteTasks(any(), any(), any())).thenThrow(new IllegalArgumentException(
         "Cannot remove the task \"a\": the task \"b\" waits on it."));

      mvc.perform(post("/api/wiz/v1/schedule/tasks/delete/validate")
                     .accept(MediaType.APPLICATION_JSON).contentType(MediaType.APPLICATION_JSON)
                     .content("{\"names\":[\"a\"]}"))
         .andExpect(status().isBadRequest())
         .andExpect(jsonPath("$.error", containsString("\"b\" waits on it")));
   }

   @Test
   void aDuplicateNameIsAConflictNamingTheDuplicate() throws Exception {
      when(service.getEditorModel(anyString(), any(), any()))
         .thenThrow(new ResourceExistsException("The specified task name exists."));

      mvc.perform(get("/api/wiz/v1/schedule/tasks/t/editor").accept(MediaType.APPLICATION_JSON))
         .andExpect(status().isConflict())
         .andExpect(jsonPath("$.error").value("The specified task name exists."));
   }

   @Test
   void aRefusedSaveIsABadRequestWithTheScheduleTabsMessage() throws Exception {
      when(service.getEditorModel(anyString(), any(), any()))
         .thenThrow(new MessageException("The hour must be between 0 and 23."));

      mvc.perform(get("/api/wiz/v1/schedule/tasks/t/editor").accept(MediaType.APPLICATION_JSON))
         .andExpect(status().isBadRequest())
         .andExpect(jsonPath("$.error").value("The hour must be between 0 and 23."));
   }

   @Test
   void aRepositoryRefusalIsTheUnifiedForbiddenNotABadRequest() throws Exception {
      inetsoft.uql.asset.AssetEntry entry = new inetsoft.uql.asset.AssetEntry(
         inetsoft.uql.asset.AssetRepository.GLOBAL_SCOPE,
         inetsoft.uql.asset.AssetEntry.Type.VIEWSHEET, "Sales/Overview", null);
      when(service.getEditorModel(anyString(), any(), any())).thenThrow(
         new inetsoft.uql.asset.AssetPermissionException(
            "no read authority", inetsoft.sree.security.ResourceAction.READ, entry));

      mvc.perform(get("/api/wiz/v1/schedule/tasks/t/editor").accept(MediaType.APPLICATION_JSON))
         .andExpect(status().isForbidden())
         .andExpect(jsonPath("$.error").value("permission_denied"))
         .andExpect(jsonPath("$.code").value("ENTRY_READ_DENIED"));
   }

   @Test
   void anotherOwnersTaskIsForbiddenNamingTheTaskButNotThePrincipal() throws Exception {
      when(service.getEditorModel(anyString(), any(), any())).thenThrow(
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
      when(service.getEditorModel(anyString(), any(), any())).thenThrow(
         new SecurityException("You do not have permission to use the Schedule tab."));

      mvc.perform(get("/api/wiz/v1/schedule/tasks/t/editor").accept(MediaType.APPLICATION_JSON))
         .andExpect(status().isForbidden())
         .andExpect(jsonPath("$.error")
                       .value("You do not have permission to use the Schedule tab."));
   }

   @Test
   void anotherOrganizationIsForbiddenWithoutThePrincipal() throws Exception {
      when(service.getEditorModel(anyString(), any(), any())).thenThrow(
         new SecurityException("Unauthorized access to organization \"orgb\" by " + PRINCIPAL));

      mvc.perform(get("/api/wiz/v1/schedule/tasks/t/editor").accept(MediaType.APPLICATION_JSON))
         .andExpect(status().isForbidden())
         .andExpect(jsonPath("$.error").value("Unauthorized access to organization \"orgb\"."));
   }

   @Test
   void aRunAsIdentityRefusalKeepsItsReasonWithoutThePrincipal() throws Exception {
      when(service.getEditorModel(anyString(), any(), any())).thenThrow(new SecurityException(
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
   private WizScheduleFolders folders;
   private MockMvc mvc;
}
