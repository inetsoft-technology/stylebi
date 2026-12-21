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
package inetsoft.web.viewsheet.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import inetsoft.sree.security.SecurityEngine;
import inetsoft.sree.security.SecurityProvider;
import inetsoft.test.*;
import inetsoft.uql.viewsheet.DefaultSheetExtensionSupport;
import inetsoft.uql.viewsheet.SheetExtensionSupport;
import inetsoft.web.AutoSaveUtils;
import inetsoft.web.admin.presentation.AISettingsService;
import inetsoft.web.viewsheet.command.SetPrincipalCommand;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.MockedStatic;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.*;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import jakarta.servlet.http.HttpServletRequest;

import java.security.Principal;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * {@code /api/viewsheet/get-principal} adds the principal properties of the sheet extension
 * support to the command as top-level properties; without any, the command is written with its
 * own properties only.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class,
                                  PrincipalControllerSheetExtensionTest.Config.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class PrincipalControllerSheetExtensionTest {
   @BeforeEach
   void setUp() {
      reset(support);
      autoSave = mockStatic(AutoSaveUtils.class);
      autoSave.when(() -> AutoSaveUtils.getUserAutoSaveFiles(any())).thenReturn(new ArrayList<>());
      SecurityEngine securityEngine = mock(SecurityEngine.class);
      when(securityEngine.getSecurityProvider()).thenReturn(mock(SecurityProvider.class));
      controller = new PrincipalController(securityEngine, mock(AISettingsService.class));
      when(principal.getName()).thenReturn("admin");
   }

   @AfterEach
   void tearDown() {
      autoSave.close();
   }

   @Test
   void theExtensionIsTheMockBean() {
      assertSame(support, SheetExtensionSupport.get());
   }

   @Test
   void withoutPrincipalPropertiesOnlyTheCommandPropertiesAreWritten() throws Exception {
      when(support.getPrincipalProperties(principal)).thenReturn(Map.of());

      SetPrincipalCommand command = controller.getPrincipal(principal, request(), null);
      JsonNode json = mapper.valueToTree(command);

      assertEquals(COMMAND_PROPERTIES, fieldNames(json));
      assertFalse(json.has("extensionProperties"));
      assertTrue(command.getExtensionProperties().isEmpty());
      verify(support).getPrincipalProperties(principal);
   }

   @Test
   void principalPropertiesAreWrittenAsTopLevelProperties() throws Exception {
      Map<String, Object> properties = new HashMap<>();
      properties.put("extensionFlag", true);
      properties.put("missing", null);
      when(support.getPrincipalProperties(principal)).thenReturn(properties);

      JsonNode json = mapper.valueToTree(controller.getPrincipal(principal, request(), null));
      Set<String> expected = new HashSet<>(COMMAND_PROPERTIES);
      expected.add("extensionFlag");
      expected.add("missing");

      assertEquals(expected, fieldNames(json));
      assertTrue(json.get("extensionFlag").booleanValue());
      assertTrue(json.get("missing").isNull());
      assertEquals("admin", json.get("principal").textValue());
   }

   @Test
   void theDefaultSupportHasNoPrincipalProperties() {
      assertEquals(Map.of(), new DefaultSheetExtensionSupport().getPrincipalProperties(principal));
   }

   private static Set<String> fieldNames(JsonNode json) {
      Set<String> names = new HashSet<>();
      json.fieldNames().forEachRemaining(names::add);
      return names;
   }

   private static final Set<String> COMMAND_PROPERTIES = Set.of(
      "principal", "securityEnabled", "viewsheetPermission", "worksheetPermission",
      "scriptPermission", "tableStylePermission", "aiAssistantPermission", "autoSaveFiles");

   @Autowired
   private SheetExtensionSupport support;
   private final ObjectMapper mapper = new ObjectMapper();
   private final Principal principal = mock(Principal.class);
   private MockedStatic<AutoSaveUtils> autoSave;
   private PrincipalController controller;

   @Configuration
   static class Config {
      @Bean
      SheetExtensionSupport defaultSheetExtensionSupport() {
         return new DefaultSheetExtensionSupport();
      }

      @Bean
      @Primary
      SheetExtensionSupport mockSheetExtensionSupport() {
         return mock(SheetExtensionSupport.class);
      }
   }

   private static HttpServletRequest request() {
      HttpServletRequest request = mock(HttpServletRequest.class, RETURNS_DEEP_STUBS);
      when(request.getSession().getId()).thenReturn("session-1");
      return request;
   }
}
