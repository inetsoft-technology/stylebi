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
package inetsoft.web.portal.model;

public class PreferencesDialogModel {
   public String getEmail() {
      return email;
   }

   public void setEmail(String email) {
      this.email = email;
   }

   public boolean isChangePasswordAvailable() {
      return changePasswordAvailable;
   }

   public void setChangePasswordAvailable(boolean changePasswordAvailable) {
      this.changePasswordAvailable = changePasswordAvailable;
   }

   /**
    * Determines if the history bar is enabled. When the model is saved, <tt>null</tt> means that
    * the stored setting is not changed.
    */
   public Boolean isHistoryBarEnabled() {
      return historyBarEnabled;
   }

   public void setHistoryBarEnabled(Boolean historyBarEnabled) {
      this.historyBarEnabled = historyBarEnabled;
   }

   public void setdisable(boolean disable) {
      this.disable = disable;
   }

   public boolean isdisable() {
      return this.disable;
   }

   private String email;
   private boolean changePasswordAvailable;
   private Boolean historyBarEnabled;
   private boolean disable = false;
}
