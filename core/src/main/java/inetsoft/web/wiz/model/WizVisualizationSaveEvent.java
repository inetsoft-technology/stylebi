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

package inetsoft.web.wiz.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * Request body for POST /api/wiz/visualization/save.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class WizVisualizationSaveEvent {
   public String getSourceViewsheetIdentifier() {
      return sourceViewsheetIdentifier;
   }

   public void setSourceViewsheetIdentifier(String sourceViewsheetIdentifier) {
      this.sourceViewsheetIdentifier = sourceViewsheetIdentifier;
   }

   public String getAssemblyName() {
      return assemblyName;
   }

   public void setAssemblyName(String assemblyName) {
      this.assemblyName = assemblyName;
   }

   public String getConversationId() {
      return conversationId;
   }

   public void setConversationId(String conversationId) {
      this.conversationId = conversationId;
   }

   /** Full path of the target folder (e.g. visualization-components-.../Sales Reports). */
   public String getTargetFolderPath() {
      return targetFolderPath;
   }

   public void setTargetFolderPath(String targetFolderPath) {
      this.targetFolderPath = targetFolderPath;
   }

   public String getDisplayName() {
      return displayName;
   }

   public void setDisplayName(String displayName) {
      this.displayName = displayName;
   }

   public String getSourceViewsheetRuntimeId() {
      return sourceViewsheetRuntimeId;
   }

   public void setSourceViewsheetRuntimeId(String sourceViewsheetRuntimeId) {
      this.sourceViewsheetRuntimeId = sourceViewsheetRuntimeId;
   }

   /**
    * Identifier of an already-saved visualization to overwrite in place, so the asset keeps the
    * identifier that boards and links already reference. Empty/null creates a new asset, which is
    * the original behavior. Mirrors {@code WizDashboardEvent.existingIdentifier}.
    */
   public String getExistingIdentifier() {
      return existingIdentifier;
   }

   public void setExistingIdentifier(String existingIdentifier) {
      this.existingIdentifier = existingIdentifier;
   }

   /**
    * Optional asset description, normally the conversation title. Applied to the saved
    * viewsheet and its worksheet only when the entry has no description yet.
    */
   public String getDescription() {
      return description;
   }

   public void setDescription(String description) {
      this.description = description;
   }

   private String description;
   private String sourceViewsheetIdentifier;
   private String assemblyName;
   private String conversationId;
   private String targetFolderPath;
   private String displayName;
   private String sourceViewsheetRuntimeId;
   private String existingIdentifier;
}
