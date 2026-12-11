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

import inetsoft.web.wiz.WizControllerErrorHandler;
import inetsoft.web.wiz.service.RawDataService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Bug #83813: the worksheet-table CSV export preset {@code text/csv} before the service ran, so
 * when the export failed, {@code WizControllerErrorHandler}'s {@code {error}} body found no
 * converter that writes it as text/csv and the cause never reached the caller (wiz-services sends
 * {@code Accept: text/csv}).
 */
@Tag("core")
class RawDataControllerExportFailureTest {
   private static final String CAUSE = "Invalid character string format for type INTEGER.";

   private final RawDataService service = mock(RawDataService.class);
   private MockMvc mvc;

   @BeforeEach
   void setUp() {
      mvc = MockMvcBuilders.standaloneSetup(new RawDataController(service))
         .setControllerAdvice(new WizControllerErrorHandler())
         .build();
   }

   private static String id() {
      return Base64.getEncoder().encodeToString("1^2^__NULL__^x".getBytes(StandardCharsets.UTF_8));
   }

   @Test
   void aUserFixableExportFailureAnswers400WithTheCauseForAcceptTextCsv() throws Exception {
      doThrow(new IllegalArgumentException(
         "Failed to export worksheet table 'm_bad': the query failed while its rows were being " +
         "read: " + CAUSE))
         .when(service).writeWorksheetTableCsvStream(anyString(), eq("m_bad"), any(), any());

      mvc.perform(get("/api/wiz/profiling/rawdata/export/worksheet/" + id())
                     .param("tableName", "m_bad")
                     .accept("text/csv"))
         .andExpect(status().isBadRequest())
         .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
         .andExpect(jsonPath("$.error", containsString(CAUSE)));
   }

   private org.springframework.test.web.servlet.ResultActions export(String table) throws Exception {
      return mvc.perform(get("/api/wiz/profiling/rawdata/export/worksheet/" + id())
                            .param("tableName", table)
                            .header("Accept", "text/csv, application/json"));
   }

   @Test
   void aServiceFailureThatIsNotUserFixableStaysTheGeneric500() throws Exception {
      doThrow(new RuntimeException("Failed to export worksheet table 'm_bad': internal state",
                                   new NullPointerException("internal state")))
         .when(service).writeWorksheetTableCsvStream(anyString(), eq("m_bad"), any(), any());

      export("m_bad")
         .andExpect(status().isInternalServerError())
         .andExpect(jsonPath("$.error", containsString("StyleBI-side bug")));
   }

   @Test
   void aRetryableReadFailureAnswers503WithTheReasonNotTheFailSameWayText() throws Exception {
      doThrow(new RawDataService.RetryableExportException(
         "Failed to export worksheet table 'm_bad': the read was cancelled. Retry.", null))
         .when(service).writeWorksheetTableCsvStream(anyString(), eq("m_bad"), any(), any());

      export("m_bad")
         .andExpect(status().isServiceUnavailable())
         .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
         .andExpect(jsonPath("$.error", containsString("the read was cancelled. Retry.")))
         .andExpect(jsonPath("$.error", org.hamcrest.Matchers.not(containsString("fail the same way"))));
   }

   /** The data-source export presets text/csv the same way; its failure was rethrown as a
    *  ServletException with no answer at all. */
   @Test
   void theDataSourceExportAnswersAFailureAsJsonToo() throws Exception {
      doThrow(new IllegalArgumentException("Table is not readable: " + CAUSE))
         .when(service).writeDataSourceTableCsvStream(any(), any(), any());

      mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                     .post("/api/wiz/profiling/rawdata/export/datasource")
                     .contentType(MediaType.APPLICATION_JSON).content("{}")
                     .header("Accept", "text/csv, application/json"))
         .andExpect(status().isBadRequest())
         .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
         .andExpect(jsonPath("$.error", containsString(CAUSE)));
   }
}
