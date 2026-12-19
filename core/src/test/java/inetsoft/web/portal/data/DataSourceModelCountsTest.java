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
package inetsoft.web.portal.data;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import inetsoft.test.*;
import inetsoft.uql.service.DataSourceRegistry;
import inetsoft.web.admin.model.NameLabelTuple;
import inetsoft.web.portal.controller.database.DataSourceService;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.security.Principal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Feature #83799: the data source list can carry the number of physical views, logical models
 * and VPMs of each database, for the Composer Data Sources manager only. Without the request
 * flag the fields are not written at all, so other callers see the response they always had.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class DataSourceModelCountsTest {
   private final Principal principal = mock(Principal.class);

   private static DataSourceInfo info(String name, String type) {
      return DataSourceInfo.builder()
         .name(name).path(name)
         .type(NameLabelTuple.builder().name(type).label(type).build())
         .createdDateLabel("").dateFormat("").editable(true).deletable(true)
         .hasSubFolder(false).build();
   }

   private DataSourceBrowserService service(DataSourceService dataSourceService) {
      return new DataSourceBrowserService(null, null, null, dataSourceService,
                                          mock(DataSourceRegistry.class), null, null);
   }

   @Test
   void countsAreOmittedFromTheJsonWhenNotRequested() throws Exception {
      JsonNode json = new ObjectMapper().valueToTree(info("Orders", "DATABASE"));

      assertFalse(json.has("viewCount"));
      assertFalse(json.has("modelCount"));
      assertFalse(json.has("vpmCount"));
      assertTrue(json.has("createdBy"), "other nullable fields keep their old form");
   }

   @Test
   void onlyDatabasesGetCountsAndOthersAreUntouched() throws Exception {
      DataSourceService dss = mock(DataSourceService.class);
      when(dss.countDataModels(eq("Orders"), anyBoolean(), any())).thenReturn(new int[] { 1, 2, 3 });

      List<DataSourceInfo> result = service(dss).withModelCounts(
         List.of(info("Orders", "DATABASE"), info("Files", "DATA_SOURCE"),
                 info("Cube", "XMLA_SOURCE")), principal);

      assertEquals(1, result.get(0).viewCount());
      assertEquals(2, result.get(0).modelCount());
      assertEquals(3, result.get(0).vpmCount());
      assertNull(result.get(1).viewCount());
      assertNull(result.get(2).modelCount());
      verify(dss, times(1)).countDataModels(anyString(), anyBoolean(), any());

      JsonNode json = new ObjectMapper().valueToTree(result.get(0));
      assertEquals(2, json.get("modelCount").asInt());
   }

   @Test
   void aFailedCountLeavesTheCountsUnknown() throws Exception {
      DataSourceService dss = mock(DataSourceService.class);
      when(dss.countDataModels(anyString(), anyBoolean(), any())).thenThrow(new Exception("boom"));

      DataSourceInfo result =
         service(dss).withModelCounts(List.of(info("Orders", "DATABASE")), principal).get(0);

      assertNull(result.viewCount());
      assertNull(result.modelCount());
      assertNull(result.vpmCount());
   }
}
