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
package inetsoft.web.portal.model;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import inetsoft.sree.security.IdentityID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The extension properties of {@link PortalModel} are written as extra top-level properties,
 * null values included, and add nothing when there are none.
 */
@Tag("core")
class PortalModelJsonTest {
   private static final Set<String> MODEL_FIELDS = Set.of(
      "currentUser", "helpVisible", "aiAssistantVisible", "preferencesVisible", "logoutVisible",
      "homeVisible", "homeLink", "reportEnabled", "composerEnabled", "dashboardEnabled",
      "customLogo", "helpURL", "logoutUrl", "accessible", "hasDashboards", "title",
      "newWorksheetEnabled", "newViewsheetEnabled", "newDatasourceEnabled", "profile",
      "profiling", "elasticLicenseExhausted", "modernVisualization", "vizDensity", "darkMode");

   private final ObjectMapper mapper = new ObjectMapper();

   @Test
   void withoutExtensionPropertiesOnlyTheModelFieldsAreWritten() {
      PortalModel model = builder().build();

      assertEquals(MODEL_FIELDS, fieldNames(mapper.valueToTree(model)));
      assertTrue(model.extensionProperties().isEmpty());
   }

   @Test
   void extensionPropertiesAreWrittenAsTopLevelPropertiesAndReadBack() throws Exception {
      Map<String, Object> props = new LinkedHashMap<>();
      props.put("extraVisible", true);
      props.put("extraEnabled", false);
      props.put("extraUrl", null);
      PortalModel model = builder().putAllExtensionProperties(props).build();

      String text = mapper.writeValueAsString(model);
      JsonNode json = mapper.readTree(text);
      Set<String> expected = new HashSet<>(MODEL_FIELDS);
      expected.addAll(props.keySet());

      assertEquals(expected, fieldNames(json));
      assertTrue(json.get("extraVisible").booleanValue());
      assertFalse(json.get("extraEnabled").booleanValue());
      assertTrue(json.get("extraUrl").isNull());

      PortalModel read = mapper.readValue(text, PortalModel.class);
      assertEquals(props, read.extensionProperties());
   }

   private static PortalModel.Builder builder() {
      return PortalModel.builder()
         .currentUser(CurrentUserModel.builder()
                         .anonymous(false)
                         .name(new IdentityID("alice", "host-org"))
                         .isSysAdmin(false)
                         .build())
         .helpVisible(true)
         .aiAssistantVisible(false)
         .preferencesVisible(true)
         .logoutVisible(true)
         .homeVisible(true)
         .homeLink("..")
         .reportEnabled(true)
         .composerEnabled(true)
         .dashboardEnabled(true)
         .customLogo(false)
         .helpURL("https://help.example.com/")
         .logoutUrl("/logout")
         .accessible(false)
         .hasDashboards(false)
         .title("Portal")
         .newWorksheetEnabled(true)
         .newViewsheetEnabled(true)
         .newDatasourceEnabled(true)
         .profile(false)
         .profiling(false);
   }

   private static Set<String> fieldNames(JsonNode json) {
      Set<String> names = new HashSet<>();
      json.fieldNames().forEachRemaining(names::add);
      return names;
   }
}
