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

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * Result of opening a saved wiz viewsheet: the runtime id plus the primary chart
 * assembly name, so callers can drive subsequent runtime operations (filter, browse-data,
 * embed) without a separate assembly lookup.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public class OpenViewsheetResult {
   public String getRuntimeId() {
      return runtimeId;
   }

   public void setRuntimeId(String runtimeId) {
      this.runtimeId = runtimeId;
   }

   public String getAssemblyName() {
      return assemblyName;
   }

   public void setAssemblyName(String assemblyName) {
      this.assemblyName = assemblyName;
   }

   public CreateViewsheetResult.FlatBinding getBinding() {
      return binding;
   }

   public void setBinding(CreateViewsheetResult.FlatBinding binding) {
      this.binding = binding;
   }

   /**
    * True when the reopened chart carries a row-restricting pre-condition (a filter); null when no
    * chart assembly could be resolved, so "unknown" stays distinguishable from "none".
    */
   public Boolean getHasCondition() {
      return hasCondition;
   }

   public void setHasCondition(Boolean hasCondition) {
      this.hasCondition = hasCondition;
   }

   /**
    * True when the opened viewsheet holds at least one viewer-manipulable filter control (selection
    * list/tree, time slider, calendar); false when it holds none; null when the viewsheet could not
    * be read, so "unknown" stays distinguishable from "none". A whole-viewsheet fact: a caller that
    * embeds only the chart uses it to know the controls would be hidden.
    */
   public Boolean getHasFilterControls() {
      return hasFilterControls;
   }

   public void setHasFilterControls(Boolean hasFilterControls) {
      this.hasFilterControls = hasFilterControls;
   }

   public String getWorksheetIdentifier() {
      return worksheetIdentifier;
   }

   public void setWorksheetIdentifier(String worksheetIdentifier) {
      this.worksheetIdentifier = worksheetIdentifier;
   }

   private String runtimeId;
   private String assemblyName;
   private CreateViewsheetResult.FlatBinding binding;
   // Whether the reopened chart carries a row-restricting pre-condition. Boxed so NON_NULL omits it
   // when no chart assembly was resolved (absent = unknown, false = known to have none) — a caller
   // must not read "no chart found" as "this chart has no filter".
   private Boolean hasCondition;
   // Whether the opened viewsheet holds any filter control assembly. Boxed so NON_NULL omits it when
   // the viewsheet could not be read.
   private Boolean hasFilterControls;
   // The reopened viewsheet's base worksheet identifier, so callers can re-bind in place
   // (update_binding re-runs autoBinding against this worksheet) without rebuilding. See #75486.
   private String worksheetIdentifier;
}
