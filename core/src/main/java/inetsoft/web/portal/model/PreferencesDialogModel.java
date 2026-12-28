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

   /**
    * @return {@code true} if the dialog has no Email field, because the user is the guest and has
    *         no account to store it in. Set by the server.
    */
   public boolean isEmailHidden() {
      return emailHidden;
   }

   public void setEmailHidden(boolean emailHidden) {
      this.emailHidden = emailHidden;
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

   /**
    * @return {@code true} if the dialog offers the shell appearance choice (see
    *         {@code ShellDarkMode.isAppearanceOffered}). Set by the server.
    */
   public boolean isShellAppearanceVisible() {
      return shellAppearanceVisible;
   }

   public void setShellAppearanceVisible(boolean shellAppearanceVisible) {
      this.shellAppearanceVisible = shellAppearanceVisible;
   }

   /**
    * @return {@code true} if the administrator locked the shell mode for the organization, so
    *         the choice is shown but not applied. Set by the server.
    */
   public boolean isShellAppearanceLocked() {
      return shellAppearanceLocked;
   }

   public void setShellAppearanceLocked(boolean shellAppearanceLocked) {
      this.shellAppearanceLocked = shellAppearanceLocked;
   }

   /**
    * @return {@code true} if the organization's default shell mode is dark. Set by the server.
    */
   public boolean isShellDefaultDark() {
      return shellDefaultDark;
   }

   public void setShellDefaultDark(boolean shellDefaultDark) {
      this.shellDefaultDark = shellDefaultDark;
   }

   /**
    * @return the user's shell appearance, {@code default}, {@code light} or {@code dark}. In a
    *         POST, {@code null} means no change.
    */
   public String getShellAppearance() {
      return shellAppearance;
   }

   public void setShellAppearance(String shellAppearance) {
      this.shellAppearance = shellAppearance;
   }

   /**
    * @return the shell mode resolved after a POST when the choice is offered, {@code true} for
    *         dark, otherwise {@code null}. Set by the server only; a value in a request is ignored.
    */
   public Boolean getShellDark() {
      return shellDark;
   }

   public void setShellDark(Boolean shellDark) {
      this.shellDark = shellDark;
   }

   private String email;
   private boolean emailHidden;
   private boolean changePasswordAvailable;
   private Boolean historyBarEnabled;
   private boolean disable = false;
   private boolean shellAppearanceVisible;
   private boolean shellAppearanceLocked;
   private boolean shellDefaultDark;
   private String shellAppearance;
   private Boolean shellDark;
}
