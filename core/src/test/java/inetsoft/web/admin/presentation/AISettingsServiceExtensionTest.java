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
package inetsoft.web.admin.presentation;

import inetsoft.sree.SreeEnv;
import inetsoft.util.MessageException;
import inetsoft.web.admin.presentation.model.PresentationAISettingsModel;
import inetsoft.web.assistant.AIAssistantController;
import org.junit.jupiter.api.*;
import org.mockito.MockedStatic;
import org.mockito.Mockito;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;

/**
 * {@link AISettingsService} reads, writes and resets the settings of the
 * {@link PresentationSettingsExtension} together with its own, through the extension properties
 * of the model.
 */
@Tag("core")
class AISettingsServiceExtensionTest {
   private MockedStatic<SreeEnv> env;
   private Map<String, String> store;
   private final List<String> calls = new ArrayList<>();

   @BeforeEach
   void setUp() {
      store = new HashMap<>();
      env = Mockito.mockStatic(SreeEnv.class);
      env.when(() -> SreeEnv.getProperty(anyString()))
         .thenAnswer(inv -> store.get(inv.<String>getArgument(0)));
      env.when(() -> SreeEnv.getProperty(anyString(), anyString()))
         .thenAnswer(inv -> store.getOrDefault(inv.<String>getArgument(0), inv.getArgument(1)));
      env.when(() -> SreeEnv.setProperty(anyString(), anyString()))
         .thenAnswer(inv -> {
            calls.add("set " + inv.getArgument(0));
            return store.put(inv.getArgument(0), inv.getArgument(1));
         });
      env.when(() -> SreeEnv.remove(anyString()))
         .thenAnswer(inv -> {
            calls.add("remove " + inv.getArgument(0));
            return store.remove(inv.<String>getArgument(0));
         });
   }

   @AfterEach
   void tearDown() {
      env.close();
   }

   @Test
   void theDefaultExtensionAddsNoPropertiesAndIgnoresExtraOnes() throws Exception {
      AISettingsService service = new AISettingsService(PresentationSettingsExtension.DEFAULT);

      assertTrue(service.getModel().extensionProperties().isEmpty());

      service.setModel(PresentationAISettingsModel.builder()
                          .aiAssistantVisible(true)
                          .putExtensionProperties("extraFlag", true)
                          .build());

      assertEquals(Map.of(AIAssistantController.AI_ASSISTANT_VISIBLE, "true"), store);
   }

   @Test
   void theExtensionSettingsAreReadIntoTheModel() {
      Map<String, Object> props = new LinkedHashMap<>();
      props.put("extraFlag", true);
      props.put("extraText", null);
      AISettingsService service = new AISettingsService(new RecordingExtension(props, null));

      assertEquals(props, service.getModel().extensionProperties());
   }

   @Test
   void theExtensionPropertiesAreAppliedBeforeTheOwnSettings() throws Exception {
      RecordingExtension extension = new RecordingExtension(Map.of(), null);
      AISettingsService service = new AISettingsService(extension);

      service.setModel(PresentationAISettingsModel.builder()
                          .aiAssistantVisible(false)
                          .putExtensionProperties("extraFlag", true)
                          .build());

      assertEquals(Map.of("extraFlag", true), extension.applied);
      assertEquals("apply", calls.get(0));
      assertEquals("false", store.get(AIAssistantController.AI_ASSISTANT_VISIBLE));
   }

   @Test
   void aRejectedExtensionValueLeavesEverySettingUnchanged() {
      RecordingExtension extension =
         new RecordingExtension(Map.of(), new MessageException("rejected"));
      AISettingsService service = new AISettingsService(extension);

      MessageException ex = assertThrows(MessageException.class, () -> service.setModel(
         PresentationAISettingsModel.builder().aiAssistantVisible(true)
            .chatAppTitle("Title").build()));

      assertEquals("rejected", ex.getMessage());
      assertTrue(store.isEmpty(), "a rejected save must not change any property: " + store);
   }

   @Test
   void resetResetsTheExtensionSettings() throws Exception {
      RecordingExtension extension = new RecordingExtension(Map.of(), null);
      AISettingsService service = new AISettingsService(extension);
      store.put(AIAssistantController.AI_ASSISTANT_VISIBLE, "true");

      service.resetSettings();

      assertTrue(extension.reset);
      assertTrue(store.isEmpty());
   }

   private final class RecordingExtension implements PresentationSettingsExtension {
      RecordingExtension(Map<String, Object> read, MessageException reject) {
         this.read = read;
         this.reject = reject;
      }

      @Override
      public Map<String, Object> read() {
         return read;
      }

      @Override
      public void apply(Map<String, Object> properties) {
         calls.add("apply");

         if(reject != null) {
            throw reject;
         }

         applied = properties;
      }

      @Override
      public void reset() {
         reset = true;
      }

      private final Map<String, Object> read;
      private final MessageException reject;
      private Map<String, Object> applied;
      private boolean reset;
   }
}
