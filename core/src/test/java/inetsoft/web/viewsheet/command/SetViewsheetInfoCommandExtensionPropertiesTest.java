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
package inetsoft.web.viewsheet.command;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The extension properties of {@link SetViewsheetInfoCommand} are written as extra top-level
 * properties of the command, null values included, and add nothing when there are none.
 */
@Tag("core")
class SetViewsheetInfoCommandExtensionPropertiesTest {
   private final ObjectMapper mapper = new ObjectMapper();

   @Test
   void withoutExtensionPropertiesOnlyTheCommandPropertiesAreWritten() {
      SetViewsheetInfoCommand command = command();

      JsonNode json = mapper.valueToTree(command);

      assertEquals(COMMAND_PROPERTIES, fieldNames(json));
      assertFalse(json.has("extensionProperties"));
      assertTrue(command.getExtensionProperties().isEmpty());
   }

   @Test
   void extensionPropertiesAreWrittenAsTopLevelPropertiesAndReadBack() throws Exception {
      SetViewsheetInfoCommand command = command();
      command.getExtensionProperties().put("sessionId", "4f1c");
      command.getExtensionProperties().put("missing", null);

      String text = mapper.writeValueAsString(command);
      JsonNode json = mapper.readTree(text);
      Set<String> expected = new HashSet<>(COMMAND_PROPERTIES);
      expected.add("sessionId");
      expected.add("missing");

      assertEquals(expected, fieldNames(json));
      assertEquals("4f1c", json.get("sessionId").textValue());
      assertTrue(json.get("missing").isNull());
      assertEquals("/app/", json.get("linkUri").textValue());

      SetViewsheetInfoCommand read = mapper.readValue(text, SetViewsheetInfoCommand.class);
      assertEquals("4f1c", read.getExtensionProperties().get("sessionId"));
      assertTrue(read.getExtensionProperties().containsKey("missing"));
      assertNull(read.getExtensionProperties().get("missing"));
      assertEquals("/app/", read.getLinkUri());
   }

   private static SetViewsheetInfoCommand command() {
      SetViewsheetInfoCommand command = new SetViewsheetInfoCommand();
      command.setLinkUri("/app/");
      command.setAssetId("1^128^__NULL__^Sales");
      return command;
   }

   private static Set<String> fieldNames(JsonNode json) {
      Set<String> names = new HashSet<>();
      json.fieldNames().forEachRemaining(names::add);
      return names;
   }

   private static final Set<String> COMMAND_PROPERTIES =
      fieldNames(new ObjectMapper().valueToTree(new SetViewsheetInfoCommand()));
}
