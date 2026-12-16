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
package inetsoft.web.composer.command;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The extension properties of {@link OpenComposerAssetCommand} are written as extra top-level
 * properties, null values included, and add nothing when there are none.
 */
@Tag("core")
class OpenComposerAssetCommandJsonTest {
   private static final Set<String> COMMAND_FIELDS = Set.of(
      "assetId", "folderId", "baseDataSource", "viewsheet", "wsWizard", "parentId",
      "baseDataSourceType", "runtimeId", "closeRuntimeOnTabClose");

   private final ObjectMapper mapper = new ObjectMapper();

   @Test
   void withoutExtensionPropertiesOnlyTheCommandFieldsAreWritten() {
      OpenComposerAssetCommand command = OpenComposerAssetCommand.builder()
         .assetId("1^2^__NULL__^ws")
         .viewsheet(false)
         .build();

      JsonNode json = mapper.valueToTree(command);

      assertEquals(COMMAND_FIELDS, fieldNames(json));
      assertTrue(command.extensionProperties().isEmpty());
      assertFalse(json.get("closeRuntimeOnTabClose").booleanValue());
      assertTrue(json.get("runtimeId").isNull());
   }

   @Test
   void extensionPropertiesAreWrittenAsTopLevelProperties() {
      OpenComposerAssetCommand command = OpenComposerAssetCommand.builder()
         .assetId("1^2^__NULL__^ws")
         .viewsheet(false)
         .runtimeId("Worksheet/ws-1")
         .putExtensionProperties("attached", true)
         .putExtensionProperties("ownerLabel", null)
         .build();

      JsonNode json = mapper.valueToTree(command);
      Set<String> expected = new HashSet<>(COMMAND_FIELDS);
      expected.addAll(List.of("attached", "ownerLabel"));

      assertEquals(expected, fieldNames(json));
      assertTrue(json.get("attached").booleanValue());
      assertTrue(json.get("ownerLabel").isNull());
      assertEquals("Worksheet/ws-1", json.get("runtimeId").textValue());
   }

   private static Set<String> fieldNames(JsonNode json) {
      Set<String> names = new HashSet<>();
      json.fieldNames().forEachRemaining(names::add);
      return names;
   }
}
