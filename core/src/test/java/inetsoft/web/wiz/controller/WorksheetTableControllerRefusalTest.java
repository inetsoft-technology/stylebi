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

import inetsoft.sree.security.ResourceAction;
import inetsoft.uql.asset.AssetEntry;
import inetsoft.uql.asset.AssetPermissionException;
import inetsoft.uql.asset.AssetRepository;
import inetsoft.uql.viewsheet.internal.WizUtil;
import inetsoft.web.wiz.WizControllerErrorHandler;
import inetsoft.web.wiz.service.WorksheetTableService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup;

/**
 * Bug #83829: DELETE /api/wiz/ws/table by a user who is refused the worksheet answered
 * HTTP 200 {success:false, errorMessage:"Read access denied: <guid>"}, while POST /ws/table
 * answered the unified 403. The controller's own catch(Exception) must translate a refusal
 * first, and keep the old 200 success:false body for every other failure.
 */
@Tag("core")
class WorksheetTableControllerRefusalTest {
   private static final String GUID = "695dabbd-cf34-4479-a698-22d136f55e21";
   private static final String BODY =
      "{\"worksheetId\":\"1^2^__NULL__^" + GUID + "\",\"tableNames\":[\"t1\"]}";

   @BeforeEach
   void setUp() {
      service = mock(WorksheetTableService.class);
      mvc = standaloneSetup(new WorksheetTableController(service))
         .setControllerAdvice(new WizControllerErrorHandler())
         .setMessageConverters(new MappingJackson2HttpMessageConverter())
         .build();
   }

   private static AssetPermissionException denied(ResourceAction action, String path) {
      AssetEntry entry = new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.WORKSHEET,
                                        path, null, "host-org");
      return new AssetPermissionException("Read access denied: " + GUID, action, entry);
   }

   @Test
   void anotherUsersWorkingCopyIsNotYoursAndLeaksNoGuid() throws Exception {
      when(service.deleteTables(any(), any())).thenThrow(
         denied(ResourceAction.READ, WizUtil.SESSION_WORKSHEET_FOLDER + "/" + GUID));

      MvcResult result = mvc.perform(delete("/api/wiz/ws/table")
                                        .contentType(MediaType.APPLICATION_JSON).content(BODY))
         .andExpect(status().isForbidden())
         .andExpect(jsonPath("$.error").value("permission_denied"))
         .andExpect(jsonPath("$.code").value("NOT_YOURS"))
         .andReturn();

      assertFalse(result.getResponse().getContentAsString().contains(GUID),
                  "the 403 body must not carry the worksheet guid");
   }

   @Test
   void aNormalEntryRefusalAnswersItsEntryCode() throws Exception {
      when(service.deleteTables(any(), any())).thenThrow(
         denied(ResourceAction.READ, "Sales/Report"));

      mvc.perform(delete("/api/wiz/ws/table")
                     .contentType(MediaType.APPLICATION_JSON).content(BODY))
         .andExpect(status().isForbidden())
         .andExpect(jsonPath("$.error").value("permission_denied"))
         .andExpect(jsonPath("$.code").value("ENTRY_READ_DENIED"));
   }

   @Test
   void aRefusalWrappedInAnotherExceptionIsStillTranslated() throws Exception {
      when(service.deleteTables(any(), any())).thenThrow(new RuntimeException(
         "wrapper", denied(ResourceAction.READ, WizUtil.SESSION_WORKSHEET_FOLDER + "/" + GUID)));

      mvc.perform(delete("/api/wiz/ws/table")
                     .contentType(MediaType.APPLICATION_JSON).content(BODY))
         .andExpect(status().isForbidden())
         .andExpect(jsonPath("$.code").value("NOT_YOURS"));
   }

   @Test
   void anyOtherFailureKeepsTheOldSuccessFalseBody() throws Exception {
      when(service.deleteTables(any(), any()))
         .thenThrow(new IllegalArgumentException("worksheetId is required"));

      mvc.perform(delete("/api/wiz/ws/table")
                     .contentType(MediaType.APPLICATION_JSON).content(BODY))
         .andExpect(status().isOk())
         .andExpect(jsonPath("$.success").value(false))
         .andExpect(jsonPath("$.errorMessage").value("worksheetId is required"));
   }

   private WorksheetTableService service;
   private MockMvc mvc;
}
