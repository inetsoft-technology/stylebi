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
package inetsoft.web.viewsheet.event;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import inetsoft.web.composer.vs.event.NewViewsheetEvent;
import inetsoft.web.json.ThirdPartySupportModule;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.awt.Dimension;
import java.io.*;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The properties of an open or new viewsheet request that the event does not declare are kept
 * as extension attributes, with the values Jackson read, through JSON and Java serialization.
 * The declared properties, {@code maxModeSize} included, are read as before.
 */
@Tag("core")
class OpenViewsheetEventExtensionAttributesTest {
   private final ObjectMapper mapper = new ObjectMapper().registerModule(new ThirdPartySupportModule());

   @Test
   void undeclaredPropertiesOfANewViewsheetRequestAreExtensionAttributes() throws Exception {
      NewViewsheetEvent event = mapper.readValue(NEW_REQUEST, NewViewsheetEvent.class);

      assertEquals(1280, event.getWidth());
      assertEquals(720, event.getHeight());
      assertEquals("Mozilla/5.0", event.getUserAgent());
      assertEquals(List.of(), event.getDataSources());
      assertEquals(new Dimension(800, 600), event.getMaxModeSize());
      assertEquals(expectedAttributes(), event.getExtensionAttributes());
      assertInstanceOf(Boolean.class, event.getExtensionAttributes().get("hostSheet"));
      assertInstanceOf(String.class, event.getExtensionAttributes().get("hostRuntimeId"));
   }

   @Test
   void undeclaredPropertiesOfAnOpenRequestAreExtensionAttributes() throws Exception {
      OpenViewsheetEvent event = mapper.readValue(OPEN_REQUEST, OpenViewsheetEvent.class);

      assertEquals("1^128^__NULL__^Sales", event.getEntryId());
      assertTrue(event.isViewer());
      assertNull(event.getMaxModeSize());
      assertEquals(Map.of("linked", true, "hostRuntimeId", "Viewsheet/rt-1"),
                   event.getExtensionAttributes());

      OpenPreviewViewsheetEvent preview =
         mapper.readValue(OPEN_REQUEST, OpenPreviewViewsheetEvent.class);
      assertEquals(event.getExtensionAttributes(), preview.getExtensionAttributes());
   }

   @Test
   void aRequestWithoutUndeclaredPropertiesHasNoExtensionAttributes() throws Exception {
      OpenViewsheetEvent event = mapper.readValue(
         "{\"entryId\":\"1^128^__NULL__^Sales\",\"width\":10,\"maxModeSize\":null}",
         OpenViewsheetEvent.class);

      assertTrue(event.getExtensionAttributes().isEmpty());
      assertTrue(new OpenViewsheetEvent().getExtensionAttributes().isEmpty());
   }

   @Test
   void javaSerializationKeepsTheExtensionAttributes() throws Exception {
      NewViewsheetEvent event = mapper.readValue(NEW_REQUEST, NewViewsheetEvent.class);

      NewViewsheetEvent copy = javaRoundTrip(event);

      assertEquals(expectedAttributes(), copy.getExtensionAttributes());
      assertEquals(new Dimension(800, 600), copy.getMaxModeSize());
      assertEquals(1280, copy.getWidth());
      assertEquals(List.of(), copy.getDataSources());

      OpenViewsheetEvent empty = javaRoundTrip(new OpenViewsheetEvent());
      assertTrue(empty.getExtensionAttributes().isEmpty());
   }

   @Test
   void extensionAttributesAreWrittenAsTopLevelProperties() throws Exception {
      NewViewsheetEvent event = mapper.readValue(NEW_REQUEST, NewViewsheetEvent.class);

      JsonNode json = mapper.valueToTree(event);

      assertFalse(json.has("extensionAttributes"));
      assertTrue(json.get("hostSheet").isBoolean());
      assertFalse(json.get("hostSheet").booleanValue());
      assertTrue(json.get("linked").booleanValue());
      assertEquals("Viewsheet/rt-1", json.get("hostRuntimeId").textValue());
      assertTrue(json.get("missing").isNull());
      assertEquals(1280, json.get("width").intValue());
   }

   private static Map<String, Object> expectedAttributes() {
      Map<String, Object> attributes = new HashMap<>();
      attributes.put("hostSheet", false);
      attributes.put("linked", true);
      attributes.put("standalone", false);
      attributes.put("sheetName", "Sales");
      attributes.put("hostRuntimeId", "Viewsheet/rt-1");
      attributes.put("missing", null);
      return attributes;
   }

   @SuppressWarnings("unchecked")
   private static <T extends Serializable> T javaRoundTrip(T value) throws Exception {
      ByteArrayOutputStream bytes = new ByteArrayOutputStream();

      try(ObjectOutputStream out = new ObjectOutputStream(bytes)) {
         out.writeObject(value);
      }

      try(ObjectInputStream in =
             new ObjectInputStream(new ByteArrayInputStream(bytes.toByteArray())))
      {
         return (T) in.readObject();
      }
   }

   // the shape of the request of a client that sends extension properties
   private static final String NEW_REQUEST = "{\"entryId\":null,\"width\":1280,\"height\":720," +
      "\"mobile\":false,\"userAgent\":\"Mozilla/5.0\",\"viewer\":false,\"openAutoSaved\":false," +
      "\"hostSheet\":false,\"linked\":true,\"standalone\":false,\"sheetName\":\"Sales\"," +
      "\"hostRuntimeId\":\"Viewsheet/rt-1\",\"missing\":null," +
      "\"maxModeSize\":{\"width\":800,\"height\":600},\"dataSources\":[]}";
   private static final String OPEN_REQUEST = "{\"entryId\":\"1^128^__NULL__^Sales\"," +
      "\"width\":1280,\"height\":720,\"viewer\":true,\"linked\":true," +
      "\"hostRuntimeId\":\"Viewsheet/rt-1\",\"maxModeSize\":null}";
}
