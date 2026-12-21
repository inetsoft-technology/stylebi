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
package inetsoft.web.admin.general.model;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The extra properties of a {@link BackupDataModel} are read and written as extra top-level
 * properties, and add nothing when there are none.
 */
@Tag("core")
class BackupDataModelJsonTest {
   private final ObjectMapper mapper = new ObjectMapper();

   @Test
   void theRequestOfTheBackupButtonHasNoExtraProperties() throws Exception {
      BackupDataModel model = mapper.readValue("{\"dataspace\":\"data\"}", BackupDataModel.class);

      assertEquals("data", model.dataspace());
      assertTrue(model.extensionProperties().isEmpty());
      assertEquals(Set.of("dataspace"), fieldNames(mapper.valueToTree(model)));
   }

   @Test
   void extraPropertiesOfARequestAreCollected() throws Exception {
      BackupDataModel model = mapper.readValue(
         "{\"dataspace\":\"data\",\"extraFlag\":true,\"extraText\":\"x\",\"extraNull\":null}",
         BackupDataModel.class);

      Map<String, Object> expected = new HashMap<>();
      expected.put("extraFlag", true);
      expected.put("extraText", "x");
      expected.put("extraNull", null);
      assertEquals(expected, model.extensionProperties());
   }

   @Test
   void extraPropertiesAreWrittenAsTopLevelPropertiesAndReadBack() throws Exception {
      BackupDataModel model = BackupDataModel.builder()
         .dataspace("data")
         .putExtensionProperties("extraFlag", 1)
         .build();

      String text = mapper.writeValueAsString(model);
      JsonNode json = mapper.readTree(text);

      assertEquals(Set.of("dataspace", "extraFlag"), fieldNames(json));
      assertEquals(model, mapper.readValue(text, BackupDataModel.class));
   }

   private static Set<String> fieldNames(JsonNode json) {
      Set<String> names = new HashSet<>();
      json.fieldNames().forEachRemaining(names::add);
      return names;
   }
}
