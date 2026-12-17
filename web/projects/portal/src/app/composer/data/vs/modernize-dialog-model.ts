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
export interface ModernizeDialogModel {
   keepAvailable: boolean;
   neverSaved: boolean;
   suggestedName: string;
   parentId: string;
   embedsDashboards: boolean;
   scriptWarning: string | null;
   // preselects dark: the sheet's own mark, else the org's
   dark: boolean;
}

export type ModernizeDialogResult =
   { choice: "keep"; dark: boolean } | { choice: "copy"; name: string; dark: boolean };
