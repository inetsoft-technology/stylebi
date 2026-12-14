/*
 * This file is part of StyleBI.
 * Copyright (C) 2024  InetSoft Technology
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
import inetsoft.util.Catalog;
import inetsoft.util.MessageException;
import inetsoft.util.audit.ActionRecord;
import inetsoft.web.admin.presentation.model.PresentationAISettingsModel;
import inetsoft.web.assistant.AIAssistantController;
import inetsoft.web.viewsheet.Audited;
import org.springframework.stereotype.Service;

@Service
public class AISettingsService {
   private static final String PORTAL_ENTRY_VISIBLE = "wiz.portal.visible";
   private static final String SERVICE_URL = "wiz.service.url";

   public PresentationAISettingsModel getModel() {
      String aiAssistantVisibleProp = SreeEnv.getProperty(AIAssistantController.AI_ASSISTANT_VISIBLE, "false");
      boolean aiAssistantVisible = "true".equalsIgnoreCase(aiAssistantVisibleProp);
      String chatAppServerUrl = SreeEnv.getProperty(AIAssistantController.CHAT_APP_SERVER_URL);
      String chatAppInternalUrl = SreeEnv.getProperty(AIAssistantController.CHAT_APP_INTERNAL_URL);
      String chatAppTitle = SreeEnv.getProperty(AIAssistantController.CHAT_APP_TITLE);
      String chatAppVendorName = SreeEnv.getProperty(AIAssistantController.CHAT_APP_VENDOR_NAME);
      String chatAppLogoUrl = SreeEnv.getProperty(AIAssistantController.CHAT_APP_LOGO_URL);

      boolean wizPortalVisible =
         "true".equalsIgnoreCase(SreeEnv.getProperty(PORTAL_ENTRY_VISIBLE, "false"));
      String wizServiceUrl = SreeEnv.getProperty(SERVICE_URL);

      return PresentationAISettingsModel.builder()
         .aiAssistantVisible(aiAssistantVisible)
         .wizPortalVisible(wizPortalVisible)
         .wizServiceUrl(wizServiceUrl)
         .chatAppServerUrl(chatAppServerUrl)
         .chatAppInternalUrl(chatAppInternalUrl)
         .chatAppTitle(chatAppTitle)
         .chatAppVendorName(chatAppVendorName)
         .chatAppLogoUrl(chatAppLogoUrl)
         .build();
   }

   @Audited(
      actionName = ActionRecord.ACTION_NAME_EDIT,
      objectName = "Presentation-AI Integration",
      objectType = ActionRecord.OBJECT_TYPE_EMPROPERTY
   )
   public void setModel(PresentationAISettingsModel model) throws Exception {
      // validate before anything is written, so a rejected value leaves every setting unchanged
      String wizServiceUrl = model.wizServiceUrl() != null ? model.wizServiceUrl().trim() : "";

      if(!wizServiceUrl.isEmpty() && ServiceUrlNormalizer.normalize(wizServiceUrl) == null) {
         throw new MessageException(
            Catalog.getCatalog().getString("em.presentation.wizService.urlInvalid"));
      }

      SreeEnv.setProperty(PORTAL_ENTRY_VISIBLE,
                          model.wizPortalVisible() ? "true" : "false");

      if(!wizServiceUrl.isEmpty()) {
         SreeEnv.setProperty(SERVICE_URL, wizServiceUrl);
      }
      else {
         SreeEnv.remove(SERVICE_URL);
      }

      SreeEnv.setProperty(AIAssistantController.AI_ASSISTANT_VISIBLE, model.aiAssistantVisible() ? "true" : "false");

      String chatAppServerUrl = model.chatAppServerUrl() != null ? model.chatAppServerUrl().trim() : "";

      if(!chatAppServerUrl.isEmpty()) {
         SreeEnv.setProperty(AIAssistantController.CHAT_APP_SERVER_URL, chatAppServerUrl);
      }
      else {
         SreeEnv.remove(AIAssistantController.CHAT_APP_SERVER_URL);
      }

      String chatAppInternalUrl = model.chatAppInternalUrl() != null ? model.chatAppInternalUrl().trim() : "";

      if(!chatAppInternalUrl.isEmpty()) {
         SreeEnv.setProperty(AIAssistantController.CHAT_APP_INTERNAL_URL, chatAppInternalUrl);
      }
      else {
         SreeEnv.remove(AIAssistantController.CHAT_APP_INTERNAL_URL);
      }

      String chatAppTitle = model.chatAppTitle() != null ? model.chatAppTitle().trim() : "";

      if(!chatAppTitle.isEmpty()) {
         SreeEnv.setProperty(AIAssistantController.CHAT_APP_TITLE, chatAppTitle);
      }
      else {
         SreeEnv.remove(AIAssistantController.CHAT_APP_TITLE);
      }

      String chatAppVendorName = model.chatAppVendorName() != null ? model.chatAppVendorName().trim() : "";

      if(!chatAppVendorName.isEmpty()) {
         SreeEnv.setProperty(AIAssistantController.CHAT_APP_VENDOR_NAME, chatAppVendorName);
      }
      else {
         SreeEnv.remove(AIAssistantController.CHAT_APP_VENDOR_NAME);
      }

      String chatAppLogoUrl = model.chatAppLogoUrl() != null ? model.chatAppLogoUrl().trim() : "";

      if(!chatAppLogoUrl.isEmpty()) {
         SreeEnv.setProperty(AIAssistantController.CHAT_APP_LOGO_URL, chatAppLogoUrl);
      }
      else {
         SreeEnv.remove(AIAssistantController.CHAT_APP_LOGO_URL);
      }

      SreeEnv.save();
   }

   /**
    * Returns {@code true} if the AI assistant should be shown in the UI. Delegates to
    * {@link AIAssistantController#isAiAssistantVisible()}, which owns the rule and the
    * properties it reads.
    */
   public boolean isAiAssistantVisible() {
      return AIAssistantController.isAiAssistantVisible();
   }

   @Audited(
      actionName = ActionRecord.ACTION_NAME_EDIT,
      objectName = "Presentation-AI Integration",
      objectType = ActionRecord.OBJECT_TYPE_EMPROPERTY
   )
   public void resetSettings() throws Exception {
      SreeEnv.remove(AIAssistantController.AI_ASSISTANT_VISIBLE);
      SreeEnv.remove(AIAssistantController.CHAT_APP_SERVER_URL);
      SreeEnv.remove(AIAssistantController.CHAT_APP_INTERNAL_URL);
      SreeEnv.remove(AIAssistantController.CHAT_APP_TITLE);
      SreeEnv.remove(AIAssistantController.CHAT_APP_VENDOR_NAME);
      SreeEnv.remove(AIAssistantController.CHAT_APP_LOGO_URL);
      SreeEnv.remove(PORTAL_ENTRY_VISIBLE);
      // the service URL is deliberately kept: it is infrastructure config (the SSO callback
      // allow-list and the portal entry address), and this page-wide reset would break its SSO
      SreeEnv.save();
   }
}
