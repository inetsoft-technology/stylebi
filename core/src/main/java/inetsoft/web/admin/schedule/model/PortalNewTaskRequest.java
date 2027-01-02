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
package inetsoft.web.admin.schedule.model;

import inetsoft.uql.asset.AssetEntry;

public class PortalNewTaskRequest {
   public AssetEntry getParentEntry() {
      return parentEntry;
   }

   public void setParentEntry(AssetEntry parentEntry) {
      this.parentEntry = parentEntry;
   }

   public ScheduleConditionModel getConditionModel() {
      return conditionModel;
   }

   public void setConditionModel(ScheduleConditionModel conditionModel) {
      this.conditionModel = conditionModel;
   }

   /**
    * The path of the task folder, used by a client that doesn't have the folder's entry.
    */
   public String getParentPath() {
      return parentPath;
   }

   public void setParentPath(String parentPath) {
      this.parentPath = parentPath;
   }

   private AssetEntry parentEntry;
   private String parentPath;
   private ScheduleConditionModel conditionModel;
}
