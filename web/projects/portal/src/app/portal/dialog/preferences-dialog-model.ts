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
export interface PreferencesDialogModel {
   email: string;
   // the guest has no email; absent from an older server, which shows the field
   emailHidden?: boolean;
   changePasswordAvailable: boolean;
   historyBarEnabled: boolean;
   disable?: boolean;
   // the shell Appearance (shell dark, Feature #80673): offered, locked by the organisation, and the
   // organisation default; absent from an older server, which offers nothing
   shellAppearanceVisible?: boolean;
   shellAppearanceLocked?: boolean;
   shellDefaultDark?: boolean;
   // the stored choice when offered; null sends "no change"
   shellAppearance?: "default" | "light" | "dark" | null;
   // the POST response only: the mode the server resolved after the save, null when not offered
   shellDark?: boolean | null;
}