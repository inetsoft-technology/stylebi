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
package inetsoft.web.admin.presentation.model;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The extension properties of {@link PresentationAISettingsModel} are written and read as extra
 * top-level properties, null values included, and add nothing when there are none.
 */
@Tag("core")
class PresentationAISettingsModelJsonTest {
   private final ObjectMapper mapper = new ObjectMapper();

   @Test
   void withoutExtensionPropertiesOnlyTheModelFieldsAreWritten() throws Exception {
      PresentationAISettingsModel model = PresentationAISettingsModel.builder()
         .aiAssistantVisible(true)
         .chatAppTitle("Title")
         .build();

      JsonNode json = mapper.valueToTree(model);

      assertEquals(Set.of("aiAssistantVisible", "chatAppServerUrl", "chatAppInternalUrl",
                          "chatAppTitle", "chatAppVendorName", "chatAppLogoUrl"),
                   fieldNames(json));
      assertTrue(model.extensionProperties().isEmpty());
   }

   @Test
   void extensionPropertiesAreWrittenAsTopLevelPropertiesAndReadBack() throws Exception {
      Map<String, Object> props = new LinkedHashMap<>();
      props.put("extraFlag", true);
      props.put("extraText", null);
      PresentationAISettingsModel model = PresentationAISettingsModel.builder()
         .aiAssistantVisible(false)
         .putAllExtensionProperties(props)
         .build();

      String text = mapper.writeValueAsString(model);
      JsonNode json = mapper.readTree(text);

      assertTrue(json.get("extraFlag").booleanValue());
      assertTrue(json.has("extraText"));
      assertTrue(json.get("extraText").isNull());
      assertFalse(json.has("extensionProperties"));

      PresentationAISettingsModel read = mapper.readValue(text, PresentationAISettingsModel.class);
      assertEquals(props, read.extensionProperties());
      assertEquals(model, read);
   }

   @Test
   void unknownPropertiesOfASubmittedModelAreCollected() throws Exception {
      PresentationAISettingsModel read = mapper.readValue(
         "{\"aiAssistantVisible\":true,\"extraFlag\":false,\"extraText\":\"https://x.example/\"," +
         "\"extraNull\":null}", PresentationAISettingsModel.class);

      assertTrue(read.aiAssistantVisible());
      Map<String, Object> expected = new HashMap<>();
      expected.put("extraFlag", false);
      expected.put("extraText", "https://x.example/");
      expected.put("extraNull", null);
      assertEquals(expected, read.extensionProperties());
   }

   private static Set<String> fieldNames(JsonNode json) {
      Set<String> names = new HashSet<>();
      json.fieldNames().forEachRemaining(names::add);
      return names;
   }
}
